plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.3.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.21" apply false
    id("app.cash.paparazzi") version "2.0.0-alpha05" apply false
    // 3.16: the data layer — Room (snapshots on disk) needs KSP; typed money models use kotlinx.serialization
    id("com.google.devtools.ksp") version "2.3.15" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.21" apply false
}
