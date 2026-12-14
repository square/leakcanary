package leakcanary

import android.app.Application
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.After
import org.junit.Test
import shark.HprofHeapGraph.Companion.openHeapGraph

class KoomForkHeapDumperTest {

  private val application = InstrumentationRegistry.getInstrumentation()
    .targetContext.applicationContext as Application

  private val heapDumpFile = File(application.filesDir, "koom-fork.hprof")

  @After
  fun deleteHeapDump() {
    heapDumpFile.delete()
  }

  @Test
  fun dumpsFromAForkWithoutFallingBack() {
    val forkFailures = mutableListOf<Throwable>()
    val marker = Marker()

    KoomForkHeapDumper(application) { forkFailures += it }.dumpHeap(heapDumpFile)

    assertThat(forkFailures).isEmpty()
    heapDumpFile.openHeapGraph().use { graph ->
      val markerClass = graph.findClassByName(Marker::class.java.name)!!
      assertThat(markerClass.instances.toList()).hasSize(1)
    }
    // Keeps the marker strongly reachable until the dump is written.
    assertThat(marker).isNotNull()
  }

  @Test
  fun fallsBackWhenTheChildCannotWriteTheDump() {
    val forkFailures = mutableListOf<Throwable>()
    // ART fails to open the file in the child, and the child still exits 0.
    val unwritable = File(application.filesDir, "no-such-directory/koom-fork.hprof")

    assertThatThrownBy {
      KoomForkHeapDumper(application) { forkFailures += it }.dumpHeap(unwritable)
    }.describedAs("Debug.dumpHprofData can't write there either")
      .hasMessageContaining("Couldn't dump heap")

    assertThat(forkFailures).hasSize(1)
    assertThat(forkFailures.single())
      .isInstanceOf(IOException::class.java)
      .hasMessageContaining("file length 0")
  }

  class Marker
}
