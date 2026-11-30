plugins { id("com.android.application") version "8.7.3" }

android {
    namespace = "com.voxnatural.lab.qwen"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.voxnatural.lab.qwen"
        minSdk = 35
        targetSdk = 35
        ndk { abiFilters += "arm64-v8a" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
