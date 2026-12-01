plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "de.dronetally"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.dronetally"
        minSdk = 22
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    // Zwei Varianten:
    //  standard – normale App; Overlay-Freigabe oder Bedienungshilfe nötig
    //  legacy   – targetSdk 22: Android erteilt die Overlay-Freigabe bei der
    //             Installation automatisch (nur bis Android 13 installierbar)
    flavorDimensions += "overlay"
    productFlavors {
        create("standard") {
            dimension = "overlay"
        }
        create("legacy") {
            dimension = "overlay"
            targetSdk = 22
            versionNameSuffix = "-legacy"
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

    lint {
        checkReleaseBuilds = false
        abortOnError = false
        disable += setOf("ExpiredTargetSdkVersion", "OldTargetApi")
    }
}

dependencies {
    // socket.io-Client (Protokoll v5, passt zu Tally Arbiter 3.x / socket.io 4.x)
    implementation("io.socket:socket.io-client:2.1.1") {
        exclude(group = "org.json", module = "json")
    }
}
