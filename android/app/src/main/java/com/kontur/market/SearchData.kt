package com.kontur.market

import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale

internal val searchKinds = linkedMapOf(
    "all" to "Всё", "events" to "Рынки", "traders" to "Трейдеры", "trades" to "Сделки", "tags" to "Теги", "mine" to "Моё",
)
internal val searchFacetKeys = listOf(
    "category", "end_days", "price_min", "price_max", "volume_min", "new", "wr_min", "pnl_min", "networth_min", "active",
    "behaviour", "tag", "amount_min", "side", "outcome", "period_h", "mine", "sort",
)
internal val searchGroups = listOf("mine", "events", "traders", "tags")
internal val searchStyles = mapOf(
    "directional" to "Направленный", "short_crypto" to "Короткая крипта", "market_maker" to "Маркет-мейкер",
    "sniper" to "Снайпер", "hft" to "Высокочастотный", "scalper" to "Скальпер", "thin" to "Мало данных",
)
private val mineSearchKinds = mapOf(
    "position" to "Позиция", "order" to "Заявка", "watch" to "Избранное", "copy" to "Копирование",
    "player" to "Автопилот", "saved" to "Сохранённый поиск",
)

internal data class SearchRoute(val phrase: String, val kind: String, val facets: Map<String, String>, val offset: Int, val saved: String?) {
    val home: Boolean get() = phrase.isBlank() && kind.isEmpty() && facets.isEmpty()

    fun endpoint(record: Boolean) = sitePath("/api/search/full", linkedMapOf(
        "q" to phrase, "kind" to kind.takeIf(String::isNotEmpty),
    ) + facets + mapOf("offset" to offset.toString(), "record" to if (record) "1" else null))

    companion object {
        fun from(route: String): SearchRoute {
            val query = siteQuery(route)
            return SearchRoute(
                query["q"].orEmpty().trim(), query["kind"].orEmpty().takeIf(searchKinds::containsKey).orEmpty(),
                query.filter { (name, value) -> name in searchFacetKeys && value.isNotEmpty() },
                query["offset"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0, query["saved"]?.takeIf(String::isNotEmpty),
            )
        }
    }
}

internal fun searchSavedRoute(saved: JSONObject): String {
    val params = saved.optJSONObject("params")
    val kind = saved.optString("kind", "all")
    val query = linkedMapOf<String, String?>(
        "q" to saved.optString("query").takeIf(String::isNotEmpty), "kind" to kind.takeUnless { it == "all" },
    )
    for (k in searchFacetKeys) params?.optString(k)?.takeIf(String::isNotBlank)?.let { query[k] = it }
    return sitePath("/search", query)
}

internal data class SearchOption(val key: String, val value: String, val label: String) {
    val id: String get() = "$key=$value"
}

internal data class SearchFacet(val label: String, val options: List<SearchOption>) {
    val keys: Set<String> get() = options.map { it.key }.toSet()
    val key: String get() = options.first().key

    fun selection(params: Map<String, String>, filters: JSONObject?): SearchOption? {
        fun current(name: String): String = params[name] ?: filters?.opt(name)
            ?.takeUnless { it == JSONObject.NULL || it == false }?.toString().orEmpty()
        return options.firstOrNull { it.value == current(it.key) && it.value.isNotEmpty() }
            ?: current(key).takeIf { it.isNotEmpty() && it != "none" }?.let { SearchOption(key, it, it) }
    }

    fun updateRoute(route: String, selection: String, filters: JSONObject?): String {
        val changes: MutableMap<String, String?> = keys.associateWith { k -> if (filters != null && !filters.isNull(k)) "none" else null }.toMutableMap()
        val selectedKey = selection.substringBefore('=')
        if (selection.isNotEmpty() && selectedKey in keys) changes[selectedKey] = selection.substringAfter('=')
        changes["offset"] = null
        return siteWithQuery(route, *changes.toList().toTypedArray())
    }
}

internal fun searchFacets(catalog: JSONObject, kind: String): List<SearchFacet> = catalog.optJSONArray(kind).list().mapNotNull { entry ->
    val options = entry.optJSONArray("options").list().map { SearchOption(it.getString("key"), it.getString("value"), it.getString("label")) }
    options.takeIf { it.isNotEmpty() }?.let { SearchFacet(entry.optString("label"), it) }
}

internal fun searchRemoveChip(route: String, phrase: String, chip: JSONObject): String {
    val span = chip.optJSONArray("span")
    val next = if (span != null && span.length() >= 2) {
        val start = span.optInt(0).coerceIn(0, phrase.length)
        val end = span.optInt(1).coerceIn(start, phrase.length)
        (phrase.substring(0, start) + " " + phrase.substring(end)).replace(Regex("\\s+"), " ").trim()
    } else phrase
    return siteWithQuery(route, "q" to next.takeIf(String::isNotEmpty), "offset" to null, chip.optString("key") to null)
}

internal fun searchSubmitRoute(route: String, input: String): String =
    siteWithQuery(route, "q" to input.trim().takeIf(String::isNotEmpty), "offset" to null)

internal fun searchReset(route: String): String =
    siteWithQuery(route, *((searchFacetKeys + "offset").map { it to null }.toTypedArray()))

internal fun searchSafeRoute(route: String): String? =
    route.takeIf { it.startsWith("/") && !it.startsWith("//") && '\\' !in it && it.none { char -> char.isISOControl() } }

internal fun searchVisitBody(row: JSONObject): JSONObject? {
    val kind = row.optString("kind")
    val url = searchSafeRoute(row.optString("url")) ?: return null
    val key = row.optString("key")
    if (kind in setOf("command", "query", "all") || kind.isBlank() || key.isBlank()) return null
    val label = when (kind) {
        "event" -> "Рынок"; "trader" -> "Трейдер"; "tag" -> "Тег"; else -> mineSearchKinds[kind].orEmpty()
    }
    return JSONObject().put("kind", kind).put("key", key).put("title", row.optString("title"))
        .put("subtitle", label).put("image", row.optString("image")).put("url", url)
}

internal class SearchSession internal constructor(private val scope: CoroutineScope) {
    private var lastPhrase = ""
    private var cachedHome: JSONObject? = null
    private var cachedGuest = false
    private var cachedApi: Api? = null
    var homeRevision by mutableIntStateOf(0)
        private set

    fun record(phrase: String, guest: Boolean): Boolean {
        if (guest || phrase == lastPhrase) return false
        lastPhrase = phrase
        if (phrase.isBlank()) return false
        invalidate()
        return true
    }

    fun markSaved(phrase: String) { lastPhrase = phrase }
    fun invalidate() {
        cachedHome = null
        homeRevision++
    }

    suspend fun paletteHome(api: Api, guest: Boolean): JSONObject {
        cachedHome?.takeIf { cachedApi === api && cachedGuest == guest }?.let { return it }
        val revision = homeRevision
        return api.requireObject("/api/search/home").also { fetched ->
            currentCoroutineContext().ensureActive()
            if (homeRevision == revision) {
                cachedApi = api
                cachedGuest = guest
                cachedHome = fetched
            }
        }
    }

    fun visit(api: Api, row: JSONObject, guest: Boolean) {
        if (guest) return
        val payload = searchVisitBody(row) ?: return
        scope.launch {
            try {
                api.post("/api/search/visit", payload)
                invalidate()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // History is best effort and must not delay following the result.
            }
        }
    }
}

@Composable
internal fun rememberSearchSession(): SearchSession {
    val scope = rememberCoroutineScope()
    return remember(scope) { SearchSession(scope) }
}

internal data class SearchWinRate(val value: Double, val copied: Boolean)

internal fun searchWinRate(data: JSONObject): SearchWinRate? {
    val copy = browseFinite(data, "copy_wr")
    if (copy != null && data.optInt("copy_n") >= 15) return SearchWinRate(copy * 100, true)
    return browseFinite(data, "win_rate")?.let { SearchWinRate(it, false) }
}

internal fun searchOutcome(value: String) = when (value) { "Yes" -> "Да"; "No" -> "Нет"; else -> value }

internal fun searchPrice(value: Double?): String {
    if (value == null || !value.isFinite()) return "—"
    val rounded = Math.round(value * 1000) / 1000.0
    if (value > 0 && rounded == 0.0) return "<$0,001"
    val decimals = if ((rounded < .04 || rounded > .96) && Math.round(rounded * 1000) % 10 != 0L) 3 else 2
    return "$" + String.format(Locale.forLanguageTag("ru-RU"), "%.${decimals}f", rounded)
}

internal fun searchDate(text: String): String {
    val timestamp = try { Instant.parse(text).toEpochMilli() } catch (_: Exception) { return text.take(10) }
    return SimpleDateFormat("d MMM yyyy", Locale.forLanguageTag("ru-RU")).format(Date(timestamp))
}

internal fun searchShort(key: String): String = if (key.length > 10) key.take(6) + "…" + key.takeLast(4) else key

internal fun JSONObject.searchData(): JSONObject = optJSONObject("data") ?: JSONObject()

internal fun searchLead(data: JSONObject): String {
    val first = data.optJSONArray("top")?.optJSONObject(0) ?: return ""
    return searchOutcome(first.optString("name")) + " " + searchPrice(browseFinite(first, "price"))
}

internal fun searchItemMeta(item: JSONObject): String {
    val d = item.searchData()
    return when (item.optString("kind")) {
        "event" -> listOfNotNull(searchLead(d).takeIf(String::isNotEmpty),
            browseFinite(d, "volume24h")?.takeIf { it != 0.0 }?.let { "${browseCompact(it)} за 24 ч" },
            d.optString("end").takeIf(String::isNotEmpty)?.let { "до ${searchDate(it)}" }).joinToString(" · ")
        "trader" -> listOfNotNull(browseFinite(d, "pnl")?.let { browseCompact(it, true) },
            searchWinRate(d)?.let { "винрейт ${formatSearchPercent(it.value)}" },
            d.optInt("rank").takeIf { it > 0 }?.let { "#$it" }).joinToString(" · ").ifEmpty { searchShort(item.optString("key")) }
        "tag" -> if (d.isNull("count")) "Тег" else "${d.optInt("count")} событ."
        "position" -> "Позиция · ${searchOutcome(d.optString("outcome"))} · ${d.amount("value")} · ${d.optString("account")}"
        "order" -> "Заявка · " + (if (d.optString("side") == "buy") "покупка" else "продажа") +
            (browseFinite(d, "price")?.let { " по ${searchPrice(it)}" }.orEmpty())
        "player" -> if (d.optString("state") == "bench") "Автопилот · на скамейке" else "Автопилот · в составе"
        "saved" -> "Сохранённый поиск" + if (d.searchFlag("notify")) " · с оповещениями" else ""
        "copy" -> "Копирование · ${d.optString("profile")}" + if (d.optBoolean("paused")) " · на паузе" else ""
        "watch" -> "Избранное"
        else -> item.optString("subtitle")
    }
}

internal fun formatSearchPercent(value: Double): String =
    if (value > 0 && value < 1) String.format(Locale.forLanguageTag("ru-RU"), "%.1f%%", value) else "${Math.round(value)}%"

internal fun JSONArray?.searchStrings(): List<String> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf(String::isNotEmpty) }

internal val searchSorts = mapOf(
    "events" to listOf("" to "По релевантности", "hot" to "Горячие (24 ч)", "volume" to "По объёму",
        "liquidity" to "По ликвидности", "end" to "Скоро закончатся", "new" to "Новые"),
    "traders" to listOf("" to "По релевантности", "pnl" to "По прибыли", "wr" to "По винрейту", "networth" to "По капиталу"),
)

internal fun searchPhraseRoute(phrase: String, kind: String? = null): String =
    sitePath("/search", linkedMapOf("q" to phrase.trim().takeIf(String::isNotEmpty), "kind" to kind))

internal fun searchSavedIdRoute(id: String): String = sitePath("/search", mapOf("saved" to id))

internal fun searchSavedMeta(saved: JSONObject): String {
    val kind = saved.optString("kind", "all")
    return saved.optString("query") +
        (if (kind != "all") " · ${searchKinds[kind] ?: "Сделки"}" else "") +
        (if (saved.optInt("hits") > 0) " · новых найдено: ${saved.optInt("hits")}" else "")
}

internal fun searchCount(response: JSONObject, kind: String, rowCount: Int): Int {
    if (kind != "all") return response.optInt("total", rowCount)
    val groups = response.optJSONObject("groups") ?: return 0
    return groups.keys().asSequence().sumOf { key ->
        val group = groups.optJSONObject(key)
        group?.optInt("total", group.optJSONArray("rows")?.length() ?: 0) ?: 0
    }
}
