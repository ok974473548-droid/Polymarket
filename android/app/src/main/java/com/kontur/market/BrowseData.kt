package com.kontur.market

import java.net.URLDecoder
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

internal val browseCategories = linkedMapOf(
    "politics" to "Политика", "sports" to "Спорт", "crypto" to "Крипто", "esports" to "Киберспорт",
    "finance" to "Финансы", "geopolitics" to "Геополитика", "tech" to "Технологии", "culture" to "Культура",
    "economy" to "Экономика", "weather" to "Погода", "ai" to "ИИ", "elections" to "Выборы", "mentions" to "Упоминания",
)

internal val browseMarketSort = linkedMapOf(
    "oi" to "По открытому интересу", "volume" to "По объёму 24 ч", "liquidity" to "По ликвидности", "new" to "Сначала новые",
)

internal val browseMarketTitles = mapOf(
    "oi" to "Топ рынков по открытому интересу", "volume" to "Топ рынков по объёму за 24 ч",
    "liquidity" to "Топ рынков по ликвидности", "new" to "Новые рынки",
)

internal fun encodeSitePart(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

internal fun decodeSitePart(value: String): String = try {
    URLDecoder.decode(value, "UTF-8")
} catch (_: IllegalArgumentException) {
    value
}

internal fun siteQuery(route: String): Map<String, String> =
    route.substringAfter('?', "").substringBefore('#').split('&').filter { it.isNotEmpty() }.fold(linkedMapOf()) { map, pair ->
        map.apply { putIfAbsent(decodeSitePart(pair.substringBefore('=')), decodeSitePart(pair.substringAfter('=', ""))) }
    }

internal fun sitePath(path: String, parameters: Map<String, String?>): String {
    val query = parameters.mapNotNull { (name, value) -> value?.let { "${encodeSitePart(name)}=${encodeSitePart(value)}" } }
    return if (query.isEmpty()) path else path + "?" + query.joinToString("&")
}

internal fun siteWithQuery(route: String, vararg parameters: Pair<String, String?>): String =
    sitePath(route.substringBefore('?').substringBefore('#'), siteQuery(route) + parameters.toMap())

internal data class BrowseMarketRoute(val slug: String?, val category: String, val order: String) {
    val catalogTag: String get() = slug ?: category
    val sectionTitle: String get() = when {
        slug != null -> "События"
        category.isNotEmpty() -> "${browseCategories.getValue(category)} · ${browseMarketTitles.getValue(order)}"
        else -> browseMarketTitles.getValue(order)
    }

    fun endpoint(offset: Int): String = sitePath("/api/markets", linkedMapOf(
        "order" to order, "tag" to catalogTag, "offset" to offset.toString(),
    ))

    companion object {
        fun from(route: String): BrowseMarketRoute {
            val query = siteQuery(route)
            val tail = route.substringBefore('?').removePrefix("/tags/").takeIf { route.startsWith("/tags/") }
            val slug = tail?.let(::decodeSitePart)?.takeIf(String::isNotEmpty)
            val category = query["category"].orEmpty().takeIf(browseCategories::containsKey).orEmpty()
            val order = query["sort"]?.takeIf { it in browseMarketSort && (slug == null || it != "liquidity") } ?: "oi"
            return BrowseMarketRoute(slug, if (slug == null) category else "", order)
        }
    }
}

internal data class ScreenerOption(val value: String, val label: String)

internal val screenerChoices = linkedMapOf(
    "cat" to listOf(ScreenerOption("", "любой темы")) + browseCategories.values.map { ScreenerOption(it.lowercase(), it) },
    "price" to listOf(
        ScreenerOption("", "любая"), ScreenerOption("цена до 30¢", "до 30¢"),
        ScreenerOption("цена 30-70¢", "30–70¢"), ScreenerOption("цена от 70¢", "от 70¢"), ScreenerOption("цена от 90¢", "от 90¢"),
    ),
    "vol" to listOf(
        ScreenerOption("", "любой"), ScreenerOption("объём от $10k", "от $10 тыс."),
        ScreenerOption("объём от $100k", "от $100 тыс."), ScreenerOption("объём от $1m", "от $1 млн"),
    ),
    "end" to listOf(
        ScreenerOption("", "когда угодно"), ScreenerOption("до завтра", "до завтра"),
        ScreenerOption("до конца недели", "до конца недели"), ScreenerOption("до конца месяца", "до конца месяца"),
    ),
)

internal fun screenerPhrase(values: Map<String, String>): String =
    screenerChoices.keys.mapNotNull { key ->
        screenerChoices.getValue(key).firstOrNull { it.value.isNotEmpty() && it.value == values[key] }?.value
    }.joinToString(" ").ifEmpty { "рынки" }

internal data class BrowseCatalog(
    val cards: List<JSONObject> = emptyList(),
    val nextOffset: Int = 0,
    val hasMore: Boolean = true,
) {
    fun append(page: List<JSONObject>): BrowseCatalog = BrowseCatalog(
        cards = (cards + page).distinctBy(::browseCardKey),
        nextOffset = nextOffset + 20,
        hasMore = page.size >= 20,
    )

    fun refresh(page: List<JSONObject>): BrowseCatalog {
        if (cards.isEmpty()) return BrowseCatalog().append(page)
        val bySlug = page.associateBy(::browseCardKey)
        return copy(cards = cards.map { bySlug[browseCardKey(it)] ?: it })
    }
}

internal fun browseCardKey(row: JSONObject): String = row.optString("slug").ifEmpty { row.optString("id").ifEmpty { row.toString() } }

internal fun browseMarketPage(payload: Any): List<JSONObject> = when (payload) {
    is JSONArray -> payload.list()
    is JSONObject -> payload.optJSONArray("data")?.list() ?: throw ApiError(
        payload.optString("error").takeIf(String::isNotBlank) ?: "Сервер вернул неожиданный ответ",
    )
    else -> throw ApiError("Сервер вернул неожиданный ответ")
}

internal data class WatchTab(val slug: String, val title: String, val kind: String, val emptyAction: String, val selectionRoute: String)

internal val browseWatchTabs = listOf(
    WatchTab("traders", "Трейдеры", "trader", "Найти трейдеров", "/traders"),
    WatchTab("markets", "Рынки", "event", "Открыть рынки", "/markets"),
    WatchTab("tags", "Теги", "tag", "Открыть теги", "/tags"),
)

internal fun browseWatchTab(route: String): WatchTab = browseWatchTabs.firstOrNull { it.slug == siteQuery(route)["tab"] } ?: browseWatchTabs.first()

internal fun watchDestination(kind: String, key: String): String = when (kind) {
    "trader" -> "/traders/"
    "event" -> "/event/"
    else -> "/tags/"
} + encodeSitePart(key)

internal fun watchDetailEndpoint(kind: String, key: String): String? = when (kind) {
    "trader" -> sitePath("/api/trader", mapOf("wallet" to key))
    "event" -> sitePath("/api/event", mapOf("slug" to key))
    else -> null
}
