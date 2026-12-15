package leakcanary

import android.app.Application
import android.os.SystemClock
import android.view.View
import android.widget.Toast
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import java.io.File
import java.lang.ref.WeakReference
import leakcanary.EventListener.Event.DumpingHeap
import leakcanary.EventListener.Event.HeapDump
import leakcanary.internal.activity.LeakActivity
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

internal class ToastEventListenerTest {

  private val activityTestRule = ActivityTestRule(LeakActivity::class.java, false, false)

  @get:Rule
  var rules: RuleChain = RuleChain.outerRule(DatabaseRule())
    .around(activityTestRule)

  private val instrumentation
    get() = InstrumentationRegistry.getInstrumentation()

  @Before fun installAppWatcher() {
    if (!AppWatcher.isInstalled) {
      instrumentation.runOnMainSync {
        AppWatcher.manualInstall(
          instrumentation.targetContext.applicationContext as Application,
          watchersToInstall = emptyList()
        )
      }
    }
    // After the install, so that LeakCanary sees the activity resume.
    activityTestRule.launchActivity(null)
  }

  @After fun finishHeapDump() {
    ToastEventListener.onEvent(HeapDump("unique-id", File("unused.hprof"), 0, "test"))
    instrumentation.waitForIdleSync()
  }

  @Test fun toast_hidden_before_heap_dump_ends_is_not_retained() {
    ToastEventListener.onEvent(DumpingHeap("unique-id"))
    instrumentation.waitForIdleSync()
    val toastView = WeakReference(shownToastView())

    waitUntil("toast view detached") { toastView.get()?.isAttachedToWindow != true }
    GcTrigger.inProcess().runGc()

    assertThat(toastView.get()).isNull()
  }

  private fun shownToastView(): View {
    var view: View? = null
    waitUntil("toast view attached") {
      instrumentation.runOnMainSync {
        val field = ToastEventListener::class.java.getDeclaredField("toastCurrentlyShown")
        field.isAccessible = true
        @Suppress("DEPRECATION")
        view = (field.get(null) as Toast?)?.view
      }
      view?.isAttachedToWindow == true
    }
    return view!!
  }

  private fun waitUntil(
    condition: String,
    check: () -> Boolean
  ) {
    val deadline = SystemClock.uptimeMillis() + 15_000
    while (!check()) {
      check(SystemClock.uptimeMillis() < deadline) { "Timed out waiting for $condition" }
      SystemClock.sleep(100)
    }
  }
}
