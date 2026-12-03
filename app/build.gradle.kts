plugins {
    id("com.android.application")
}

val releaseKeystore = file("../utautts.keystore")

android {
    namespace = "org.utautts.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "org.utautts.mobile"
        minSdk = 21
        targetSdk = 35
        versionCode = 11200
        versionName = "1.12.0"
    }

    signingConfigs {
        create("release") {
            if (releaseKeystore.exists()) {
                storeFile = releaseKeystore
                storePassword = System.getenv("UTAUTTS_STORE_PASSWORD") ?: "utautts"
                keyAlias = System.getenv("UTAUTTS_KEY_ALIAS") ?: "utautts"
                keyPassword = System.getenv("UTAUTTS_KEY_PASSWORD") ?: "utautts"
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            if (releaseKeystore.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    packaging {
        // Go / WORLD / Open JTalk 的 .so 需要被解压到 nativeLibraryDir 才能 dlopen
        jniLibs {
            useLegacyPackaging = true
        }
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
}
