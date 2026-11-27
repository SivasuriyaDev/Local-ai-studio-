plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.devx.videostudio"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.devx.videostudio"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation("androidx.media3:media3-transformer:1.5.0")
    implementation("androidx.media3:media3-exoplayer:1.5.0")
    implementation("androidx.compose.material3:material3:1.3.1")
}
