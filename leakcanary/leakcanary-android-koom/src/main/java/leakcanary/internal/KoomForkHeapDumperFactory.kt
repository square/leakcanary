package leakcanary.internal

import android.app.Application
import leakcanary.HeapDumper
import leakcanary.KoomForkHeapDumper

/**
 * Loaded by name from leakcanary-android-core, which makes [KoomForkHeapDumper] the default heap
 * dumper when this artifact is on the classpath, without either artifact depending on the other.
 * Kept by this module's consumer ProGuard rules.
 */
internal object KoomForkHeapDumperFactory : (Application) -> HeapDumper {
  override fun invoke(application: Application): HeapDumper = KoomForkHeapDumper(application)
}
