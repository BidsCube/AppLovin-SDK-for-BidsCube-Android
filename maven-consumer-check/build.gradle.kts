plugins {
    id("com.android.application")
}

android {
    namespace = "com.bidscube.mavenconsumercheck"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.bidscube.mavenconsumercheck"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation("com.bidscube:applovin-bidscube-max-adapter-webview-video:1.2.21")
    implementation("com.applovin:applovin-sdk:13.0.0")
}