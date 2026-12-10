plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.christian1297.pairspot"
    // Android 17 with minor version 37.2 (Compose 1.13 requires at least 37.1)
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "io.github.christian1297.pairspot"
        minSdk = 36
        targetSdk = 37
        versionCode = 19
        versionName = "0.9.0"
    }

    buildTypes {
        release {
            // R8 shrinks the APK; the daemon classes are loaded by name via app_process and are
            // kept by proguard-rules.pro. No obfuscation (open source, readable stack traces).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // No signingConfig: build.ps1 signs with a throwaway key.
        }
    }

    buildFeatures {
        compose = true
    }

    // Kotlin is built in since AGP 9; jvmTarget follows targetCompatibility.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // Newer dependency versions are adopted deliberately, not on every release.
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable")
    }
}

dependencies {
    implementation(project(":daemon"))

    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.12.4")

    testImplementation("junit:junit:4.13.2")
}
