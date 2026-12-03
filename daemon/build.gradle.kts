// Privileged part: plain Java, no dependencies besides the Android framework.
// Runs via app_process under shell UID 2000, loaded from the installed app APK.
plugins {
    id("com.android.library")
}

android {
    namespace = "io.github.christian1297.pairspot.daemon"
    // Android 17 with minor version 37.2 (Compose 1.13 requires at least 37.1)
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        minSdk = 36
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
