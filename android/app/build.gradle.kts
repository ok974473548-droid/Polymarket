import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("app.cash.paparazzi")   // 2.0: screenshots of the native screens without a phone (gradle recordPaparazziDebug)
}

// Ключ подписи — вне репозитория: android/keystore.properties (storeFile, storePassword, keyAlias, keyPassword).
// Без него собирается только отладочная сборка (assembleDebug).
val signing = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.kontur.market"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.kontur.market"
        minSdk = 26
        targetSdk = 35
        versionCode = 322000
        versionName = "3.22.0"
    }

    signingConfigs {
        if (signing.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // 3.6: R8 — Compose runs noticeably faster after R8 (inlined lambdas, removed checks, smaller dex), and the
            // APK shrinks; resources nobody references are dropped
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }
    lint {
        abortOnError = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // 2.0: native screens — Jetpack Compose (Material 3), the phone's fingerprint prompt (BiometricPrompt)
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    // 3.6: installs the startup profile (baseline-prof.txt and the libraries' own) on a phone the APK was copied to,
    // not only through Google Play: the first screens run compiled, not interpreted
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    // 3.16: the data layer — the last good answers of the main screens on disk (Room), typed money models
    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    // 3.21: visual libraries — charts with zoom and markers (Vico), candles of a round (TradingView Lightweight Charts),
    // frosted glass under the dock (Haze), pictures with memory/disk cache and a soft appearance (Coil 3 + OkHttp),
    // the loading shimmer (compose-shimmer)
    implementation("com.patrykandpatrick.vico:compose:3.2.3")
    implementation("com.tradingview:lightweightcharts:5.2.1")
    implementation("dev.chrisbanes.haze:haze:1.7.1")
    implementation("io.coil-kt.coil3:coil-compose:3.4.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.4.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.valentinilk.shimmer:compose-shimmer:1.5.0")
    // 3.22: motion and touch — vector animations from JSON (Lottie), confetti for a win (Konfetti), a colour from a
    // picture (Palette), morphing shapes (graphics-shapes), pictures full screen with zoom (Telephoto), drag to
    // reorder (Reorderable), the home-screen widget in Compose (Glance)
    implementation("com.airbnb.android:lottie-compose:6.7.1")
    implementation("nl.dionsegijn:konfetti-compose:2.2.0")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("androidx.graphics:graphics-shapes:1.1.0")
    implementation("me.saket.telephoto:zoomable-image-coil3:0.19.0")
    implementation("me.saket.telephoto:flick:0.19.0")
    implementation("sh.calvin.reorderable:reorderable:3.1.0")
    implementation("androidx.glance:glance-appwidget:1.2.0")
    testImplementation("androidx.glance:glance-appwidget-testing:1.2.0")
}
