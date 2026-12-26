plugins {
    id("com.android.application")
}

android {
    namespace = "com.akhm.badass"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.akhm.badass"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        val keystoreFile = providers.environmentVariable("KEYSTORE_FILE").orNull
        val keystorePassword = providers.environmentVariable("KEYSTORE_PASSWORD").orNull
        val keyAlias = providers.environmentVariable("KEY_ALIAS").orNull
        val keyPassword = providers.environmentVariable("KEY_PASSWORD").orNull
        if (
            !keystoreFile.isNullOrBlank() &&
            !keystorePassword.isNullOrBlank() &&
            !keyAlias.isNullOrBlank() &&
            !keyPassword.isNullOrBlank()
        ) {
            create("release") {
                storeFile = file(keystoreFile)
                storePassword = keystorePassword
                this.keyAlias = keyAlias
                this.keyPassword = keyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        checkReleaseBuilds = false
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}
