package leakcanary

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

internal class DefaultConfigTest {

  @Test fun fork_heap_dumper_leaves_out_toast() {
    // leakcanary-android-core depends on leakcanary-android-koom and loads its heap dumper by
    // name. The toast is only left out when that load worked.
    assertThat(LeakCanary.Config().eventListeners).doesNotContain(ToastEventListener)
  }
}
