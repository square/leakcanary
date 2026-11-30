package shark

import java.io.File
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import shark.GcRoot.JniGlobal
import shark.HprofHeapGraph.Companion.openHeapGraph
import shark.LeakTraceObject.Verdict.STUCK
import shark.LeakTraceObject.Verdict.EXPECTED
import shark.LeakTraceObject.Verdict.UNKNOWN
import shark.LeakTraceObject.ObjectType.INSTANCE
import shark.ValueHolder.BooleanHolder
import shark.ValueHolder.IntHolder
import shark.ValueHolder.ReferenceHolder

class AndroidObjectInspectorsTest {

  @Test fun `RECOMPOSER leaking status relies on state`() {
    val hprofFile = "compose_leak.hprof".classpathFile()
    val heapAnalyzer = HeapAnalyzer(OnAnalysisProgressListener.NO_OP)
    val analysis = heapAnalyzer.analyze(
      heapDumpFile = hprofFile,
      leakingObjectFinder = { graph ->
        val composeViewClass =
          graph.findClassByName("androidx.compose.ui.platform.AndroidComposeView")
        composeViewClass!!.instances.filter { instance ->
          val filter = AndroidObjectInspectors.VIEW.leakingObjectFilter!!
          filter.invoke(instance)
          true
        }.map { it.objectId }.toSet()
      },
      referenceMatchers = AndroidReferenceMatchers.appDefaults,
      objectInspectors = AndroidObjectInspectors.appDefaults
    )
    println(analysis)
    analysis as HeapAnalysisSuccess
    val recomposerNode = analysis.applicationLeaks.single()
      .leakTraces.single()
      .referencePath.single {
        it.originObject.type == INSTANCE
          && it.owningClassSimpleName == "Recomposer"
      }
    assertThat(recomposerNode.originObject.verdict).isEqualTo(EXPECTED)
    assertThat(recomposerNode.originObject.verdictReason)
      .isEqualTo("Recomposer is in state PendingWork")
  }

  @Test fun `COMPOSITION_IMPL leaking status relies on disposal`() {
    val hprofFile = "compose_leak.hprof".classpathFile()
    val heapAnalyzer = HeapAnalyzer(OnAnalysisProgressListener.NO_OP)
    val analysis = heapAnalyzer.analyze(
      heapDumpFile = hprofFile,
      leakingObjectFinder = { graph ->
        val composeViewClass =
          graph.findClassByName("androidx.compose.ui.platform.AndroidComposeView")
        composeViewClass!!.instances.filter { instance ->
          val filter = AndroidObjectInspectors.VIEW.leakingObjectFilter!!
          filter.invoke(instance)
          true
        }.map { it.objectId }.toSet()
      },
      referenceMatchers = AndroidReferenceMatchers.appDefaults,
      objectInspectors = AndroidObjectInspectors.appDefaults
    )
    println(analysis)
    analysis as HeapAnalysisSuccess
    val recomposerNode = analysis.applicationLeaks.single()
      .leakTraces.single()
      .referencePath.single {
        it.owningClassSimpleName == "CompositionImpl"
      }
    assertThat(recomposerNode.originObject.verdict).isEqualTo(STUCK)
    assertThat(recomposerNode.originObject.verdictReason).isEqualTo("Composition disposed")
  }

  @Test fun `COMPOSITION_IMPL with old disposed field true should be leaking`() {
    val analysis = analyzeCompositionImpl(mapOf("disposed" to BooleanHolder(true)))
    val unreachableObject = analysis.unreachableObjects.single()

    assertThat(unreachableObject.verdict).isEqualTo(STUCK)
    assertThat(unreachableObject.verdictReason)
      .contains("Composition disposed")
  }

  @Test fun `COMPOSITION_IMPL with new state field DISPOSED should be leaking`() {
    val analysis = analyzeCompositionImpl(mapOf("state" to IntHolder(3))) // DISPOSED = 3
    val unreachableObject = analysis.unreachableObjects.single()

    assertThat(unreachableObject.verdict).isEqualTo(STUCK)
    assertThat(unreachableObject.verdictReason)
      .contains("Composition disposed")
  }

  @Test fun `COMPOSITION_IMPL with new state field RUNNING should not be leaking`() {
    val analysis = analyzeCompositionImpl(mapOf("state" to IntHolder(0))) // RUNNING = 0
    val unreachableObject = analysis.unreachableObjects.single()

    // Note: Status is still STUCK because this is a watchedInstance (tracked by ObjectWatcher)
    // but the inspector provides the correct reason explaining why it's not actually leaking
    assertThat(unreachableObject.verdict).isEqualTo(STUCK)
    assertThat(unreachableObject.verdictReason)
      .contains("Composition running")
  }

  @Test fun `LIFECYCLE_REGISTRY with DESTROYED state is not reported as not leaking`() {
    val lifecycleRegistry = analyzeLifecycleRegistry(state = "DESTROYED")

    assertThat(lifecycleRegistry.verdict).isEqualTo(UNKNOWN)
    assertThat(lifecycleRegistry.labels).contains("state = DESTROYED")
  }

  @Test fun `LIFECYCLE_REGISTRY that is not destroyed is not leaking`() {
    val lifecycleRegistry = analyzeLifecycleRegistry(state = "RESUMED")

    assertThat(lifecycleRegistry.verdict).isEqualTo(EXPECTED)
    assertThat(lifecycleRegistry.verdictReason).isEqualTo("state is RESUMED")
  }

  @Test fun `STUB reports a binder stub as not leaking`() {
    val stub = analyzeBinderStub()
      .single { it.owningClassSimpleName == "UploadCallbacks\$ResultStub" }
      .originObject

    assertThat(stub.verdict).isEqualTo(EXPECTED)
    assertThat(stub.verdictReason)
      .contains("stays in memory until the process on the other side gets GCed")
  }

  @Test fun `STUB says the test for what it holds is whether that work is done`() {
    // Both halves of the reading this label exists to stop, and the second is the one an earlier version
    // left out: deference to the framework, and then treating a reference nobody can clear as innocent.
    val stub = analyzeBinderStub()
      .single { it.owningClassSimpleName == "UploadCallbacks\$ResultStub" }
      .originObject

    assertThat(stub.labels.single())
      .contains("ask of each object whether the work it was made for is finished")
      .contains("a reference you can't clear is still a reference that shouldn't be there")
  }

  @Test fun `STUB says nothing about what the stub holds`() {
    // The whole point of reporting a framework class as not leaking: a not leaking verdict spreads to
    // what holds an object and never to what it holds, so the object the stub points at is still the
    // one to read. Reading it as expected too is how an investigation ends up blaming the last
    // reference of the chain.
    val held = analyzeBinderStub()
      .single { it.owningClassSimpleName == "UploadCallbacks" }
      .originObject

    assertThat(held.verdict).isEqualTo(UNKNOWN)
  }

  @Test fun `OBJECT_ANIMATOR reads an animator from before Android 7`() {
    // ValueAnimator.mAnimationEndRequested was added in Android 7.0, and this heap dump is from 6.0.
    val animators = analyzeObjectAnimators("leak_asynctask_m.hprof")

    assertThat(animators).isNotEmpty.allSatisfy { animator ->
      assertThat(animator.labels).anyMatch { it.startsWith("mRunning = ") }
      assertThat(animator.labels).noneMatch { it.startsWith("mAnimationEndRequested") }
    }
  }

  @Test fun `OBJECT_ANIMATOR says whether an animator was asked to end from Android 7 on`() {
    val animators = analyzeObjectAnimators("leak_asynctask_o.hprof")

    assertThat(animators).isNotEmpty.allSatisfy { animator ->
      assertThat(animator.labels).anyMatch { it.startsWith("mAnimationEndRequested = ") }
    }
  }

  @Test fun `APPLICATION_PACKAGE_MANAGER is leaking when its context belongs to a destroyed activity`() {
    val packageManager = analyzeApplicationPackageManager(activityDestroyed = true)

    assertThat(packageManager.verdict).isEqualTo(STUCK)
    assertThat(packageManager.verdictReason).isEqualTo(
      "ApplicationPackageManager.mContext.mOuterContext is an instance of " +
        "android.app.Activity with Activity.mDestroyed true"
    )
  }

  @Test fun `APPLICATION_PACKAGE_MANAGER is not leaking when its context belongs to a live activity`() {
    val packageManager = analyzeApplicationPackageManager(activityDestroyed = false)

    assertThat(packageManager.verdict).isEqualTo(EXPECTED)
  }

  /** Every ObjectAnimator of [hprofName], analyzed as if each was a leaking object. */
  private fun analyzeObjectAnimators(hprofName: String): List<LeakTraceObject> {
    val analysis = HeapAnalyzer(OnAnalysisProgressListener.NO_OP).analyze(
      heapDumpFile = hprofName.classpathFile(),
      leakingObjectFinder = { graph ->
        graph.findClassByName("android.animation.ObjectAnimator")!!
          .instances
          .map { it.objectId }
          .toSet()
      },
      referenceMatchers = AndroidReferenceMatchers.appDefaults,
      objectInspectors = AndroidObjectInspectors.appDefaults
    )
    assertThat(analysis).isInstanceOf(HeapAnalysisSuccess::class.java)
    analysis as HeapAnalysisSuccess
    return analysis.allLeaks.flatMap { leak -> leak.leakTraces.map { it.leakingObject } }.toList() +
      analysis.unreachableObjects
  }

  /**
   * The leak trace of a watched object held by a binder stub through the field a compiler writes for a
   * non-static inner class, which is the shape every stub leak has.
   */
  private fun analyzeBinderStub(): List<LeakTraceReference> {
    val heapDump = dump {
      val callbacks = "com.example.UploadCallbacks" instance {
        field["leaked"] = "com.example.LeakingObject" watchedInstance {}
      }
      val stub = instance(
        clazz(
          className = "com.example.UploadCallbacks\$ResultStub",
          superclassId = clazz(className = "android.os.Binder"),
          fields = listOf("this\$0" to ReferenceHolder::class)
        ),
        fields = listOf(callbacks)
      )
      // Another process holding a proxy to the stub, which is why the stub is still here.
      gcRoot(JniGlobal(id = stub.value, jniGlobalRefId = 0))
    }

    val heapAnalyzer = HeapAnalyzer(OnAnalysisProgressListener.NO_OP)

    val analysis = heapDump.openHeapGraph().use { graph ->
      heapAnalyzer.analyze(
        heapDumpFile = File("/no/file"),
        graph = graph,
        leakingObjectFinder = KeyedWeakReferenceFinder,
        referenceMatchers = JdkReferenceMatchers.defaults,
        computeRetainedHeapSize = false,
        objectInspectors = listOf(
          ObjectInspectors.KEYED_WEAK_REFERENCE,
          AndroidObjectInspectors.STUB
        ),
        metadataExtractor = MetadataExtractor.NO_OP
      )
    } as HeapAnalysisSuccess

    return analysis.applicationLeaks.single().leakTraces.single().referencePath
  }

  /**
   * Returns the `LifecycleRegistry` node of a leak trace where a registry in [state] holds on to a
   * leaking object. A destroyed registry must not be reported as not leaking: a leak trace is cut
   * at the last node that is known to not be leaking, which would hide the real cause.
   */
  private fun analyzeLifecycleRegistry(state: String): LeakTraceObject {
    val heapDump = dump {
      // Lifecycle.State is an enum, so name is declared by java.lang.Enum.
      val stateClassId = clazz(
        className = "androidx.lifecycle.Lifecycle\$State",
        superclassId = clazz(
          className = "java.lang.Enum",
          fields = listOf("name" to ReferenceHolder::class)
        )
      )
      val lifecycleRegistry = "androidx.lifecycle.LifecycleRegistry" instance {
        field["state"] = instance(stateClassId, listOf(string(state)))
        field["observerMap"] = "com.example.LeakingObject" watchedInstance {}
      }
      "com.example.Holder" clazz {
        staticField["lifecycleRegistry"] = lifecycleRegistry
      }
    }

    val heapAnalyzer = HeapAnalyzer(OnAnalysisProgressListener.NO_OP)

    val analysis = heapDump.openHeapGraph().use { graph ->
      heapAnalyzer.analyze(
        heapDumpFile = File("/no/file"),
        graph = graph,
        leakingObjectFinder = KeyedWeakReferenceFinder,
        referenceMatchers = JdkReferenceMatchers.defaults,
        computeRetainedHeapSize = false,
        objectInspectors = listOf(
          ObjectInspectors.KEYED_WEAK_REFERENCE,
          AndroidObjectInspectors.LIFECYCLE_REGISTRY
        ),
        metadataExtractor = MetadataExtractor.NO_OP
      )
    } as HeapAnalysisSuccess

    return analysis.applicationLeaks.single()
      .leakTraces.single()
      .referencePath
      .single { it.owningClassSimpleName == "LifecycleRegistry" }
      .originObject
  }

  /**
   * Returns the `ApplicationPackageManager` node of a leak trace where a package manager whose
   * `ContextImpl` has an activity as its outer context leads to that activity, which is watched.
   */
  private fun analyzeApplicationPackageManager(activityDestroyed: Boolean): LeakTraceObject {
    val heapDump = dump {
      val activity = "android.app.Activity" watchedInstance {
        field["mDestroyed"] = BooleanHolder(activityDestroyed)
      }
      val contextImpl = "android.app.ContextImpl" instance {
        field["mOuterContext"] = activity
      }
      val packageManager = "android.app.ApplicationPackageManager" instance {
        field["mContext"] = contextImpl
      }
      "com.example.Holder" clazz {
        staticField["packageManager"] = packageManager
      }
    }

    val heapAnalyzer = HeapAnalyzer(OnAnalysisProgressListener.NO_OP)

    val analysis = heapDump.openHeapGraph().use { graph ->
      heapAnalyzer.analyze(
        heapDumpFile = File("/no/file"),
        graph = graph,
        leakingObjectFinder = KeyedWeakReferenceFinder,
        referenceMatchers = JdkReferenceMatchers.defaults,
        computeRetainedHeapSize = false,
        objectInspectors = listOf(
          ObjectInspectors.KEYED_WEAK_REFERENCE,
          AndroidObjectInspectors.APPLICATION_PACKAGE_MANAGER
        ),
        metadataExtractor = MetadataExtractor.NO_OP
      )
    } as HeapAnalysisSuccess

    return analysis.applicationLeaks.single()
      .leakTraces.single()
      .referencePath
      .single { it.owningClassSimpleName == "ApplicationPackageManager" }
      .originObject
  }

  private fun analyzeCompositionImpl(fields: Map<String, ValueHolder>): HeapAnalysisSuccess {
    val heapDump = dump {
      "androidx.compose.runtime.CompositionImpl" watchedInstance {
        fields.forEach { (name, value) ->
          field[name] = value
        }
      }
    }

    val heapAnalyzer = HeapAnalyzer(OnAnalysisProgressListener.NO_OP)

    return heapDump.openHeapGraph().use { graph: HeapGraph ->
      heapAnalyzer.analyze(
        heapDumpFile = File("/no/file"),
        graph = graph,
        leakingObjectFinder = FilteringLeakingObjectFinder(
          ObjectInspectors.jdkLeakingObjectFilters
        ),
        referenceMatchers = JdkReferenceMatchers.defaults,
        computeRetainedHeapSize = false,
        objectInspectors = listOf(ObjectInspectors.KEYED_WEAK_REFERENCE, AndroidObjectInspectors.COMPOSITION_IMPL),
        metadataExtractor = MetadataExtractor.NO_OP
      )
    } as HeapAnalysisSuccess
  }
}
