package com.kontur.market

import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

internal fun marketRoute(slug: String, condition: String? = null, outcome: Int = 0, ticket: Boolean = false): String {
    val root = "/event/${marketEncode(slug)}"
    return if (condition.isNullOrBlank()) root
    else "$root?contract=${marketEncode(condition)}&outcome=$outcome" + if (ticket) "&ticket=1" else ""
}

internal fun marketOpensInline(guest: Boolean, token: String) = !guest && token.isNotBlank()

internal fun marketEncode(s: String) = URLEncoder.encode(s, Charsets.UTF_8.name()).replace("+", "%20")

internal data class MarketCardContracts(val single: Boolean, val first: JSONObject?, val open: List<JSONObject>) {
    val bookToken get() = if (single) first?.optJSONArray("outcomes")?.optJSONObject(0)?.optString("token").orEmpty() else ""
}

internal fun marketCardContracts(event: JSONObject): MarketCardContracts {
    val all = event.optJSONArray("contracts").list()
    val active = all.filter { !it.optBoolean("closed") && it.optJSONArray("outcomes")?.length() == 2 }
    val count = event.optInt("count", active.size).takeUnless { it == 0 } ?: active.size
    return MarketCardContracts(count <= 1 || active.size < 2, active.firstOrNull() ?: all.firstOrNull(), active)
}

internal fun marketPrice(outcome: JSONObject?): Double? = outcome?.optDouble("price")?.takeIf(Double::isFinite)
internal fun marketContractName(event: JSONObject, contract: JSONObject) = contract.optString("label")
    .ifBlank { contract.optString("question") }.trim().ifBlank { event.optString("title") }

internal fun marketJsRound(value: Double): Int = floor(value + .5).toInt()

internal fun marketCents(price: Double?): String = when {
    price == null || !price.isFinite() -> "—"
    price > 0 && price < .01 -> "<1¢"
    else -> "${marketJsRound(price * 100)}¢"
}

internal fun marketPriceFlash(previous: Double?, current: Double?): Boolean? {
    if (previous == null || current == null || previous <= 0 || current <= 0 || abs(current - previous) < .0049) return null
    return current > previous
}

internal data class MarketPayout(val win: Double, val multiple: Double) { val ok get() = multiple >= 1.5 }

internal fun marketPayout(price: Double?, amount: Int = 10): MarketPayout? =
    price?.takeIf { it > 0 && it < 1 }?.let { MarketPayout(amount / it, 1 / it) }

internal fun marketThinReason(event: JSONObject): String? {
    if (event.optBoolean("closed")) return null
    val volume = event.optDouble("volume24h")
    val liquidity = event.optDouble("liquidity")
    return when {
        volume < 500 -> "За сутки сделок на ${eventCompact(volume)}: цена могла давно не обновляться и бывает далека от настоящих шансов"
        liquidity < 1000 -> "В стакане всего ~${eventCompact(liquidity)}: даже небольшая ставка сдвинет цену"
        else -> null
    }
}

internal data class MarketDeadline(val initialText: String, val expiresAt: Long, val secondsLeft: Long) {
    val live get() = secondsLeft < 172_800
    val share get() = secondsLeft / 604_800f
}

internal fun marketDeadline(end: String, now: Long): MarketDeadline? {
    val expiration = runCatching { Instant.parse(end).epochSecond }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(end).toEpochSecond() }.getOrNull()
        ?: runCatching { java.time.LocalDate.parse(end, DateTimeFormatter.ISO_DATE).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond() }.getOrNull()
        ?: return null
    val left = expiration - now
    if (left <= 0 || left >= 604_800) return null
    val label = when {
        left < 3600 -> "${marketJsRound(left / 60.0).coerceAtLeast(1)} мин"
        left < 86400 -> "${marketJsRound(left / 3600.0)} ч"
        else -> "${marketJsRound(left / 86400.0)} дн"
    }
    return MarketDeadline(label, expiration, left)
}

internal fun marketUntil(seconds: Long): String {
    if (seconds <= 0) return "решается"
    val days = seconds / 86400
    val prefix = if (days > 0) "$days д " else ""
    return "итог через $prefix" + String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600 % 24, seconds / 60 % 60, seconds % 60)
}

internal data class CardTicket(val side: Int? = null, val amount: Int = 10, val sending: Boolean = false, val done: Boolean = false) {
    val canSubmit get() = side != null && !sending && !done
    fun select(index: Int) = when {
        sending || done -> this
        side == index -> CardTicket()
        else -> copy(side = index)
    }
    fun choose(value: Int) = if (sending || done || value !in cardAmounts) this else copy(amount = value)
}

internal val cardAmounts = listOf(10, 50, 100)

internal fun marketOrderPayload(condition: String, token: String, amount: Int) = JSONObject()
    .put("condition", condition).put("token", token).put("side", "buy").put("type", "market").put("amount", amount)

internal data class MarketBookLevel(val price: Double, val shares: Double)
internal data class MarketBook(val asks: List<MarketBookLevel>, val bids: List<MarketBookLevel>) {
    val spread: Double? get() = asks.firstOrNull()?.price?.let { ask -> bids.firstOrNull()?.price?.let { ask - it } }
    val middle: Double? get() = asks.firstOrNull()?.price?.let { ask -> bids.firstOrNull()?.price?.let { (ask + it) / 2 } }
}

internal fun marketBook(data: JSONObject): MarketBook {
    fun levels(key: String) = data.optJSONArray(key)?.let { rows ->
        (0 until minOf(3, rows.length())).mapNotNull { i ->
            rows.optJSONArray(i)?.let { level ->
                val price = level.optDouble(0)
                val shares = level.optDouble(1)
                if (price.isFinite() && shares.isFinite()) MarketBookLevel(price, shares) else null
            }
        }
    }.orEmpty()
    return MarketBook(levels("asks"), levels("bids"))
}
