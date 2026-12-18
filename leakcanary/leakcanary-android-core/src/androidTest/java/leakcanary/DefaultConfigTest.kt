package leakcanary

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

internal class DefaultConfigTest {

  @Test fun excluded_fork_heap_dumper_falls_back_to_debug_heap_dumper_and_toast() {
    // This module's build excludes leakcanary-android-koom from its instrumentation tests, as an
    // app can.
    assertThat(LeakCanary.Config().heapDumper).isSameAs(AndroidDebugHeapDumper)
    assertThat(LeakCanary.Config().eventListeners).contains(ToastEventListener)
  }
}
