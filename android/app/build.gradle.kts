plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.aitaskwidget"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.aitaskwidget"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "0.13.0"
    }
    val releaseStore = System.getenv("ANDROID_RELEASE_STORE_FILE")
    val releasePassword = System.getenv("ANDROID_RELEASE_KEY_PASSWORD")
    if (!releaseStore.isNullOrBlank() && !releasePassword.isNullOrBlank()) {
        signingConfigs.create("stableRelease") {
            storeFile = file(releaseStore)
            storePassword = releasePassword
            keyAlias = "ai-crew-board"
            keyPassword = releasePassword
            storeType = "PKCS12"
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("stableRelease")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core:1.13.1")
    testImplementation("junit:junit:4.13.2")
}
