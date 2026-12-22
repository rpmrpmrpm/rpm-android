// rpm's media module: FFmpeg and Chromaprint behind the small C interface in src/main/cpp/native, which
// rpm/scripts/sync_media.py copies from rpm-web. It makes the canonical copy of a track (its hash is the
// key of the blob in rpm cloud), its fingerprint, a rendition, its loudness and its tags, with the same
// results as the desktop app and the web app. The libraries it links are built by
// scripts/build-android-ffmpeg.sh into <rpm.ffmpegRoot>/media, outside this repo. Without the
// rpm.ffmpegRoot property the module builds with no native code and MediaModule.isAvailable is false.
plugins {
    alias(libs.plugins.android.library)
}

val ffmpegRoot: String? = providers.gradleProperty("rpm.ffmpegRoot").orNull

android {
    namespace = "com.rpm.player.media"
    compileSdk = 37
    // Keep it equal to ndkVersion in ffmpeg/build.gradle.kts and the NDK that builds the libraries.
    ndkVersion = "27.2.12479018"

    defaultConfig {
        minSdk = 28
        consumerProguardFiles("proguard-rules.txt")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
        if (ffmpegRoot != null) {
            externalNativeBuild {
                cmake { arguments += "-DFFMPEG_ROOT=$ffmpegRoot/media" }
            }
        }
    }

    if (ffmpegRoot != null) {
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = "3.22.1"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
