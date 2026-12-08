package com.kontur.market

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

internal val traderRanges = listOf(
    "pnl" to "Результат, $", "networth" to "Сейчас в игре, $", "win" to "Доля выигрышей, %",
    "positions" to "Всего ставок", "active" to "Открытых ставок", "gains" to "Выиграно, $", "losses" to "Проиграно, $",
)
internal val traderSorts = listOf("pnl" to "Прибыль", "roi" to "ROI", "pwin" to "Победы", "volume" to "Объём", "last" to "Последняя")
internal val traderPageSizes = listOf(10, 25, 50, 100)
private val sortKeys = setOf("pnl", "pnl_15d", "roi", "score", "networth", "pwin", "volume", "last", "win", "positions", "active", "gains", "losses")
private val rangeKeys = traderRanges.flatMap { (field) -> listOf("${field}_min", "${field}_max") }
private val filterKeys = listOf("tag", "active") + rangeKeys

internal data class TraderQuery(
    val sort: String = "pnl",
    val direction: String = "desc",
    val period: String = "all",
    val category: String = "overall",
    val search: String = "",
    val page: Int = 1,
    val size: Int = 25,
    val filters: Map<String, String> = emptyMap(),
) {
    fun sorted(key: String) = copy(sort = key, direction = if (key == sort && direction == "desc") "asc" else "desc", page = 1)
    fun removeFilter(keys: Set<String>) = copy(filters = filters - keys, search = if ("search" in keys) "" else search, page = 1)

    fun route(): String = url("/traders", false)
    fun endpoint(): String = url("/api/traders", true)

    private fun url(path: String, network: Boolean): String {
        val pageSize = size
        val params = buildMap {
            if (network || sort != "pnl") put("sort", sort)
            if (network || period != "all") put("period", period)
            if (network || category != "overall") put("category", category)
            if (direction == "asc") put("dir", direction)
            if (search.isNotEmpty()) put("search", search)
            if (page > 1) put("page", page.toString())
            if (pageSize != 25) put("size", pageSize.toString())
            putAll(filters)
        }
        return if (params.isEmpty()) path else params.entries.joinToString("&", "$path?") { (key, value) -> "${traderEncode(key)}=${traderEncode(value)}" }
    }

    companion object {
        fun fromRoute(route: String): TraderQuery {
            val params = route.substringAfter('?', "").substringBefore('#').split('&').filter { it.isNotEmpty() }
                .mapNotNull { pair -> runCatching { traderDecode(pair.substringBefore('=')) to traderDecode(pair.substringAfter('=', "")) }.getOrNull() }
                .groupBy({ it.first }, { it.second }).mapValues { it.value.first() }
            val legacy = params["tab"]
            val sort = if (legacy == "whales") "networth" else params["sort"]?.takeIf { it in sortKeys } ?: "pnl"
            val cat = (CATEGORIES.firstOrNull { it.first == legacy }?.first ?: params["category"]).orEmpty()
            return TraderQuery(sort, if (params["dir"] == "asc") "asc" else "desc",
                params["period"]?.takeIf { p -> PERIODS_T.any { it.first == p } } ?: "all",
                cat.takeIf { c -> CATEGORIES.any { it.first == c } } ?: "overall", params["search"].orEmpty().trim(),
                params["page"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                params["size"]?.toIntOrNull()?.takeIf { it in traderPageSizes } ?: 25,
                filterKeys.mapNotNull { key -> params[key]?.takeIf(String::isNotEmpty)?.let { key to it } }.toMap(),
            )
        }
    }
}

internal fun traderEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
private fun traderDecode(value: String): String = URLDecoder.decode(value, "UTF-8")

internal data class TraderFilterChip(val keys: Set<String>, val edit: String, val label: String)

internal fun TraderQuery.filterChips(): List<TraderFilterChip> = buildList {
    filters["tag"]?.let { add(TraderFilterChip(setOf("tag"), "tag", "Метка: ${traderTags[it] ?: it}")) }
    if (filters["active"] == "1") add(TraderFilterChip(setOf("active"), "active", "Есть открытые ставки"))
    for ((key, label) in traderRanges) {
        val min = "${key}_min"
        val max = "${key}_max"
        val lo = filters[min]
        val hi = filters[max]
        if (lo != null || hi != null) {
            val bounds = listOfNotNull(lo?.let { "от $it" }, hi?.let { "до $it" }).joinToString(" ")
            add(TraderFilterChip(setOf(min, max), if (lo != null || key == "win") min else max, "${label.substringBefore(',')}: $bounds"))
        }
    }
    if (search.isNotEmpty()) add(TraderFilterChip(setOf("search"), "search", "Поиск: $search"))
}

internal fun boundedTraderWins(lo: Int, hi: Int): IntRange = minOf(lo, hi).coerceIn(0, 100)..maxOf(lo, hi).coerceIn(0, 100)
internal fun traderWinBinInRange(index: Int, bounds: IntRange) = index * 5f + 2.5f in bounds.first.toFloat()..bounds.last.toFloat()
internal fun traderWinCount(bins: List<Int>, bounds: IntRange) = bins.withIndex().sumOf { (index, amount) -> if (traderWinBinInRange(index, bounds)) amount else 0 }

internal fun traderCountName(count: Int): String = when {
    count % 100 in 11..14 -> "трейдеров"
    count % 10 == 1 -> "трейдер"
    count % 10 in 2..4 -> "трейдера"
    else -> "трейдеров"
}

internal fun traderFilterValues(draft: Map<String, String>, bounds: IntRange): Map<String, String> = buildMap {
    draft["tag"]?.takeIf(String::isNotEmpty)?.let { put("tag", it) }
    if (draft["active"] == "1") put("active", "1")
    for (key in rangeKeys.filterNot { it.startsWith("win_") }) {
        val value = draft[key]?.trim()?.replace(',', '.') ?: continue
        if (value.toDoubleOrNull()?.isFinite() == true) put(key, value)
    }
    if (bounds.first > 0) put("win_min", bounds.first.toString())
    if (bounds.last < 100) put("win_max", bounds.last.toString())
}

internal data class TraderBoard(val result: JSONObject, val query: TraderQuery) {
    val rows = result.optJSONArray("rows").list()
    val complete = result.optInt("ready", rows.size)
    val total = result.optInt("total", rows.size)
    val page = result.optInt("page", query.page).coerceAtLeast(1)
    val size = result.optInt("size", query.size).takeIf { it in traderPageSizes } ?: query.size
    val hist = result.optJSONObject("hist")?.optJSONArray("win").intList()
    val tags = result.optJSONObject("tags")?.let { obj -> obj.keys().asSequence().map { it to obj.optString(it) }.toList() }.orEmpty()
    fun placeholder(key: String, minimum: Boolean): String {
        val prefix = if (minimum) "от" else "до"
        val bound = result.optJSONObject("ranges")?.optJSONArray(key)?.optDouble(if (minimum) 0 else 1)?.takeIf(Double::isFinite)
        return if (bound == null) prefix else "$prefix ${ratingNumber(if (minimum) floor(bound) else ceil(bound))}"
    }
}

internal fun traderPageLinks(page: Int, pages: Int): List<Int?> {
    val numbers = (listOf(1, pages) + (-1..1).map { page + it }).filter { it in 1..pages }.distinct().sorted()
    return buildList {
        var previous = 0
        for (number in numbers) {
            if (number - previous > 1) add(null)
            add(number)
            previous = number
        }
    }
}

internal fun ratingPageCount(total: Int, size: Int): Int = ((total.toLong() + size - 1) / size).toInt().coerceAtLeast(1)

internal fun traderValue(row: JSONObject, name: String) = row.optDouble(name).takeIf(Double::isFinite)
internal fun ratingTags(row: JSONObject): List<String> = row.optJSONArray("tags").strings().filterNot { it == "top10" }
private fun JSONArray?.strings() = if (this == null) emptyList() else (0 until length()).map { optString(it) }
private fun JSONArray?.intList() = if (this == null) emptyList() else (0 until length()).map { optInt(it).coerceAtLeast(0) }

internal fun ratingText(row: JSONObject, key: String): String = if (row.isNull(key)) "" else row.optString(key)

internal fun ratingName(row: JSONObject): String {
    val name = ratingText(row, "name")
    val wallet = row.optString("wallet").ifEmpty { name }
    return if (name.isEmpty() || Regex("^0x[0-9a-f]{16,}", RegexOption.IGNORE_CASE).containsMatchIn(name))
        if (wallet.isEmpty()) "" else wallet.take(6) + "…" + wallet.takeLast(4)
    else name
}

// 3.10 (Т2): in a view other than profit the right figure is the view's own; the line under the name keeps the profit
internal fun ratingSubline(row: JSONObject, sort: String): String = when {
    sort in ratingFigureViews && traderValue(row, "pnl") != null -> "итог за всё время ${ratingCompact(row.optDouble("pnl"), true)}"
    ratingText(row, "kind_label").isNotBlank() -> ratingText(row, "kind_label")
    row.isNull("stats_at") -> ""
    else -> traderValue(row, "per_week")?.let { if (it < .1) "нет ставок за 30 дн." else "≈ ${ratingNumber(it, if (it < 10) 1 else 0)} ставок в неделю" }.orEmpty()
}

internal fun ratingNumber(value: Double, digits: Int = 0, min: Int = 0): String =
    DecimalFormat("#,##0", DecimalFormatSymbols(Locale.forLanguageTag("ru-RU"))).apply {
        maximumFractionDigits = digits
        minimumFractionDigits = min
        roundingMode = RoundingMode.HALF_UP
    }.format(BigDecimal.valueOf(value))

internal fun ratingCompact(value: Double, signed: Boolean = false): String {
    if (DisplayPrefs.masked) return "••••"
    val valueAbs = abs(value)
    val (divisor, suffix) = when {
        valueAbs >= 1e9 -> 1e9 to "B"
        valueAbs >= 1e6 -> 1e6 to "M"
        valueAbs >= 1e3 -> 1e3 to "K"
        else -> 1.0 to ""
    }
    val sign = if (value < 0) "-" else if (signed) "+" else ""
    return sign + "$" + ratingNumber(valueAbs / divisor, if (suffix.isEmpty()) 0 else 1) + suffix
}

internal fun ratingFull(value: Double): String = if (DisplayPrefs.masked) "••••" else
    (if (value < 0) "−$" else "+$") + ratingNumber(abs(value), 2, 2)

internal fun ratingRoi(value: Double?, passport: Boolean = false): String = value?.let {
    val sign = if (it > 0) "+" else if (it < 0) "−" else ""
    sign + ratingNumber(abs(it * 100), if (!passport && abs(it) < .1) 1 else 0) + "%"
} ?: "—"

internal fun ratingPnlFraction(value: Double, top: Double): Float = (abs(value) / top.coerceAtLeast(1e-9)).coerceIn(.02, 1.0).toFloat()

internal suspend fun loadTraderBoard(query: TraderQuery, load: suspend (String) -> JSONObject): TraderBoard {
    val result = load(query.endpoint())
    currentCoroutineContext().ensureActive()
    return TraderBoard(result, query)
}

internal class TraderRequestGate {
    private var revision = 0L
    fun next(): Long = ++revision
    fun invalidate() { next() }
    fun isCurrent(ticket: Long): Boolean = ticket == revision
}

internal val ratingFigureViews = setOf("pnl_15d", "roi", "score", "networth")

/** 3.10 (Т2): the figure a row stands on — the one the list is sorted by. [value] scales the bar and picks the tone. */
internal data class RatingFigure(val text: String, val value: Double?, val caption: String, val signed: Boolean)

internal fun ratingFigure(row: JSONObject, view: String): RatingFigure {
    fun money(v: Double) = if (abs(v) < 1e4) ratingFull(v) else ratingCompact(v, signed = true)
    return when (view) {
        "pnl_15d" -> traderValue(row, "pnl_15d").let { v ->
            val pct = traderValue(row, "pct_15d")?.let { p -> " · " + (if (p > 0) "+" else if (p < 0) "−" else "") + ratingNumber(abs(p), 1) + "%" }.orEmpty()
            RatingFigure(v?.let(::money) ?: "—", v, "за 15 дней$pct", true)
        }
        "roi" -> traderValue(row, "roi").let { v ->
            RatingFigure(if (row.isNull("stats_at")) "считается" else ratingRoi(v), v, "ROI", true)
        }
        "score" -> traderValue(row, "score")?.takeIf { it > 0 }.let { v ->
            RatingFigure(v?.let { "${it.roundToInt()}/100" } ?: "—", v, "оценка Nebula", false)
        }
        "networth" -> traderValue(row, "networth").let { v ->
            RatingFigure(if (DisplayPrefs.masked) "••••" else v?.takeIf { it > .5 }?.let { ratingCompact(it) } ?: "$0", v, "в игре сейчас", false)
        }
        else -> (traderValue(row, "pnl") ?: 0.0).let { RatingFigure(money(it), it, "", true) }
    }
}

/** 3.10 (Т10): the Nebula score in words — the same thresholds as the profile's verdict. */
internal fun ratingGrade(row: JSONObject): String? = traderValue(row, "score")?.takeIf { it > 0 }?.let {
    "Nebula ${it.roundToInt()} · " + when { it >= 60 -> "сильный"; it >= 40 -> "средний"; else -> "слабый" }
}

/** The largest figure of the shown rows in a view — the full length of the bar. */
internal fun ratingTop(rows: List<JSONObject>?, view: String): Double =
    rows.orEmpty().maxOfOrNull { abs(ratingFigure(it, view).value ?: 0.0) }?.takeIf { it > 0 } ?: 1.0
