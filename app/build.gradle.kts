plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "it.esempio.lungolastrada"
    compileSdk = 35

    defaultConfig {
        applicationId = "it.esempio.lungolastrada"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "1.4"
    }

    // Chiave fissa: così ogni nuova versione si installa sopra la precedente.
    signingConfigs {
        getByName("debug") {
            // Se GitHub fornisce la chiave privata (segreti del repository) usa quella,
            // altrimenti la chiave di prova inclusa nel progetto.
            val ks = System.getenv("POI_KEYSTORE")
            if (!ks.isNullOrBlank()) {
                storeFile = file(ks)
                storePassword = System.getenv("POI_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("POI_KEY_ALIAS")
                keyPassword = System.getenv("POI_KEYSTORE_PASSWORD")
            } else {
                storeFile = file("debug.keystore")
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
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
    // Mappa con OpenStreetMap (open source, senza chiave API)
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    // FileProvider, per condividere l'immagine del diario
    implementation("androidx.core:core:1.13.1")
}
