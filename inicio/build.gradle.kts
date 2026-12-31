plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.20"
}

val build = (System.getenv("VERSION_CODE") ?: "1").toInt()

android {
    namespace = "com.noirplus.inicio"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.noirplus.inicio"
        minSdk = 21
        targetSdk = 30 // el proyector lleva Android 11
        versionCode = build
        versionName = "1.$build"
    }
    // Misma clave que Noir+ (app/noirplus.jks.enc), descifrada al compilar en GitHub
    signingConfigs {
        create("release") {
            storeFile = file("../app/noirplus.jks")
            storePassword = System.getenv("NOIR_KEY_PASSWORD")
            keyAlias = "noirplus"
            keyPassword = System.getenv("NOIR_KEY_PASSWORD")
        }
    }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("release") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false; abortOnError = false }
    buildFeatures { compose = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
}
