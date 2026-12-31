plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val buildNumber = (System.getenv("VERSION_CODE") ?: "1").toInt()

android {
    namespace = "com.noirplus.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.noirplus.tv"
        minSdk = 21
        targetSdk = 35
        versionCode = buildNumber
        // Versión a la vista desde la compilación 105. El "patch" pasa a "minor" al llegar a 100:
        // 2.0.99 -> 2.1.0 -> ... -> 2.1.99 -> 2.2.0. El número interno sigue siendo versionCode.
        versionName = (buildNumber - 105).coerceAtLeast(0).let { "2.${it / 100}.${it % 100}" }
    }

    // Firma: SOLO con la clave nueva (app/noirplus.jks.enc, descifrada por GitHub Actions con el secreto
    // NOIR_KEY_PASSWORD). La clave antigua (legacy.jks) y su contraseña se retiraron del repositorio por
    // seguridad. Requiere tener configurado el secreto NOIR_KEY_PASSWORD; si falta, la compilación falla a propósito.
    val newKey = file("noirplus.jks")
    val newPass = System.getenv("NOIR_KEY_PASSWORD")
    signingConfigs {
        create("release") {
            storeFile = newKey
            storePassword = newPass
            keyAlias = "noirplus"
            keyPassword = newPass
        }
    }

    buildTypes {
        release {
            // R8/ofuscación: desactivado por ahora. Se puede activar más adelante tras probarlo
            // en un aparato (si las reglas de proguard no están completas, R8 puede romper la app).
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    // 2024.12.01 (foundation 1.7.6): corrige el crash de focusRestorer + listas Lazy
    // ("Release should only be called once") al cambiar el elemento enfocado de una lista.
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")

    implementation("androidx.media3:media3-exoplayer:1.5.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.0")
    implementation("androidx.media3:media3-ui:1.5.0")
    // Descodificador propio (FFmpeg) de Dolby Digital, Dolby Digital+, DTS y TrueHD, para aparatos que no lo traen
    // (p. ej. el proyector). Su versión tiene que ir a la par con la de media3. Licencia GPL-3.0.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.google.zxing:core:3.5.3")
}
