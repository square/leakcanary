import java.security.MessageDigest
import java.util.Properties
import javax.inject.Inject

plugins {
  id("com.android.library")
  id("com.vanniktech.maven.publish")
}

dependencies {
  api(projects.leakcanary.leakcanaryCore)
  implementation(projects.shark.sharkLog)
  implementation(libs.kotlin.stdlib)

  // Non-transitive, which the published POM and module metadata carry as exclusions. See the
  // version catalog for what KOOM's POMs would bring.
  implementation(libs.koom.fastDump) { isTransitive = false }
  implementation(libs.koom.monitorBase) { isTransitive = false }
  // libkoom-fast-dump.so links against libkwai-android-base.so.
  runtimeOnly(libs.koom.androidBase) { isTransitive = false }

  androidTestImplementation(libs.androidX.test.runner)
  androidTestImplementation(libs.assertjCore.android)
  androidTestImplementation(projects.shark.sharkAndroid)
}

android {
  compileSdk = libs.versions.androidCompileSdk.get().toInt()

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
  }

  defaultConfig {
    minSdk = libs.versions.androidMinSdk.get().toInt()
    consumerProguardFiles("consumer-proguard-rules.pro")
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }
  testOptions {
    targetSdk = libs.versions.androidCompileSdk.get().toInt()
  }
  namespace = "com.squareup.leakcanary.koom"
  lint {
    checkOnly += "Interoperability"
    disable += "GoogleAppIndexingWarning"
    error += "ObsoleteSdkInt"
  }
}

/**
 * Fails unless the KOOM artifacts this module resolves are the ones
 * koom-verify/verify-koom-fast-dump.sh rebuilt from source and compared with Maven Central. That
 * script records each artifact's SHA-256 in koom-verification.properties, so moving the koom
 * version in gradle/libs.versions.toml without running it fails here, and so does an artifact that
 * changed after it was verified.
 *
 * Runs before every build of this module. It only hashes files, so unlike the script it needs
 * neither the network, the NDK nor JDK 11.
 */
@CacheableTask
abstract class VerifyKoomArtifacts : DefaultTask() {
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.NAME_ONLY)
  abstract val artifacts: ConfigurableFileCollection

  @get:Input
  abstract val koomVersion: Property<String>

  @get:InputFile
  @get:PathSensitive(PathSensitivity.NONE)
  abstract val verification: RegularFileProperty

  @get:OutputFile
  abstract val report: RegularFileProperty

  @TaskAction
  fun verify() {
    if (artifacts.isEmpty) {
      throw GradleException(
        "No KOOM artifact on this module's runtime classpaths. If KOOM was removed, remove " +
          "verifyKoomArtifacts too."
      )
    }
    val verified = Properties()
    verification.get().asFile.inputStream().use { verified.load(it) }
    val verifiedVersion = verified.getProperty("version")
    val lines = artifacts.files.sortedBy { it.name }.map { aar ->
      val actual = MessageDigest.getInstance("SHA-256").digest(aar.readBytes())
        .joinToString("") { "%02x".format(it) }
      val expected = verified.getProperty(aar.name)
      if (expected == null) {
        val fix = if (verifiedVersion == koomVersion.get()) {
          "koom-verify/verify-koom-fast-dump.sh doesn't cover it: add it to ARTIFACTS there, " +
            "then run ${KoomVerifyScript.command(koomVersion.get())}"
        } else {
          "Run ${KoomVerifyScript.command(koomVersion.get())}"
        }
        throw GradleException(
          "${aar.name} hasn't been verified against its source: koom-verification.properties " +
            "covers KOOM $verifiedVersion. $fix, which rebuilds KOOM from source, checks the " +
            "rebuild matches Maven Central byte for byte, and updates that file."
        )
      }
      if (expected != actual) {
        throw GradleException(
          "${aar.name} has SHA-256 $actual, but koom-verify/verify-koom-fast-dump.sh verified " +
            "the one with SHA-256 $expected. This build resolved a different artifact from the " +
            "one rebuilt from source. Find out where it came from before going further."
        )
      }
      "${aar.name} $actual"
    }
    report.get().asFile.writeText(lines.joinToString(separator = "\n", postfix = "\n"))
  }
}

/**
 * Runs koom-verify/verify-koom-fast-dump.sh, which rebuilds KOOM from source and checks that the
 * Maven Central artifacts are byte for byte that rebuild, then fails unless the verification file
 * it writes is the committed koom-verification.properties.
 *
 * Takes several minutes and needs the network, JDK 11 (`KOOM_JAVA_HOME`, or found with
 * `/usr/libexec/java_home` on macOS) and the NDK KOOM was built with, so it isn't part of `build`.
 * CI runs it on macOS on every pull request and before publishing, see
 * .github/workflows/koom-verify.yml. Its result is cached on its inputs: the script, the KOOM
 * version and the committed file.
 */
@CacheableTask
abstract class VerifyKoomSource @Inject constructor(
  private val execOperations: ExecOperations
) : DefaultTask() {
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val scripts: ConfigurableFileCollection

  @get:Internal
  abstract val script: RegularFileProperty

  @get:Input
  abstract val koomVersion: Property<String>

  @get:InputFile
  @get:PathSensitive(PathSensitivity.NONE)
  abstract val verification: RegularFileProperty

  @get:OutputFile
  abstract val rebuiltVerification: RegularFileProperty

  @TaskAction
  fun verify() {
    val rebuilt = rebuiltVerification.get().asFile
    rebuilt.delete()
    rebuilt.parentFile.mkdirs()
    execOperations.exec {
      commandLine(script.get().asFile.absolutePath, koomVersion.get(), rebuilt.absolutePath)
    }
    val committed = verification.get().asFile
    if (rebuilt.readText() != committed.readText()) {
      throw GradleException(
        "KOOM ${koomVersion.get()} rebuilt from source and matches Maven Central, but " +
          "koom-verification.properties doesn't say so. Run " +
          "${KoomVerifyScript.command(koomVersion.get())} and commit the file it writes. What " +
          "the rebuild wrote is in $rebuilt."
      )
    }
  }
}

object KoomVerifyScript {
  fun command(koomVersion: String) =
    "leakcanary/leakcanary-android-koom/koom-verify/verify-koom-fast-dump.sh $koomVersion " +
      "leakcanary/leakcanary-android-koom/koom-verification.properties"
}

val koomVerification = layout.projectDirectory.file("koom-verification.properties")

val verifyKoomArtifacts = tasks.register<VerifyKoomArtifacts>("verifyKoomArtifacts") {
  koomVersion = libs.versions.koom
  verification = koomVerification
  report = layout.buildDirectory.file("koom-verification/artifacts.txt")
}

// The KOOM artifacts each variant packages, read from its runtime classpath rather than listed
// here, so a KOOM artifact added to dependencies {} can't skip the check.
androidComponents {
  onVariants(selector().all()) { variant ->
    val koomArtifacts = variant.runtimeConfiguration.incoming.artifactView {
      attributes { attribute(Attribute.of("artifactType", String::class.java), "aar") }
      componentFilter { it is ModuleComponentIdentifier && it.group == "com.kuaishou.koom" }
    }.files
    verifyKoomArtifacts.configure { artifacts.from(koomArtifacts) }
  }
}

tasks.named("preBuild") {
  dependsOn(verifyKoomArtifacts)
}

tasks.register<VerifyKoomSource>("verifyKoomSource") {
  val scriptDir = layout.projectDirectory.dir("koom-verify")
  scripts.from(scriptDir.asFileTree.matching { exclude("tests/**", "**/__pycache__/**") })
  script = scriptDir.file("verify-koom-fast-dump.sh")
  koomVersion = libs.versions.koom
  verification = koomVerification
  rebuiltVerification = layout.buildDirectory.file("koom-verification/rebuilt.properties")
}

