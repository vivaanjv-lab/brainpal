plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "dev.brainpal.lite"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.brainpal.lite"
        minSdk = 26
        targetSdk = 35
        versionCode = 13
        versionName = "0.5.4-lock"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    lint { abortOnError = false }
}
dependencies {
    testImplementation("junit:junit:4.13.2")
}
