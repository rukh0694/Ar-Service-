plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "care.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "care.ar.game"
        minSdk = 30
        targetSdk = 34
        versionCode = 17
        versionName = "2.3.1-m-fix"
        // Both phones (Realme C61, vivo Y03) are arm64. armeabi-v7a kept for older 32-bit userspace builds.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    buildTypes {
        debug { isDebuggable = true }
        release {
            // Unsigned unless you configure signing yourself. NEVER commit keystores or passwords.
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    androidResources { noCompress += listOf("onnx", "png") }
    packaging { resources { excludes += listOf("META-INF/AL2.0", "META-INF/LGPL2.1") } }
}

dependencies {
    implementation(project(":game-core"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    val camerax = "1.3.4"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    // OpenCV official Maven package (ArUco marker detection). Pinned.
    implementation("org.opencv:opencv:4.9.0")
}
