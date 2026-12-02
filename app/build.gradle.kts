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
        versionCode = 6
        versionName = "1.5"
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
    // Mappa moderna (MapLibre, open source) con le mappe gratuite di OpenFreeMap: nessuna chiave API
    implementation("org.maplibre.gl:android-sdk:11.5.2")
    // Riconoscimento "sei su un veicolo" (Google Play services)
    implementation("com.google.android.gms:play-services-location:21.3.0")
    // FileProvider, per condividere l'immagine del diario
    implementation("androidx.core:core:1.13.1")
}
