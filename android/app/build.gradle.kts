plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// No dependencies on purpose: plain Activity + JobScheduler + HttpURLConnection are enough.
android {
    namespace = "com.autoscan"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.autoscan"
        minSdk = 26
        targetSdk = 34 // not 35: 35 forces edge-to-edge and the plain-View settings screen would sit under the status bar
        versionCode = 1
        versionName = "0.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
