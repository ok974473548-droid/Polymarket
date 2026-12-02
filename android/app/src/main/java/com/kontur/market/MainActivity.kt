package com.kontur.market

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.webkit.CookieManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity

/**
 * 2.0 — Nebula for Android as a native app (Kotlin + Jetpack Compose). Portfolio and Autopilot are native screens,
 * the other sections are the site's pages inside the app; the bottom navigation, sign-in, the fingerprint lock and
 * notifications (NotifyWorker) are the app's own. The server is the cloud one by default (Prefs.DEFAULT_SERVER).
 */
class MainActivity : FragmentActivity() {
    private val app = AppState()
    private val link = mutableStateOf<String?>(null)
    private var hiddenAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        NotifyWorker.createChannel(this)
        NotifyWorker.schedule(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        // a cold start with the lock on: nothing of the app is drawn until the phone confirms the person
        app.locked = Prefs.lockOn(this)
        route(intent)
        setContent {
            Box(Modifier.fillMaxSize().background(Nb.bg).safeDrawingPadding()) {
                NebulaApp(this@MainActivity, app, link.value)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        route(intent)
    }

    /** A notification opens its page (link); the «Сменить сервер» shortcut opens the sign-in with the address. */
    private fun route(i: Intent?) {
        when {
            i?.action == ACTION_CHANGE_SERVER -> app.stage = Stage.LOGIN
            i?.getStringExtra(EXTRA_LINK) != null -> link.value = i.getStringExtra(EXTRA_LINK)!!.let { if (it.startsWith("/")) it else "/$it" }
        }
    }

    override fun onStart() {
        super.onStart()
        // back after more than 5 minutes away — the lock again (the same rule as the site's 1.46 lock)
        if (hiddenAt > 0 && System.currentTimeMillis() - hiddenAt > LOCK_AFTER_MS && Prefs.lockOn(this)) app.locked = true
        hiddenAt = 0
    }

    override fun onResume() {
        super.onResume()
        foreground = true
    }

    override fun onPause() {
        foreground = false
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onStop() {
        hiddenAt = System.currentTimeMillis()
        super.onStop()
    }

    companion object {
        const val EXTRA_LINK = "link"
        const val ACTION_CHANGE_SERVER = "com.kontur.market.CHANGE_SERVER"
        const val LOCK_AFTER_MS = 5 * 60 * 1000L
        val VERSION: String = BuildConfig.VERSION_NAME

        @Volatile
        var foreground = false
    }
}
