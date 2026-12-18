plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "uz.ochilgram.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "uz.ochilgram.app"
        minSdk = 24
        targetSdk = 34
        versionCode = 72
        versionName = "1.0.71"

        buildConfigField("int", "API_ID", "32838508")
        buildConfigField("String", "API_HASH", "\"79fdc39868379becb39eee0d01e860f6\"")
    }

    signingConfigs {
        create("ochilgram") {
            storeFile = file("ochilgram.keystore")
            storePassword = "ochilgram2026"
            keyAlias = "ochilgram"
            keyPassword = "ochilgram2026"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("ochilgram")
        }
        release {
            signingConfig = signingConfigs.getByName("ochilgram")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")

    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Media3 ExoPlayer (for reliable streaming & playback)
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")

    // NTgCalls native Telegram calls engine (audio/video/group calls)
    implementation("io.github.pytgcalls:ntgcalls:2.0.6")

    // Prebuilt TDLib AAR (org.drinkless.tdlib)
    implementation("com.github.capullo-tech:lib-tdlib-android:11850ef")
}
