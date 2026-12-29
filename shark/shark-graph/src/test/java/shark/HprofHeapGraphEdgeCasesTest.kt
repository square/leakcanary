package shark

import java.io.File
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import shark.GcRoot.StickyClass
import shark.HprofHeapGraph.Companion.openHeapGraph
import shark.HprofRecord.HeapDumpRecord.GcRootRecord
import shark.HprofRecord.HeapDumpRecord.ObjectRecord.ClassDumpRecord
import shark.HprofRecord.HeapDumpRecord.ObjectRecord.InstanceDumpRecord
import shark.HprofRecord.LoadClassRecord
import shark.HprofRecord.StringRecord
import shark.internal.HprofInMemoryIndex

class HprofHeapGraphEdgeCasesTest {

  @get:Rule
  val testFolder = TemporaryFolder()

  private lateinit var hprofFile: File

  @Before
  fun setUp() {
    hprofFile = testFolder.newFile("temp.hprof")
  }

  @Test
  fun `When duplicating LoadClassRecord, HprofHeapGraph selects the class that has a ClassDumpRecord`() {
    val objectClassIds = listOf<Long>(1, 2, 3)
    val loadedClassId = 2L
    HprofWriter.openWriterFor(
      hprofFile = hprofFile,
      hprofHeader = HprofHeader(
        version = HprofVersion.JDK_6,
        identifierByteSize = 8
      )
    ).use { writer ->
      val objectClassNameRecord = StringRecord(1L, "java/lang/Object")
      writer.write(objectClassNameRecord)
      for (classId in objectClassIds) {
        writer.write(
          LoadClassRecord(
            classSerialNumber = 1,
            id = classId,
            stackTraceSerialNumber = 1,
            classNameStringId = objectClassNameRecord.id
          )
        )
        writer.write(GcRootRecord(gcRoot = StickyClass(classId)))
      }
      writer.write(
        ClassDumpRecord(
          id = loadedClassId,
          stackTraceSerialNumber = 1,
          superclassId = 0,
          classLoaderId = 0,
          signersId = 0,
          protectionDomainId = 0,
          instanceSize = 0,
          staticFields = emptyList(),
          fields = emptyList()
        )
      )
    }

    hprofFile.openHeapGraph().use { graph ->
      val objectClass = graph.findClassByName("java.lang.Object")!!
      assertThat(objectClass.objectId).isEqualTo(loadedClassId)
    }
  }

  @Test
  fun `When duplicating LoadClassRecord, HprofInMemoryIndex#indexedClassSequence() contains only the class that has a ClassDumpRecord`() {
    val objectClassIds = listOf<Long>(1, 2, 3)
    val loadedClassId = 2L

    HprofWriter.openWriterFor(
      hprofFile,
      HprofHeader(version = HprofVersion.JDK_6, identifierByteSize = 8)
    ).use { writer ->
      val objectClassNameRecord = StringRecord(1L, "java/lang/Object")
      writer.write(objectClassNameRecord)
      for (classId in objectClassIds) {
        writer.write(
          LoadClassRecord(
            classSerialNumber = 1,
            id = classId,
            stackTraceSerialNumber = 1,
            classNameStringId = objectClassNameRecord.id
          )
        )
        writer.write(GcRootRecord(gcRoot = StickyClass(classId)))
      }
      writer.write(
        ClassDumpRecord(
          id = loadedClassId,
          stackTraceSerialNumber = 1,
          superclassId = 0,
          classLoaderId = 0,
          signersId = 0,
          protectionDomainId = 0,
          instanceSize = 0,
          staticFields = emptyList(),
          fields = emptyList()
        )
      )
    }

    val source = FileSourceProvider(hprofFile)
    val header = source.openStreamingSource().use { HprofHeader.parseHeaderOf(it) }
    val reader = StreamingHprofReader.readerFor(source, header)
    val index = HprofInMemoryIndex.indexHprof(
      reader = reader,
      hprofHeader = header,
      proguardMapping = null,
      indexedGcRootTags = HprofIndex.defaultIndexedGcRootTags()
    )

    val objectClasses = index.indexedClassSequence()
      .filter { (_, indexedClass) ->
        indexedClass.superclassId == ValueHolder.NULL_REFERENCE
      }
      .toList()

    assertThat(objectClasses).hasSize(1)
    assertThat(objectClasses.single().first).isEqualTo(loadedClassId)
  }

  @Test
  fun `When duplicating LoadClassRecord, HprofInMemoryIndex#classId() returns the class that has a ClassDumpRecord`() {
    val objectClassIds = listOf<Long>(1, 2, 3)
    val loadedClassId = 2L

    HprofWriter.openWriterFor(
      hprofFile,
      HprofHeader(version = HprofVersion.JDK_6, identifierByteSize = 8)
    ).use { writer ->
      val objectClassNameRecord = StringRecord(1L, "java/lang/Object")
      writer.write(objectClassNameRecord)
      for (classId in objectClassIds) {
        writer.write(
          LoadClassRecord(
            classSerialNumber = 1,
            id = classId,
            stackTraceSerialNumber = 1,
            classNameStringId = objectClassNameRecord.id
          )
        )
        writer.write(GcRootRecord(gcRoot = StickyClass(classId)))
      }
      writer.write(
        ClassDumpRecord(
          id = loadedClassId,
          stackTraceSerialNumber = 1,
          superclassId = 0,
          classLoaderId = 0,
          signersId = 0,
          protectionDomainId = 0,
          instanceSize = 0,
          staticFields = emptyList(),
          fields = emptyList()
        )
      )
    }

    val source = FileSourceProvider(hprofFile)
    val header = source.openStreamingSource().use { HprofHeader.parseHeaderOf(it) }
    val reader = StreamingHprofReader.readerFor(source, header)
    val index = HprofInMemoryIndex.indexHprof(
      reader = reader,
      hprofHeader = header,
      proguardMapping = null,
      indexedGcRootTags = HprofIndex.defaultIndexedGcRootTags()
    )

    assertThat(index.classId("java.lang.Object")).isEqualTo(loadedClassId)
  }

  @Test
  fun `non system class can be found`() {
    val className = "com.example.SimpleClass"

    HprofWriter.openWriterFor(hprofFile).use { writer ->
      val classNameRecord = StringRecord(1L, className)
      writer.write(classNameRecord)
      writer.writeClass(42, classNameRecord, rootClass = false)
    }

    hprofFile.openHeapGraph().use { graph ->
      assertThat(graph.findClassByName(className)).isNotNull
    }
  }

  @Test
  fun `system class can be found`() {
    val className = "com.example.SimpleClass"

    HprofWriter.openWriterFor(hprofFile).use { writer ->
      val classNameRecord = StringRecord(1L, className)
      writer.write(classNameRecord)
      writer.writeClass(42, classNameRecord, rootClass = true)
    }

    hprofFile.openHeapGraph().use { graph ->
      assertThat(graph.findClassByName(className)).isNotNull
    }
  }

  @Test
  fun `system class prioritized over non system class`() {
    val className = "com.example.SimpleClass"

    HprofWriter.openWriterFor(hprofFile).use { writer ->
      val classNameRecord = StringRecord(1L, className)
      writer.write(classNameRecord)
      writer.writeClass(24, classNameRecord, rootClass = false)
      writer.writeClass(25, classNameRecord, rootClass = false)
      writer.writeClass(42, classNameRecord, rootClass = true)
      writer.writeClass(43, classNameRecord, rootClass = false)
    }

    hprofFile.openHeapGraph().use { graph ->
      val heapClass = graph.findClassByName(className)!!
      assertThat(heapClass.objectId).isEqualTo(42)
    }
  }

  /**
   * An instance entry stores the index of its class rather than its class id, so a class id with no
   * class dump record has no index to store and indexing can't carry on. Failing here rather than
   * silently is deliberate: nothing downstream can read such an instance either, since its fields
   * are laid out by a class that isn't in the heap dump.
   */
  @Test
  fun `instance of a class that has no ClassDumpRecord fails indexing`() {
    val notDumpedClassId = 43L

    HprofWriter.openWriterFor(hprofFile).use { writer ->
      val classNameRecord = StringRecord(1L, "com.example.SimpleClass")
      writer.write(classNameRecord)
      writer.writeClass(42, classNameRecord, rootClass = true)
      writer.write(LoadClassRecord(1, notDumpedClassId, 1, classNameRecord.id))
      writer.write(
        InstanceDumpRecord(
          id = 24L,
          stackTraceSerialNumber = 1,
          classId = notDumpedClassId,
          fieldValues = ByteArray(0)
        )
      )
    }

    assertThatThrownBy { hprofFile.openHeapGraph().use { } }
      .isInstanceOf(IllegalArgumentException::class.java)
      .hasMessageContaining("0x2b")
      .hasMessageContaining("no class dump record")
  }

  @Test
  fun `findClassByName finds deobfuscated class name when proguard mapping is supplied`() {
    val proguardMapping = ProguardMapping().create {
      clazz("com.example.MyClass" to "a.b")
    }
    val bytes = dump {
      instance(clazz("a.b"))
    }

    bytes.openHeapGraph(proguardMapping = proguardMapping).use { graph ->
      val byScan = graph.classes.single { it.name == "com.example.MyClass" }
      assertThat(graph.findClassByName("com.example.MyClass")?.objectId)
        .isEqualTo(byScan.objectId)
    }
  }

  private fun HprofWriter.writeClass(
    classId: Long,
    classNameRecord: StringRecord,
    rootClass: Boolean
  ) {
    val loadClass = LoadClassRecord(1, classId, 1, classNameRecord.id)
    val classDump = ClassDumpRecord(
      id = loadClass.id,
      stackTraceSerialNumber = 1,
      superclassId = 0,
      classLoaderId = 0,
      signersId = 0,
      protectionDomainId = 0,
      instanceSize = 0,
      staticFields = emptyList(),
      fields = emptyList()
    )
    write(loadClass)
    if (rootClass) {
      write(GcRootRecord(gcRoot = StickyClass(classId)))
    }
    write(classDump)
  }
}
