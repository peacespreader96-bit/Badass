plugins {
    id("com.android.application") version "9.5.3"
}

android {
    namespace = "com.akhm.badass"
    compileSdk = 36
    enableKotlin = false

    defaultConfig {
        applicationId = "com.akhm.badass"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = false
        }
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
                enableV1Signing = false
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/**",
                "kotlin/**",
                "**/*.kotlin_builtins",
                "DebugProbesKt.bin"
            )
        }
    }

    lint {
        checkReleaseBuilds = false
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation("com.wireguard.android:tunnel:1.0.20260102")
}
