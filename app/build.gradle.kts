plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.tablotoolbox.signal"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tablotoolbox.signal"
        minSdk = 24
        targetSdk = 34
        versionCode = 4
        versionName = "0.4.0"

        // The user's ONN box reports a 32-bit ARM userspace.
        // Do not add 64-bit ABIs unless a separate 64-bit FFmpeg AAR is supplied.
        ndk {
            abiFilters += listOf("armeabi-v7a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        // Keep license/notice files from dependencies in the APK; only omit dependency index metadata.
        resources.excludes += setOf("META-INF/DEPENDENCIES")
    }
}

dependencies {
    // Generated locally from the maintained FFmpegKit source for armeabi-v7a.
    // Run scripts/build_ffmpeg_32bit.sh before Gradle sync/build.
    implementation(files("libs/ffmpeg-kit.aar"))
    implementation("com.arthenica:smart-exception-java:0.2.1")
}
