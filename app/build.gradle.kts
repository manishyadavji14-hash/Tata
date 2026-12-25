import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.livechart.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.livechart.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 32
        versionName = "4.12.2"
        // The on-device AI engine only ships 64-bit ARM code to keep the APK small.
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // Signing passwords are not in the repo. They come from the environment (LIVECHART_STORE_PASSWORD,
    // LIVECHART_KEY_PASSWORD, LIVECHART_KEY_ALIAS) or from signing/keystore.properties, which git ignores.
    val signingProps = Properties().apply {
        val f = rootProject.file("signing/keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    fun secret(env: String, prop: String): String? = System.getenv(env)?.takeIf { it.isNotBlank() } ?: signingProps.getProperty(prop)
    signingConfigs {
        create("release") {
            // The same key every time, so each build updates the installed app in place. Use a new key (and Play App
            // Signing) before any public store release.
            storeFile = file("../signing/livechart.jks")
            storePassword = secret("LIVECHART_STORE_PASSWORD", "storePassword")
            keyAlias = secret("LIVECHART_KEY_ALIAS", "keyAlias") ?: "livechart"
            keyPassword = secret("LIVECHART_KEY_PASSWORD", "keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without the passwords the release build is left unsigned instead of failing (it cannot be installed).
            if (signingConfigs.getByName("release").storePassword != null) signingConfig = signingConfigs.getByName("release")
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
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("com.google.mediapipe:tasks-genai:0.10.35")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
}
