package com.kontur.market

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import org.json.JSONObject

internal data class SiteNotification(
    val id: String,
    val title: String,
    val body: String,
    val link: String,
    val unread: Boolean,
    /** 3.18: what it is about (copy, autopilot, search…) — it picks the channel and the group. */
    val kind: String = "",
)

/** 3.18: the phone's channels — each can be silenced on its own in the system settings. */
internal enum class NotifyChannel(val id: String, val title: String, val about: String) {
    TRADES("kontur", "Копирование и заявки", "Скопированные сделки и исполненные заявки"),
    AUTOPILOT("autopilot", "Автопилот", "Замены игроков, пауза и защита автопилота"),
    ALERTS("alerts", "Оповещения", "Сохранённые поиски и оповещения о цене"),
    SESSION("session", "Вход", "Когда нужно войти снова, чтобы получать уведомления"),
}

internal fun notifyChannelOf(kind: String): NotifyChannel = when (kind) {
    "autopilot" -> NotifyChannel.AUTOPILOT
    "search", "alert", "price", "watch" -> NotifyChannel.ALERTS
    else -> NotifyChannel.TRADES
}

/** 3.18: what the background check got: the rows, «sign in again» (401) or nothing usable. */
internal sealed class NotificationFetch {
    class Rows(val items: List<SiteNotification>) : NotificationFetch()
    object SignedOut : NotificationFetch()
    object Failed : NotificationFetch()
}

/** 3.18: the summary line of a group: «3 новых: Копия…, Заявка…». */
internal fun groupSummaryText(items: List<SiteNotification>): String =
    "${items.size} " + pilotPlural(items.size, "новое", "новых", "новых")

internal data class NotificationDelivery(val seen: List<String>, val alerts: List<SiteNotification>)

internal fun notificationDelivery(
    items: List<SiteNotification>,
    seen: List<String>,
    ready: Boolean,
    foreground: Boolean,
    permitted: Boolean,
): NotificationDelivery {
    val known = seen.toHashSet()
    val fresh = items.filter { known.add(it.id) }
    val alerts = if (ready && !foreground && permitted) fresh.filter { it.unread }.take(5).asReversed() else emptyList()
    return NotificationDelivery(seen + fresh.map { it.id }, alerts)
}

internal fun fetchSiteNotifications(base: String, cookie: String?): List<SiteNotification>? =
    (fetchNotifications(base, cookie) as? NotificationFetch.Rows)?.items

internal fun fetchNotifications(base: String, cookie: String?): NotificationFetch = if (!Prefs.plainHttpAllowed(base)) NotificationFetch.Failed else try {
    fetchRows(base, cookie)
} catch (_: java.io.IOException) {
    NotificationFetch.Failed
}

private fun fetchRows(base: String, cookie: String?): NotificationFetch {
    val connection = URL("$base/api/notifications").openConnection() as HttpURLConnection
    connection.connectTimeout = 10_000
    connection.readTimeout = 15_000
    connection.setRequestProperty("Accept", "application/json")
    cookie?.let { connection.setRequestProperty("Cookie", it) }
    try {
        val code = connection.responseCode
        if (code == HttpURLConnection.HTTP_UNAUTHORIZED) return NotificationFetch.SignedOut
        if (code != HttpURLConnection.HTTP_OK) return NotificationFetch.Failed
        val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val rows = JSONObject(body).optJSONArray("rows") ?: return NotificationFetch.Rows(emptyList())
        return NotificationFetch.Rows((0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = row.optString("id").takeIf { it.isNotBlank() && !row.isNull("id") } ?: return@mapNotNull null
            SiteNotification(id, row.optString("title"), row.optString("body"), row.optString("link"),
                !row.optBoolean("read", row.optInt("read", 0) != 0), row.optString("kind").takeUnless { row.isNull("kind") }.orEmpty())
        })
    } finally {
        connection.disconnect()
    }
}

/** The notification can open an internal route on the currently selected Nebula server. */
internal fun siteNotificationRoute(base: String, link: String): String? = runCatching {
    val origin = URI(base)
    val root = URI(origin.scheme, origin.authority, "/", null, null)
    val target = root.resolve(link).normalize()
    fun URI.effectivePort() = if (port >= 0) port else if (scheme.equals("https", true)) 443 else 80
    if (!target.scheme.equals(origin.scheme, true) || !target.host.equals(origin.host, true) ||
        target.effectivePort() != origin.effectivePort() || target.userInfo != null || origin.host.isNullOrBlank()) return@runCatching null
    val path = target.rawPath?.takeIf { it.startsWith("/") && !it.startsWith("//") } ?: return@runCatching null
    path + target.rawQuery?.let { "?$it" }.orEmpty()
}.getOrNull()
