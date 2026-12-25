plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.saflouh.ai"
    compileSdk = 35

    defaultConfig {
        // Separate application ID lets SAFLOUH 15 coexist with the installed v14.
        applicationId = "com.saflouh.ai.v18"
        minSdk = 23
        targetSdk = 35
        versionCode = 18
        versionName = "1.8.0"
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
