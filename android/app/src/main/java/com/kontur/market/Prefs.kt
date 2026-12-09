package com.kontur.market

import android.content.Context

/** Настройки приложения: адрес сервера и какие уведомления уже показаны. */
object Prefs {
    private const val FILE = "kontur"
    /** Облачный сервер Контура (Railway); можно сменить в приложении. */
    const val DEFAULT_SERVER = "https://polycontur.up.railway.app"
    private const val SERVER = "server"
    private const val SEEN = "seen_ids"
    private const val SEEN_READY = "seen_ready"
    private const val MAX_SEEN = 300

    fun server(ctx: Context): String? =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(SERVER, null) ?: DEFAULT_SERVER

    /** 3.16: who was signed in last on the chosen server — the app can open for them without a network. */
    fun lastUser(ctx: Context): String? = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("lastUser", null)
        ?.takeIf { it.substringBefore('|') == (server(ctx) ?: DEFAULT_SERVER) }?.substringAfter('|')?.takeIf(String::isNotBlank)

    fun setLastUser(ctx: Context, user: String?) {
        val edit = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        if (user.isNullOrBlank()) edit.remove("lastUser") else edit.putString("lastUser", (server(ctx) ?: DEFAULT_SERVER) + "|" + user)
        edit.apply()
    }

    /** 3.18: «войдите снова» was shown for this sign-out. */
    fun signedOutTold(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("signedOutTold", false)
    fun setSignedOutTold(ctx: Context, on: Boolean) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("signedOutTold", on).apply()

    /** 3.22: wins already met with confetti (newest last, at most 200) — an event page bursts once. */
    fun celebrated(ctx: Context, key: String): Boolean =
        celebratedIn(ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("celebrated", "").orEmpty(), key)

    fun markCelebrated(ctx: Context, key: String) {
        val prefs = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        prefs.edit().putString("celebrated", celebratedWith(prefs.getString("celebrated", "").orEmpty(), key)).apply()
    }

    internal fun celebratedIn(stored: String, key: String) = stored.split('\n').contains(key)
    internal fun celebratedWith(stored: String, key: String, keep: Int = 200) =
        (stored.split('\n').filter { it.isNotBlank() && it != key } + key).takeLast(keep).joinToString("\n")

    fun setServer(ctx: Context, url: String) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(SERVER, url)
            .remove(SEEN).putBoolean(SEEN_READY, false) // другой сервер — свои уведомления
            .apply()
    }

    /** «192.168.1.10:8787» → «http://192.168.1.10:8787»; без «/» в конце. Пусто или мусор — null. */
    fun normalize(raw: String): String? {
        var s = raw.trim().trimEnd('/')
        if (s.isEmpty()) return null
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = if (s.contains(".up.railway.app") || !s.contains(':')) "https://$s" else "http://$s"
        }
        val host = s.substringAfter("://").substringBefore('/').substringBefore(':')
        if (host.isEmpty() || host.contains(' ')) return null
        return s
    }

    /**
     * 3.18: plain HTTP (no encryption) only to a server at home: the phone itself, the home Wi-Fi (10.…, 172.16–31.…,
     * 192.168.…), a «.local» name, or a VPN such as Tailscale (100.64–127.…). A password or a session sent in the clear
     * across the internet could be read on the way.
     */
    fun plainHttpAllowed(url: String): Boolean {
        if (!url.startsWith("http://", ignoreCase = true)) return true
        val host = url.substringAfter("://").substringBefore('/').substringAfterLast('@').let {
            if (it.startsWith("[")) it.substringBefore(']').trimStart('[') else it.substringBefore(':')
        }.lowercase()
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa")) return true
        if (host == "::1" || host.startsWith("fe80:") || host.startsWith("fd") && host.contains(':')) return true
        val parts = host.split('.').map { it.toIntOrNull() ?: return false }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return false
        val (a, b) = parts
        return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 100 && b in 64..127) ||
            (a == 169 && b == 254)
    }

    const val PLAIN_HTTP_REFUSED = "Без шифрования (http://) можно подключаться только к серверу в домашней сети или через VPN: " +
        "192.168.…, 10.…, 172.16–31.…, имя .local или Tailscale (100.64–127.…). Для сервера в интернете укажите https://"

    /** 3.18: the screen is hidden from screenshots, screen recording and the recent-apps preview. */
    fun secureScreen(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("secureScreen", false)
    fun setSecureScreen(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("secureScreen", on).apply()
        applySecureScreen(ctx, on)
    }
    fun applySecureScreen(ctx: Context, on: Boolean) {
        val window = (ctx as? android.app.Activity)?.window ?: return
        if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }

    /** 3.18: the speed numbers (no names, no sums) may go to the server's speed panel; off unless the person turns it on. */
    fun sendSpeed(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("sendSpeed", false)
    fun setSendSpeed(ctx: Context, on: Boolean) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("sendSpeed", on).apply()

    /** 2.0: the app opens only after the phone's fingerprint (or screen lock) confirms the person. */
    fun lockOn(ctx: Context): Boolean = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("lock", false)

    fun setLock(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("lock", on).apply()
        hideFromRecents(ctx, on)
    }

    /** 3.12 (З2): how long the app may stay in the background before the lock asks again; 5 minutes by default. */
    fun lockAfterMinutes(ctx: Context): Int =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt("lockAfter", 5).takeIf { it in LOCK_DELAYS } ?: 5

    fun setLockAfterMinutes(ctx: Context, minutes: Int) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putInt("lockAfter", minutes).apply()
    }

    val LOCK_DELAYS = listOf(0, 1, 5, 15)

    /** 3.12 (З3): with the lock on, the recent-apps list shows a blank card instead of balances (Android 13+). */
    fun hideFromRecents(ctx: Context, on: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 33) (ctx as? android.app.Activity)?.setRecentsScreenshotEnabled(!on)
    }

    fun seen(ctx: Context): MutableList<String> =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(SEEN, "")!!
            .split('\n').filter { it.isNotEmpty() }.toMutableList()

    fun seenReady(ctx: Context): Boolean = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(SEEN_READY, false)

    fun saveSeen(ctx: Context, ids: List<String>) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(SEEN, ids.takeLast(MAX_SEEN).joinToString("\n"))
            .putBoolean(SEEN_READY, true)
            .apply()
    }
}
