package com.kontur.market

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private fun JSONObject.delay() = portfolioValue("leader_ts")?.let { t -> portfolioValue("at")?.let { (it - t).coerceAtLeast(0.0) } }
internal fun copyDate(epochSeconds: Double) = SimpleDateFormat("d MMM yyyy, HH:mm:ss", Locale("ru", "RU"))
    .format(Date((epochSeconds * 1000).toLong()))
private fun copySeconds(s: Double) = when {
    s < 10 -> String.format(Locale("ru", "RU"), "%.1f с", s)
    s < 120 -> "${s.roundToInt()} с"
    else -> "${(s / 60).roundToInt()} мин"
}

internal fun copyDelaySummary(rows: List<JSONObject>): String? {
    val timed = rows.mapNotNull { row -> row.delay()?.let { it to (row.optString("source") == "stream") } }
    if (timed.isEmpty()) return null
    val delays = timed.map { it.first }.sorted()
    val live = (100.0 * timed.count { it.second } / timed.size).roundToInt()
    return "Задержка копии: медиана ${copySeconds(delays[delays.size / 2])}, 9 из 10 — быстрее ${copySeconds(delays[(delays.size * .9).toInt()])} · из живого потока $live%"
}

internal data class CopyCheck(val label: String, val value: String, val passed: Boolean)
internal fun copyActivityChecks(source: Any?): List<CopyCheck> {
    val rows = when (source) {
        is JSONArray -> source
        is String -> runCatching { JSONArray(source) }.getOrNull()
        else -> null
    } ?: return emptyList()
    return (0 until rows.length()).mapNotNull { i ->
        rows.optJSONArray(i)?.let { CopyCheck(it.optString(0), it.optString(1).takeUnless { v -> v == "null" }.orEmpty(), it.optBoolean(2)) }
    }
}
