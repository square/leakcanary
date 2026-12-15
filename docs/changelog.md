
# Change Log

Please thank our [contributors](https://github.com/square/leakcanary/graphs/contributors) 🙏 🙏 🙏.

This covers the LeakCanary and Shark libraries. [Shark Dive](shark-dive.md), the desktop app, is
released on its own schedule and has no change log of its own yet, so nothing about it is here either.

Each entry starts with a marker for the kind of change it is:

| | Means |
| --- | --- |
| ⚠️ | **Breaking change**: upgrading can break your build. An API changed or was removed, a minimum supported version went up, an artifact is no longer published. |
| 🔀 | **Behavior change**: your code still compiles, but LeakCanary now does something different. |
| 💥 | **Crash fix**: something used to crash, and no longer does. |
| 🐛 | **Bug fix**: LeakCanary did the wrong thing, without crashing. |
| ✨ | **New**: an API, an artifact or a capability that didn't exist before. |
| 🔨 | **Improvement**: something that already worked, now works better. |
| 🐤 | **Newly recognized leak** in a library or in a manufacturer ROM. |

Releases before 2.8.1 predate these markers.

## Unreleased

* ✨ New artifact, `leakcanary-android-koom`: adding it makes LeakCanary dump the heap from a fork of the app process with [KOOM](https://github.com/KwaiAppTeam/KOOM). The app keeps running while the heap dump is written instead of freezing for seconds. When a fork dump fails, LeakCanary falls back to `Debug.dumpHprofData()`. Its `KoomForkHeapDumper` can also be used on its own, for example to dump the heap from an `OutOfMemoryError` handler. It depends on KOOM's Maven Central artifacts, and LeakCanary's build checks that they are byte for byte what KOOM's source builds into. See [Dumping the heap without freezing the app](recipes.md#dumping-the-heap-without-freezing-the-app).
* 🐛 LeakCanary could report its own *"Dumping heap"* toast as a leak, held by the static `ToastEventListener.toastCurrentlyShown`. Once the toast hides itself LeakCanary watches its detached view and expects it to be garbage collected, but `ToastEventListener` held on to the toast until the heap dump was done. When the heap was dumped more than a few seconds after the toast was shown, the heap dump found the toast's view retained. `ToastEventListener` now lets go of the toast as soon as its view is detached. The toast is also `LENGTH_SHORT` rather than `LENGTH_LONG` now.
* 🔀 [#2790](https://github.com/square/leakcanary/issues/2790) [#2719](https://github.com/square/leakcanary/issues/2719) [#2174](https://github.com/square/leakcanary/issues/2174) Heap dumps are now always stored in a `leakcanary` directory inside the app's [no backup directory](https://developer.android.com/reference/android/content/Context#getNoBackupFilesDir()), i.e. `/data/data/com.example/no_backup/leakcanary/`. They used to go to a `leakcanary-com.example` directory in the public `Download` folder, falling back to the app's cache directory when that wasn't writable, which in practice meant three different behaviors: on API 26 to 28 the destination depended on whether the app happened to hold `WRITE_EXTERNAL_STORAGE`, which LeakCanary declared but never requested; on API 29 scoped storage made the public directory unwritable and everything fell back to the cache directory; and from API 30 on, writing there needs no permission, so every heap dump went to `Download` and the fallback became unreachable. Storing heap dumps in public storage is what caused the failures above: a heap dump in `Download` belongs to the app in `MediaStore`, and clearing the app's data or reinstalling it clears that ownership while leaving the file on disk, after which the app can't read the file (the analysis fails with *"Hprof file missing"*), can't list it (so the `maxStoredHeapDumps` cleanup stops seeing it — one reporter accumulated 400+ heap dumps, about 40 GB) and can't delete it. None of that applies to app storage, which behaves the same way on every Android version.
    * ⚠️ LeakCanary no longer declares the `READ_EXTERNAL_STORAGE` and `WRITE_EXTERNAL_STORAGE` permissions, so they disappear from the merged manifest of debug builds.
    * ⚠️ `LeakCanary.Config.requestWriteExternalStoragePermission` and `LeakCanary.Config.Builder.requestWriteExternalStoragePermission()` are deprecated and do nothing. There's no external storage permission to request anymore.
    * 🔀 Heap dumps taken by `leakcanary-android-test` and `leakcanary-android-instrumentation` move from the files directory of the app under test to its no backup directory, so they aren't backed up either. Heap dumps taken by `leakcanary-android-uiautomator` stay in `/data/local/tmp`: they're written by `am dumpheap` running as the shell user, which can't write to an app's private directory.
    * 🔀 `adb pull /sdcard/Download/leakcanary-com.example/…` doesn't work anymore. Share the heap dump from the LeakCanary UI, or run `adb exec-out run-as com.example cat no_backup/leakcanary/<name>.hprof > dump.hprof`.
    * 🔀 Heap dumps written by an earlier version of LeakCanary are left where they are. LeakCanary only cleans up the directory it writes to, and on API 30 and above it couldn't delete the ones it no longer owns anyway. Delete the `Download/leakcanary-com.example` directory by hand to reclaim that space.
* ⚠️ The *"Render Heap Dump"* screen in the LeakCanary UI is gone, along with its *"Generate HQ Bitmap"* action. The action rendered the heap dump to a PNG in the public `Download` folder, gated on the `WRITE_EXTERNAL_STORAGE` permission — which apps targeting Android 11 and above can't be granted, so since 2020 tapping it only ever showed a toast asking for a permission that would have bought nothing.
* 💥 [#2789](https://github.com/square/leakcanary/issues/2789) [#2773](https://github.com/square/leakcanary/issues/2773) The heap analysis of a large heap failed with an `OutOfMemoryError` while growing the set of objects the path finding traversal has already visited. That set was keyed by object id, so it held every reachable object in an 8 byte per slot hash table at a 0.75 load factor, sized from a guess (`instanceCount / 2`) that is always too small: on the Android heap dumps in our test resources the traversal ends up visiting 0.65x to 1.08x of `instanceCount`. Growing doubles the table and rehashes into it while the old one is still referenced, so the moment of growth needs 1.5x the new table — on a heap of 4 million objects, a 33.6 MB table and a 67.1 MB one live at the same time, in an app capped at a 512 MB growth limit. The visited set is now one bit per object in the heap dump, keyed by the object's index rather than by its id, allocated once at a size that's known upfront, so it can't grow and can't rehash: 509 KB rather than a 100.7 MB peak on that 4 million object heap. On a 4.4 million object Android heap dump, the smallest heap the analysis completes in goes from 513 MB to 385 MB.
    * 🔀 Mapping an object id to its index is a binary search where a hash lookup used to do, and the traversal does that once per reference it reads, so the analysis is about 2% slower end to end (4% to 8% of the path finding step) on the Android heap dumps in our test resources.
* 💥 [#2773](https://github.com/square/leakcanary/issues/2773) The path finding traversal also kept a set of the object ids waiting in its queue, keyed by object id and therefore growing to the size of the traversal frontier — on a heap dump whose objects are reachable through a wide array, most of the heap. It turned out to be write-only: an object is added to exactly one of the two queues and removed from it when polled, so an object waiting in the low priority queue is never in the high priority queue as well, which is all the one read of that set was checking. Removing it takes the smallest heap the analysis of a 4.4 million object Android heap dump completes in from 385 MB to 321 MB, and makes path finding 2.6% to 4.3% faster, since maintaining the set cost a hash insert per reference enqueued and a hash removal per object visited.
* 💥 [#2773](https://github.com/square/leakcanary/issues/2773) The path finding traversal kept a `ReferencePathNode.ChildNode` per reference it had followed and not released yet — the frontier of the breadth first traversal, plus the ancestors those nodes keep alive so that a path can be reported — and each of those nodes held the lazy resolver of the reference that led to it, a closure capturing what's needed to name that reference in a leak trace. Sampled 3 seconds into the analysis of a 4.4 million object Android heap dump, that's 63 MB in 2649004 nodes and 33 MB in the 2649002 closures hanging off them, and only the handful of nodes on a path that ends up in a leak trace ever need those details. A queued node is now an internal type holding its parent, the index of its object in the heap dump, and the index of the reference that led to it within the sequence its parent's `ReferenceReader` returned: 37 MB for 2367147 nodes at that same sample, with nothing hanging off them. The details of a reported path are recovered by reading its parent's references again and picking that one out, which relies on a `ReferenceReader` returning the same references in the same order every time it reads the same object, and is checked when they're resolved. On that heap dump the smallest heap the analysis completes in goes from 313 MB to 193 MB. (The 321 MB reported above for the same starting point was bisected on a coarser ladder.) On a heap dump of the same object count whose objects hang off 1000 deep chains, where what the queue costs is the ancestors each queued node keeps alive rather than the width of the frontier, it goes from 305 MB to 153 MB.
    * 🔨 Identifying a queued object by its index rather than by its id is also what lets the traversal dequeue with the positional `HeapGraph.findObjectByIndex` instead of `findObjectById`, whose binary search repeats the one the visited set already did when the node was enqueued. Path finding is 6.6% to 10.2% faster on the Android heap dumps in our test resources, which more than pays back the 4% to 8% that keying the visited set by object index cost above.
* 💥 [#2783](https://github.com/square/leakcanary/issues/2783) Heap growth detection ran out of memory on heaps that a single analysis copes with, because the set of objects its traversal had already visited was keyed by object id and sized from a guess: `instanceCount / 2`, allocated eagerly, before reading a single reference. That's 4.83 GB of empty hash table on a heap dump of 918610159 instances, and the guess is always too small anyway, since on the Android heap dumps in our test resources the traversal visits 0.65x to 1.08x of `instanceCount`, so the table then doubled and rehashed into a new one while still holding the old. It's now one bit per object in the heap dump, keyed by the object's index rather than by its id, allocated once at a size that's known upfront, so it can't grow, rehash, or be sized from a guess: 508 KB rather than 37.7 MB on a heap of 4.06 million objects. The smallest heap growth detection completes a two heap dump comparison of that size in goes from 232 MB to 208 MB.
    * 🔀 Mapping an object id to its index is a binary search where a hash lookup used to do, and the traversal does that once per reference it reads, once per heap dump in the sequence. A single traversal of the Android heap dumps in our test resources is 5.4% to 11.8% slower, and the two heap dump comparison above is 4% to 5% slower.
* 💥 `HeapGraph.findObjectByIndex(0)` threw an `IllegalArgumentException` instead of returning the first object of the heap dump.
* 💥 `LeakTrace.retainedObjectCount` and `Leak.totalRetainedObjectCount` threw a `NoSuchElementException` instead of returning null when the analysis ran without computing retained heap sizes. Both are declared nullable, and their byte size counterparts `LeakTrace.retainedHeapByteSize` and `Leak.totalRetainedHeapByteSize` do return null, so a caller that null checked the count crashed instead. `LeakCanary.Config.computeRetainedHeapSize` defaults to true, so this is about code that turns it off, and about `shark`, where `HeapAnalyzer.analyze()` defaults it to false.
* 💥 Heap growth detection failed with *"Object id 0 not found in heap dump"* on heap dumps that contain a `java.util.LinkedList` with a null element, because the reference reader for linked lists surfaced null elements as references to object id 0.
* 💥 [#2567](https://github.com/square/leakcanary/issues/2567) The analysis failed with *"Object id &lt;id&gt; not found in heap dump"* on heap dumps that contain a class which failed to load. Excluding a dependency that provides a superclass is one way to get there: the subclass can no longer be loaded, but ART still creates the array class for it, points that array class's `$class$componentType` at the class object that failed and keeps it in its class loader's class table, while the heap dumper skips it and never writes it out. The heap dump then names an object it doesn't contain, and reading the static fields of the array class surfaced a reference to it. Static fields pointing at an object missing from the heap dump are now skipped, which is what reading GC roots and object array elements already did. Reproduced on Android 14 and Android 16, so this is not limited to the Android 13 the issue was reported against.
* 💥 [#2835](https://github.com/square/leakcanary/pull/2835) Analyzing a heap dump with hundreds of millions of objects of the same kind failed with a `NegativeArraySizeException`. Each record type was indexed into a single `ByteArray` sized as `recordCount * bytesPerEntry`, which is `Int` arithmetic and wraps negative past 2 GB: a heap dump holding 918610159 instances asked for an array of -346802823 bytes. An index that doesn't fit in one array is now spread over a list of arrays, so what bounds it is the heap the analysis runs with rather than the 2 GB an `Int` can address. Verified on a 27 GB JVM heap dump of 918623867 objects, which indexes in 60 seconds.
* 💥 Analyzing a heap dump from Android 6.0 or older failed with a `NullPointerException` when an `ObjectAnimator` was in a leak trace or among the unreachable objects. `AndroidObjectInspectors.OBJECT_ANIMATOR` read `ValueAnimator.mAnimationEndRequested`, which Android only added in 7.0, and it now labels that field only on heap dumps that have it.
* 💥 [#2777](https://github.com/square/leakcanary/issues/2777) Reading a valid heap dump holding an array whose elements take more than 2 GB — an object array of more than 268435455 element ids with 8 byte identifiers, or a `long` or `double` array of more than 268435455 elements — failed with *"Unknown tag 0x00"*. How many bytes to skip over the elements was computed as `arrayLength * elementByteSize` in `Int` arithmetic, which wraps negative that far out, so the parser skipped *backwards* and read an element id as the next record tag. `HprofPrimitiveArrayStripper` truncated the same count and wrote a corrupt heap dump. Arrays that large need a heap far bigger than a phone's, so this is about heap dumps taken from a JVM and analyzed with Shark or the Shark CLI.
* 🐛 [#2777](https://github.com/square/leakcanary/issues/2777) An object whose record takes more than 2 GB in the heap dump reported a negative size. `HeapObject.recordSize` and the `byteSize` of an array were `Int`, narrowed from the `Long` the index holds, so a 2147483672 byte array record came back as -2147483624 and every size derived from it was wrong, including the shallow and retained sizes an analysis reports. Sizes are now `Long` from the index all the way out to `ObjectSizeCalculator`.
    * ⚠️ `HeapObject.recordSize`, `HeapInstance.byteSize`, `HeapObjectArray.byteSize`, `HeapPrimitiveArray.byteSize`, `ObjectSizeCalculator.computeSize()` and `ObjectDominators.DominatorNode.shallowSize` are `Long` instead of `Int`. `HeapClass.instanceByteSize` stays an `Int`: it's the instance size field of the class dump record, which the format bounds to what a `u2` field count can describe.
* ⚠️ `HeapPrimitiveArray.readByteSize()` is gone. It has been deprecated in favour of the `byteSize` property since 2.10, and the identical method on `HeapObjectArray` was removed in 3.0 Alpha 1, which missed this one.
* 🐛 A random access read of more than 2 GB from a heap dump reported that it had read 0 bytes without reading any, because `FileSourceProvider` narrowed the byte count to an `Int`. Reading a single record that large is what the item above makes possible.
* 🔀 Creating a `Reference` with `valueObjectId` set to a null reference now fails with an `IllegalArgumentException` that says how to fix it, instead of the analysis failing later on (or silently dropping the reference). `ReferenceReader` implementations must skip null references, e.g. by reading ids with `HeapValue.asNonNullObjectId` rather than `HeapValue.asObjectId`, which returns 0 for a null reference.
* 🐛 [#2789](https://github.com/square/leakcanary/issues/2789) When the analysis ran out of memory, LeakCanary was meant to replace the failure with guidance on what to do about it — kill the app, set `largeHeap=true`, run the analysis in a separate process, or analyze the heap dump with `shark-cli`. It only ever did so when `OutOfMemoryError` was the direct cause of the failure, which it almost never is: Shark's hash maps catch it while allocating their buffers and rethrow it wrapped in a `RuntimeException` naming the buffer they failed to allocate, and that's how the analysis usually runs out of memory. The whole cause chain is now searched, so those failures report the guidance instead of a stack trace inviting a bug report.
* 🐛 [#2773](https://github.com/square/leakcanary/issues/2773) The heap analysis failure screen asked for a bug report even when the analysis had run out of memory, which is how most of the out of memory reports on the issue tracker were filed. It now points at running the analysis again after killing the app, or sharing the heap dump to analyze it on a computer, and the *"file a bug report"* text and the link that opens a new GitHub issue with the failure in the clipboard are only shown for failures that actually are worth reporting.
* 🔨 [#2783](https://github.com/square/leakcanary/issues/2783) Heap growth detection that ran out of memory reported a stack trace, where heap analysis reports guidance on what to do about it. It now reports guidance too: how much memory the process was allowed to use, and how to raise that limit. On Android the limit comes from `android:largeHeap="true"` **in the manifest of the app under test**, and the guidance says so, because declaring it in `src/androidTest/AndroidManifest.xml` — where it ends up in the manifest of the test apk — has no effect at all: an instrumentation process is created from the `ApplicationInfo` of the app under test. That's what the reporter of #2783 hit, with the analysis running out of memory at the 192 MB an app process gets without the flag. When the flag is already set, the guidance says so instead of suggesting it, and when the heap dumps were deleted, which the default `HeapDumpStorageStrategy.DeleteOnHeapDumpClose` does as soon as each traversal is over, it says how to keep them and detect heap growth from a computer instead.
    * 🔀 An out of memory failure of `findRepeatedlyGrowingObjects()` is now thrown as a `RuntimeException` carrying that guidance, with the original failure as its cause. It used to be thrown as is, which in practice already was a `RuntimeException` from one of Shark's hash maps rather than the `OutOfMemoryError` itself.
* 🔨 The guidance for a heap analysis that ran out of memory now says how much memory the analysis was allowed to use, and suggests `android:largeHeap="true"` only when it isn't set already.
* ✨ Heap growth detection is now documented: [Detecting heap growth](heap-growth.md). It covers what growth detection finds that `LeakAssertions.assertNoLeaks()` can't, how to read the report, how to tune the loop, where the heap dumps go and how to keep and pull them, why `android:largeHeap="true"` has to be declared in the manifest of the app under test, and how to run the detection from your computer with `shark-cli heap-growth` when a test process doesn't have the memory for it. Until now the only documentation was the release notes of the alpha it shipped in.
* 🐛 [#2792](https://github.com/square/leakcanary/issues/2792) `leakcanary-android-process` now declares the `com.squareup.leakcanary.process` namespace instead of `com.squareup.leakcanary`, which `leakcanary-android` also declares. An app depending on both — which is how running the analysis in a separate process is set up — failed to build with AGP 9 with *"Namespace 'com.squareup.leakcanary' is used in multiple modules and/or libraries"*. The two artifacts have shared that namespace since the process one was added, back when it replaced `leakcanary-android` rather than sitting alongside it, and the collision has been latent since 2.8 made it an add-on. AGP has reported duplicate namespaces since 8.2 and turned the report into an error in 9.0. Nothing else changes in the published AAR: it has no resources, no `R` class and no `BuildConfig`, and it names the service it declares by its fully qualified class name.
* 💥 A minified app depending on `leakcanary-android-process` died on launch with *"Failed to create an instance of androidx.work.impl.WorkDatabase"*, caused by a `NoSuchMethodException` on that class's no argument constructor, and once that was worked around, never ran the analysis, failing instead with *"java.lang.Class&lt;androidx.work.OverwritingInputMerger&gt; has no zero argument constructor"*. Both classes are instantiated reflectively through their no argument constructor, and the rules Room and WorkManager ship to protect them — `-keep class * extends androidx.room.RoomDatabase` and `-keep class * extends androidx.work.InputMerger` — kept that constructor under the old R8 and stopped doing so in R8 full mode, the default since AGP 8. WorkManager fixed its rule in 2.10.0; Room hasn't as of 2.6.1, and `leakcanary-android-process` depends on the oldest WorkManager LeakCanary supports on purpose, so that apps resolve to their own newer version. `leakcanary-android-process` is also what puts WorkManager on the classpath of an app that doesn't otherwise use it, so it now ships the keep rules those two classes need itself, naming just those two so that an app's own Room databases and input mergers are left to whatever the app already does about them. Setting up multi process analysis is once again adding one dependency, with nothing to add to your ProGuard configuration.
* 🐛 [Running the LeakCanary analysis in a separate process](recipes.md#running-the-leakcanary-analysis-in-a-separate-process) told you to *replace* the `leakcanary-android` dependency with `leakcanary-android-process`. That stopped being true in 2.8, when `leakcanary-android-process` became an add-on that no longer brings the analyzer in itself, so anyone who followed it since had no leak detection at all — silently, since there's nothing left to report a leak. The recipe now says to add `leakcanary-android-process` and keep `leakcanary-android`, which is what the 2.8 release notes said all along. If you set up multi process analysis from that recipe, check your dependencies.
* 🐛 [#2857](https://github.com/square/leakcanary/pull/2857) Retained fragments were reported as not leaking with androidx.fragment 1.1.0 and higher.
* 🔨 The heap dump index no longer spends a class id on every instance and every object array. Each of those objects belongs to a class that has a class dump record, so an entry now holds the index of its class among those records — 2 bytes for the few thousand classes of a typical heap dump, against the 4 bytes an Android heap dump identifier takes or the 8 of a JVM one — and resolves it back through the class index, which is sorted by class id and therefore in that same order. On the Android heap dumps in our test resources the four object indexes go from 12.0-14.1 bytes per object to 10.9-12.6, i.e. 8.4% to 12.5% smaller, and on a JVM heap dump from 19.2 to 14.8, i.e. 23% smaller. What an analysis of `leak_asynctask_o.hprof` retains goes from 4.48 MB to 4.33 MB, and heap growth detection computing leak shares over two heap dumps from 985 KB to 865 KB. Indexing now binary searches a class id where it used to write it out, and reading an object resolves the index back to one, neither of which is measurable end to end: over five alternating runs the median analysis of `leak_asynctask_o.hprof` is 159 ms before and 161 ms after, and of `leak_asynctask_m.hprof` 168 ms before and 165 ms after.
    * 🔀 A heap dump holding an instance or object array whose class has no class dump record now fails to open, naming that class id. Nothing could be read from such an object anyway, since its fields are laid out by a class the heap dump doesn't contain, and none of the Android and JVM heap dumps in our test resources hold one.
* 🔨 The heap dump index no longer spends a whole object id on the key of every entry. Ids are stored as offsets from the smallest id in the heap dump, over as many bytes as the distance up to the largest one needs, so a key costs what the *span* of a heap dump's ids needs rather than what an id needs. This is worth the most on JVM heap dumps: their ids are 8 bytes but a heap spans well under the 4 GB an unsigned int covers, so keys drop to 4 bytes and the four object indexes go from 14.8 bytes per object to 10.8, i.e. 27% smaller — on a heap dump of hundreds of millions of objects, gigabytes of index. Android heap dumps mostly don't move, since their ids are already 4 bytes and ART spreads its heaps over most of the range an int addresses: eight of the nine in our test resources are unchanged, and the ninth, of a heap small enough to fit its ids in 3 bytes, is 8.5% smaller. What heap growth detection retains while computing leak shares over two heap dumps goes from 865 KB to 745 KB, the synthetic dumps there being small enough for 2 byte keys. Entries are sorted and binary searched on the stored offsets, which are in the same order as the ids they encode, so a lookup decodes nothing: over five alternating runs the median analysis of `leak_asynctask_o.hprof` is 159 ms before and 161 ms after, and of `leak_asynctask_m.hprof` 166 ms before and 167 ms after.
* 💥 Opening the overflow menu in the LeakCanary activity crashed apps that wrap `Window.Callback`, because the framework decor action bar calls `Window.Callback.onMenuOpened()` with a `null` menu ([b/188568911](https://issuetracker.google.com/issues/188568911)) even though that parameter is annotated as non null, which Kotlin wrappers rightfully null check. The LeakCanary activity now hosts its own `Toolbar` instead of using the decor action bar, so `onMenuOpened()` is never called.
* 🐛 [#1789](https://github.com/square/leakcanary/issues/1789) When running the analysis in a separate process (`leakcanary-android-process`), the `HeapAnalysisDone` event was dispatched in the `:leakcanary` process, so it never reached the `LeakCanary.Config.eventListeners` configured in the main process. The `:leakcanary` process now stores the analysis in LeakCanary's database and a chained WorkManager worker dispatches the event from the main process, which also means the event still gets dispatched if the main process dies while the analysis is running.
    * 🔀 `HeapAnalysisDone` is now dispatched in the main process instead of the `:leakcanary` process. If you were relying on an `EventListener` configured in the `:leakcanary` process receiving it, configure that listener in the main process instead. `HeapAnalysisProgress` is still dispatched from the `:leakcanary` process. See [Running the LeakCanary analysis in a separate process](recipes.md#running-the-leakcanary-analysis-in-a-separate-process).
* 🐛 The `dumpDurationMillis` and `"Heap dump reason"` metadata were added to the heap analysis *after* it was stored in LeakCanary's database, so the analysis shown in the LeakCanary activity was missing both. They're now stored as well.
* 🔨 The heap analysis metadata now says which build of Android the heap dump came from, with `Build.VERSION.RELEASE`, `Build.VERSION.CODENAME`, `Build.VERSION.SECURITY_PATCH`, `Build.MODEL` and `Build.FINGERPRINT` next to the `Build.VERSION.SDK_INT` and `Build.MANUFACTURER` it already had. The API level alone doesn't say which source to read a framework class at: a preview build reports the API level of the release before it, and two devices on the same API level can be years of security patches apart. `Build.VERSION.SECURITY_PATCH` is `Unknown` below API 23, which introduced it.
* 🔨 The heap analysis metadata now says which build of the app the heap dump came from and how it was installed, with `ApplicationInfo.versionCode`, `ApplicationInfo.sourceDir`, `ApplicationInfo.dataDir`, `ApplicationInfo.targetSdkVersion`, `ApplicationInfo.minSdkVersion` and `ApplicationInfo.FLAG_DEBUGGABLE`, read from the same `ApplicationInfo` that `App process name` already came from. `versionCode` is the version code the app declared, including its `versionCodeMajor`. `sourceDir` is the path of the APK on the device, so it's where to pull the APK from to decompile it, and the framework changes its behavior on the app's `targetSdkVersion` in many places, so the device's API level alone doesn't say which code path ran. `ApplicationInfo.versionCode` is `Unknown` below API 21 and `ApplicationInfo.minSdkVersion` below API 24, the releases that introduced them.
* 🐛 [#2869](https://github.com/square/leakcanary/pull/2869) The javadoc jars of the plain JVM artifacts — `shark`, `shark-android`, `shark-graph`, `shark-hprof`, `shark-log`, `leakcanary-core`, `leakcanary-gc`, `leakcanary-jvm-test`, `leakcanary-test-core` and `leakcanary-object-watcher` — shipped empty in 3.0 Alpha 9 and carry API documentation again. They're now built from Dokka's javadoc format, which is what the Android artifacts have always shipped, so every published artifact documents itself the same way.
* ⚠️ [#2841](https://github.com/square/leakcanary/pull/2841) `shark-cli`, `leakcanary-app-aidl` and `leakcanary-app-service` are no longer published to Maven Central. They were never meant to be depended on: the Shark CLI is distributed as a zip attached to the Github release and available on Homebrew, and the two app modules are the internal plumbing that lets an app talk to the LeakCanary UI app.
* ⚠️ [#2841](https://github.com/square/leakcanary/pull/2841) LeakCanary is now built with Kotlin 2.4, which raises the minimum Kotlin version for consumers to 2.3. The Kotlin compiler only reads metadata written by compilers up to one minor version ahead of itself, so building against LeakCanary with Kotlin 2.2 or older now fails with *"class ... was compiled with an incompatible version of Kotlin"*.
* ⚠️ [#2711](https://github.com/square/leakcanary/pull/2711) Shark's `ByteSize` value class is replaced by [byte-size](https://github.com/saket/byte-size) 2.3.0, which Shark now exposes as an `api` dependency. `Retained.heapSize` is now a `me.saket.bytesize.DecimalByteSize`, so replace `shark.ByteSize` with `me.saket.bytesize.DecimalByteSize`, `shark.bytes` with `me.saket.bytesize.decimalBytes` and `ZERO_BYTES` with `0.decimalBytes`. `kilobytes`, `megabytes` and `gigabytes` keep their names in `me.saket.bytesize`. `BYTES_PER_KB`, `BYTES_PER_MB` and `BYTES_PER_GB` have no replacement, `1.kilobytes.inWholeBytes` is the same value. Dividing a size by a size now returns a `Double`, and a size can only be multiplied by a number.
    * ⚠️ `Retained`'s compiled method names change along with the type, so code compiled against an earlier Shark has to be recompiled even if it never names `ByteSize`.
    * 🔀 Retained sizes are rendered with up to two decimals, `1.5 KB` instead of `1 KB` and `1.05 MB` instead of `1 MB`, and gain TB and PB units. That's the heap growth report printed by `shark-cli heap-growth` and by heap growth test failures.
    * 🔀 Shark depends on two more artifacts, `me.saket.bytesize:bytesize` and `dev.erikchristensen.javamath2kmp:javamath2kmp`. byte-size is built with Kotlin 2.2, so this doesn't change the minimum Kotlin version.
* 🔨 Leaking objects were silently dropped from the analysis result. When the path to a leaking object went through another leaking object, only the deepest one was reported: the others showed up neither as a leak nor as an unreachable object. On two of our test heap dumps, 18 of 20 and 18 of 31 leaking objects were being dropped this way. Every leaking object is now accounted for, either with its own leak trace or, when it's only reachable through another leaking object, as an `Also retains com.example.Foo instance 0x12c0a6b8` label on the leak trace of the leaking object that retains it.
    * 🔀 The reported path to a leaking object is now the shortest path that doesn't go through another leaking object, so leak traces can be longer than they used to be, and the number of leak traces per leak goes up.
* 🔨 A leaking object that another leaking object also retains now says so, with an `Also retained by com.example.Foo instance 0x12c0a6b8, which has its own leak trace` label. The path it's reached through isn't shown in any leak trace, because that path disappears when that other leak is fixed while the reported path survives fixing every other leak, so two leaks where one holds the other used to read as unrelated, or as duplicates of each other with oddly different paths. Only reported when retained heap sizes are computed, which is the default. Retained heap sizes are unaffected: the object stays reachable when that other leak is fixed, so it was never counted towards it.
    * 🔨 Labels that name several leaking objects of the same class are now grouped into one label per class, including the existing `Also retains …` labels, so a leaking object related to a dozen others doesn't bury the rest of its leak trace.
    * ⚠️ `PathFindingResults` takes an extra `alsoRetainingLeakingObjectsByLeakedObject` constructor argument, which is what carries that relationship out of a `ShortestPathFinder`.
* 🔨 [#2715](https://github.com/square/leakcanary/issues/2715) Retained heap sizes are now computed as part of the traversal that finds the paths from GC roots to the leaking objects, instead of building an approximate dominator tree for the whole heap and then walking it. Peak memory used by the analysis of our benchmark heap dump goes down 16%, from 6.52 MB to 5.47 MB.
    * 🔀 The dominator tree was an approximation that over attributed, sometimes by a lot (on one of our test heap dumps, 11 leaking objects were each reported as retaining the same 164 KB, 4 times more than the 42 KB the 31 leaking objects retain together), so the retained sizes LeakCanary reports change and are usually smaller. An object reachable from several leaking objects is now counted once, towards one of them, so the retained sizes of all the leaking objects add up to the size of the subgraph they retain together. The trade off is that fixing one of those leaks on its own frees less than the size reported for it, since the other leaking objects that also reach that object would keep it alive.
    * ⚠️ `DominatorTree.ObjectSizeCalculator` is now the top level `shark.ObjectSizeCalculator`, `PrioritizingShortestPathFinder.Factory` takes an `objectSizeCalculatorFactory: ObjectSizeCalculator.Factory?` instead of a `computeRetainedHeapSize: Boolean`, and `PathFindingResults` exposes `retainedSizes` and `subLeakedObjectsByLeakedObject` instead of a `dominatorTree`.
* 🐛 `ObjectDominators.buildDominatorTree()` and `ObjectDominators.renderDominatorTree()` now compute the exact dominator tree with Lengauer-Tarjan instead of the approximation they used to share with the leak analysis, so the retained sizes they report are correct. On one of our test heap dumps, `class android.view.DisplayListCanvas` was reported as retaining 380748 bytes in 2600 objects when it actually retains 221 bytes in 4 objects.
    * ⚠️ The `DominatorTree` class is gone, replaced by the new `shark.HeapDominatorTree`, which needs the whole graph up front.
    * ⚠️ `ObjectDominators.DominatorNode.retainedSize` is a `Long` instead of an `Int`. It sums the shallow sizes of a whole subtree, so the root of the tree holds the size of the reachable heap and silently wrapped negative past 2 GB. That was reachable in alpha 9 too, but the exact tree is built for tools running on a workstation, where heap dumps that large are ordinary.
* 🐛 A leak trace going through an entry of an object array reported the wrong index. The index was the position of that entry among the entries the analysis surfaces, which skip null entries and entries pointing to an object that isn't in the heap dump, rather than its position in the array, so each skipped entry ahead of it shifted the reported index down by one. The table of a hash based collection is mostly null entries, so a leak trace that goes through one — which is what LeakCanary reports when it doesn't recognize the collection and walks its internals instead of expanding it — said `[0]` whichever bucket the entry was really in. Leak fingerprints don't change: they already normalize every array index to `[x]`.
* 🐛 `ObjectDominators.buildDominatorTree()` and `ObjectDominators.renderDominatorTree()` only applied their `ignoredRefs` parameter when picking GC roots, and not when walking the heap. So they followed `WeakReference.referent`, `SoftReference.referent`, `PhantomReference.referent` and the finalizer list links no matter what was passed in, and reported memory as retained that garbage collection would reclaim. `ignoredRefs` now applies to the traversal too.
* 🐛 Heap growth detection computed the retained size of the objects it reports as growing from an approximate dominator tree built as the heap was traversed, an approximation that over attributes, sometimes by a lot. Retained sizes are now computed with the LeakShare metric from [BLeak](https://doi.org/10.1145/3192366.3192376), the paper heap growth detection is based on: the objects that are only reachable through the reported growing objects are credited to the growing objects that reach them.
    * 🔀 An object that stays reachable without going through a growing object isn't counted anymore, and an object held by several growing objects is now split evenly between them instead of being counted in full for each, so the retained sizes reported change and are usually smaller. They add up to the size of the subgraph the growing objects hold together. The trade off is that the size reported for a single growing object isn't a lower bound of what fixing that one growing object would free, since freeing shared objects requires fixing every growing object that holds them.
    * 🔀 `HeapDiff.growingObjects` is now sorted by decreasing retained size rather than by traversal order, so the growing objects worth looking at first come first.
    * 🔀 `ShortestPathObjectNode.retainedIncrease` is now 0 until the third heap dump. Computing it needs a retained size for the previous heap dump, computed with the same metric while that heap dump was still open, and the first traversal has no growing objects to compute a retained size from. `ShortestPathObjectNode.retained` is still reported from the second heap dump on.
    * 🔨 The traversal doesn't keep a dominator for every object it visits anymore. Instead, the objects that stay reachable without going through a growing object are walked once at the end of the traversal, and only when there are growing objects to report.
    * 🔨 That walk doubles the reads a traversal performs, so it now only runs for the last two heap dumps, which is all that reporting a retained size and its increase needs. On our test heap dump of a growing heap, the traversals before those two go back to 20006 reads instead of 40016. Callers that drive the traversals themselves get this by telling `InitialState` how many heap dumps they'll traverse.
    * ⚠️ `InitialState` takes a new optional `heapDumpCount` parameter, exposed by `HeapTraversalInput`, which changes the signature of the `InitialState(Int)` constructor. Kotlin callers that pass `scenarioLoopsPerGraph` still compile, but they have to be recompiled.
    * ✨ `ShortestPathObjectNode.exclusiveRetained` is the part of `retained` made of objects that no other growing object reaches, i.e. a lower bound of what fixing this one growing object would free, which `retained` isn't. Growing objects that hold the same data show up as a large `retained` with a small `exclusiveRetained`.
* ⚠️ [#2841](https://github.com/square/leakcanary/pull/2841) The deobfuscation Gradle plugin moved to the Android Gradle Plugin Variant API and now requires AGP 8.0 or newer. `leakCanary.filterObfuscatedVariants` receives a `com.android.build.api.variant.Variant` instead of the removed `BaseVariant`, the task that copies the mapping file is renamed from `leakCanaryCopyObfuscationMappingFor${VariantName}` to `copy${VariantName}LeakCanaryObfuscationMapping`, and `CopyObfuscationMappingFileTask` no longer exposes `mergeAssetsDirectory` or `leakCanaryAssetsOutputFile`. Applying the plugin to a variant that doesn't have minification enabled now fails when the task runs rather than when the project is configured.
* ✨ A `HeapGraph` can now be read from several threads at the same time, so tools built on Shark can fan out the queries they run over a heap dump. Concurrent reads used to share a single record parsing buffer and an unsynchronized object record cache, and would fail with *"Buffer not fully consumed"* or read the wrong bytes. The `Sequence` instances a graph hands out are still meant to be read by a single thread: each thread should get its own.
    * ✨ `HeapGraph.context` is thread safe, and the new `GraphContext.compute()` atomically replaces the value for a key with the result of a function of that value, which is how several threads share a value they each read and update. `GraphContext.getOrPut()` computes without holding a lock, so when threads race for the same key it can compute a value more than once and the value stored first wins.
    * 🔀 In a `GraphContext`, a null value and a missing key are now the same thing: setting a key to null removes it, so `contains()` then returns false for that key.
    * 🔨 `ConstantMemoryMetricsDualSourceProvider` updates each of its metrics atomically, so they still add up when the heap dump is read from several threads.
* ⚠️ `ConstantMemoryMetricsDualSourceProvider.randomAccessByteTravel` and `byteTravelRange` are gone, and the `travel=` and `range=` fields they filled in the `"Stats"` heap analysis metadata with them. Byte travel added up the distance between one read and the next, as a proxy for reads that need to pull a new part of the heap dump off storage. That proxy was a rotational disk model — on flash, distance costs nothing, and what does cost is loading a page that isn't in the page cache. It also over reported by orders of magnitude: on our benchmark heap dumps travel came out at 146x to 1375x the length of the file the analysis was reading, while the analysis in fact reads from fewer than a quarter of the file's pages, and 43% to 73% of its reads land in the page the previous read already loaded. `byteTravelRange` measured the distance between the lowest and highest position read, which was 77% to 78% of the file length on all three, so it said little that the file length didn't. `HprofIOPerfTest` now tracks page loading instead, freezing how many distinct 4 KiB pages an analysis reads from and how many times it reads a page, which is what a change to the analysis moves when it makes the heap dump more expensive to read.
* ✨ Work that reads a heap dump can now be canceled, by handing a `shark.CancelSignal` to `HprofHeapGraph.openHeapGraph()` or `HprofIndex.indexRecordsOf()`. Shark asks the signal on every read of the heap dump, including the reads served from its object record cache, and at the points in an analysis that run for a while without reading anything — indexing's four sorts, and the loops of the exact dominator tree that walk arrays rather than the heap dump. It then throws `shark.CanceledException`, so code built on a graph doesn't have to check anything itself to be interruptible. Cancellation stays cooperative on purpose: heap dump reads go through a `FileChannel`, which closes itself when a thread blocked on it is interrupted, so interrupting one of several threads reading a heap dump would leave that heap dump unreadable for all of them.
    * ⚠️ `ThrowingCancelableFileSourceProvider` is replaced by `CancelableSourceProvider`, which wraps any `DualSourceProvider` instead of opening a `File` itself. The class it replaces opened its own `FileInputStream` channel, so it missed everything `FileSourceProvider` does — positional reads that several threads can make at once, a pool of scratch arrays, and opening the file up front so a caller can delete it and keep reading — and it couldn't be composed with any other source. Cancelling a heap analysis mostly doesn't need it at all now: pass a `CancelSignal` when opening the graph and the source is wrapped for you. It's still the way to cancel work that reads a heap dump without opening a graph on it, like `HprofPrimitiveArrayStripper` and `HprofDeobfuscator`.
    * ⚠️ `HeapGraph` has a new `cancelSignal` property, `HprofHeapGraph.openHeapGraph()` and `HprofIndex.indexRecordsOf()` take a `cancelSignal` parameter that defaults to `CancelSignal.NEVER`, and `HprofIndex` carries the signal to the graphs it opens.
    * 🔀 `HeapAnalyzer.analyze()` throws `CanceledException` when a `CancelSignal` stops it, instead of returning a `HeapAnalysisFailure` wrapping it. An analysis that was asked to stop didn't fail, and callers had to sniff `HeapAnalysisFailure.exception.cause` to tell the two apart.
* ✨ `shark.MapEntryReader` reads a map instance of a heap dump as the entries an app put in it, handing back a `shark.HeapMapEntry` per entry: the node the map holds it in, plus its key and value. It covers the maps Shark's reference readers already cover — `HashMap`, `LinkedHashMap` and `ConcurrentHashMap`, in whichever of the OpenJDK and Apache Harmony implementations the heap dump was written by — and is built out of them, so which fields to read is answered once. Those readers turn a map into `map["key"]` references, leaving the node out because a leak trace doesn't want it; this is the same walk for a tool that has something to say about the node itself, such as that a cache's entry holds its value weakly.
* 🐛 Canceling a heap analysis running in a separate process (`leakcanary-android-process`) stored a `HeapAnalysisFailure` reading *"Analysis canceled"* in LeakCanary's database, so an analysis nobody asked to finish showed up in the LeakCanary activity as a failed one. Nothing is stored for a canceled analysis now.
* ⚠️ The `shark` artifact no longer declares a dependency on `kotlinx-coroutines-core`. It was listed as an `implementation` dependency, which put it in the POM at runtime scope, so every consumer of `shark` resolved coroutines 1.7.3 — but no Shark module has ever used it. Nothing needs to change unless you were relying on `shark` to bring coroutines in.
* 🔀 Curtains 1.2.4 → 1.2.5, which reports Compose popup windows as `POPUP_WINDOW` instead of `UNKNOWN`. `RootViewWatcher.WindowTypeFilter` doesn't expect popup windows to become weakly reachable when they're detached, because Android widgets keep detached popup instances around, so a Compose popup that stays in memory after being detached is no longer reported as a leak.
* 🔨 [#2774](https://github.com/square/leakcanary/issues/2774) `ServiceWatcher` no longer replaces the app's `IActivityManager` with a `java.lang.reflect.Proxy`. It needs to know when a service has finished `Service.onDestroy()`, and it used to learn that by watching for the `serviceDoneExecuting` call `ActivityThread` makes right after — which routed *every* `IActivityManager` call the process made, hundreds of unrelated framework calls, through LeakCanary's `InvocationHandler`, and put three LeakCanary frames in the stack trace of each. Framework and app bugs reachable through `IActivityManager` were therefore reported against LeakCanary: a `SecurityException` from `closeSystemDialogs` ([#2774](https://github.com/square/leakcanary/issues/2774)), a `TransactionTooLargeException` from `activityStopped` ([#2476](https://github.com/square/leakcanary/issues/2476)), an ANR ([#2618](https://github.com/square/leakcanary/issues/2618)) and a Play pre-launch non-SDK API warning ([#2199](https://github.com/square/leakcanary/issues/2199)). `ServiceWatcher` now posts a message from the `Handler.Callback` it already installs on `ActivityThread.mH` to catch `STOP_SERVICE`: `ActivityThread.handleStopService()` calls `Service.onDestroy()` while handling that message and everything after it synchronously, so a message posted from the callback runs once the service is destroyed. One hidden API hook instead of two, and LeakCanary is out of `IActivityManager` stack traces — which matters most to apps that ship `leakcanary-object-watcher-android` in release builds, as [documented](recipes.md#counting-retained-instances-in-release-builds).
    * 🔀 A destroyed service is now watched from the main thread message that follows the one destroying it, rather than from within that message, so watching starts one message later than it used to.
    * 🐛 `ServiceWatcher` stopped forwarding messages to a `Handler.Callback` already installed on `ActivityThread.mH` by something else, for every message whose `Message.obj` isn't an `IBinder` — which is most of them. That was collateral damage from the fix for [#2114](https://github.com/square/leakcanary/issues/2114), which returned early on those messages to avoid a `ClassCastException` on some Motorola ROMs.
* 🔀 `shark-cli dump-process` now asks the device to collect its garbage before writing the heap dump, with `am dumpheap -g`. Nothing else on that path collects: `am dumpheap` on its own writes whatever happens to be in the heap, and ART's hprof dumper suspends every thread rather than collecting, so a pulled dump held the live heap plus everything that had become garbage since the last collection. Measured on an API 29 emulator, dumping a real app's main process: 12.02 MB of the 92.9 MB of objects in the dump was unreachable, over 208733 objects, against 0.29 MB over 10467 objects for the same process dumped with `-g` a minute later. `-g` runs `System.gc()`, `System.runFinalization()` and `System.gc()` in the dumped process, the same trio LeakCanary runs before dumping its own heap, and it arrived in Android 8.1 — a device older than that is dumped without it, since it would refuse the whole command over an unknown option.
* 🔨 The LeakCanary task in Android Studio's Profiler keeps working on LeakCanary 3. Studio drives LeakCanary through a bridge library it injects into the app, [`com.android.tools.studio.leakcanary:leakcanary`](https://android.googlesource.com/platform/tools/base/+/refs/heads/mirror-goog-studio-main/studio-leakcanary/), which has no compile time dependency on LeakCanary and instead resolves every class, method and field it needs reflectively, by name, giving up on the whole integration at the first failed lookup — at which point Studio reports LeakCanary as missing from the app. All of those names survived LeakCanary 3 except the default `GcTrigger`, which used to be an object nested in `GcTrigger` and compiled to `leakcanary.GcTrigger$Default`, and is now `GcTrigger.inProcess()`. A class under the old name is published again for that lookup alone, deprecated so that no source reaches for it and documented as un-deletable. `AndroidStudioProfilerContractTest` replays the bridge's lookups against the `leakcanary-android` artifact, so the next rename fails there rather than silently in the IDE.
* ⚠️ The hash that identifies a leak is now called its **leak fingerprint**: `LeakTrace.signature` and `Leak.signature` are `LeakTrace.leakFingerprint` and `Leak.leakFingerprint`, and `EventListener.Event.HeapAnalysisDone.HeapAnalysisSucceeded.unreadLeakSignatures` is `unreadLeakFingerprints`. The hash itself is unchanged — same input, same SHA-1 — so a leak keeps the string it already had, and a bug report or a dashboard grouped by it still lines up across the upgrade. The rename is about the word: *signature* is what a Kotlin or Java developer meeting it for the first time reads as a method signature, or as the signature an APK is signed with, and both of those also appear in LeakCanary's own code and change log. It also never said what the hash is *for*, which is that two leaks with the same one are caused by the same bug.
    * 🔀 A heap analysis printed to Logcat or shared as text now reads `Leak fingerprint: <hash>` where it read `Signature: <hash>`, and *"Displaying only 1 leak trace out of N with the same leak fingerprint"* where it read *"…with the same signature"*. Anything parsing that text needs updating.
* 🐛 `HprofPrimitiveArrayStripper` left most primitive wrapper instances wrapping their real value when stripping a heap dump taken from Android, so `HeapAnalysisConfig(stripHeapDump = true)` and `shark-cli strip-hprof` both fell back to zeroing primitive arrays alone. Zeroing a wrapped value needs the field layout of the wrapper class, which the stripper learned from that class's `CLASS_DUMP` record, so it could only strip the instances dumped after it — and ART walks the heap in memory order, which puts the class dump of `java.lang.Integer` after most of the `Integer` instances. On the Android heap dumps in our test resources, 1175 of the 1291 wrapper instances of `leak_asynctask_o.hprof` and 3289 of the 3365 of `leak_asynctask_m.hprof` kept their value. HotSpot writes every class dump ahead of any instance, so heap dumps taken from a JVM — which is all the test covering this used — were stripped correctly. The class id of each wrapper now comes from its `LOAD_CLASS` record, which both ART and HotSpot write before the heap dump starts, and the value is zeroed at the start of the instance field values, which is where the single field a wrapper declares sits: a class declares its own fields ahead of the ones it inherits. The `CLASS_DUMP` record is still read, to check that layout and fail loudly rather than write a heap dump that looks stripped and isn't.
* 💥 [#2777](https://github.com/square/leakcanary/issues/2777) `HprofPrimitiveArrayStripper` failed with a `NegativeArraySizeException` on a heap dump holding a primitive array whose content takes more than 2 GB, which is a `long` or `double` array of more than 268435455 elements. Fixing the parser for that issue covered the object array side of the stripper and left the primitive array side alone: the bytes written over an array's content were allocated as one array sized `arrayLength * elementByteSize` in `Int` arithmetic, which wraps negative that far out, so a `long[268435456]` asked for an array of -2147483648 bytes. Those bytes are now written by repeating an 8192 byte pattern over the content, so nothing is sized from the array at all. Verified on a 2.15 GB heap dump taken from a JVM holding a `long[268435456]`, which strips in 3 seconds.
    * 🔨 Not allocating a copy of every array also takes the memory stripping needs from a function of the largest array in the heap dump down to a constant, which matters on Android, where `HeapAnalysisConfig(stripHeapDump = true)` strips in the app's own process. Stripping a 110 MB heap dump holding a `byte[104857600]` used to need a 216 MB heap and completes in 8 MB now. On a 294 MB heap dump pulled from a real app, the bytes allocated go from 374 MB to 34 MB, and stripping is about 5% faster.
* 💥 Reading or stripping a heap dump with 8 byte identifiers that holds a heap dump info record failed with *"Unknown tag 0x00"*. That record holds an `Int` heap id and then a string id, and both the reader skipping it and the stripper copying it over treated the heap id as an id too, so with 8 byte identifiers they moved 4 bytes too far and read the middle of whatever came next as a record tag. Heap dump info records only appear in heap dumps written by Android, which always uses 4 byte identifiers — where the two sizes are the same and the bug can't show — so this is about a heap dump written by `HprofWriter`.
* ✨ `shark-cli strip-hprof` and `HprofPrimitiveArrayStripper.stripPrimitiveArrays(File)` now handle gzip on both ends: a heap dump whose content is gzipped is read gzipped whatever it's named, and the output is written gzipped when its name ends with ".gz", which is what the default output name of a ".hprof.gz" input already gave you — so "app.hprof.gz" strips to a gzipped "app-stripped.hprof.gz". The Android heap dumps in our test resources compress 3.9x to 4.4x, and 5.6x to 5.8x once stripped, so a heap dump that's been shared is usually gzipped by the time you get it, and stripping it meant gunzipping it first and gzipping the result again.
    * ✨ `StreamingSourceProvider.gunzipIfGzipped()` and `StreamingSinkProvider.gzip()` are what do that. They compose onto any source or sink, so a caller of the `stripPrimitiveArrays` overload that takes a source and a sink can opt into the same behavior, or into only one half of it.
* 🔨 `HprofPrimitiveArrayStripper` allocated a boxed `Long` for every instance in the heap dump. Whether an instance wraps a primitive is a lookup by class id, and that lookup went to a `Map<Long, …>`, so hashing the key boxed the id of every instance dump, `LOAD_CLASS` and `CLASS_DUMP` record: 24 bytes each, which is 27.8 MB of the 33.9 MB stripping a 294 MB heap dump of 1154587 instances allocated, and 431 MB of the 437 MB on a 1.4 GB one of 17961453 instances. There are only ever 8 primitive wrapper classes, so the class ids found so far are now held in a `LongArray` and scanned rather than hashed, and what stripping allocates no longer grows with the heap dump: 5.8 MB whether the heap dump is 25 MB, 294 MB or 1.4 GB, where it used to be 9.8 MB, 33.9 MB and 437 MB. Wall clock is unchanged — the boxes were cheap to allocate and died immediately — so this is about the garbage collector, and it matters most on Android, where `HeapAnalysisConfig(stripHeapDump = true)` strips inside the app whose heap was just dumped.
* 🔀 A binder stub, any subclass of `android.os.Binder`, is now reported as **expected** in a leak trace, and the references above it are no longer underlined. Another process keeps a stub in memory until it garbage collects its proxy, potentially forever. A field of a stub that the app didn't clear once the stub was no longer needed is a common cause of leaks.
* 🔨 The label on a binder stub now says to look for the leak in what the stub holds, and links to a new page, [Leaks through a binder stub](binder-stubs.md), with an example and the fixes.
* 🔨 The `Message.when` label in a leak trace also gives the duration in the largest unit that fits: `Message.when is 7200000 ms (2 hours) before the heap dump`.
* ✨ `HprofPrimitiveArrayStripper` and `shark-cli strip-hprof` now say what stripping leaves behind. Everything that isn't a primitive array or a wrapped primitive is copied over unchanged, and that includes the string records holding the class, field and method names the rest of the heap dump refers to. Those hold no runtime data in a heap dump from Android, but a heap dump from a JVM also holds every string constant of every loaded class in them, so stripping a JVM heap dump leaves the constants written in the code behind.
* 🐛 A leak trace could blame a `java.util.WeakHashMap` for holding an object through a field the map doesn't have, and leave the object's real holder out of the trace entirely. A `WeakHashMap` is read as one reference per entry, straight from the map to the value it maps, which also tells the traversal it has seen every reference leaving the map, so that the table and the entries can be folded into the map instead of showing up in leak traces. Entries whose key the GC had cleared were left out of that, on the reasoning that a cleared key means the value is on its way out — but clearing a key doesn't clear the value. A `WeakHashMap` only drops the entry once one of its own operations gets around to expunging the stale ones, so until something touches the map again, its table holds that value as strongly as any other. Leaving the entry out therefore hid a reference that was really there, and the traversal, told there was nothing left to find, then followed the entry's `value` field itself and surfaced *everything* reachable below it as if the map referenced it directly — each of those objects keeping the name and class of its real owner, which is what produced trace lines like `java.util.WeakHashMap instance ↓ SomeClass.someField`. Objects surfaced that way are also not explored any further, being map internals as far as the traversal knows, so a leak whose real path ran through one of them was reported through the map instead of through the code holding it. Those entries are now read like any other, which both reports a reference that exists and keeps the traversal inside the map. Heap growth detection reads references the same way, so it was folding the same objects into the map and skipping them.
    * 🔀 The entry is named `[cleared key, removed on next map access]`, since the key whose description would have named it is gone, and a reader of the trace it lands in has nothing else to go on: no application code holds this entry, and the next operation on the map removes it.
    * 🔀 It's also a low priority reference, so a leak trace reaches the value through any other holder it has, and only names the map when the map is the only thing left holding it. An entry waiting to be expunged is rarely what someone wants to be sent to fix.
* 🔨 Object ids are now written in hex wherever Shark writes one for someone to read: leak trace labels, `HeapObject.toString()`, error messages, the Shark CLI and the heap explorer of the LeakCanary activity. `instance @314615480 of com.example.Foo` now reads `instance @0x12c0a6b8 of com.example.Foo`, the way heap dump viewers write an address, so an id copied out of a leak trace can be searched for in one. An object above the 2 GB mark of a 32 bit heap dump is written as its address too, where it used to come out negative. Leak signatures don't change.
    * 🔀 In the Shark CLI's interactive mode, the `ID` of `instance CLASS_NAME@ID` and the other commands is read as hex, with or without the `0x`.
* 🐛 A leak trace could start at a `NATIVE_STACK` or `JNI_LOCAL` GC root, an object that native code running on a thread holds, typically for the length of a call. Shark reads what Java code running on a thread holds, its `JAVA_FRAME` roots, as low priority references from that thread, so that a leak trace goes through any other path to the same object first. It read the native roots of the same thread as GC roots like any other, so a leak trace started there whenever that path was the shortest. In one production heap dump, the JIT compiler thread held the app's `PathClassLoader` while compiling one of its classes, and the leak trace went from that thread's native stack through the class loader to the static field holding the leak, instead of starting at the `Thread.contextClassLoader` that holds the same class loader for good. That leak keeps its fingerprint, since every object in the part of its trace that changed is expected. A thread's native roots are now read the same way as its Java frames, and print as `<Native Local>` in a leak trace where a Java frame prints as `<Java Local>`. A native root whose thread isn't in the heap dump is a low priority GC root, as a Java frame is.
    * 🔀 A `javaLocal()` reference matcher now matches what native code running on that thread holds as well. So the default matchers ignore the native roots of the main thread, as they already ignored its Java frames, and a leak trace that started at the `MessageQueue` the main thread holds while it waits for its next message now starts at `ActivityThread.sMainThreadHandler`.
    * ⚠️ `ReferenceLocationType` and `LeakTraceReference.ReferenceType` have a new `NATIVE_LOCAL` constant for those references, so an exhaustive `when` over either needs a branch for it. A Java frame is still `LOCAL`.
* 🔀 Shark reads a 4 byte object id as the unsigned address it is, the way Android Studio, ahat, MAT and every other heap dump tool show it. An object above the 2 GB mark of an Android heap dump now has the id `0x82000010` where it used to have `0xffffffff82000010`, a negative `Long`, and that's true of `HeapObject.objectId`, `ValueHolder.ReferenceHolder`, GC roots and anywhere else Shark reads an id. Every object below the 2 GB mark keeps the id it had, and leak signatures don't change.
    * 🔀 `HprofWriter` throws on an id that doesn't fit in the heap dump's id size, where it used to write its low bytes. A negative id written to a heap dump with 4 byte ids would now read back as a different, positive one.
    * ⚠️ `HeapObject.positiveObjectId` is gone, since it would now be the same as `objectId`.
* 🔨 Every object of a leak trace is now followed by its id in the heap dump, e.g. `├─ java.util.ArrayList instance 0x12d6c588`, which is the id [Shark Dive](shark-dive.md) takes to open that object: `shark://2026-10-07_09-45-13_713.hprof/object?id=0x12d6c588`. Going from a leak trace to the heap dump it came from no longer means finding the object again by its class and its fields. The id isn't part of the leak fingerprint, so fingerprints don't change.
    * ⚠️ `LeakTraceObject` has a new `objectId` property, which its constructor takes after `className`.
* ⚠️ `ObjectDominators.renderDominatorTree()` is gone. Nothing in LeakCanary or Shark called it, and it named each object by its position in Shark's index of the heap dump, `#1234`, which no other tool can look up. `ObjectDominators.buildDominatorTree()` still returns the tree it printed.

### Breaking change: `Leaking: YES` / `NO` is now `Verdict: Stuck` / `Expected`

A leak trace says, for each object on it, whether that object is meant to still be in memory. That answer used to be printed as `Leaking: YES`, `Leaking: NO` and `Leaking: UNKNOWN`, and a leak trace is read top to bottom with a dozen of those lines down it. The wording points at the wrong thing: a leak is **one faulty reference**, the one that should have been cleared, and every object below it is in memory because of that single mistake. Calling all twenty of them "leaking" sends a reader looking at the twenty rather than at the one thing to fix. `Stuck` says the object should be gone and something is holding it, which is the question worth asking, without accusing the object of being the bug. `Expected` says its being in memory is legitimate at this point in the app's life, which is what an inspector actually recognizes. [Shark Dive](shark-dive.md) picked these words first; this is the rest of LeakCanary catching up, so that the same object gets the same word wherever you read it.

A leak trace now prints:

```
├─ com.example.MySingleton class 0x12c41e88
│    Verdict: Expected (a class is always expected)
│    ↓ static MySingleton.leakedView
│                         ~~~~~~~~~~
├─ android.widget.TextView instance 0x12d6c1a0
│    Verdict: Stuck (View.mContext references a destroyed activity)
│    ↓ TextView.mContext
╰→ com.example.MainActivity instance 0x12d3f8b0
     Verdict: Stuck (Activity#mDestroyed is true)
```

* ⚠️ `LeakTraceObject.LeakingStatus` is now `LeakTraceObject.Verdict`, and its `LEAKING` and `NOT_LEAKING` constants are `STUCK` and `EXPECTED`. `UNKNOWN` keeps its name.
* ⚠️ `LeakTraceObject.leakingStatus` and `leakingStatusReason` are now `verdict` and `verdictReason`.
* ⚠️ `ObjectReporter.leakingReasons` and `notLeakingReasons` are now `stuckReasons` and `expectedReasons`. These are what a custom `ObjectInspector` adds to, so every inspector needs the rename — see [Identifying leaking objects and labeling objects](recipes.md#identifying-leaking-objects-and-labeling-objects).
* 🔀 A verdict that comes from another object on the trace says so in the same words: `Activity↓ is not leaking` is now `Activity↓ is expected`, and `Activity↑ is leaking` is now `Activity↑ is stuck`. The two built in reasons changed with them: `a class is never leaking` is now `a class is always expected`, and `A ClassLoader is never leaking` is now `a ClassLoader is always expected`. An inspector of your own that worded a reason around "leaking" still reads as it always did — these are the strings LeakCanary itself writes.
* 🔀 Heap analyses stored by an earlier version can't be read back. Java serialization writes field names and enum constant names, so a stored analysis would have come back with a null verdict on a property declared non-null; `LeakTraceObject`'s `serialVersionUID` is bumped so that it fails to deserialize instead. LeakCanary's own database drops and recreates its tables, which loses the heap analyses already in it — the heap dumps they were made from are usually long gone, so there was nothing to rewrite them from.
* 🔀 Android Studio's Profiler has a LeakCanary task that, in its on-device mode, reads LeakCanary's logcat output and parses `Leaking: (YES|NO|UNKNOWN)` out of it. It will report a parsing failure against this version until Studio updates, and the update will need to recognize `<Native Local>` alongside `<Java Local>`. Its other mode, where Studio analyzes the heap dump itself with its own bundled copy of Shark, is unaffected.
* 🐤 [#3006](https://github.com/square/leakcanary/pull/3006) Automatic fix of the AOSP leak where `InputMethodManager.mImeInsetsConsumer` holds the window of a dialog that was dismissed while its focus gain was still queued, which happens when a dialog is shown then dismissed while the main thread is busy. The fix applies on Android 11 to Android 15: Android 16 doesn't set that field anymore.
* ⚠️ `AndroidLeakFixes.SAMSUNG_CLIPBOARD_MANAGER`, `AndroidLeakFixes.BUBBLE_POPUP` and `AndroidLeakFixes.LAST_HOVERED_VIEW` are gone. Each one only ran on Android 4.4 to 5.0 and did nothing on the Android 7.0 and above that LeakCanary supports. Code that passes them to `AndroidLeakFixes.applyFixes()` won't compile until it stops naming them. Shark still recognizes those leaks in heap dumps taken on older devices.
* 🐤 [#3008](https://github.com/square/leakcanary/pull/3008) Automatic fix of the AOSP leak where an activity relaunched with its window preserved leaves `DecorContext.mActivityContext` pointing at the destroyed activity. `DecorView.getResources()` reads that weak reference on every call, which keeps the destroyed activity alive through garbage collections while the window draws, so LeakCanary reported it as retained and then found no leak in the heap dump. Android preserves the window when an overlay the app uses changes, e.g. the navigation mode or the accent color, which relaunches every activity, and when an activity is resized in multi-window mode. The fix applies on Android 10: Android 11 fixed the leak.
* 🐛 On Android 9, a leak assertion in an instrumentation test dumped the heap for a view that had been detached while its activity stayed resumed, e.g. by a navigation library that swaps views, and the analysis found the library leak where `ViewGroup.ViewLocationHolder.sPool` keeps the last view it was used for. Plumber fixes that leak, but only when an activity is destroyed, a root view is removed or an AndroidX fragment view is destroyed. `AndroidDetectLeaksInterceptor`, the default for `DetectLeaksAfterTestSuccess` and `LeakAssertions.assertNoLeaks()`, now clears that pool right before each of its garbage collections. It also clears the `AccessibilityNodeInfo` pool, which keeps the text of the last view it was used for before Android 9. Plumber clears that one every 5 seconds. A view held there made the assertion wait 4 extra seconds before its second garbage collection.
    * ✨ `AndroidLeakFixes.clearPools()` clears both pools, for any other code that checks whether objects are retained. It works whether or not the Plumber fixes are installed.
    * 🔀 `leakcanary-android-instrumentation` now depends on `plumber-android-core`. That artifact doesn't install any fix on its own.
* 🐛 LeakCanary sometimes dumped the heap for objects that its own garbage collection had just collected, and the analysis of that heap dump then found no leak. Before dumping, LeakCanary runs a GC and counts the watched objects that are still retained, by polling the reference queue their weak references go to once they're cleared. ART clears a weak reference during the GC, but only puts it on its queue afterwards, from its `ReferenceQueueDaemon` thread, so an object collected by the last of the GCs `FinalizingInProcessGcTrigger.runGc()` runs was counted as still retained. The last GC is the one that collects whatever the first one couldn't, such as a destroyed window that is only reachable through a weak reference which something reads while the GC is marking: reading it keeps the window alive through that GC, the same way `ObjectAnimator` keeps the objects it animates alive. `runGc()` now waits for the daemon before returning. That also spares `LeakAssertions.assertNoLeaks()` a heap dump and an analysis in that situation. In the debug builds of a large app, a third of the heap dumps LeakCanary took found no leak, and in 21 of the 24 we looked at, this is what had happened.

### Inspectors report synthetic fields

An `ObjectInspector` can now report a value it reads off an object as a synthetic field: a name such as `Thread.name`, and the value as a string. A leak trace prints the synthetic fields of an object before its labels, one per line, as `Thread.name = "main"`. The built-in inspectors used to write these values as labels, each in its own format: `Thread name: 'main'`, `Fragment.mTag=home`, `mRunning = true`. They all report synthetic fields now. Labels remain for sentences, such as `View not part of a window view hierarchy`. [Shark Dive](shark-dive.md) shows the same synthetic fields.

The end of a leak trace now prints:

```
├─ androidx.fragment.app.Fragment[] array 0x13b398a8
│    Verdict: Expected (DvFragment↓ is expected)
│    length = 6
│    ↓ Fragment[3]
├─ com.jumio.qa.view.DvFragment instance 0x13aaa748
│    Verdict: Expected (Fragment.mLifecycleRegistry.state is CREATED)
│    Fragment.mTag = "android:switcher:2131296475:3"
│    ↓ DvFragment.mRoot
│                 ~~~~~
╰→ android.widget.ScrollView instance 0x13aaa868
​     Verdict: Stuck (ObjectWatcher was watching this)
​     Retaining 5.8 kB in 89 objects
​     KeyedWeakReference.key = "e4157a1a-b2ce-4775-9520-d5cfab82e6df"
​     KeyedWeakReference.watchDurationMillis = 75359
​     KeyedWeakReference.retainedDurationMillis = 70357
​     View.mWindowAttachCount = 1
​     View not part of a window view hierarchy
​     View.mAttachInfo is null (view detached)
​     mContext instance of com.jumio.qa.MainActivity with mDestroyed = false
```

* ✨ `ObjectReporter.addSyntheticField(name, value)` reports a synthetic field, and `LeakTraceObject.syntheticFields` carries them into the analysis. See [Identifying leaking objects and labeling objects](recipes.md#identifying-leaking-objects-and-labeling-objects).
* ✨ Three new inspectors, in `ObjectInspectors.jdkDefaults` and `AndroidObjectInspectors.appDefaults`. `ObjectInspectors.STRING` reports the characters of a string as `String.value`. `ObjectInspectors.ARRAY` reports the `length` of an array, computed from the size of its record without reading its elements. `AndroidObjectInspectors.BITMAP` reports `Bitmap.mWidth`, `Bitmap.mHeight` and `Bitmap.mRecycled`.
* 🔀 The lines the built-in inspectors used to print as labels read differently. Each one is named after the class that declares the field, and strings are quoted: `key = …` is now `KeyedWeakReference.key = "…"`, `mRunning = true` is now `ValueAnimator.mRunning = true`, and `state = DESTROYED` is now `LifecycleRegistry.state = DESTROYED`. A field that holds another object prints that object, as in `Message.target = android.os.Handler@0x12c0a6b8`. It used to print `not null` or `instance @0x12c0a6b8 of android.os.Handler`. A view id with no resource name in the heap dump prints the number instead of `R.id.null`. Update any code that parses these lines out of a leak trace.
* 🔀 This version can't read heap analyses stored by an earlier version. `LeakTraceObject`'s `serialVersionUID` changed again, and LeakCanary's database drops and recreates its tables.
* ⚠️ `LeakTraceObject` has a new last constructor parameter, `syntheticFields`, with an empty list as its default. Kotlin source that creates one compiles unchanged. Recompile code that was compiled against an earlier version and calls its constructor or `copy()`.

## Version 3.0 Alpha 9 (2026-06-25)

* 🐛 [#2733](https://github.com/square/leakcanary/pull/2733) Fix reading `ActivityRecord`'s fields for `ACTIVITY_THREAD__NEW_ACTIVITIES` in `AndroidReferenceReaders`.
* 🐛 [#2732](https://github.com/square/leakcanary/pull/2732) Fix `ScreenOffTrigger` ANR by registering its `BroadcastReceiver` off the main thread.
* ⚠️ [#2806](https://github.com/square/leakcanary/pull/2806) Raise the minimum SDK to API 26 (Android 8.0 Oreo) and remove the now obsolete `AndroidLeakFixes`.
* 🐛 [#2736](https://github.com/square/leakcanary/pull/2736) Fix `HprofPrimitiveArrayStripper` bugs and add a `StreamingSinkProvider` for stripping heap dumps.
* 🔨 [#2737](https://github.com/square/leakcanary/pull/2737) Extend the API level range for the `InputMethodManager.mNextServedView` reference matcher in `AndroidReferenceMatchers`.
* 🐛 [#2802](https://github.com/square/leakcanary/pull/2802) Fix `ToastEventListener` race condition leak where LeakCanary's toast was leaking and triggering LeakCanary
* 🐛 [#2797](https://github.com/square/leakcanary/pull/2797) Fix the `COMPOSITION_IMPL` inspector for the new Compose state field structure.
* 🔨 [#2788](https://github.com/square/leakcanary/pull/2788) Update Shark for newer Okio and Kotlin compliance, and drop Okio 1.x from the version catalog.
* 🐛 [#2779](https://github.com/square/leakcanary/pull/2779) Enforce `LeakActivity` to fit system windows so its content isn't cut off on Android 15+.
* 🐤 [#2772](https://github.com/square/leakcanary/pull/2772) Add Motorola to the OEMs causing a static context leak in `AndroidReferenceMatchers`.

See the [full diff](https://github.com/square/leakcanary/compare/v3.0-alpha-8...v3.0-alpha-9).

## Version 3.0 Alpha 8 (2024-06-04)

* Added support for proper hprof handling on heap growth detection failures. Also inlined some public collaborators to achieve that. We now have a single class that's a bit larger but also a lot more obvious.
* `findGrowingObjects` does not take a `CloseableHeapGraph` anymore (just a `HeapGraph`) and does not close that graph.

See the [full diff](https://github.com/square/leakcanary/compare/v3.0-alpha-7...v3.0-alpha-8).

## Version 3.0 Alpha 7 (2024-05-30)

Revisited a number of API choices for heap growth, to simplify but also support more advanced
behavior such as keep heap dumps on test failure, or zipping heap dumps for CI upload.

* `HeapGrowthTraversal` is now `HeapDiff`
* `ObjectGrowthDetector.forAndroidHeap().repeatingAndroidInProcessScenario()` is now `HeapDiff.repeatingAndroidInProcessScenario()` which is now really just a wrapper for `HeapDiff.repeatingDumpingTestScenario()` with Android UI test specific configuration.
* `maxHeapDumps` and `scenarioLoopsPerDump` have moved from being factory parameters to being per scenario parameters.
* 💥 [#2683](https://github.com/square/leakcanary/pull/2683) Fix crash when java.lang.Object has multiple class load records in JVM heap dumps
* ✨ [#2682](https://github.com/square/leakcanary/pull/2682) Add support for unload class tags and records

### Heap Growth: Espresso test example

```groovy
dependencies {
  androidTestImplementation 'com.squareup.leakcanary:leakcanary-android-test:3.0-alpha-7'
}
```

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest
    xmlns:android="http://schemas.android.com/apk/res/android">

  <!-- Performing the heap growth analysis in process requires more heap. This has to be the
       manifest of the app under test: an instrumentation process is created from the
       ApplicationInfo of the app under test, so largeHeap in src/androidTest/AndroidManifest.xml,
       which ends up in the manifest of the test apk, has no effect. -->
  <application
      android:largeHeap="true"/>
</manifest>
```

```kotlin
class MyEspressoTest {
  val detector = HeapDiff.repeatingAndroidInProcessScenario()

  @Test
  fun greeter_says_hello_does_not_grow_heap() {
    // Runs repeatedly until the heap stops growing or we reach max heap dumps.
    val heapDiff = detector.findRepeatedlyGrowingObjects {
      onView(withId(R.id.name_field)).perform(typeText("Steve"))
      onView(withId(R.id.greet_button)).perform(click())
      onView(withText("Hello Steve!")).check(matches(isDisplayed()))
    }

    assertThat(heapDiff.growingObjects).isEmpty()
  }
}
```

### Heap Growth: JVM Junit test example.

```groovy
dependencies {
  androidTestImplementation 'com.squareup.leakcanary:leakcanary-jvm-test:3.0-alpha-7'
}
```

```kotlin
class MyUnitTest {
  val detector = HeapDiff.repeatingJvmInProcessScenario()

  val growingList = mutableListOf<String>()

  @Test
  fun failing_test() {
    // Runs repeatedly until the heap stops growing or we reach max heap dumps.
    val heapDiff = detector.findRepeatedlyGrowingObjects {
      growingList += "Hi at ${System.currentTimeMillis()}"
    }

    // This should fail.
    assertThat(heapDiff.growingObjects).isEmpty()
  }
}
```

### Heap Growth: UI Automator test example.

```groovy
dependencies {
  androidTestImplementation 'com.squareup.leakcanary:leakcanary-android-uiautomator:3.0-alpha-7'
}
```

```kotlin
class MyUiAutomatorTest {
  val detector = HeapDiff.repeatingUiAutomatorScenario()

  @Test
  fun clicking_welcome_does_not_grow_heap() {
    val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    // Runs repeatedly until the heap stops growing or we reach max heap dumps.
    val heapDiff = detector.findRepeatedlyGrowingObjects {
      device.findObject(By.text("Welcome!")).click()
    }

    assertThat(heapDiff.growingObjects).isEmpty()
  }
}
```

### Heap Growth: Shark CLI

Download the [Shark CLI Zip](https://github.com/square/leakcanary/releases/download/v3.0-alpha-7/shark-cli-3.0-alpha-7.zip) (alphas cannot be released to brew) and unzip it.

Run the `heap-growth` command:

```
$ ~/Downloads/shark-cli-3.0-alpha-7/bin/shark-cli -p com.example.app.debug heap-growth
```

See the [full diff](https://github.com/square/leakcanary/compare/v3.0-alpha-6...v3.0-alpha-7).


## Version 3.0 Alpha 6 (2024-05-21)

* 🐛 [#2670](https://github.com/square/leakcanary/pull/2670) Use `RequestPermissionActivity` context for `Toast.makeText`.

### Heap Growth

* Add warmup to reduce changes of classloading tied to analysis being picked up as false positive heap growth signal.
* Add dependency on AndroidX Collections to use in place of JDK data structures (lower memory footprint) and HHPC copied data structures (hard to maintain).
* Improvements to memory footprint by flattening a number of objects
* Fix retained size not being computed when analysis stops at the second heap dump.
* Removed `InitialState.heapGraphCount`
* Ignore static `<resolved_references>` in all classes on JVM

See the [full diff](https://github.com/square/leakcanary/compare/v3.0-alpha-4...v3.0-alpha-6).

## Version 3.0 Alpha 4 (2024-05-10)


* Deleted the `shark-heap-growth` artifact, the code has been merged into the `shark*` and `leakcanary*` modules.
* New `leakcanary-android-test` and `leakcanary-android-uiautomator` artifacts.
* Undo of breaking API changes that were introduced in alpha 1. The goal is to make the upgrade seamless. Please file an issue if you find an API breaking change from a 2.x release.
* Optimization: for known data structures that don't reference the rest of the graph beyond the references we
know about, we explore them locally at once and stop enqueuing their internals, which reduces the memory
footprint and the IO reads.
* Revamped the heap growth detection APIs, added support for UI Automator and Shark CLI.

(_note: I skipped from alpha 1 to alpha 4 because I messed up a few releases. Sorry!_)

### Heap Growth: Espresso test example

Add the dependency:

```groovy
dependencies {
  androidTestImplementation 'com.squareup.leakcanary:leakcanary-android-test:3.0-alpha-2'
}
```

Ensure your UI tests have enough heap by updating `src/androidTest/AndroidManifest.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest
    xmlns:android="http://schemas.android.com/apk/res/android">

  <!-- Performing the heap growth analysis in process requires more heap. -->
  <application
      android:largeHeap="true"/>
</manifest>
```

```kotlin
class MyEspressoTest {
  val detector = ObjectGrowthDetector
    .forAndroidHeap()
    .repeatingAndroidInProcessScenario()

  @Test
  fun greeter_says_hello_does_not_leak() {
    // Runs repeatedly until the heap stops growing or we reach max heap dumps.
    val heapGrowth = detector.findRepeatedlyGrowingObjects {
      onView(withId(R.id.name_field)).perform(typeText("Steve"))
      onView(withId(R.id.greet_button)).perform(click())
      onView(withText("Hello Steve!")).check(matches(isDisplayed()))
    }

    assertThat(heapGrowth.growingObjects).isEmpty()
  }
}
```

### Heap Growth: UI Automator test example.

Add the dependency:

```groovy
dependencies {
  androidTestImplementation 'com.squareup.leakcanary:leakcanary-android-uiautomator:3.0-alpha-4'
}
```

```kotlin
class MyUiAutomatorTest {
  val detector = ObjectGrowthDetector
    .forAndroidHeap()
    .repeatingUiAutomatorScenario()

  @Test
  fun clicking_welcome_does_not_leak() {
    val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    // Runs repeatedly until the heap stops growing or we reach max heap dumps.
    val heapGrowth = detector.findRepeatedlyGrowingObjects {
      device.findObject(By.text("Welcome!")).click()
    }

    assertThat(heapGrowth.growingObjects).isEmpty()
  }
}
```

### Heap Growth: Shark CLI

Download the [Shark CLI Zip](https://github.com/square/leakcanary/releases/download/v3.0-alpha-4/shark-cli-3.0-alpha-4.zip) (alphas cannot be released to brew) and unzip it.

Run the `heap-growth` command:

```
$ ~/Downloads/shark-cli-3.0-alpha-2/bin/shark-cli -p com.example.app.debug heap-growth
```

## Version 2.14 (2024-04-17)

* 🐛 [#2650](https://github.com/square/leakcanary/issues/2650) Removed accidental usage of `SettableFuture`, a `WorkManager` internal class, which will be removed in a **future release** of WorkManager. After updating WorkManager to that future release, **all versions of LeakCanary from 2.8 to 2.13 will crash on leak analysis**. To avoid a nasty surprise in the near future, **update to LeakCanary 2.14**.
* ✨ [#2660](https://github.com/square/leakcanary/pull/2660) Add proguard mapping support for LeakCanary release.
* 🐛 [#2531](https://github.com/square/leakcanary/issues/2531) Heap dump & leak lists not preserving list position when navigating.
* 🐤 [#2615](https://github.com/square/leakcanary/pull/2615) Automatic fix of AOSP PermissionControllerManager leak ([issuetracker.google.com/issues/318415056](https://issuetracker.google.com/issues/318415056)).
* 🐤 [#2559](https://github.com/square/leakcanary/issues/2559) Ignore `UiModeManager` AOSP leak.
* 💥 [#2643](https://github.com/square/leakcanary/issues/2643) Fixed rare crash on RenderHeapDumpScreen.

## Version 3.0 Alpha 1 (2024-01-09)

This alpha release marks the start of the work on LeakCanary 3. It's not stable! While I intend to rework some APIs, I also want to minimize migration work. The best way to ensure migrations will go smoothly is to try upgrading to a 3.0 alpha and to let me know if you get any compile or runtime error.

### Heap Growth

New APIs, not stable yet: the `shark-heap-growth` artifact contains APIs for writing test scenarios that detect repeated heap growth.

Here's how it's used with an Espresso test:

```kotlin
class MyEspressoTest {

  @Test
  fun greeter_says_hello_does_not_leak() {
    // Runs in a loop until the heap stops growing or we reach max heap dumps.
    val heapTraversal = HeapGrowthDetector.detectRepeatedHeapGrowth {
      // Runs repeatedly until the heap stops growing or we reach maxHeapDumps.
      onView(withId(R.id.name_field)).perform(typeText("Steve"))
      onView(withId(R.id.greet_button)).perform(click())
      onView(withText("Hello Steve!")).check(matches(isDisplayed()))
    }

    assertThat(heapTraversal.growingNodes).isEmpty()
  }
}
```

Here's an example set up, this is all very manual for now.

Add the new dependency:

```groovy
dependencies {
  androidTestImplementation 'com.squareup.leakcanary:shark-heap-growth:3.0-alpha-1'
  androidTestImplementation 'com.squareup.leakcanary:leakcanary-android-core:3.0-alpha-1'
}
```

Create an implementation setup for Espresso in process UI tests:

```kotlin
import leakcanary.AndroidDebugHeapDumper
import shark.AndroidReferenceMatchers
import shark.AndroidReferenceReaderFactory
import shark.CloseableHeapGraph
import shark.DiffingHeapGrowthDetector
import shark.HeapGraphProvider
import shark.HeapTraversal
import shark.HprofHeapGraph.Companion.openHeapGraph
import shark.IgnoredReferenceMatcher
import shark.LiveHeapGrowthDetector
import shark.LoopingHeapGrowthDetector
import shark.MatchingGcRootProvider
import shark.ReferencePattern.InstanceFieldPattern
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Heap growth detector for in process Espresso UI tests.
 *
 * Call [LiveHeapGrowthDetector.detectRepeatedHeapGrowth] with a scenario to repeat,
 * then assert that the resulting [shark.HeapTraversalWithDiff.growingNodes] is empty.
 */
val HeapGrowthDetector by lazy {
  val referenceMatchers = AndroidReferenceMatchers.appDefaults +
    HeapTraversal.ignoredReferences +
    // https://cs.android.com/android/_/android/platform/frameworks/base/+/6985fb39f07294fb979b14ba0ebabfd2fea06d34
    IgnoredReferenceMatcher(InstanceFieldPattern("android.os.StrictMode", "sLastVmViolationTime"))

  val dateFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss_SSS'-heap-growth.hprof'", Locale.US)
  val uploadedTracesDirectory = File("/sdcard/traces/")
  uploadedTracesDirectory.mkdirs()
  check(uploadedTracesDirectory.exists()) {
    "Expected heap dump folder to exist: ${uploadedTracesDirectory.absolutePath}"
  }

  val heapGraphProvider = HeapGraphProvider {
    val fileName = dateFormat.format(Date())
    val heapDumpFile = File(uploadedTracesDirectory, fileName)
    AndroidDebugHeapDumper.dumpHeap(heapDumpFile)
    check(heapDumpFile.exists()) {
      "Expected file to exist after heap dump: ${heapDumpFile.absolutePath}"
    }
    val realGraph = heapDumpFile.openHeapGraph()
    object : CloseableHeapGraph by realGraph {
      override fun close() {
        realGraph.close()
        heapDumpFile.delete()
      }
    }
  }

  LiveHeapGrowthDetector(
    maxHeapDumps = 5,
    heapGraphProvider = heapGraphProvider,
    scenarioLoopsPerDump = 5,
    detector = LoopingHeapGrowthDetector(
      DiffingHeapGrowthDetector(
        referenceReaderFactory = AndroidReferenceReaderFactory(referenceMatchers),
        gcRootProvider = MatchingGcRootProvider(referenceMatchers)
      )
    )
  )
}

```

Ensure your UI tests have enough heap by updating `src/androidTest/AndroidManifest.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest
    xmlns:android="http://schemas.android.com/apk/res/android">

  <!-- Performing the heap growth analysis in process requires more heap. -->
  <application
      android:largeHeap="true"/>
</manifest>
```

### Reference readers

 New APIs, not stable yet: `ReferenceReader` implementations aka expanders, are now public APIs. The names might change. These class define how LeakCanary traverses the graph, and allow for the creating of virtual references, as [introduced here](#improved-support-for-data-structure-internals). These new APIs make it possible to add support for more custom data structures, and they're also useful when working directly with the `shark` APIs (for example, these APIs were necessary to build the heap growth detection tooling mentioned above).

### ObjectWatcher APIs refactor

[#2612](https://github.com/square/leakcanary/pull/2612) is a first attempt at refactoring the reachability APIs. I already found backward compatibility issues ([#2617](https://github.com/square/leakcanary/issues/2617)), will fix in the next alpha, and probably still change the API shape.

The general purpose of this refactor is to move away from the static singletons and high coupling of the current implementation, making the reachability APIs more useful in a variaty of contexts.

### Other bug fixes and improvements 🐛🔨

* Bumped Kotlin to 1.8.21
* Dropped support for detecting support fragment leaks: apps should all have migrated to Android X by now, and if not they can easily add their own implementation back.

This list reflects only a subset of all changes. For more details, the [full diff](https://github.com/square/leakcanary/compare/v2.13...v3.0-alpha-1).

## Version 2.13 (2024-01-03)

* 🐛 [#2565](https://github.com/square/leakcanary/issues/2565) Fix AndroidX Fragments incorrectly marked as leaking if detached but not destroyed.
* 💥 [#2568](https://github.com/square/leakcanary/issues/2568) Fixed missing `RECEIVER_EXPORTED` flag when calling `registerReceiver()` on API 34+.
* 🔨 [#2555](https://github.com/square/leakcanary/issues/2555) Binder stubs are now called out in leak traces.
* 🐤 [#2601](https://github.com/square/leakcanary/pull/2601) Added several known manufacturer & framework leaks.

## Version 2.12 (2023-06-29)

* 💥 [#2527](https://github.com/square/leakcanary/issues/2527) `LifecycleRegistry` in `androidx.lifecycle:lifecycle-runtime` was migrated to kotlin and its `mState` field name changed to `state` which broke LeakCanary expectations.
* 🐤 [#2545](https://github.com/square/leakcanary/pull/2545) Added several known manufacturer & framework leaks.


## Version 2.11 (2023-05-17)

* 🐛 [#1764](https://github.com/square/leakcanary/issues/1764) Ignore phantom classes that were unloaded than reloaded (long time LeakCanary bug).
* 🐛 [#2471](https://github.com/square/leakcanary/issues/2471) Fix LeakCanary introducing a weird leak in Google's CI infra.
* 🐛 [#2496](https://github.com/square/leakcanary/issues/2496) Fix broken ViewModel leak detection

## Version 2.10 (2022-11-10)

### Experimental Neo4j heap dump exploration

`shark-cli` has a new experiment `neo4j` command that will convert a heap dump into an embedded Neo4j database and then open Neo4j Browser to explore the heap dump.

```
brew install leakcanary-shark

shark-cli --process com.example.app.debug neo4j
```

![Neo4J heap dump](https://user-images.githubusercontent.com/557033/200693468-aa783bb4-9a5a-4a41-8b92-582d44b31b92.png)

### Other bug fixes and improvements 🐛🔨

* ✨ [#2440](https://github.com/square/leakcanary/pull/2440) Add Android 13 `POST_NOTICICATIONS` permission as well as a new `LeakCanary.Config.showNotifications` config to disable notifications entirely.
* 🔨 [#2416](https://github.com/square/leakcanary/pull/2416) Add Android 13 monochrome icon.
* 💥 [#2371](https://github.com/square/leakcanary/issues/2371) Fix db crash when navigating heap dump screen.
* 🐛 [#2393](https://github.com/square/leakcanary/issues/2393) Allow LeakCanary to be defined as an AndroidX Startup dependency.
* 💥 [#2430](https://github.com/square/leakcanary/issues/2430) Fix ShortcutManager crash on Android TV.
* 💥 [#2382](https://github.com/square/leakcanary/issues/2382) Fix heap dump close crash.

This list reflects only a subset of all changes. For more details, see the [2.10 Milestone](https://github.com/square/leakcanary/milestone/25) and the [full diff](https://github.com/square/leakcanary/compare/v2.9.1...v2.10).

## Version 2.9.1 (2022-04-20)

### Preface

What are some things you'd like to see in a future LeakCanary 3 version? Tell me [on Twitter](https://twitter.com/Piwai)!

Some ideas I'm playing with:

* Moving heap analysis leak visualisation to a separate single app (written with Compose!) available on the PlayStore.
* Bumping Okio to 3.0
* Multiplatform heap analysis? Analyze a JVM heap dump in your browser?!
* Visualize the heap dominators / retained size as a treemap.
* A backend for LeakCanary?

Anyway, that's still very much the future, let's talk about what's in `2.9.1` now!

### New metrics in heap analysis metadata

I built LeakCanary to help fix leaks, but in doing so I accidentally wrote a fairly flexible heap dump parser. Since we're parsing the heap to find leaks anyway, we might as well report additional interesting metrics. Here's what you'll now see in the heap dump metadata:

* Class count: count of loaded classes
* Instance count
* Primitive array count
* Object array count
* Thread count
* Heap total bytes
* Bitmap count
* Bitmap total bytes
* Large bitmap count (bitmaps with more pixels than 1.1x the pixels on screen)
* Large bitmap total bytes
* SQLiteDatabase in memory (open or closed, as well as their file path)

This is just a first pass, feedback and ideas welcome!

### Performance improvements

The heap analysis now traverses the heap dump using `RandomAccessFile` instead of `FileChannel.transferTo()` and is now 40% faster on API 23 and 20% faster on newer APIs.
Also, sticky class GC roots are now deduplicated, which great reduces the memory footprint of LeakCanary on API 23 ([#2324](https://github.com/square/leakcanary/pull/2324)). You can read about the related investigation [on py.hashnode.dev](https://py.hashnode.dev/of-sharks-and-heaps-of-sticky-marshmallows).

### Breaking change:  FailTestOnLeakRunListener deleted

`FailTestOnLeakRunListener`, `FailTestOnLeak` and `FailAnnotatedTestOnLeakRunListener` were deprecated in LeakCanary 2.8 as they rely on hacking the Android Test library internals which have since changed, and have been replaced by `LeakAssertions.assertNoLeak()` and the `DetectLeaksAfterTestSuccess` test rule. I was initially planning of keep these around, but as I tried to increase API level coverage in LeakCanary I needed to upgrade the Android Test library to a more recent version, and the hacks now had compilation errors. So they're gone: [#2282](https://github.com/square/leakcanary/commit/7152d6e2f8bea866e3bd5397b882d5098bed7d8b). If you can't use the test rules just yet, you're welcome to copy paste the listener implementations in your own codebase.

### Other bug fixes and improvements 🐛🔨

* 💥 [#2367](https://github.com/square/leakcanary/pull/2367) Fixed `AndroidLeakFixes.FLUSH_HANDLER_THREADS` (`HandlerThread` can have a null `Looper`).
* 💥 [#2286](https://github.com/square/leakcanary/issues/2286) Update Curtains to include Proguard rules and prevent `WindowCallbackWrapper` crashes.
* 💥 [#2294](https://github.com/square/leakcanary/issues/2294) Fixed `WindowDelegateCallback.onMenuOpened()` crash.
* 🐛 [#2328](https://github.com/square/leakcanary/pull/2328) Fixed ToastEventListener leak. Sorry 😬!
* 💥 [#2310](https://github.com/square/leakcanary/issues/2310) Fixed crash when using WorkManager < 2.1.0.
* 💥 [#2342](https://github.com/square/leakcanary/issues/2342) Fixed crash when `HashSet.map` is null (which isn't supposed to happen, oh well, Android 🤷‍♂️).
* 🐛 [#2117](https://github.com/square/leakcanary/issues/2117) Fixed StrictMode disk read violations.
* 💥 [#2351](https://github.com/square/leakcanary/pull/2351) Fixed a race causing a startup crash.
* 💥 [#2315](https://github.com/square/leakcanary/issues/2315) Fixed crash when using Okio 1.14.
* 🐛 [#2182](https://github.com/square/leakcanary/issues/2182) Fixed multi rescheduling of `BackgroundListener$checkAppInBackground`.
* 💥 [#2360](https://github.com/square/leakcanary/issues/2360) Fixed SQLiteOpenHelper concurrent creation crash.

This list reflects only a subset of all changes. For more details, see the [2.9 Milestone](https://github.com/square/leakcanary/milestone/23) and the [full diff](https://github.com/square/leakcanary/compare/v2.8.1...v2.9.1).


## Version 2.8.1 (2022-01-06)

This is a bugfix release, a quick follow up to `2.8` which had a few major issues 😅. If you haven't yet, you should definitely read the `2.8` changelog.

### Thanks

Please thank
[@dicosta](https://github.com/dicosta),
[@Goooler](https://github.com/Goooler),
[@plnice](https://github.com/plnice),
[@preetha1326](https://github.com/preetha1326)
for their contributions, bug reports and feature requests 🙏 🙏 🙏.

### Crash fixes 💥💥💥

This patch release fixes not 1, not 2, but 3 crashes!

* 💥 [#2268](https://github.com/square/leakcanary/pull/2268) WorkManager expedited request crashes before API 31.
* 💥 [#2270](https://github.com/square/leakcanary/issues/2270) Updating `LeakCanary.config` crashes when `AppWatcher` is not installed.
* 💥 [#2271](https://github.com/square/leakcanary/issues/2271) Analysis failure on API 25 because `HashMap$Entry` became `HashMap$HashMapEntry` (on API 25) before it finally changed to `HashMap$Node`.

For more details, see the [2.8.1 Milestone](https://github.com/square/leakcanary/milestone/24) and the [full diff](https://github.com/square/leakcanary/compare/v2.8...v2.8.1).

## Version 2.8 (2022-01-04)

Note: please update to `2.8.1` instead.

### Preface

The last release was 9 months ago. What happened?! Well, soon after releasing LeakCanary 2.7, I had my 2nd baby, a wonderful daughter 😍. Having 2 young kids leaves a lot less time available for Open Source work... but it's worth it!

― [P.Y.](https://twitter.com/Piwai)

### Thanks

Please thank
[@aaronweihe](https://github.com/aaronweihe),
[@alhah](https://github.com/alhah),
[@Andre-max](https://github.com/Andre-max),
[@AoraMD](https://github.com/AoraMD),
[@BraisGabin](https://github.com/BraisGabin),
[@breezenan](https://github.com/breezenan),
[@Goooler](https://github.com/Goooler),
[@iliaskomp](https://github.com/iliaskomp)
[@Jeff11](https://github.com/Jeff11),
[@jmnwong](https://github.com/jmnwong),
[@IdioticMadman](https://github.com/IdioticMadman),
[@keyur1sst](https://github.com/keyur1sst),
[@lchen8](https://github.com/lchen8),
[@leinardi](https://github.com/leinardi),
[@Maragues](https://github.com/Maragues),
[@mars885](https://github.com/mars885),
[@mateuszkwiecinski](https://github.com/mateuszkwiecinski),
[@matiash](https://github.com/matiash),
[@maxxx](https://github.com/maxxx),
[@preetha1326](https://github.com/preetha1326),
[@SimonMarquis](https://github.com/SimonMarquis),
[@slavonnet](https://github.com/slavonnet),
[@Sonphil](https://github.com/Sonphil),
[@summerlyr](https://github.com/summerlyr),
[@SUPERCILEX](https://github.com/SUPERCILEX),
[@utwyko](https://github.com/utwyko),
[@ZacSweers](https://github.com/ZacSweers),
[@ziranshang](https://github.com/ziranshang),
[@zoltish](https://github.com/zoltish)
for their contributions, bug reports and feature requests 🙏 🙏 🙏.

### Improved support for data structure internals

🤓 Inspired [by Android Studio](https://twitter.com/RalucaSauciuc/status/1343800565352996871), LeakCanary's node discovery during heap graph traversal is now abstracted away. This allows overlaying logical structure over common data structure internals.

😅 WHAT?!

👉 This means we can make known data structures look more like their APIs than their internals. For example, developers tend to think of setting a `HashMap` entry as `map["key"] = value` rather than `map.table[hash("key")].next.next.next = Node(value)`, which is what LeakCanary would previously show in its leak traces.

Let's look at a `HashMap` example:

```kotlin
class CheckoutController {

  val tabs = HashMap<String, Tab>()

  fun addItemsTab(tab: Tab) {
    tabs["ItemsTab"] = tab
  }
}
```

If the `Tab` instance holds on to a view, we might see a leak trace that would look like this:

```
│ ...
├─ com.example.CheckoutController instance
│    ↓ CheckoutController.tabs
├─ java.util.HashMap instance
│    ↓ HashMap.table
├─ java.util.HashMap$Node[] array
│    ↓ HashMap$Node[42]
├─ java.util.HashMap$Node instance
│    ↓ HashMap$Node.next
├─ java.util.HashMap$Node instance
│    ↓ HashMap$Node.value
├─ com.example.Tab instance
│ ...
```

With the improved data structure support, the leak trace is much clearer (also note how the `ItemsTab` string key is now surfaced):

```
│ ...
├─ com.example.CheckoutController instance
│    ↓ CheckoutController.tabs
├─ java.util.HashMap instance
│    ↓ HashMap[ItemsTab]
├─ com.example.Tab instance
│ ...
```

Another benefit of this change is that leak signatures become less dependent of the runtime, and therefore are more consistent. This is especially true for any data structure that relies on a linked list (`HashMap`, `LinkedList`, `MessageQueue`, ...). Currently LeakCanary supports a limited set of common data structures from Apache Harmony, Open JDK, and the Android SDK. Let me know what else you need!

### ObjectAnimator leaks

LeakCanary will now detect leaks that trigger when forgetting to cancel `ObjectAnimator`. This new feature is enabled by the node discovery changes described above!

Let's say you accidentally start an infinite `ObjectAnimator` and never cancel it, like so:

```kotlin
class ExampleActivity : Activity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContentView(R.layout.main_activity)
    findViewById<Button>(R.id.button).setOnClickListener { view ->
      ObjectAnimator.ofFloat(view, View.ALPHA, 0.1f, 0.2f).apply {
        duration = 100
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
        start()
      }
    }
  }
}
```

In previous releases, LeakCanary would detect that the animated view is leaking but it wouldn't be able to find the leak and instead would report it as an unreachable object: _An unreachable object is still in memory but LeakCanary could not find a strong reference path from GC roots._

LeakCanary now reports the leak and adds animator state information, helping detect and fix any infinite `ObjectAnimator`.

```
┬───
│ GC Root: Thread object
│
├─ java.lang.Thread instance
│    Leaking: NO (the main thread always runs)
│    Thread name: 'main'
│    ↓ Thread.threadLocals
│             ~~~~~~~~~~~~
...
├─ android.animation.ObjectAnimator instance
│    Leaking: UNKNOWN
│    mListeners = null
│    mPropertyName = null
│    mProperty.mName = alpha
│    mProperty.mType = java.lang.Float
│    mInitialized = true
│    mStarted = true
│    mRunning = true
│    mAnimationEndRequested = false
│    mDuration = 100
│    mStartDelay = 0
│    mRepeatCount = INFINITE (-1)
│    mRepeatMode = REVERSE (2)
│    ↓ ObjectAnimator.mTarget
│                     ~~~~~~~
╰→ android.widget.Button instance
     Leaking: YES (View.mContext references a destroyed activity)
```

To learn more, see this AOSP issue: [ObjectAnimator.mTarget weak ref creates memory leaks on infinite animators](https://issuetracker.google.com/issues/212993949).

### Leak detection in tests

Previous releases of `leakcanary-android-instrumentation` introduced a `FailTestOnLeakRunListener` which could run leak detection after each UI tests. Unfortunately `FailTestOnLeakRunListener` relied on a hack around `androidx.test` internals to report failures. The internals keep changing with every `androidx.test` release and breaking `FailTestOnLeakRunListener` 😭.

`FailTestOnLeakRunListener` is now deprecated (👋) and replaced by the `DetectLeaksAfterTestSuccess` test rule, which you can add to your test like any normal test rule.

Additionally, you can call `LeakAssertions.assertNoLeak()` from anywhere in your instrumentation tests. You can also annotate tests with `@SkipLeakDetection` (for that to work you'll also need to set up the `TestDescriptionHolder` test rule).

```kotlin
class CartTest {
  @get:Rule
  val rules = RuleChain.outerRule(TestDescriptionHolder)
    .around(DetectLeaksAfterTestSuccess())
    .around(ActivityScenarioRule(CartActivity::class.java))

  @Test
  fun addItemToCart() {
    // ...
  }

  @SkipLeakDetection("See #1234")
  @Test
  fun removeItemFromCart() {
    // ...
  }
}
```

### Android 12

Hopefully this time we fixed everything that Android 12 broke: missing `exported:true` tags, missing pending intent flags, and `ForegroundServiceStartNotAllowedException` crashes. If not, let us know! Can't wait for Android 13 to break everything again 🤬.

### WorkManager

Running an Android Service without crashing (`ForegroundServiceStartNotAllowedException`...) is becoming harder with every release of Android, so I got rid of the LeakCanary heap analyzer service! Instead, LeakCanary leverages WorkManager if you already have it as a dependency. If you don't use WorkManager, then LeakCanary will fall back to using a simple thread.

Note: I recommend using at least [WorkManager 2.7.0](https://developer.android.com/jetpack/androidx/releases/work#2.7.0) as it adds the `WorkRequest.Builder.setExpedited()` API which LeakCanary leverages if available.

### Multi process

Switching to WorkManager also impacts the LeakCanary multi process approach, which now leverages WorkManager remote jobs. Blog on how I got this working: [WorkManager multi-process for libraries](https://py.hashnode.dev/workmanager-multi-process-for-libraries).

Multi process is harder to get right so you should only use this if LeakCanary frequently runs out of memory while performing the heap analysis. Here are the updated set up steps:

1) Add the `leakcanary-android-process` dependency and **keep the `leakcanary-android` dependency**.

```groovy
dependencies {
  debugImplementation 'com.squareup.leakcanary:leakcanary-android:2.8'
  debugImplementation 'com.squareup.leakcanary:leakcanary-android-process:2.8'
}
```

2) Skip the initialization code in the `Application` class

```kotlin
class ExampleApplication : Application() {

  override fun onCreate() {
    if (LeakCanaryProcess.isInAnalyzerProcess(this)) {
      return
    }
    super.onCreate()
    // normal init goes here, skipped in :leakcanary process.
  }
}
```

That's it! Note that event listeners (see below) related to the analysis will fire in the remote process.

### AndroidX App Startup

LeakCanary now optionally supports the [AndroidX App Startup library](https://developer.android.com/topic/libraries/app-startup). All you need to do is replace the `leakcanary-android` dependency with `leakcanary-android-startup`:

```groovy
dependencies {
  // Remove the normal leakcanary-android dependency
  // debugImplementation 'com.squareup.leakcanary:leakcanary-android:2.8'
  debugImplementation 'com.squareup.leakcanary:leakcanary-android-startup:2.8'
}
```

Note 1: `leakcanary-android` adds the code for automatic installl to `leakcanary-android-core`. If you're calling `AppWatcher.manualInstall()`, you can depend directly on `leakcanary-android-core` instead of `leakcanary-android`, and you won't need the disable any automatic install.

Note 2: the same principle applies to `leakcanary-object-watcher-android`: it depends on `leakcanary-object-watcher-android-core` and adds automatic install, while `leakcanary-object-watcher-android-startup` leverages the App Startup library. Same for `plumber-android`, `plumber-android-core` and  `plumber-android-startup`.

### Event listeners

`LeakCanary.Config` has a new `eventListeners` field allowing you to react to LeakCanary's lifecycle. If you want to customize this, you most likely should be keeping the default list of listeners and add or remove from it.

For example, if you want to disable the LeakCanary toast:

```kotlin
LeakCanary.config = LeakCanary.config.run {
  copy(
    eventListeners = eventListeners.filter {
      it !is ToastEventListener
    }
  )
}
```

If you want to upload heap analysis results:

```kotlin
LeakCanary.config = LeakCanary.config.run {
  copy(
    eventListeners = eventListeners + EventListener { event ->
      if (event is HeapAnalysisSucceeded) {
        // Upload event.heapAnalysis
      }
    }
  )
}
```

Note: `Leakcanary.Config.onHeapAnalyzedListener` still works but is now deprecated.

Feedback welcome on this new API!

### Other bug fixes and improvements 🐛🔨

* [#2096](https://github.com/square/leakcanary/issues/2096) Opening / sharing heap dump files now supports LeakCanary as an option.
* [#2210](https://github.com/square/leakcanary/issues/2210) First Compose dedicated object inspectors!
* [#2121](https://github.com/square/leakcanary/pull/2121) Support for customizing the heap dumper.

This list reflects only a subset of all changes. For more details, see the [2.8 Milestone](https://github.com/square/leakcanary/milestone/22) and the [full diff](https://github.com/square/leakcanary/compare/v2.7...v2.8).


## Version 2.7 (2021-03-26)

Please thank
[@chao2zhang](https://github.com/chao2zhang),
[@ihrupin](https://github.com/ihrupin),
[@jzbrooks](https://github.com/jzbrooks),
[@msfjarvis](https://github.com/msfjarvis),
[@reneargento](https://github.com/reneargento),
[@Unpublished](https://github.com/Unpublished)
for their contributions, bug reports and feature requests 🙏 🙏 🙏.

### Finer grained root view watching

In version 2.6, LeakCanary added detection of root views retained after  `View.onDetachedFromWindow()`. This helps find more leaks, but unfortunately some Android widgets keep a detached root view around to reattach it later (e.g. spinner). App developers also sometimes do the same with dialogs, keeping a single instance around and calling `show()` and `hide()` as needed. As a result, LeakCanary would report leaks that were actually not leaks.

In version 2.7, the default behavior changed: LeakCanary will continue to detect leaks of toasts, but will ignore root views created by a PopupWindow (which is what Android widgets use). It will also ignore root views created by a dialog by default, and you can turn this back on by setting the `leak_canary_watcher_watch_dismissed_dialogs` resource boolean to true:


```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
  <bool name="leak_canary_watcher_watch_dismissed_dialogs">true</bool>
</resources>
```

This is implemented using a new Square library: [Curtains](https://github.com/square/curtains).

### Targeting Android 12

We fixed two issues for apps that want to target Android 12:

* [#2074](https://github.com/square/leakcanary/pull/2074) Activities that use intent filters must declare the `android:exported` attribute.
* [#2079](https://github.com/square/leakcanary/issues/2079) PendingIntent requires the `FLAG_IMMUTABLE` flag.

### Bug fixes and improvements 🐛🔨

* [#2075](https://github.com/square/leakcanary/issues/2075) Fixed crash when sharing heap dumps.
* [#2067](https://github.com/square/leakcanary/issues/2067) Fixed crash when opening leaks from older versions (before 2.6) of LeakCanary.
* [#2049](https://github.com/square/leakcanary/issues/2049) Fixed Plumber crash due to R8 shaking AndroidLeakFixes.
* [#2084](https://github.com/square/leakcanary/issues/2084) Fixed Shark crash when used from multiple threads.
* [#2054](https://github.com/square/leakcanary/issues/2054) 🙈🙉🙊 Blocked Monkeys from deleting leaks.
* [#2069](https://github.com/square/leakcanary/issues/2069) Added X button to the root leak activity (for custom devices with no back button)
* [#2091](https://github.com/square/leakcanary/issues/2091) Added receiver details if LoadedApk shows up in the leaktrace.
* [#2083](https://github.com/square/leakcanary/issues/2083) Added service status details (created or not) to leaktrace.
* [#2099](https://github.com/square/leakcanary/pull/2099) Retry button if analysis fails.
* [#2066](https://github.com/square/leakcanary/pull/2066) When heap analysis in UI tests is skipped and NoAnalysis is returned, NoAnalysis now includes a reason to help debug why it didn't run.
* [#2000](https://github.com/square/leakcanary/issues/2000) The LeakCanary CI now leverages GitHub actions instead of Travis.

For more details, see the [2.7 Milestone](https://github.com/square/leakcanary/milestone/21) and the [full diff](https://github.com/square/leakcanary/compare/v2.6...v2.7).

##  Version 2.6 - Christmas Release 🎄 (2020-12-24)

Please thank
[@chao2zhang](https://github.com/chao2zhang),
[@ChaosLeung](https://github.com/ChaosLeung),
[@LitterSun](https://github.com/LitterSun),
[@mickverm](https://github.com/mickverm),
[@opatry](https://github.com/opatry),
[@Thomas-Vos](https://github.com/Thomas-Vos),
[@tricknology](https://github.com/tricknology),
[@rahul-a](https://github.com/rahul-a),
[@samoylenkodmitry](https://github.com/samoylenkodmitry),
[@sing0055](https://github.com/sing0055),
[@ubiratansoares](https://github.com/ubiratansoares)
for their contributions, bug reports and feature requests 🙏 🙏 🙏.

This Christmas Release includes several external contributions and a bunch of cool new features! 🎁🎁

###  Detecting root views retained after `View.onDetachedFromWindow()`

On Android, every displayed view hierarchy is attached to a window, whether it be the view hierarchy of an activity, a dialog, a toast or [a chat head](http://www.piwai.info/chatheads-basics). After a view hierarchy is detached from its window, it should be garbage collected.

LeakCanary already detects leaks of activity view hierarchies because retained detached views reference their activity context and LeakCanary detects activities retained after `Activity.onDestroy()`. In this new release, LeakCanary will now detect the leak of a dialog view hierarchy as soon as that dialog is dismissed, or any other view that is passed to [WindowManager.removeView()](https://developer.android.com/reference/android/view/ViewManager#removeView(android.view.View)).

###  Detecting services retained after `Service.onDestroy()`

After an Android [service](https://developer.android.com/reference/android/app/Service) is destroyed, it should be garbage collected. Unfortunately, the Android SDK does not provide any generic API to observe the service lifecycle. We worked around that using reflection on greylist APIs (details in [#2014](https://github.com/square/leakcanary/pull/2014)). Let's hope this motivates the Android team to [build the APIs developers need](https://twitter.com/Piwai/status/1342029560116891648).

### Configuring retained object detection

With the detection of 2 new types of retained objects, we're also adding APIs to configure which _watchers_ should be installed as well as adding filtering capabilities.

First, disable the automatic install:

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
  <bool name="leak_canary_watcher_auto_install">false</bool>
</resources>
```

Then you can install LeakCanary manually. LeakCanary 2.6 comes with 4 watchers installed by default: `ActivityWatcher`, `FragmentAndViewModelWatcher`, `RootViewWatcher`, `ServiceWatcher`. Here's an example to get all the default watchers except `ServiceWatcher`:

```kotlin
class DebugExampleApplication : ExampleApplication() {

  override fun onCreate() {
    super.onCreate()

    val watchersToInstall = AppWatcher.appDefaultWatchers(application)
      .filter { it !is ServiceWatcher }

    AppWatcher.manualInstall(
      application = application,
      watchersToInstall = watchersToInstall
    )
  }
}
```

LeakCanary introduces a new functional (SAM) interface implemented by `ObjectWatcher`: `ReachabilityWatcher`, with a `ReachabilityWatcher.expectWeaklyReachable()` method that replaces the now deprecated `ObjectWatcher.watch()` method. You can create the default watcher instances with a custom `ReachabilityWatcher` that delegates to `AppWatcher.objectWatcher` but filters out specific instances (e.g. `BadSdkLeakingFragment`):

```kotlin
class DebugExampleApplication : ExampleApplication() {

  override fun onCreate() {
    super.onCreate()

    val delegate = ReachabilityWatcher { watchedObject, description ->
      if (watchedObject !is BadSdkLeakingFragment) {
        AppWatcher.objectWatcher.expectWeaklyReachable(watchedObject, description)
      }
    }

    val watchersToInstall = AppWatcher.appDefaultWatchers(application, delegate)

    AppWatcher.manualInstall(
      application = application,
      watchersToInstall = watchersToInstall
    )
  }
}
```

With these new configuration options, `AppWatcher.config` is now deprecated and a no-op.

### Dumping the heap on screen off

The default threshold to dump the heap is **5 retained objects** when the app is **visible**, and **1 retained object** when the app is **not visible**. Up until now, visible meant "the app has at least one activity in **started** state". In LeakCanary 2.6, the app will now be considered **not visible** if the device screen is **off**, lowering the threshold to trigger heap dumps when you turn off the device screen.

### LeakCanary for releases

LeakCanary 2.6 introduces a new artifact: `leakcanary-android-release`. This artifact exposes APIs to run a heap analysis in release builds, in production.

!!! danger
    Everything about this is experimental. Running a heap analysis in production is not a very common thing to do, and we're still learning and experimenting with this. Also, both the artifact name and the APIs may change.

```groovy
dependencies {
  // debugImplementation because LeakCanary should only run in debug builds.
  debugImplementation 'com.squareup.leakcanary:leakcanary-android:2.6'

  // NEW: LeakCanary for releases!
  releaseImplementation 'com.squareup.leakcanary:leakcanary-android-release:2.6'
  // Optional: detect retained objects. This helps but is not required.
  releaseImplementation 'com.squareup.leakcanary:leakcanary-object-watcher-android:2.6'
}
```

Here's a code example that runs a heap analysis when the screen is turned off or the app enters background, checking first if a [Firebase Remote Config](https://firebase.google.com/products/remote-config) flag is turned on, and uploading the result to Bugsnag:


```kotlin
class ReleaseExampleApplication : ExampleApplication() {

  // Cancels heap analysis if "heap_analysis_flag" is false.
  private val flagInterceptor by lazy {
    object : HeapAnalysisInterceptor {

      val remoteConfig: FirebaseRemoteConfig = TODO()

      override fun intercept(chain: Chain): HeapAnalysisJob.Result {
        if (remoteConfig.getBoolean("heap_analysis_flag")) {
          chain.job.cancel("heap_analysis_flag false")
        }
        return chain.proceed()
      }
    }
  }

  private val analysisClient by lazy {
    HeapAnalysisClient(
      // Use private app storage. cacheDir is never backed up which is important.
      heapDumpDirectoryProvider = { cacheDir },
      // stripHeapDump: remove all user data from hprof before analysis.
      config = HeapAnalysisConfig(stripHeapDump = true),
      // Default interceptors may cancel analysis for several other reasons.
      interceptors = listOf(flagInterceptor) + HeapAnalysisClient.defaultInterceptors(this)
    )
  }

  private val analysisExecutor by lazy {
    Executors.newSingleThreadExecutor {
      thread(start = false, name = "Heap analysis executor") {
        android.os.Process.setThreadPriority(THREAD_PRIORITY_BACKGROUND)
        it.run()
      }
    }
  }

  private val analysisCallback: (Result) -> Unit by lazy {
    val uploader = BugsnagHeapAnalysisUploader(this@ReleaseExampleApplication)
    { result ->
      if (result is Done) {
        uploader.upload(result.analysis)
	  }
    }
  }

  override fun onCreate() {
    super.onCreate()

    // Delete any remaining heap dump (if we crashed)
    analysisExecutor.execute {
      analysisClient.deleteHeapDumpFiles()
    }

    // Starts heap analysis on background importance
    BackgroundTrigger(
      application = this,
      analysisClient = analysisClient,
      analysisExecutor = analysisExecutor,
      analysisCallback = analysisCallback
    ).start()

    // Starts heap analysis when screen off
    ScreenOffTrigger(
      application = this,
      analysisClient = analysisClient,
      analysisExecutor = analysisExecutor,
      analysisCallback = analysisCallback
    ).start()
  }

  /**
   * Call this to trigger heap analysis manually, e.g. from
   * a help button.
   *
   * This method returns a `HeapAnalysisJob` on which you can
   * call `HeapAnalysisJob.cancel()` at any time.
   */
  fun triggerHeapAnalysisNow(): HeapAnalysisJob {
    val job = analysisClient.newJob()
    analysisExecutor.execute {
      val result = job.execute()
      analysisCallback(result)
    }
    return job
  }
}
```

The Bugsnag uploader:

```kotlin
class BugsnagHeapAnalysisUploader(applicationContext: Application) {

  private val bugsnagClient: Client

  init {
    bugsnagClient = Client(
      applicationContext,
      BUGSNAG_API_KEY,
      DO_NOT_ENABLE_EXCEPTION_HANDLER
    )
    bugsnagClient.setSendThreads(false)
  }

  fun upload(heapAnalysis: HeapAnalysis) {
    when (heapAnalysis) {
      is HeapAnalysisSuccess -> {
        val exception = HeapAnalysisReport()
        bugsnagClient.notify(exception) { report ->
          val metaData = report.error.metaData
          metaData.addToTab("Heap Analysis", "result", heapAnalysis.toString())
        }
      }
      is HeapAnalysisFailure -> {
        // Please file any reported failure to
        // https://github.com/square/leakcanary/issues
        bugsnagClient.notify(heapAnalysis.exception)
      }
    }
  }

  // Exception with fake unique stacktrace to send all reports to the same error entry.
  class HeapAnalysisReport : Exception("Check the HEAP ANALYSIS tab") {
    override fun fillInStackTrace(): Throwable {
      stackTrace = arrayOf(
        StackTraceElement(
          "HeapAnalysisReport",
          "analyzeHeap",
          "HeapAnalysisReport.kt",
          1
        )
      )
      return this
    }
  }

  companion object {
    private const val BUGSNAG_API_KEY = YOUR_BUGSNAG_API_KEY
    private const val DO_NOT_ENABLE_EXCEPTION_HANDLER = false
  }
}
```

### More leak fixes in Plumber

We added 3 new automatic fixes for known AOSP leaks in `plumber-android` (details: [#1993](https://github.com/square/leakcanary/issues/1993)). As a reminder, `plumber-android` is automatically included when you add `leakcanary-android`, and you can add it manually for build types that don't include LeakCanary:

```gradle
dependencies {
  // leakcanary-android adds plumber-android to debug builds
  debugImplementation 'com.squareup.leakcanary:leakcanary-android:2.6'

  // This adds plumber-android to all build types
  implementation 'com.squareup.leakcanary:plumber-android:2.6'
}
```

### Bug fixes and improvements 🐛🔨

* [#1948](https://github.com/square/leakcanary/pull/1948) Leakcanary is now compiled against Kotlin 1.4 (while staying 1.3 compatible) to support [Functional (SAM) interfaces](https://kotlinlang.org/docs/reference/fun-interfaces.html).
* [#1956](https://github.com/square/leakcanary/issues/1956) The retained object size is displayed as a human readable output (KB, MB, ...).
* [#1976](https://github.com/square/leakcanary/issues/1976) Improved default object inspectors and leak finders for `View` and `Context`.
* [#1972](https://github.com/square/leakcanary/issues/1972) Fields are printed with the parent class name that holds the field in leak traces.
* [#1981](https://github.com/square/leakcanary/issues/1981) Fixed StrictMode policy violation (main thread read from disk).
* [#1977](https://github.com/square/leakcanary/issues/1977) Report objects that are not strongly reachable.
* [#2018](https://github.com/square/leakcanary/pull/2018) & [#2019](https://github.com/square/leakcanary/pull/2019) Fixed crashes in LeakCanary UI (discovered by Monkey tests).
* [#2015](https://github.com/square/leakcanary/issues/2015) Fixed crash on Android < 16.
* [#2023](https://github.com/square/leakcanary/issues/2023) Fixed crash in plugin projects.

For more details, see the [2.6 Milestone](https://github.com/square/leakcanary/milestone/20) and the [full diff](https://github.com/square/leakcanary/compare/v2.5...v2.6).

## Version 2.5 (2020-10-01)

Please thank
[@Amokrane](https://github.com/Amokrane),
[@Armaxis](https://github.com/Armaxis),
[@askont](https://github.com/askont),
[@chao2zhang](https://github.com/chao2zhang),
[@daniil-shevtsov](https://github.com/daniil-shevtsov),
[@eygraber](https://github.com/eygraber),
[@msfjarvis](https://github.com/msfjarvis),
[@mzgreen](https://github.com/mzgreen),
[@lchen8](https://github.com/lchen8),
[@rpattabi](https://github.com/rpattabi),
[@sahil2441](https://github.com/sahil2441),
[@SylvainGirod](https://github.com/SylvainGirod),
[@vhow](https://github.com/vhow)
for their contributions, bug reports and feature requests 🙏 🙏 🙏.

### Heap analysis is twice as fast 🐤💨

No one asked, so we delivered! We rewrote several core components in Shark (LeakCanary's heap analyzer) to dramatically reduce IO reads and allocations while keeping memory constant. More details on Twitter: [thread by @ArtemChubaryan](https://twitter.com/ArtemChubaryan/status/1311078061895553030) and [thread by @Piwai](https://twitter.com/Piwai/status/1311085280753926144).

### Compute retained size within the leak trace

Previously, LeakCanary computed the retained size for the leaking object (the last object in the leak trace). However, the bad reference causing objects to leak is often higher up in the leak trace and everything that it holds onto is actually leaking. So LeakCanary now computes the retained size for [all the objects in the leaktrace that have a LEAKING or UNKNOWN status](https://github.com/square/leakcanary/issues/1880):

```
┬───
│ GC Root: System class
│
├─ com.example.MySingleton class
│    Leaking: NO (a class is never leaking)
│    ↓ static MySingleton.leakedView
│                         ~~~~~~~~~~
├─ android.widget.TextView instance
│    Leaking: YES (View.mContext references a destroyed activity)
│    Retaining 46326 bytes in 942 objects
│    ↓ TextView.mContext
╰→ com.example.MainActivity instance
​     Leaking: YES (Activity#mDestroyed is true)
​     Retaining 1432 bytes in 36 objects
```

### Disable LeakCanary from the UI

New toggle to disable [heap dumping](https://github.com/square/leakcanary/issues/1886), which can be useful for QA, or when doing a product demo. LeakCanary will still show a notification when an object is retained.

![disable heap dumping](images/disable_dumping.png)

### Deobfuscating hprof files

The [Shark CLI](shark.md#shark-cli) can now [deobfuscate heap dumps](https://github.com/square/leakcanary/issues/1698):

```
brew install leakcanary-shark

shark-cli --hprof heapdump.hprof -m mapping.txt deobfuscate-hprof
```

### Bug fixes and improvements 🐛🔨

* Heap analysis text results now [wrap to a max width](https://github.com/square/leakcanary/issues/1811) when sharing them from the LeakCanary activity or printing to logcat. This will make it harder to miss details that are lost at the end of long lines of text.
* The `leak_canary_watcher_auto_install`, `leak_canary_allow_in_non_debuggable_build` and `leak_canary_plumber_auto_install` resource booleans were [meant to be public](https://github.com/square/leakcanary/issues/1863).
* We sprinkled a few `@JvmStatic` to [help Java consummers](https://github.com/square/leakcanary/issues/1870).
* Fixed [crash when no browser installed](https://github.com/square/leakcanary/pull/1893).
* Use distinct [group for LeakCanary notifications](https://github.com/square/leakcanary/issues/1845).
* The heap analysis result now includes the [heap dump duration](https://github.com/square/leakcanary/pull/1931) because it looks like Android 11 heap dumps are [sometimes super slow](https://issuetracker.google.com/issues/168634429). We also added more [perf related metrics](https://github.com/square/leakcanary/issues/1929).
* [Disable logging](https://github.com/square/leakcanary/issues/1910) when AppWatcher runs in release builds.
* Highlight library leak patterns [directly within the leak traces](https://github.com/square/leakcanary/issues/1916).
* Improved inspections for [Context, View](https://github.com/square/leakcanary/issues/1912) and [ContextImpl](https://github.com/square/leakcanary/pull/1884).


For more details, see the [2.5 Milestone](https://github.com/square/leakcanary/milestone/19) and the [full diff](https://github.com/square/leakcanary/compare/v2.4...v2.5).


## Version 2.4 (2020-06-10)

Please thank
[@0x109](https://github.com/0x109),
[@andersu](https://github.com/andersu),
[@antoniomerlin](https://github.com/antoniomerlin),
[@bishiboosh](https://github.com/bishiboosh),
[@ckesc](https://github.com/ckesc),
[@jrodbx](https://github.com/jrodbx),
[@LouisCAD](https://github.com/LouisCAD),
[@marcardar](https://github.com/marcardar),
[@OlivierGenez](https://github.com/OlivierGenez),
[@pyricau](https://github.com/pyricau),
[@runningcode](https://github.com/runningcode),
[@seljad](https://github.com/seljad),
[@worldsnas](https://github.com/worldsnas)
for their contributions, bug reports and feature requests.

### `plumber-android` is a new artifact that fixes known Android leaks 🚽🔧

LeakCanary reports all leaks, including leaks caused by a known bug in 3rd party code that you do not have control over (reported as [Library leaks](fundamentals-how-leakcanary-works.md#4-categorizing-leaks)). That can be annoying! LeakCanary now ships with a new dependency, `plumber-android`, which performs hacks at runtime to fix some of these known leaks. This releases has fixes for **11 known leaks**, but this is just the beginning. Contributions welcome! 🙏

Note that since the `leakcanary-android` dependency is usually added as a `debugImplementation` dependency, the `plumber-android` is transitively added only in debug builds, so it will not fix leaks in your release builds. You can add the dependency directly as `implementation` to get these fixes in release builds as well:

```groovy
dependencies {
  implementation 'com.squareup.leakcanary:plumber-android:2.4'
}
```

!!! warning
    While several of these fixes already ship in release builds of Square apps, this is the first official release of `plumber-android`, so you should consider it **experimental**.

### Analyzing leaks from the CLI is easier than ever 🍺

The [Shark CLI](shark.md#shark-cli) can now be installed via [Homebrew](https://brew.sh/)

```
brew install leakcanary-shark
```

You can then look for leaks in apps on any connected device, for example:

```
$ shark-cli --device emulator-5554 --process com.example.app.debug analyze
```

### Support for Android Test Orchestrator 🎼

If you set up LeakCanary to report test failures when detecting leaks in instrumentation tests, it [now works](https://github.com/square/leakcanary/issues/1046) with Android Test Orchestrator as well. No change required, LeakCanary will automatically detect thatAndroid Test Orchestrator is running and hook into it.

### No more `master` branch

The branch name `master` comes from the *master / slave* terminology. We renamed the default branch to `main`, a small step towards making the LeakCanary community a safer space. Here's a good [thread on this topic](https://twitter.com/mislav/status/1270388510684598272).

### Bug fixes and improvements 🐛🔨

* URLs in *Library Leak* descriptions are [now clickable](https://github.com/square/leakcanary/issues/1844)
* Fixed [ordering issues](https://github.com/square/leakcanary/issues/1832) causing improper config with manual setup. A related change is that `AppWatcher.Config.enabled` is now deprecated.
* Fixed possible [OutOfMemoryError failure](https://github.com/square/leakcanary/issues/1798) when computing retained size: we were loading to memory large arrays from the heap dump just to get their size.

For more details, see the [2.4 Milestone](https://github.com/square/leakcanary/milestone/18) and the [full diff](https://github.com/square/leakcanary/compare/v2.3...v2.4).

## Version 2.3 (2020-04-08)

This is a minor release on the feature front, but a large release on the documentation front!

Many thanks to
[@adamfit](https://github.com/adamfit),
[@Amokrane](https://github.com/Amokrane),
[@Armaxis](https://github.com/Armaxis),
[@artnc](https://github.com/artnc),
[@burakeregar](https://github.com/burakeregar),
[@ClaasJG](https://github.com/ClaasJG),
[@clementcontet](https://github.com/clementcontet),
[@ckesc](https://github.com/ckesc),
[@cketti](https://github.com/cketti),
[@fbenbassat](https://github.com/fbenbassat),
[@Guneetgstar](https://github.com/Guneetgstar),
[@Igorxp5](https://github.com/Igorxp5),
[@JLLeitschuh](https://github.com/JLLeitschuh),
[@KidAndroid](https://github.com/KidAndroid),
[@ligi](https://github.com/ligi),
[@mzgreen](https://github.com/mzgreen),
[@pyricau](https://github.com/pyricau),
[@sprintuu](https://github.com/sprintuu),
[@tevjef](https://github.com/tevjef),
[@thrlr123](https://github.com/thrlr123)
for the contributions, bug reports and feature requests.

We [asked for help](https://twitter.com/Piwai/status/1253454280758980609) and immediately started seeing more contributions. Thanks all! Check out the [How to help](how_to_help.md) page.

### LeakCanary will now crash in release builds

Despite the documentation insisting on using `debugImplementation`, we've seen apps [ship LeakCanary](https://twitter.com/Piwai/status/1245524534712602624) in **release builds**. Mistakes happen, so we've made that mistake [harder to miss](https://github.com/square/leakcanary/issues/1804) by making LeakCanary **crash when included in release builds**.

Learn More: [LeakCanary in release builds](recipes.md#leakcanary-in-release-builds).

### Doc site 🛀💥

The doc site content has changed quite a bit! We applied advice from [Google's tech writing guide](https://developers.google.com/tech-writing/). If you've been confused by *Library Leaks* before, check out see the new [Categorizing leaks](fundamentals-how-leakcanary-works.md#4-categorizing-leaks) section. Take a look around, let us know what you think.

### Bug fixes and improvements 😉

* The new [deobfuscation Gradle plugin](recipes.md#using-leakcanary-with-obfuscated-apps) wasn't working [with Gradle 3.6](https://github.com/square/leakcanary/issues/1761), this is now fixed. Also removed the requirement for the plugin to be [applied after AGP](https://github.com/square/leakcanary/pull/1816).
* Fixed 2 crashes ([#1768](https://github.com/square/leakcanary/issues/1768) & [#1769](https://github.com/square/leakcanary/issues/1769)) in the LeakCanary UI found by a sneaky monkey runner 🙈.
* The LeakCanary UI updates [immediately](https://github.com/square/leakcanary/issues/1742) when a heap analysis is added or deleted.
* Fixed a crash when [updating from LeakCanary 2.0](https://github.com/square/leakcanary/pull/1800).
* The *About* section of the LeakCanary now surfaces whether heap dumping is [currently enabled](https://github.com/square/leakcanary/issues/1803).
* Fixed process [not exiting](https://github.com/square/leakcanary/issues/1711) in SharkCLI on Windows.
* Improved [error message](https://github.com/square/leakcanary/pull/1823) when obfuscation mappings appear to be missing.

For more details, see the [2.3 Milestone](https://github.com/square/leakcanary/milestone/17) and the [full diff](https://github.com/square/leakcanary/compare/v2.2...v2.3).

## Version 2.2 (2020-02-05)

We've got some good stuff for the first release of the decade!

Many thanks to
[@AndroidInternal](https://github.com/AndroidInternal),
[@Armaxis](https://github.com/Armaxis),
[@lic2050](https://github.com/lic2050),
[@mzgreen](https://github.com/mzgreen),
[@orenktaboola](https://github.com/orenktaboola),
[@personshelldon](https://github.com/personshelldon),
[@Plastix](https://github.com/Plastix),
[@pyricau](https://github.com/pyricau)
for the contributions, bug reports and feature requests.

### ViewModel leak detection

[Android ViewModels](https://developer.android.com/topic/libraries/architecture/viewmodel) are really cool! Their lifecycle is much nicer than fragments or activities, but sometimes mistakes happen. LeakCanary will now automatically detect ViewModel leaks and report any ViewModel instance retained after its `onCleared()` method was called.

### Android TV

![tv ui](images/android-tv-leaks.png)

LeakCanary is finally coming to big screens near you! Best part - no additional setup is required, just enable it like you would for a [mobile device](getting_started.md). Now whenever there's a leak - you will see a helpful Toast appear with all the details. Make sure to check out our new [Android TV](recipes.md#android-tv) section and chill!

### Java-friendly Config builders

[It was brought to our attention](https://github.com/square/leakcanary/issues/1714) that configuring `LeakCanary` and `AppWatcher` was a miserable experience from Java code. Well, not anymore!

Now you can use `LeakCanary.Config.Builder` and `AppWatcher.Config.Builder` to have idiomatic Java when updating the configurations. For example:

```
LeakCanary.Config config = LeakCanary.getConfig().newBuilder()
  .retainedVisibleThreshold(3)
  .computeRetainedHeapSize(false)
  .build();
LeakCanary.setConfig(config);
```

If you notice any other problems when using LeakCanary from Java, please [file an issue](https://github.com/square/leakcanary/issues/new?assignees=&labels=type%3A+enhancement&template=3-feature.md&title=)! We take Java-interop seriously and will be happy to improve LeakCanary's API!

For more details, see the [2.2 Milestone](https://github.com/square/leakcanary/milestone/16) and the [full diff](https://github.com/square/leakcanary/compare/v2.1...v2.2).

## Version 2.1 (2019-12-31)

A special New Year's Eve release 🥳, the next release will be in another decade 😎!

Many thanks to
[@adamfit](https://github.com/adamfit),
[@alexander-smityuk](https://github.com/alexander-smityuk),
[@Armaxis](https://github.com/Armaxis),
[@BraisGabin](https://github.com/BraisGabin),
[@devism](https://github.com/devism),
[@ditclear](https://github.com/ditclear),
[@jrodbx](https://github.com/jrodbx),
[@jstefanowski](https://github.com/jstefanowski),
[@Maragues](https://github.com/Maragues),
[@mzgreen](https://github.com/mzgreen),
[@pyricau](https://github.com/pyricau)
for the contributions, bug reports and feature requests.

### A Gradle plugin for obfuscated apps

It's fairly common for teams to have a QA build that is tested before making the release build. Usually that build will be obfuscated (via Proguard or R8), but also add LeakCanary to detect leaks during QA. This leads to obfuscated leak traces, which are hard to understand 🤯. Check out our new [Gradle deobfuscation plugin](recipes.md#using-leakcanary-with-obfuscated-apps) and rejoice!

### UI <strike>twix</strike> tweaks

In 2.0 we changed the LeakCanary UI and UX, and built a foundation on which 2.1 extends.

![ui](images/screenshot-2.0.png)

* Since 2.0, Leaks are grouped by their distinct signature. In 2.1 there's a `New` tag that will show until you open up a leak. There's also a `Library Leak` tag for leaks that are known to be caused by a bug in the Android Framework or Google libraries, and the library leak description now shows up in the UI.
* The type of the Java objects (class, instance, array) is now displayed in the LeakTrace, e.g. see `FontsContract class` and `ExampleApplication instance` above.
* The type of the GC root now shows up at the root of the leak trace. Makes sense!
* The leak result notification has an importance now set to MAX so that it'll show up right in your face. If you turn it off, the canary will haunt you in your dreams 🐤👻. To save your sanity and your device battery, automatic heap dumps now won't happen more often than once per minute.
* The resource id name for `View` instances is now displayed in the leak trace. You shouldn't look at the [implementation](https://github.com/square/leakcanary/pull/1663).

```
├─ android.widget.TextView instance
│    View.mID = R.id.helper_text
```

### Documentation goodies

* The [Fundamentals](fundamentals.md) page was entirely rewritten, split into 3 pages and moved to its own tab. Please read it and provide feedback!
* At Square, we have been uploading leaks to Bugsnag for 3 years now, so that no leak ever gets missed. Follow [this recipe](uploading.md)!
* Did you know you can [run LeakCanary in a JVM](recipes.md#detecting-leaks-in-jvm-applications)?

### API <strike>breaking</strike> bettering changes

* The APIs of the `Leak` and `LeakTrace` classes have significantly changed, e.g. all `LeakTrace` instances with an identical signature are grouped under the same Leak object. Despite these breaking changes, this release version is a minor update. Oh noes, what about semantic versioning 😱? Ask Don Quixote.
* You can now customize the way LeakCanary finds the leaking objects in the heap dump. For example, here's the configuration SharkCli uses to find leaks in heap dumps of apps that don't even have the LeakCanary dependency:

```kotlin
LeakCanary.config = LeakCanary.config.copy(
    leakingObjectFinder = FilteringLeakingObjectFinder(
        AndroidObjectInspectors.appLeakingObjectFilters
    )
)
```

* LeakCanary automatically disables itself in tests by detecting that the `org.junit.Test` is in the classpath. Unfortunately, some apps ship Junit in their app debug classpath (e.g. when using OkHttp MockWebServer). You can now customize which class is used to detect tests:

```xml
<resources>
  <string name="leak_canary_test_class_name">assertk.Assert</string>
</resources>
```

### Interactive CLI

[Shark CLI](https://github.com/square/leakcanary/releases/download/v2.1/shark-cli-2.1.zip) was rewritten on top of [Clikt](https://github.com/ajalt/clikt):

```bash
$ shark-cli
Usage: shark-cli [OPTIONS] COMMAND [ARGS]...

                 ^`.                 .=""=.
 ^_              \  \               / _  _ \
 \ \             {   \             |  d  b  |
 {  \           /     `~~~--__     \   /\   /
 {   \___----~~'              `~~-_/'-=\/=-'\,
  \                         /// a  `~.      \ \
  / /~~~~-, ,__.    ,      ///  __,,,,)      \ |
  \/      \/    `~~~;   ,---~~-_`/ \        / \/
                   /   /            '.    .'
                  '._.'             _|`~~`|_
                                    /|\  /|\

Options:
  -p, --process NAME              Full or partial name of a process, e.g.
                                  "example" would match "com.example.app"
  -d, --device ID                 device/emulator id
  -m, --obfuscation-mapping PATH  path to obfuscation mapping file
  --verbose / --no-verbose        provide additional details as to what
                                  shark-cli is doing
  -h, --hprof FILE                path to a .hprof file
  --help                          Show this message and exit

Commands:
  interactive   Explore a heap dump.
  analyze       Analyze a heap dump.
  dump-process  Dump the heap and pull the hprof file.
  strip-hprof   Replace all primitive arrays from the provided heap dump with
                arrays of zeroes and generate a new "-stripped.hprof" file.
```

There's a new `interactive` command which enables exploring the heap dump from the command line:

```bash
$ shark-cli -h heapdump.hprof interactive
Enter command [help]:
help

Available commands:
  analyze                   Analyze the heap dump.
  class NAME@ID             Show class with a matching NAME and Object ID.
  instance CLASS_NAME@ID    Show instance with a matching CLASS_NAME and Object
ID.
  array CLASS_NAME@ID       Show array instance with a matching CLASS_NAME and
Object ID.
  ->instance CLASS_NAME@ID  Show path from GC Roots to instance.
  ~>instance CLASS_NAME@ID  Show path from GC Roots to instance, highlighting
suspect references.
  help                      Show this message.
  exit                      Exit this interactive prompt.
```

We're currently exploring the idea of adding [support for SQL queries](https://twitter.com/Piwai/status/1211795647273160704), feedback welcome!

For more details, see the [2.1 Milestone](https://github.com/square/leakcanary/milestone/15) and the [full diff](https://github.com/square/leakcanary/compare/v2.0...v2.1).

## Version 2.0 (2019-11-27)

In the past 7 months, LeakCanary went through 3 alphas and 5 betas, encompassing 23 contributors over 493 commits, 35826 insertions and 10156 deletions.

### Should I upgrade?

**YES!** LeakCanary 2 is so much better, it might make you excited when you see a new memory leak. Follow the [upgrade guide](upgrading-to-leakcanary-2.0.md), you won't regret it!

### So, what's changed since 1.6.3?

**Everything.** The LeakCanary codebase went from **~6000** lines of Java to **~16000** lines of Kotlin, excluding comments & blanks.

!!! question "Isn't Kotlin supposed to drastically reduce the amount of boilerplate code?"
    Absolutely! And it did. But then, we wrote more code.
    LeakCanary used to depend on [HAHA](https://github.com/square/haha), a repackaging of [perflib](https://android.googlesource.com/platform/tools/base/+/2f03004c181baf9d291a9bf992e1b444e83cd82d/perflib/), the heap dump parser used by Android Studio. Unfortunately perflib was slow and used too much memory, so LeakCanary now includes its own heap dump parser: [Shark](shark.md). The extra code comes from Shark, but also from having a lot more automated tests, and an improved UI layer.

One major difference: when the app is in foreground, LeakCanary 2 will not trigger on every retained instance. Instead it will wait until the app goes in background or to reach a threashold of 5 retained instances in foreground. The analysis will then find all the leaks at once, and group identical leaks in the results UI. Please read the [Fundamentals](fundamentals.md) section to learn more!

### Random facts

* You can customize the Leaks launcher icon and label: [learn more here](recipes.md#icon-and-label).
* If you ` press on your main activity launcher icon, you should see a LeakCanary dynamic shortcut. You can then long press that to drop it on your home screen, and the launcher shows that it's the leaks launcher for your app.
* Out of the box, LeakCanary tracks all fragments flavors: AOSP, Support Library and Android X.
* From within the leak screen, you can share a leak to stack overflow. You can also share a heap dump, or import and analyze a heap dump from another device.
* You can run LeakCanary from your computer command line, on any debuggable app even if that app doesn't have LeakCanary: [learn more here](shark.md##shark-cli).
* The new documentation is fully searchable and includes the API documentation. Try the search bar ⤴.
* A large 160Mb heap dump uses 2Gb memory when opening it in Android Studio, but only 40Mb with Shark.

### Changes since 2.0 Beta 5

* Shark CLI supports multiple connected devices [#1642](https://github.com/square/leakcanary/issues/1642)
* Fixed missing sources from Maven Central [#1643](https://github.com/square/leakcanary/issues/1643)
* Updated notification icon to avoid confusion with Twitter DM notifications, and added icons to bottom navigation bar [#1648](https://github.com/square/leakcanary/pull/1648)
* Automatic leak detection for support library fragments [#1611](https://github.com/square/leakcanary/pull/1611)

Many thanks to
[@AndreasBoehm](https://github.com/AndreasBoehm),
[@jrodbx](https://github.com/jrodbx),
[@pyricau](https://github.com/pyricau)
for the contributions, bug reports and feature requests.

For more details, see the [2.0 Milestone](https://github.com/square/leakcanary/milestone/14) and the [full diff](https://github.com/square/leakcanary/compare/v2.0-beta-5...v2.0).

## Version 2.0 Beta 5 (2019-11-25)

* Major bugfix: native gc roots were accidentally ignored in Beta 4, as a result some leaks were not found [#1634](https://github.com/square/leakcanary/issues/1634)
* Fixed Lint warning (`leak_canary_about_message` string triggered *multiple substitutions* warning) [#1630](https://github.com/square/leakcanary/issues/1630)

Many thanks to
[@DanEdgarTarget](https://github.com/DanEdgarTarget),
[@msfjarvis](https://github.com/msfjarvis),
[@PaulWoitaschek](https://github.com/pyricau),
[@pyricau](https://github.com/pyricau),
[@ZacSweers](https://github.com/ZacSweers)
for the contributions, bug reports and feature requests.

For more details, see the [2.0-beta-5 Milestone](https://github.com/square/leakcanary/milestone/13) and the [full diff](https://github.com/square/leakcanary/compare/v2.0-beta-4...v2.0-beta-5).

## Version 2.0 Beta 4 (2019-11-18)

* Improved string rendering for heap analysis results
* UX redesign [#1445](https://github.com/square/leakcanary/issues/1445)
* Support for pattern matching of native reference leaks [#1562](https://github.com/square/leakcanary/issues/1562)
* Added support for deobfuscation using Proguard mapping files in Shark [#1499](https://github.com/square/leakcanary/issues/1499). This isn't directly supported in LeakCanary yet.
* Added support for extracting metadata from the heap dump (see the [recipe](recipes.md#extracting-metadata-from-the-heap-dump)) [#1519](https://github.com/square/leakcanary/issues/1519)
* Improved auto disabling of LeakCanary in Unit and UI tests [#1552](https://github.com/square/leakcanary/issues/1552)
* Several performance improvements when parsing heap dumps
* Fixed several bugs and crashes
* Added new known leak patterns

Many thanks to
[@Armaxis](https://github.com/Armaxis),
[@BraisGabin](https://github.com/BraisGabin),
[@bric3](https://github.com/bric3),
[@elihart](https://github.com/elihart),
[@fernandospr](https://github.com/fernandospr),
[@flickator](https://github.com/flickator),
[@gabrysgab](https://github.com/gabrysgab),
[@JorgeDLS](https://github.com/JorgeDLS),
[@lannyf77](https://github.com/lannyf77),
[@msfjarvis](https://github.com/msfjarvis),
[@mzgreen](https://github.com/mzgreen),
[@ozmium](https://github.com/ozmium),
[@PaulWoitaschek](https://github.com/pyricau),
[@pyricau](https://github.com/pyricau),
[@shelpy](https://github.com/shelpy),
[@vRallev](https://github.com/vRallev),
[@ZacSweers](https://github.com/ZacSweers)
for the contributions, bug reports and feature requests.

For more details, see the [2.0-beta-4 Milestone](https://github.com/square/leakcanary/milestone/12) and the [full diff](https://github.com/square/leakcanary/compare/v2.0-beta-3...v2.0-beta-4).

## Version 2.0 Beta 3 (2019-08-22)

* Baseline memory usage for large hprofs divided by 3 and removed memory spikes [#1543](https://github.com/square/leakcanary/pull/1543)
* Fixed crash when LeakCanary is initialized from another process [#1529](https://github.com/square/leakcanary/issues/1529)
* Java local references are deprioritized to look for longer alternative paths [#1525](https://github.com/square/leakcanary/pull/1525)
* Fixed `JavaLocalPattern` not matching on Lollipop [#1524](https://github.com/square/leakcanary/pull/1524)

Many thanks to
[@Armaxis](https://github.com/Armaxis),
[@elihart](https://github.com/elihart),
[@emartynov](https://github.com/emartynov),
[@hmcgreevy-instil](https://github.com/hmcgreevy-instil),
[@pyricau](https://github.com/pyricau)
for the contributions, bug reports and feature requests.

For more details, see the [2.0-beta-3 Milestone](https://github.com/square/leakcanary/milestone/11) and the [full diff](https://github.com/square/leakcanary/compare/v2.0-beta-2...v2.0-beta-3).

## Version 2.0 Beta 2 (2019-08-02)

* Fixed *Leak analysis failed: Object id not found in heap dump.* [#1516](https://github.com/square/leakcanary/issues/1516)
* 10x speed increase of hprof indexing on large heap dumps [#1520](https://github.com/square/leakcanary/pull/1520)

Many thanks to
[@kolphi](https://github.com/kolphi),
[@pyricau](https://github.com/pyricau),
[@ZacSweers](https://github.com/ZacSweers)
for the contributions, bug reports and feature requests.

For more details, see the [2.0-beta-2 Milestone](https://github.com/square/leakcanary/milestone/10) and the [full diff](https://github.com/square/leakcanary/compare/v2.0-beta-1...v2.0-beta-2).

## Version 2.0 Beta 1 (2019-07-30)

* New standalone library! [Shark](shark.md) is the heap analyzer that powers LeakCanary 2, and it can run in any Java VM. It comes with a [CLI](shark.md#shark-cli): you can now run `shark-cli analyze-process com.example.myapp` from your computer.
* New Heap Explorer directly on device! Open a Heap Analysis in LeakCanary, tap the options menu and select "Heap Explorer". This is still experimental and not very user friendly, contributions welcome!
* **Large API rewrite** to improve usability. If you used the alpha with a customized configuration, there are breaking changes. Of note: LeakSentry became [AppWatcher](/leakcanary/api/object-watcher-android-core/object-watcher-android-core/leakcanary/-app-watcher/), RefWatcher became `ObjectWatcher`, AndroidExcludedRefs became [AndroidReferenceMatchers](/leakcanary/api/shark-android/shark-android/shark/-android-reference-matchers/), AnalysisResultListener became `OnHeapAnalyzedListener`, AndroidLeakTraceInspectors became [AndroidObjectInspectors](/leakcanary/api/shark-android/shark-android/shark/-android-object-inspectors/).
* The entire API surface is now documented and the documentation is available on this website: see the **LeakCanary API** tab at the top.
* Removed the **dependency on Android X**. No more configuration issues! [#1462](https://github.com/square/leakcanary/issues/1462)
* Added **Proguard rules** for LeakCanary and ObjectWatcher. [#1500](https://github.com/square/leakcanary/pull/1500)
* Display LeakCanary version in the About screen. [#1448](https://github.com/square/leakcanary/issues/1448)
* Bug fixes, new reference matchers and object inspectors

Many thanks to
[@arctouch-carlosottoboni](https://github.com/arctouch-carlosottoboni),
[@jemaystermind](https://github.com/jemaystermind),
[@kushagrakumar27](https://github.com/kushagrakumar27),
[@pyricau](https://github.com/pyricau),
[@snkashis](https://github.com/snkashis)
for the contributions, bug reports and feature requests.

For more details, see the [2.0-beta-1 Milestone](https://github.com/square/leakcanary/milestone/9) and the [full diff](https://github.com/square/leakcanary/compare/v2.0-alpha-3...v2.0-beta-1).

## Version 2.0 Alpha 3 (2019-07-04)

* [#1401](https://github.com/square/leakcanary/pull/1401) LeakCanary can now import all hprof files created from prior LeakCanary versions.
* [#1414](https://github.com/square/leakcanary/pull/1414) New API: `RefWatcher.retainedInstances` which returns the instances that are currently considered retained.
* [#1419](https://github.com/square/leakcanary/pull/1419) New APIs: `LeakCanary.Config.maxStoredHeapDumps` (default 7) and `LeakCanary.Config.requestWriteExternalStoragePermission` (default false). LeakCanary won't ask for the external storage permission anymore by default.
* [#1338](https://github.com/square/leakcanary/issues/1338) API change: `LeakCanary.Config.exclusionsFactory` replaced with `LeakCanary.Config.knownReferences` (simpler use), `LeakCanary.Config.leakInspectors` and `LeakCanary.Config.labelers` merged into `LeakCanary.Config.leakTraceInspectors` which provides access to the entire leak trace as well as a new graph oriented API that replaces the low level hprof parser API.
* [#1382](https://github.com/square/leakcanary/issues/1382) LeakCanary now disables automatic heap dumping when running in AndroidX UI tests.
* [#1424](https://github.com/square/leakcanary/pull/1424) API rename: `RefWatcher.hasRetainedReferences` => `RefWatcher.hasRetainedInstances`, `RefWatcher.retainedReferenceCount` => `RefWatcher.retainedInstanceCount`, `RefWatcher.hasWatchedReferences` => `RefWatcher.hasWatchedInstances`, `RefWatcher.removeKeysRetainedBeforeHeapDump` => `RefWatcher.removeInstancesRetainedBeforeHeapDump`, `RefWatcher.clearWatchedReferences` => `RefWatcher.clearWatchedInstances`.
* [#1432](https://github.com/square/leakcanary/pull/1432) [#1438](https://github.com/square/leakcanary/pull/1438) [#1440](https://github.com/square/leakcanary/pull/1440) New "won't fix" leaks and leak trace inspectors
* [#1374](https://github.com/square/leakcanary/issues/1374) [#1364](https://github.com/square/leakcanary/issues/1364) [#1366](https://github.com/square/leakcanary/issues/1366) [#1417](https://github.com/square/leakcanary/issues/1417) [#1399](https://github.com/square/leakcanary/issues/#1399) [#1416](https://github.com/square/leakcanary/issues/1416) [#1407](https://github.com/square/leakcanary/issues/1407) [#1427](https://github.com/square/leakcanary/issues/1427) [#1385](https://github.com/square/leakcanary/issues/1385) Bug and crash fixes

Many thanks to
[@1step2hell](https://github.com/1step2hell),
[@afollestad](https://github.com/afollestad),
[@ansman](https://github.com/ansman),
[@bjdodson](https://github.com/bjdodson),
[@BraisGabin](https://github.com/BraisGabin),
[@EBfVince](https://github.com/EBfVince),
[@jaredsburrows](https://github.com/jaredsburrows),
[@pforhan](https://github.com/pforhan),
[@pyricau](https://github.com/pyricau),
[@tellypresence](https://github.com/tellypresence),
[@wiyarmir](https://github.com/wiyarmir)
for the contributions, bug reports and feature requests.

For more details, see the [2.0-alpha-3 Milestone](https://github.com/square/leakcanary/milestone/8) and the [full diff](https://github.com/square/leakcanary/compare/v2.0-alpha-2...v2.0-alpha-3).

## Version 2.0 Alpha 2 (2019-05-21)

* [#1040](https://github.com/square/leakcanary/pull/1040) Import and analyze hprof files from other devices
* [#1344](https://github.com/square/leakcanary/pull/1344) Computing retained size
* [#1325](https://github.com/square/leakcanary/pull/1325) New notification showing current count of retained instances
* [#1079](https://github.com/square/leakcanary/pull/1079) "Excluded" leaks have been renamed to "Won't fix" leaks to clarify meaning.
* [#1328](https://github.com/square/leakcanary/pull/1328) New leaks are called out in the UI.
* [#1327](https://github.com/square/leakcanary/pull/1327) LeakSentry can be enabled / disabled and is automatically disabled in non debuggable builds.
* [#1173](https://github.com/square/leakcanary/pull/1173) Experimental: now reporting leaks that only go through weak references (previously reported as "no path to instance")
* [#1339](https://github.com/square/leakcanary/pull/1339) Readded support for Thread name based exclusions
* [#1312](https://github.com/square/leakcanary/pull/1312) Fixed bug causing LeakCanary to stop detecting leaks after the app is killed.
* [#1310](https://github.com/square/leakcanary/pull/1310) [#1313](https://github.com/square/leakcanary/pull/1313) [#1314](https://github.com/square/leakcanary/pull/1314) [#1340](https://github.com/square/leakcanary/pull/1340) [#1337](https://github.com/square/leakcanary/pull/1337) Many API changes
* [#1296](https://github.com/square/leakcanary/pull/1296) [#1293](https://github.com/square/leakcanary/pull/1293) [#1306](https://github.com/square/leakcanary/pull/1306) [#1336](https://github.com/square/leakcanary/pull/1336) Fixed several crashes.

Many thanks to
[@forrestbice](https://github.com/forrestbice),
[@Foso](https://github.com/Foso),
[@Goddchen](https://github.com/Goddchen),
[@marcosholgado](https://github.com/marcosholgado),
[@orionlee](https://github.com/orionlee),
[@pyricau](https://github.com/pyricau),
[@satoshun](https://github.com/satoshun),
[@ZacSweers](https://github.com/ZacSweers)
for the contributions!

For more details, see the [2.0-alpha-2 Milestone](https://github.com/square/leakcanary/milestone/7) and the [full diff](https://github.com/square/leakcanary/compare/v2.0-alpha-1...v2.0-alpha-2).

## Version 2.0 Alpha 1 (2019-04-23)

![logo](images/logo-2.0-200px.png)

* New [logo](https://github.com/square/leakcanary/wiki/FAQ#who-made-the-logo), thanks [@flickator](https://github.com/flickator)!
* Entirely rewritten to **100% Kotlin**
* Multiple leaks detected in one analysis
    * The heap is dumped when the app goes in the background, or when a minimum of 5 leaks is reached in the foreground.
* Leak grouping
    * Leaks that share similar causes are grouped in the UI.
    * New screens to see the list of groups and each group.
    * Improved leaktrace strings to highlight leak causes.
    * Leaks can be shared to Stack Overflow
* New library: **LeakSentry**.
    * Detects when objects are leaking and triggers LeakCanary
    * Can be used independently in production, for instance to report the number of leaking instances on an OutOfMemoryError crash.
* New heap parser
    * Uses **90% less memory and 6 times** faster than the prior heap parser.
    * Runs in the same process as the app on a low priority thread.
    * No more dependency on Perflib and TroveJ. New dependency on Okio.
    * The old parser is still available as `leakcanary-android-perflib` but will be removed after alpha.
* Labelers can add any string content to leak elements
* 0 code setup, just add the one debug dependency.
* Simpler configuration options
* Updated from support library to Android X

Many thanks to
[@BraisGabin](https://github.com/BraisGabin),
[@colinmarsch](https://github.com/colinmarsch),
[@jrodbx](https://github.com/jrodbx),
[@flickator](https://github.com/flickator),
[@JakeWharton](https://github.com/JakeWharton),
[@pyricau](https://github.com/pyricau),
[@WhatsEmo](https://github.com/WhatsEmo)
for the contributions!

For more details, see the [2.0-alpha-1 Milestone](https://github.com/square/leakcanary/milestone/6) and the [full diff](https://github.com/square/leakcanary/compare/v1.6.3...v2.0-alpha-1).

## Version 1.6.3 (2019-01-10)

* [#1163](https://github.com/square/leakcanary/issues/1163) Fixed leaks being incorrectly classified as "no leak" due to missed GC Roots.
* [#1153](https://github.com/square/leakcanary/issues/1153) `LeakCanary.isInAnalyzerProcess` now correctly returns true in the analyzer process prior to any first leak (could be triggered by starting the leak result activity).
* [#1158](https://github.com/square/leakcanary/issues/1158) Stopped enabling DisplayLeakActivity when not using DisplayLeakService.
* [#1135](https://github.com/square/leakcanary/issues/1135) Fixed IndexOutOfBoundsException for leak traces of size 1.
* [#1163](https://github.com/square/leakcanary/issues/1163) Keep "no leak" heap dumps.

Many thanks to
[@KMaragh](https://github.com/KMaragh),
[@pyricau](https://github.com/pyricau),
[@SebRut](https://github.com/SebRut)
for the code contributions!

For more details, see the [1.6.3 Milestone](https://github.com/square/leakcanary/milestone/5) and the [full diff](https://github.com/square/leakcanary/compare/v1.6.2...v1.6.3).


## Version 1.6.2 (2018-10-16)

* [#1067](https://github.com/square/leakcanary/issues/1067) Fixed TransactionTooLargeException crash (leak analysis would never complete).
* [#1061](https://github.com/square/leakcanary/pull/1061) Detection of Fragment view leaks after Fragment#onDestroyView().
* [#1076](https://github.com/square/leakcanary/pull/1076) Added the FOREGROUND_SERVICE permission for Android P.
* [#1062](https://github.com/square/leakcanary/issues/1062) The LeakCanary toast now always shows correctly. It doesn't show if there is no activity in foreground.
* [#1115](https://github.com/square/leakcanary/issues/1115) Reenabled the DisplayLeakActivity icon on fresh installs.
* [#1100](https://github.com/square/leakcanary/pull/1100) Added nullability annotations to improve Kotlin support.
* Updates to excluded leaks ([commits](https://github.com/square/leakcanary/commits/v1.6.2/leakcanary-android/src/main/java/com/squareup/leakcanary/AndroidExcludedRefs.java)).
* Updates to reachability inspectors ([commits](https://github.com/square/leakcanary/commits/v1.6.2/leakcanary-android/src/main/java/com/squareup/leakcanary/AndroidReachabilityInspectors.java)).

Many thanks to
[@fractalwrench](https://github.com/fractalwrench),
[@ZacSweers](https://github.com/ZacSweers),
[@Goddchen](https://github.com/Goddchen),
[@igokoro](https://github.com/igokoro),
[@IlyaGulya](https://github.com/IlyaGulya),
[@JakeWharton](https://github.com/JakeWharton),
[@javmarina](https://github.com/javmarina),
[@jokermonn](https://github.com/jokermonn),
[@jrodbx](https://github.com/jrodbx),
[@Parseus](https://github.com/Parseus),
[@pyricau](https://github.com/pyricau),
[@scottkennedy](https://github.com/scottkennedy)
for the code contributions!

### Public API changes

* Subclasses of `AbstractAnalysisResultService` should now override `onHeapAnalyzed(@NonNull AnalyzedHeap analyzedHeap)` instead of `onHeapAnalyzed(@NonNull HeapDump heapDump, @NonNull AnalysisResult result)`

For more details, see the [1.6.2 Milestone](https://github.com/square/leakcanary/milestone/4) and the [full diff](https://github.com/square/leakcanary/compare/v1.6.1...v1.6.2).

## Version 1.6.1 (2018-06-21)

* [#727](https://github.com/square/leakcanary/issues/727) Improved leak analysis: LeakCanary now identifies and highlights the potential causes of the leak.
* [#1011](https://github.com/square/leakcanary/issues/1011) We noticed that computing the retained heap size could take a long time, so it's now optional and off by default.
* [#633](https://github.com/square/leakcanary/pull/633) Support for detecting leaks in instrumentation tests ([see the wiki](https://github.com/square/leakcanary/wiki/Customizing-LeakCanary#running-leakcanary-in-instrumentation-tests)).
* [#985](https://github.com/square/leakcanary/pull/985) Ability to convert leak traces into stack traces for easy remote reporting ([see the wiki](uploading.md)).
* [#983](https://github.com/square/leakcanary/issues/983) Support for watching destroyed Fragments.
* [#846](https://github.com/square/leakcanary/issues/846) LeakCanary now uses foreground services and displays a notification when the analysis is in progress. This also fixes crashes when analyzing in background on O+.
* The LeakCanary icon (to start to DisplayLeakActivity) is now hidden by default, and only enabled after the first leak is found.
* [#775](https://github.com/square/leakcanary/issues/775) Fixed crash when sharing heap dumps on O+ and added a dependency to the support-core-utils library.
* [#930](https://github.com/square/leakcanary/pull/930) DisplayLeakActivity has a responsive icon.
* [#685](https://github.com/square/leakcanary/issues/685) Stopped doing IO on main thread in DisplayLeakActivity (fixes StrictMode errors).
* [#999](https://github.com/square/leakcanary/pull/999) Updated HAHA to 2.0.4, which uses Trove4j as an external dependency (from jcenter) instead of rebundling it. This is to clarify licences (Apache v2 vs LGPL 2.1).
* Several bug and crash fixes.

Many thanks to [@AdityaAnand1](https://github.com/AdityaAnand1), [@alhah](https://github.com/alhah), [@christxph](https://github.com/christxph), [@csoon03](https://github.com/csoon03), [@daqi](https://github.com/daqi), [@JakeWharton](https://github.com/JakeWharton), [@jankovd](https://github.com/jankovd), [@jrodbx](https://github.com/jrodbx), [@kurtisnelson](https://github.com/kurtisnelson), [@NightlyNexus](https://github.com/NightlyNexus), [@pyricau](https://github.com/pyricau), [@SalvatoreT](https://github.com/SalvatoreT), [@shmuelr](https://github.com/shmuelr), [@tokou](https://github.com/tokou), [@xueqiushi](https://github.com/xueqiushi)
 for the code contributions!

Note: we made a 1.6 release but quickly followed up with 1.6.1 due to [#1058](https://github.com/square/leakcanary/issues/1058).

### Public API changes

* The installed ref watcher singleton is now available via `LeakCanary.installedRefWatcher()`
* `AnalysisResult.leakTraceAsFakeException()` returns an exception that can be used to report and group leak traces to a tool like Bugsnag or Crashlytics.
* New `InstrumentationLeakDetector` and `FailTestOnLeakRunListener` APIs for detecting leaks in instrumentation tests.
* New `Reachability.Inspector` and `RefWatcherBuilder.stethoscopeClasses()` API to establish reachability and help identify leak causes.
* Watching activities can be disabled with `AndroidRefWatcherBuilder.watchActivities(false)`, watching fragments can be disabled with `AndroidRefWatcherBuilder.watchFragments(false)`
* `LeakCanary.setDisplayLeakActivityDirectoryProvider()` is deprecated and replaced with `LeakCanary.setLeakDirectoryProvider()`
* New `RefWatcherBuilder.computeRetainedHeapSize()` API to enable the computing of the retained heap size (off by default).

For more details, see the [1.6.1 Milestone](https://github.com/square/leakcanary/milestone/3) and the [full diff](https://github.com/square/leakcanary/compare/v1.5.4...v1.6.1).

## Version 1.5.4 *(2017-09-22)*

* Restore Java 7 compatibility in leakcanary-watcher

## Version 1.5.3 *(2017-09-17)*

* Fix broken 1.5.2 [build](https://github.com/square/leakcanary/issues/815)
* Convert leakcanary-watcher from Android library to Java library
* Disable finish animations in RequestStoragePermissionActivity
* Corrected README sample for Robolectric tests

For more details, see the [full diff](https://github.com/square/leakcanary/compare/v1.5.2...v1.5.3).

## Version 1.5.2 *(2017-08-09)*

* New excluded leaks
* Move Leakcanary UI into leak analyzer process
* Ignore computing retained sizes for bitmaps on O+
* Add notification channel for persistent messages on O+
* Exclude permission activity from recents menu
* Updated README and sample for handling Robolectric tests

For more details, see the [full diff](https://github.com/square/leakcanary/compare/v1.5.1...v1.5.2).

## Version 1.5.1 *(2017-04-25)*

* New excluded leaks
* Fix java.util.MissingFormatArgumentException in DisplayLeakService
* Separate task affinities for different apps
* Bump minSdk to 14
* Fix HahaHelper for O Preview

For more details, see the [full diff](https://github.com/square/leakcanary/compare/v1.5...v1.5.1).

## Version 1.5 *(2016-09-28)*

* New excluded leaks
* Added `LeakCanary.isInAnalyzerProcess()` to the no-op jar
* Fixed several file access issues:
    * No more cleanup on startup, we rotate the heap dump files on every new heap dump.
    * LeakCanary now falls back to the app directory until it can write to the external storage.
* Leak notifications now each use a distinct notification instead of erasing each other.
* If LeakCanary can't perform a heap dump for any reason (e.g. analysis in progress, debugger attached), it retries later with an exponential backoff.
* Added confirmation dialog when user deletes all leaks.
* Replace the two LeakCanary configuration methods with a builder that provides more flexibility, see `LeakCanary.refWatcher()`.

For more details, see the [full diff](https://github.com/square/leakcanary/compare/v1.4...v1.5).

### Public API changes

* New `HeapAnalyzer.findTrackedReferences()` method for headless analysis when you have no context on what leaked.
* Added `LeakCanary.isInAnalyzerProcess()` to the no-op jar
* Added `LeakCanary.refWatcher()` which returns an `AndroidRefWatcherBuilder` that extends `RefWatcherBuilder` and lets you fully customize the `RefWatcher` instance.
* Removed `LeakCanary.install(Application, Class)` and `LeakCanary.androidWatcher(Context, HeapDump.Listener, ExcludedRefs)`.
* Removed `R.integer.leak_canary_max_stored_leaks` and `R.integer.leak_canary_watch_delay_millis`, those can now be set via `LeakCanary.refWatcher()`.
* Updated the `LeakDirectoryProvider` API to centralize all file related responsibilities.
* `RefWatcher` is now constructed with a `WatchExecutor` which executes a `Retryable`, instead of an `Executor` that executes a `Runnable`.
* `HeapDumper.NO_DUMP` was renamed `HeapDumper.RETRY_LATER`

## Version 1.4 *(2016-09-11)*

* Fix false negative where GC root is of type android.os.Binder [#482](https://github.com/square/leakcanary/issues/482)
* Update HAHA to 2.0.3; clear compiler warnings [#563](https://github.com/square/leakcanary/issues/563)
* Correct some mistakes in German translation [#516](https://github.com/square/leakcanary/pull/516)
* Don't loop when storage permission denied [#422](https://github.com/square/leakcanary/issues/422)
* Remove old references to "__" prefixed resources [#477](https://github.com/square/leakcanary/pull/477)
* Fix permission crash for DisplayLeakActivity on M [#382](https://github.com/square/leakcanary/issues/382)
* Fix NPE when thread name not found in heap dump [#417](https://github.com/square/leakcanary/issues/417)
* Add version info to stacktrace [#473](https://github.com/square/leakcanary/issues/473)

## Version 1.4-beta2 *(2016-03-23)*

* Add reason for ignoring to analysis result [#365](https://github.com/square/leakcanary/issues/365).
* Lower memory usage when parsing heap dumps on M [#223](https://github.com/square/leakcanary/issues/223).
* Fix NPE in LeakCanaryInternals.isInServiceProcess() [#449](https://github.com/square/leakcanary/issues/449).
* New ignored Android SDK leaks [#297](https://github.com/square/leakcanary/issues/297),[#322](https://github.com/square/leakcanary/issues/322).
* Use leakcanary-android-no-op in test builds [#143](https://github.com/square/leakcanary/issues/143).
* Fixes to allow LeakCanary to work with ProGuard [#398](https://github.com/square/leakcanary/pull/398).
* Optimize png assets [#406](https://github.com/square/leakcanary/pull/406).
* Fix delete button not working on error views [#408](https://github.com/square/leakcanary/pull/408).
* Add German translation [#437](https://github.com/square/leakcanary/pull/437).

## Version 1.4-beta1 *(2016-01-08)*

* Switched to [HAHA 2.0.2](https://github.com/square/haha/blob/master/CHANGELOG.md#version-202-2015-07-20) with uses Perflib instead of MAT under the hood [#219](https://github.com/square/leakcanary/pull/219). This fixes crashes and improves speed a lot.
* We can now parse Android M heap dumps [#267](https://github.com/square/leakcanary/issues/267), although there are still memory issues (see [#223](https://github.com/square/leakcanary/issues/223)).
* Excluded leaks are now reported as well and available in the display leak activity.
* Added ProGuard configuration for [#132](https://github.com/square/leakcanary/issues/132).
* Many new ignored Android SDK leaks.
* Added excluded leaks to text report [#119](https://github.com/square/leakcanary/issues/119).
* Added LeakCanary SHA to text report [#120](https://github.com/square/leakcanary/issues/120).
* Added CanaryLog API to replace the logger: [#201](https://github.com/square/leakcanary/issues/201).
* Renamed all resources to begin with `leak_canary_` instead of `__leak_canary`[#161](https://github.com/square/leakcanary/pull/161)
* No crash when heap dump fails [#226](https://github.com/square/leakcanary/issues/226).
* Add retained size to leak reports [#162](https://github.com/square/leakcanary/issues/162).

### Public API changes

* AnalysisResult.failure is now a `Throwable` instead of an `Exception`. Main goal is to catch and correctly report OOMs while parsing.
* Added ARRAY_ENTRY to LeakTraceElement.Type for references through array entries.
* Renamed `ExcludedRefs` fields.
* Each `ExcludedRef` entry can now be ignored entirely or "kept only if no other path".
* Added support for ignoring all fields (static and non static) for a given class.

## Version 1.3.1 *(2015-05-16)*

* Heap dumps and analysis results are now saved on the sd card: [#21](https://github.com/square/leakcanary/issues/21).
* `ExcludedRef` and `AndroidExcludedRefs` are customizable: [#12](https://github.com/square/leakcanary/issues/12) [#73](https://github.com/square/leakcanary/issues/73).
* 7 new ignored Android SDK leaks: [#1](https://github.com/square/leakcanary/issues/1) [#4](https://github.com/square/leakcanary/issues/4) [#32](https://github.com/square/leakcanary/issues/32) [#89](https://github.com/square/leakcanary/pull/89) [#82](https://github.com/square/leakcanary/pull/82) [#97](https://github.com/square/leakcanary/pull/97).
* Fixed 3 crashes in LeakCanary: [#37](https://github.com/square/leakcanary/issues/37) [#46](https://github.com/square/leakcanary/issues/46) [#66](https://github.com/square/leakcanary/issues/66).
* Fixed StrictMode thread policy violations: [#15](https://github.com/square/leakcanary/issues/15).
* Updated `minSdkVersion` from `9` to `8`: [#57](https://github.com/square/leakcanary/issues/57).
* Added LeakCanary version name to `LeakCanary.leakInfo()`: [#49](https://github.com/square/leakcanary/issues/49).
* `leakcanary-android-no-op` is lighter, it does not depend on `leakcanary-watcher` anymore, only 2 classes now: [#74](https://github.com/square/leakcanary/issues/74).
* Adding field state details to the text leak trace.
* A Toast is displayed while the heap dump is in progress to warn that the UI will freeze: [#20](https://github.com/square/leakcanary/issues/49). You can customize the toast by providing your own layout named `__leak_canary_heap_dump_toast.xml` (e.g. you could make it an empty layout).
* If the analysis fails, the result and heap dump are kept so that it can be reported to LeakCanary: [#102](https://github.com/square/leakcanary/issues/102).
* Update to HAHA 1.3 to fix a 2 crashes [#3](https://github.com/square/leakcanary/issues/3) [46](https://github.com/square/leakcanary/issues/46)

### Public API changes

* When upgrading from 1.3 to 1.3.1, previously saved heap dumps will not be readable any more, but they won't be removed from the app directory. You should probably uninstall your app.
* Added `android.permission.WRITE_EXTERNAL_STORAGE` to `leakcanary-android` artifact.
* `LeakCanary.androidWatcher()` parameter types have changed (+ExcludedRefs).
* `LeakCanary.leakInfo()` parameter types have changed (+boolean)
* `ExcludedRef` is now serializable and immutable, instances can be created using `ExcludedRef.Builder`.
* `ExcludedRef` is available in `HeapDump`
* `AndroidExcludedRefs` is an enum, you can now pick the leaks you want to ignore in `AndroidExcludedRefs` by creating an `EnumSet` and calling `AndroidExcludedRefs.createBuilder()`.
* `AndroidExcludedRefs.createAppDefaults()` & `AndroidExcludedRefs.createAndroidDefaults()` return a `ExcludedRef.Builder`.
* `ExcludedRef` moved from `leakcanary-analyzer` to `leakcanary-watcher`

## Version 1.3 *(2015-05-08)*

Initial release.

### Dependencies
