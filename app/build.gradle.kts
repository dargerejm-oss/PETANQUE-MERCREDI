plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.petanqueauto"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.petanqueauto2"
        minSdk = 26
        targetSdk = 34
        // Numéro de build GitHub : il monte à chaque envoi, les mises à jour se basent dessus
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    dependencies {
        implementation("com.google.mlkit:text-recognition:16.0.1")
        implementation("androidx.core:core:1.13.1")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
