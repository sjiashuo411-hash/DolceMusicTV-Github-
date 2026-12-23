plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.sjiashuo.dolcemusictv"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.sjiashuo.dolcemusictv"
        minSdk = 23
        targetSdk = 34
        versionCode = 5
        versionName = "2.0.1"
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // ExoPlayer 解码,和手机版一致,支持 FLAC 等系统播放器播不了的格式
    implementation("androidx.media3:media3-exoplayer:1.3.1")
}
