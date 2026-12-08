plugins {
    id("com.android.application") version "8.9.1" apply false
    id("org.jetbrains.kotlin.android") version "2.1.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20" apply false
    id("app.cash.paparazzi") version "1.3.5" apply false
    // 3.16: the data layer — Room (snapshots on disk) needs KSP; typed money models use kotlinx.serialization
    id("com.google.devtools.ksp") version "2.1.20-2.0.1" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.1.20" apply false
}
