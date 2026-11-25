plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.pokeidledeck"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.pokeidledeck"
        minSdk = 26
        targetSdk = 34
        // O número do build do GitHub: cada build novo é "mais novo" que o anterior.
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "0.1"
    }

    // Chave fixa: assim cada build novo instala por cima do anterior, sem perder os logins.
    signingConfigs {
        getByName("debug") {
            storeFile = file("deck-debug.keystore")
            storePassword = "android"
            keyAlias = "deckdebug"
            keyPassword = "android"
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
}

dependencies {
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.core:core:1.13.1")
}
