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
