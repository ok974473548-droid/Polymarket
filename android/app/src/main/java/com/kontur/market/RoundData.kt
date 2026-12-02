package com.kontur.market

import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import org.json.JSONObject

internal fun coinDigits(value: Double) = when {
    abs(value) >= 100 -> 2
    abs(value) >= 1 -> 4
    else -> 5
}

internal fun roundMoney(value: Double, decimals: Int = coinDigits(value)): String =
    "$" + NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU")).apply {
        maximumFractionDigits = decimals
        minimumFractionDigits = decimals
    }.format(value)

internal fun roundTime(seconds: Long, pattern: String): String =
    DateTimeFormatter.ofPattern(pattern, Locale.forLanguageTag("ru-RU"))
        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochSecond(seconds))

internal data class RoundCandle(val time: Long, val open: Double, val high: Double, val low: Double, val close: Double)
private val candleSizes = listOf(1, 2, 5, 10, 15, 30, 60, 120, 300, 600, 900, 1800, 3600)
internal fun roundCandleSize(from: Long, to: Long) = candleSizes.firstOrNull { to - from <= 48L * it } ?: 3600

internal fun roundCandles(points: List<Pair<Long, Double>>, from: Long, to: Long, size: Int): List<RoundCandle> {
    val bars = mutableListOf<RoundCandle>()
    for ((time, price) in points) {
        if (time !in from..to || !price.isFinite()) continue
        val start = from + (time - from) / size * size
        val previous = bars.lastOrNull()
        if (previous?.time == start) {
            bars[bars.lastIndex] = previous.copy(high = maxOf(previous.high, price), low = minOf(previous.low, price), close = price)
        } else {
            val open = previous?.close ?: price
            bars.add(RoundCandle(start, open, maxOf(open, price), minOf(open, price), price))
        }
    }
    return bars
}

internal fun roundValueAt(points: List<Pair<Long, Double>>, at: Double, smooth: Boolean): Double? {
    if (points.isEmpty() || at < points.first().first) return null
    val index = points.binarySearchBy(floor(at).toLong()) { it.first }
    val left = if (index >= 0) index else -index - 2
    val (time, price) = points[left]
    val next = points.getOrNull(left + 1) ?: return price
    val u = ((at - time) / (next.first - time).coerceAtLeast(1)).coerceIn(0.0, 1.0)
    return price + (next.second - price) * if (smooth) u * u * (3 - 2 * u) else u
}

internal data class RoundTrade(val up: Boolean, val dollars: Double, val arrived: Long)

internal class RoundUpdates {
    val prices = mutableStateMapOf<Long, Double>()
    val trades = mutableStateListOf<RoundTrade>()
    fun accept(message: FeedMessage) {
        val d = message.data
        when (message.kind) {
            "crypto" -> {
                val time = d.optLong("t")
                val price = d.optDouble("v")
                if (time <= 0 || !price.isFinite()) return
                prices[time] = price
                if (prices.size > 20000) prices.keys.minOrNull()?.let(prices::remove)
            }
            "trade" -> {
                val value = d.optDouble("u")
                if (!value.isFinite() || value <= 0) return
                trades.add(RoundTrade(d.optString("o") == "up", value, SystemClock.elapsedRealtime()))
                if (trades.size > 5) trades.removeAt(0)
            }
        }
    }
}

internal fun eventStreamPath(tokens: List<String>, symbol: String, round: String): String? {
    if (tokens.isEmpty() && symbol.isBlank()) return null
    return Uri.Builder().path("/api/live").apply {
        if (tokens.isNotEmpty()) appendQueryParameter("tokens", tokens.take(40).joinToString(","))
        if (symbol.isNotBlank()) {
            appendQueryParameter("crypto", symbol)
            if (round.isNotBlank()) appendQueryParameter("round", round)
        }
    }.build().toString()
}
