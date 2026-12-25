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
        versionCode = 22
        versionName = "2.8.0-r"
        // Milestone P: arm64-only. Realme C61 and vivo Y03 are arm64; dropping armeabi-v7a halves native libs. 32-bit-only phones are no longer supported (documented tradeoff).
        ndk { abiFilters += listOf("arm64-v8a") }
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
    androidResources { noCompress += listOf("onnx") }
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
    // ONNX Runtime Android: runs the RTMO-m multi-person pose model on-device (CPU/NNAPI).
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.19.2")
}

// CARE Milestone M assets are generated, not committed as binaries: the GitHub
// connector push is text-only, so a fresh GitHub checkout has no marker PNGs,
// sound WAVs or 4K graphics PNGs. Generate them before building when missing.
// A source ZIP that already contains them skips this task.
val generateCareAssets by tasks.registering(Exec::class) {
    workingDir = rootDir
    onlyIf {
        !file("src/main/assets/graphics/menu_background.webp").exists() ||
            !file("src/main/assets/markers/marker_00.png").exists() ||
            !file("src/main/assets/sounds/fire_rifle.wav").exists() ||
            !file("src/main/assets/models/rtmo_m_body7_640.onnx").exists()
    }
    commandLine(
        "bash", "-c",
        "python3 -m pip install --quiet pillow numpy opencv-contrib-python-headless && " +
            "python3 tools/generate_graphics_assets.py --force && " +
            "python3 tools/generate_markers.py && " +
            "python3 tools/generate_sounds.py && bash tools/fetch_models.sh app/src/main/assets/models"
    )
}
tasks.named("preBuild") { dependsOn(generateCareAssets) }
