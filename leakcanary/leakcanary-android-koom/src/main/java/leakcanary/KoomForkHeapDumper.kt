package leakcanary

import android.app.Application
import android.os.Build
import android.os.Debug
import com.kwai.koom.base.CommonConfig
import com.kwai.koom.base.MonitorManager
import com.kwai.koom.fastdump.ForkJvmHeapDumper
import java.io.File
import java.io.IOException
import shark.SharkLog

/**
 * Dumps the heap from a fork of the process with [KOOM](https://github.com/KwaiAppTeam/KOOM)'s
 * fast dump, falling back to [Debug.dumpHprofData] when that fails.
 *
 * [Debug.dumpHprofData] suspends every thread of the app until the dump is written. On a large
 * heap that takes seconds. KOOM suspends them only for as long as `fork()` takes, then resumes the
 * app while the child process writes the dump from its copy-on-write snapshot of the heap:
 * https://github.com/KwaiAppTeam/KOOM/blob/v2.2.3/koom-fast-dump/src/main/cpp/hprof_dump_impl.cpp
 * The thread calling [dumpHeap] still waits for the child to exit.
 *
 * `leakcanary-android-core` depends on `leakcanary-android-koom`, which makes this the default
 * [LeakCanary.Config.heapDumper] unless the app excludes the artifact. It can also be used without
 * LeakCanary's analysis, by calling [dumpHeap] directly, for example to dump the heap from an
 * [OutOfMemoryError] handler.
 *
 * What it costs:
 * - Memory. The worst case is another Java heap's worth: every page the app writes to while the
 *   child dumps gets copied.
 * - KOOM calls private ART functions, picking which ones from the API level. On API 31 and up ART
 *   is a Mainline module that Google Play can update separately from the OS. KOOM doesn't account
 *   for that. A missing symbol makes the dump fail, and this then falls back, but an update that
 *   keeps the symbols and changes what they expect hasn't been tested.
 * - KOOM's native code runs in the app's process. LeakCanary's build checks that the KOOM
 *   artifacts on Maven Central are byte for byte what KOOM's source builds into, see
 *   `koom-verify/README.md` in the `leakcanary-android-koom` module.
 *
 * KOOM keeps its configuration in a process wide singleton, [MonitorManager]. When the app has
 * already configured it to use KOOM's own monitors, that configuration is kept as is, and a KOOM
 * configured with `setSdkVersionMatch(false)` refuses to dump, and this then falls back to
 * [Debug.dumpHprofData].
 *
 * @param onForkFailed called with why the fork dump failed, before falling back to
 * [Debug.dumpHprofData]. Logs to [SharkLog] by default.
 */
class KoomForkHeapDumper @JvmOverloads constructor(
  private val application: Application,
  private val onForkFailed: (Throwable) -> Unit = { failure ->
    SharkLog.d(failure) { "KOOM fork heap dump failed, dumping with Debug.dumpHprofData" }
  }
) : HeapDumper {

  /**
   * Writes a heap dump of this process to [heapDumpFile].
   *
   * When the fork dump fails, deletes whatever it left behind, passes the failure to `onForkFailed`
   * and dumps with [Debug.dumpHprofData] instead. On an API level newer than KOOM supports it uses
   * [Debug.dumpHprofData] directly.
   */
  override fun dumpHeap(heapDumpFile: File) {
    if (Build.VERSION.SDK_INT <= MAX_SUPPORTED_SDK) {
      @Suppress("TooGenericExceptionCaught")
      try {
        forkDump(heapDumpFile)
        return
      } catch (failure: Throwable) {
        // Throwable rather than Exception: this can run from an OutOfMemoryError handler, where the
        // first dump loads KOOM's classes and native library, and that can throw an
        // OutOfMemoryError of its own. Debug.dumpHprofData may still succeed after that.
        heapDumpFile.delete()
        onForkFailed(failure)
      }
    }
    Debug.dumpHprofData(heapDumpFile.absolutePath)
  }

  private fun forkDump(heapDumpFile: File) {
    KoomConfiguration.ensureConfigured(application)
    val dumped = ForkJvmHeapDumper.getInstance().dump(heapDumpFile.absolutePath)
    // The child exits 0 when ART fails to open or write the file, so a successful return doesn't
    // mean there's a dump. A failed write leaves an empty file rather than a truncated one: ART
    // truncates the file to zero bytes when a write fails, in Hprof::DumpToFile():
    // https://cs.android.com/android/platform/superproject/+/android-14.0.0_r1:art/runtime/hprof/hprof.cc;l=797
    // A child killed mid-write fails waitpid's exit status check instead.
    if (!dumped || heapDumpFile.length() == 0L) {
      throw IOException(
        "KOOM fork dump to ${heapDumpFile.absolutePath} failed: dump() returned $dumped, " +
          "file length ${heapDumpFile.length()}. KOOM logs why under the OOMMonitor_ and " +
          "HprofDump tags."
      )
    }
  }
}

/**
 * The newest API level whose ART KOOM 2.2.3 knows. Raise it only with a KOOM version that handles
 * the new level, after dumping on that level's emulator.
 */
private const val MAX_SUPPORTED_SDK = 37

/**
 * KOOM's dumper reads the API level check and the library loader from [MonitorManager]'s config,
 * which throws until it's set. Setting it starts nothing: none of KOOM's monitors are installed.
 */
private object KoomConfiguration {
  private var configured = false

  @Synchronized
  fun ensureConfigured(application: Application) {
    if (configured) return
    if (!isConfiguredByApp()) {
      MonitorManager.initCommonConfig(
        CommonConfig.Builder()
          .setApplication(application)
          // KoomForkHeapDumper checks the API level before dumping.
          .setSdkVersionMatch(true)
          // Required by build(), read only by KOOM monitors this doesn't install.
          .setVersionNameInvoker { "" }
          .build()
      )
    }
    configured = true
  }

  private fun isConfiguredByApp(): Boolean {
    return try {
      MonitorManager.getApplication()
      true
    } catch (notYet: UninitializedPropertyAccessException) {
      false
    }
  }
}

/**
 * A [KoomForkHeapDumper], see there for how it works and what it costs.
 */
fun HeapDumper.Companion.forAndroidFromFork(application: Application) =
  KoomForkHeapDumper(application)
