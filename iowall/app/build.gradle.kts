plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The release build's number comes from CI (WALL_BUILD: the workflow's run number); a build made by hand is 1, "dev",
// and never updates itself.
val build = (System.getenv("WALL_BUILD") ?: "").toIntOrNull()

android {
    namespace = "net.iothing.iowall"
    compileSdk = 35

    defaultConfig {
        applicationId = "net.iothing.iowall"
        minSdk = 28
        targetSdk = 35
        versionCode = build ?: 1
        versionName = if (build != null) "1.$build" else "dev"
    }

    // The key every release is signed with, so each one installs over the last. CI writes it from the repository's
    // secrets (tools/make-signing-key.sh makes them); without it the build is signed with the debug key.
    val keyFile = System.getenv("WALL_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (keyFile != null) {
            create("release") {
                storeFile = keyFile
                storePassword = System.getenv("WALL_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("WALL_KEY_ALIAS") ?: "iowall"
                keyPassword = System.getenv("WALL_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keyFile != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.ai.edge.litert:litert:1.0.1")
    implementation("androidx.media3:media3-exoplayer:1.4.1")   // the Music Assistant player (Music.kt)
    testImplementation("junit:junit:4.13.2")
}
