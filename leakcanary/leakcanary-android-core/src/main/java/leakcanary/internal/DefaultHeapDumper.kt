package leakcanary.internal

import android.app.Application
import leakcanary.AndroidDebugHeapDumper
import leakcanary.HeapDumper

/**
 * The default [leakcanary.LeakCanary.Config.heapDumper]: leakcanary-android-koom's
 * `KoomForkHeapDumper` when that artifact is on the classpath, [AndroidDebugHeapDumper]
 * otherwise. Neither artifact depends on the other, so the factory is loaded by name.
 */
internal object DefaultHeapDumper {

  fun create(): HeapDumper {
    val koomFactory = try {
      @Suppress("UNCHECKED_CAST")
      Class.forName("leakcanary.internal.KoomForkHeapDumperFactory")
        .getDeclaredField("INSTANCE")
        .get(null) as (Application) -> HeapDumper
    } catch (notOnClasspath: ClassNotFoundException) {
      return AndroidDebugHeapDumper
    }
    // The config is created before LeakCanary is installed, so the application isn't known yet.
    return HeapDumper { heapDumpFile ->
      koomFactory(InternalLeakCanary.application).dumpHeap(heapDumpFile)
    }
  }
}
