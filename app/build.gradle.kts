plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
val phonemizer = providers.gradleProperty("voxPhonemizer").orElse("legacy").get()
require(phonemizer in setOf("legacy", "unam")) { "Unknown phonemizer: $phonemizer" }

val sideBySide = providers.gradleProperty("voxSideBySide").map(String::toBoolean).orElse(false)

android {
 sourceSets.named("main") {
  java.srcDir("src/$phonemizer/java")
  assets.srcDir("src/$phonemizer/assets")
 }
 namespace = "com.voxnatural.app"
 compileSdk = 35
 androidResources { noCompress.addAll(listOf("onnx", "bin")) }
 defaultConfig {
  applicationId = if (sideBySide.get()) "com.voxnatural.app.beta4editorial" else "com.voxnatural.app"
  manifestPlaceholders["voxLabel"] = if (sideBySide.get()) "VoxNatural AI Editorial" else "VoxNatural AI"
  minSdk = 26
  targetSdk = 35
  versionCode = 6
  versionName = "3.0-beta4"
  testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  ndk { abiFilters += "arm64-v8a" }
 }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation(files("libs/sherpa.aar")); implementation("com.tom-roush:pdfbox-android:2.0.27.0") }

dependencies {
 implementation("androidx.core:core:1.15.0")
 testImplementation("junit:junit:4.13.2")
 androidTestImplementation("androidx.test:runner:1.6.2")
}
