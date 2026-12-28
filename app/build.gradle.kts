plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.ondaero.android"
    compileSdk = 35

    // The app switches its own language (Settings → Language): every language must be in the install.
    bundle {
        language {
            enableSplit = false
        }
    }

    defaultConfig {
        applicationId = "com.ondaero.android"
        minSdk = 29
        targetSdk = 35
        versionCode = 33
        versionName = "0.8.19"
        // Whether the "Ondaero account" card signs in to the cloud hub (Onboarding.CLOUD_READY): on since it opened
        // (0.8.0); a debug build's hidden "Cloud URL" setting points it at a test hub instead.
        buildConfigField("boolean", "CLOUD_READY", "true")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with the debug key until there is a release key of its own.
            signingConfig = signingConfigs.getByName("debug")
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
    val compose = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(compose)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // QR codes: scanning the computer's (the camera only then) and showing one to a new device. Apache-2.0.
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // Real backdrop blur (RenderEffect, Android 12+), a tinted scrim before.
    implementation("dev.chrisbanes.haze:haze:1.3.1")
    // Rounded icons; R8 keeps only those used.
    implementation("androidx.compose.material:material-icons-extended")
}
