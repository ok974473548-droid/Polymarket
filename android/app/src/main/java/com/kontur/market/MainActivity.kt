package com.kontur.market

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity

/** Android entry point for native screens, the device lock and notification links. */
class MainActivity : FragmentActivity() {
    private val app = AppState()
    private var hiddenAt = 0L
    internal var siteKeys: ((KeyEvent) -> Boolean)? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.isPaletteShortcut()) return siteKeys?.invoke(event) == true || super.dispatchKeyEvent(event)
        return super.dispatchKeyEvent(event) || siteKeys?.invoke(event) == true
    }

    private var firstFrame = true

    /** 3.18: every finished frame — slow ones go to the app's log, long ones to the speed numbers. */
    private val frames = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        val ms = metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION) / 1_000_000
        if (firstFrame) {
            firstFrame = false
            Health.started(android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime())
        } else Health.frame(ms)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Health.install(this)
        // light paper: dark status and navigation icons, whatever the phone's own dark mode
        enableEdgeToEdge(androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        NetworkWatch.start(this)
        Repos.init(this)
        // 3.21: pictures — Coil's single loader is ours (proxy, shared downloads, caches); it is built on first use
        coil3.SingletonImageLoader.setSafe { Pictures.loader(it) }
        // 3.6: work that does not draw anything — the notification channel, WorkManager's database —
        // leaves the main thread, so the first frame is not waiting for it
        val appContext = applicationContext
        Thread({
            // 3.21: the picture cache of 3.18 and older (HttpResponseCache) is no longer read
            java.io.File(appContext.cacheDir, "http").deleteRecursively()
            NotifyWorker.createChannel(appContext)
            NotifyWorker.schedule(appContext)
        }, "nebula-startup").start()
        // a cold start with the lock on: nothing of the app is drawn until the phone confirms the person
        app.locked = Prefs.lockOn(this)
        Prefs.applySecureScreen(this, Prefs.secureScreen(this))
        runCatching {
            val watcher = android.os.HandlerThread("nebula-frames").apply { start() }
            window.addOnFrameMetricsAvailableListener(frames, android.os.Handler(watcher.looper))
        }
        Prefs.hideFromRecents(this, app.locked)
        route(intent)
        setContent {
            val floatingDock = (app.stage == Stage.LOGIN && !app.setup) || (app.stage == Stage.MAIN && !app.locked)
            val insets = if (floatingDock) {
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top).union(WindowInsets.ime)
            } else WindowInsets.safeDrawing
            Box(Modifier.fillMaxSize().background(Nb.bg).windowInsetsPadding(insets)) {
                SiteRevealHost { NebulaApp(this@MainActivity, app) }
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
            i?.action == ACTION_CHANGE_SERVER -> app.stage = Stage.SERVER
            i?.action == Intent.ACTION_VIEW -> {
                val link = i.data ?: return
                val configured = android.net.Uri.parse(Prefs.server(this) ?: Prefs.DEFAULT_SERVER)
                if (link.scheme == configured.scheme && link.encodedAuthority == configured.encodedAuthority && link.path == "/join") {
                    app.overlay = "/join" + (link.encodedQuery?.let { "?$it" } ?: "")
                }
            }
            else -> i?.getStringExtra(EXTRA_LINK)?.let { path ->
                val base = Prefs.server(this) ?: Prefs.DEFAULT_SERVER
                app.overlay = siteNotificationRoute(base, path) ?: "/"
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // back after more than 5 minutes away — the lock again (the same rule as the site's 1.46 lock)
        // 3.12 (З2): the delay is chosen in the settings — at once, 1, 5 or 15 minutes
        if (hiddenAt > 0 && Prefs.lockOn(this) && lockDue(System.currentTimeMillis() - hiddenAt, Prefs.lockAfterMinutes(this))) app.locked = true
        hiddenAt = 0
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        // back in the app with nothing stopped (a share menu closed): the skip must not cover a later real exit
        Lock.skipNextStop = false
    }

    override fun onPause() {
        foreground = false
        super.onPause()
    }

    override fun onStop() {
        // the lock's own prompt, a share menu or a passkey picker the app opened is not leaving the app
        val own = Lock.prompting || Lock.skipNextStop
        Lock.skipNextStop = false
        hiddenAt = if (own || app.locked) 0 else System.currentTimeMillis()
        // 3.18: with the person's consent, the speed numbers of this visit go to the server's panel
        val numbers = Health.takeNumbers()
        val base = Prefs.server(this) ?: Prefs.DEFAULT_SERVER
        if (numbers != null && Prefs.sendSpeed(this) && Prefs.plainHttpAllowed(base)) {
            Thread({ runCatching { postNotificationAction(base, null, "/api/rum", numbers.toString()) } }, "nebula-speed").start()
        }
        super.onStop()
    }

    companion object {
        const val EXTRA_LINK = "link"
        const val ACTION_CHANGE_SERVER = "com.kontur.market.CHANGE_SERVER"
        val VERSION: String = BuildConfig.VERSION_NAME

        @Volatile
        var foreground = false
    }
}
