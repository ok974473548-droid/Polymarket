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
    /** The next page; closed events are left out, but «more» still follows the server's full page. */
    fun append(page: List<JSONObject>): BrowseCatalog = BrowseCatalog(
        cards = (cards + page.filterNot(::browseCardClosed)).distinctBy(::browseCardKey),
        nextOffset = nextOffset + 20,
        hasMore = page.size >= 20,
    )

    fun refresh(page: List<JSONObject>): BrowseCatalog = merge(0, page)

    /**
     * 3.14 (Р3): a fresh copy of the page at [offset] — prices of the cards on it change, closed events leave the list,
     * and the first page also brings the markets that have just risen into the top.
     */
    fun merge(offset: Int, page: List<JSONObject>): BrowseCatalog {
        if (cards.isEmpty()) return BrowseCatalog().append(page)
        val fresh = page.associateBy(::browseCardKey)
        var next = cards.map { fresh[browseCardKey(it)] ?: it }.filterNot(::browseCardClosed)
        if (offset == 0) {
            val known = next.mapTo(HashSet(), ::browseCardKey)
            next = page.filter { browseCardKey(it) !in known && !browseCardClosed(it) } + next
        }
        return copy(cards = next.distinctBy(::browseCardKey))
    }

    /** The pages to read again: the first one and those on the screen now ([visible] — indexes of cards). */
    fun refreshOffsets(visible: Collection<Int>): List<Int> =
        (listOf(0) + visible.map { it / 20 * 20 }).filter { it < nextOffset.coerceAtLeast(20) }.distinct().sorted()
}

/** 3.14 (Р5): an event that has ended — or whose every question has — is not offered for trading. */
internal fun browseCardClosed(card: JSONObject): Boolean {
    if (card.optBoolean("closed")) return true
    val contracts = card.optJSONArray("contracts").list()
    return contracts.isNotEmpty() && contracts.all { it.optBoolean("closed") }
}

/** 3.14 (Р1): a topic's page is named by the star, then by the link (?l=), and only then by its address. */
internal fun browseTagTitle(saved: String?, route: String, slug: String): String =
    saved?.takeIf(String::isNotBlank) ?: siteQuery(route)["l"]?.trim()?.takeIf(String::isNotEmpty)
        ?: slug.replace('-', ' ').replaceFirstChar { it.uppercase() }

internal fun browseMarketsWord(count: Int): String {
    val n = count % 100
    return when {
        n in 11..14 -> "рынков"
        n % 10 == 1 -> "рынок"
        n % 10 in 2..4 -> "рынка"
        else -> "рынков"
    }
}

/** 3.14 (Р19): what the list holds now — shown so far, or all of them once the end is reached. */
internal fun browseListTitle(count: Int, more: Boolean): String =
    if (more) "Показано ${browseInteger(count)} ${browseMarketsWord(count)}" else "Всего ${browseInteger(count)} ${browseMarketsWord(count)}"

private val browseServiceTags = setOf("all", "featured", "recurring", "hide-from-new", "parent-for-derivative", "earn-4", "rewards-20-4pt5-50")

/** 3.14 (Р20): topics that come up most often next to this one, from the tags of the markets already shown. */
internal fun browseRelatedTags(cards: List<JSONObject>, current: String?, limit: Int = 8): List<Pair<String, String>> {
    val counts = linkedMapOf<String, Int>()
    val labels = hashMapOf<String, String>()
    cards.forEach { card ->
        card.optJSONArray("tags").list().forEach { tag ->
            val slug = tag.optString("slug")
            val label = tag.optString("label").trim()
            if (slug.isNotBlank() && label.isNotBlank() && slug != current && slug !in browseServiceTags && "hide" !in slug) {
                counts[slug] = (counts[slug] ?: 0) + 1
                labels.putIfAbsent(slug, label)
            }
        }
    }
    return counts.entries.filter { it.value >= 2 }.sortedByDescending { it.value }.take(limit).map { it.key to labels.getValue(it.key) }
}

/** The moment an event ends, in seconds, or null when the date cannot be read. */
internal fun marketEndSec(end: String): Long? {
    if (end.isBlank()) return null
    return runCatching { java.time.Instant.parse(end).epochSecond }.getOrNull()
        ?: runCatching { java.time.OffsetDateTime.parse(end).toEpochSecond() }.getOrNull()
        ?: runCatching { java.time.LocalDate.parse(end, java.time.format.DateTimeFormatter.ISO_DATE)
            .atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond() }.getOrNull()
}

/** 3.14 (Р16): the markets that end within [hours] — soonest first, without repeats and closed ones. */
internal fun browseEndingSoon(cards: List<JSONObject>, now: Long, hours: Int = 48, limit: Int = 8): List<JSONObject> =
    cards.distinctBy(::browseCardKey).filterNot(::browseCardClosed)
        .mapNotNull { card -> marketEndSec(card.optString("end"))?.takeIf { it > now && it - now <= hours * 3600L }?.let { card to it } }
        .sortedBy { it.second }.take(limit).map { it.first }

/** 3.14 (Р23): ready phrases under the screener — the same words it builds itself. */
internal val screenerExamples = listOf(
    "крипто до конца недели", "политика цена от 70¢", "спорт до завтра", "цена до 30¢ объём от $100k", "объём от $1m до конца месяца",
)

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
