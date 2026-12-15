package leakcanary.internal

import android.app.Application
import leakcanary.AndroidDebugHeapDumper
import leakcanary.HeapDumper

/**
 * The default [leakcanary.LeakCanary.Config.heapDumper]: leakcanary-android-koom's
 * `KoomForkHeapDumper` when that artifact is on the classpath, [AndroidDebugHeapDumper]
 * otherwise. leakcanary-android-core depends on leakcanary-android-koom, but loads its factory by
 * name rather than referencing it, so that an app can exclude the artifact.
 */
internal object DefaultHeapDumper {

  private val koomFactory: ((Application) -> HeapDumper)? = try {
    @Suppress("UNCHECKED_CAST")
    Class.forName("leakcanary.internal.KoomForkHeapDumperFactory")
      .getDeclaredField("INSTANCE")
      .get(null) as (Application) -> HeapDumper
  } catch (notOnClasspath: ClassNotFoundException) {
    null
  }

  /**
   * Whether [create] dumps the heap from a fork of the process. The app keeps running while the
   * heap dump is written, so there's no freeze for [leakcanary.ToastEventListener] to explain, and
   * the default [leakcanary.LeakCanary.Config.eventListeners] leave it out.
   */
  val dumpsFromFork: Boolean
    get() = koomFactory != null

  fun create(): HeapDumper {
    val factory = koomFactory ?: return AndroidDebugHeapDumper
    // The config is created before LeakCanary is installed, so the application isn't known yet.
    return HeapDumper { heapDumpFile ->
      factory(InternalLeakCanary.application).dumpHeap(heapDumpFile)
    }
  }
}
