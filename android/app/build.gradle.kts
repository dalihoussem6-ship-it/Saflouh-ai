plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.saflouh.ai"
    compileSdk = 35

    defaultConfig {
        // Separate application ID lets SAFLOUH 17 install alongside earlier test builds.
        applicationId = "com.saflouh.ai.v17"
        minSdk = 23
        targetSdk = 35
        versionCode = 17
        versionName = "1.7.0"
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
}
