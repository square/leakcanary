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
