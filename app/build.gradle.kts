plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
val phonemizer = providers.gradleProperty("voxPhonemizer").orElse("legacy").get()
require(phonemizer in setOf("legacy", "unam")) { "Unknown phonemizer: $phonemizer" }

val sideBySide = providers.gradleProperty("voxSideBySide").map(String::toBoolean).orElse(false)
val zonosLab = providers.gradleProperty("voxZonosLab").map(String::toBoolean).orElse(false).get()
val assetLab = providers.gradleProperty("voxAssetLab").map(String::toBoolean).orElse(false).get()
require(!zonosLab || phonemizer=="unam") { "The ARM64 laboratory build uses the UNAM runtime" }
require(!assetLab || (phonemizer=="unam" && !zonosLab)) { "The asset laboratory requires the standalone UNAM runtime" }

android {
 sourceSets.named("main") {
  java.srcDir("src/$phonemizer/java")
  assets.srcDir("src/$phonemizer/assets")
  if(zonosLab) {
   assets.srcDir("src/zonos-lab/assets")
   jniLibs.srcDir("src/zonos-lab/jniLibs")
  }
 }
 namespace = "com.voxnatural.app"
 compileSdk = 35
 androidResources { noCompress.addAll(listOf("onnx", "bin")) }
 defaultConfig {
  applicationId = when { assetLab -> "com.voxnatural.app.assetlab"; zonosLab -> "com.voxnatural.app.zonoslab"; sideBySide.get() -> "com.voxnatural.app.integral"; else -> "com.voxnatural.app" }
  manifestPlaceholders["voxLabel"] = when { assetLab || zonosLab -> "VoxNatural AI · Laboratorio"; sideBySide.get() -> "VoxNatural AI Integral"; else -> "VoxNatural AI" }
  minSdk = if(zonosLab) 35 else 26
  targetSdk = 35
  versionCode = 7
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
