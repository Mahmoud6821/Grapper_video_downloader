import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Release signing reads four environment variables that only you set (as GitHub secrets).
// Without them the release build is left unsigned and CI ships the debug build instead.
val keystorePath: String? = System.getenv("GRABBER_KEYSTORE_PATH")

android {
    namespace = "app.grabber"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.grabber"
        minSdk = 29
        targetSdk = 35
        versionCode = (System.getenv("GRABBER_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("GRABBER_VERSION_NAME") ?: "0.1.0"
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("GRABBER_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("GRABBER_KEY_ALIAS")
                keyPassword = System.getenv("GRABBER_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Kept off on purpose: the download engine reads its data by reflection.
            isMinifyEnabled = false
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    // One APK per phone type keeps each file smaller. Most phones are arm64-v8a.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }

    // The engine runs Python and FFmpeg binaries from the native library folder,
    // so they must be extracted on install.
    packaging {
        jniLibs { useLegacyPackaging = true }
        resources { excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    debugImplementation(libs.compose.ui.tooling)

    // The four approved libraries
    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.ffmpeg)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime.ktx)
    implementation(libs.coil.compose)
}
