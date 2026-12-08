package com.kontur.market

import org.json.JSONObject
import java.util.Locale

internal val paletteQuickPhrases = listOf("киты купили за сутки", "крипто 30–70¢ до конца недели", "выборы",
    "@ трейдеры в форме", "рынки дороже 90¢", "bitcoin")
internal val palettePrefixes = listOf("@" to "трейдеров", "#" to "теги", "$" to "рынки", ">" to "команды")
private val palettePrefixPattern = Regex("^[@#$>]\\s*")

private data class PaletteCommand(val title: String, val route: String, val icon: String, val terms: String)

private val paletteCommandList = listOf(
    PaletteCommand("Главная", "/", "home", "главная home"),
    PaletteCommand("Трейдеры — рейтинг", "/traders", "users", "трейдеры рейтинг лидеры traders"),
    PaletteCommand("Рынки", "/markets", "chart", "рынки события markets"),
    PaletteCommand("Автопилот", "/autopilot", "pilot", "автопилот autopilot"),
    PaletteCommand("Кандидаты автопилота", "/autopilot?tab=candidates", "pilot", "кандидаты автопилот"),
    PaletteCommand("Портфель", "/portfolio", "wallet", "портфель позиции"),
    PaletteCommand("Копирование", "/copy-trading", "copy", "копирование копитрейдинг copy"),
    PaletteCommand("Новое копирование", "/copy-trading/new", "copy", "новое копирование добавить"),
    PaletteCommand("Избранное", "/watchlist", "star", "избранное watchlist"),
    PaletteCommand("Теги", "/tags", "tag", "теги tags"),
    PaletteCommand("Расширенный поиск", "/search", "search", "поиск фильтры search"),
    PaletteCommand("Аналитика", "/analytics", "chart", "аналитика страх жадность обзор analytics"),
    PaletteCommand("Календарь событий", "/calendar", "chart", "календарь события скоро calendar"),
    PaletteCommand("Вилки и расхождения", "/arbitrage", "bolt", "вилки расхождения kalshi арбитраж arbitrage"),
    PaletteCommand("Мои кошельки", "/wallets", "wallet", "кошельки кошелёк limitless wallets"),
    PaletteCommand("API", "/api", "code", "api"),
)

internal data class PaletteSection(val title: String, val rows: List<JSONObject>, val more: Int = 0, val route: String? = null)
internal data class PaletteData(val sections: List<PaletteSection>, val chips: List<String> = emptyList(), val relaxed: Boolean = false) {
    val size: Int get() = sections.sumOf { it.rows.size }
}

internal fun palettePrefix(phrase: String, prefix: String): String = "$prefix " + palettePrefixPattern.replace(phrase, "")
internal fun paletteEndpoint(phrase: String): String = sitePath("/api/search", mapOf("q" to phrase.trim()))

internal fun paletteCommands(phrase: String): List<JSONObject> {
    val words = phrase.lowercase(Locale.ROOT).split(Regex("\\s+")).filter(String::isNotBlank)
    return paletteCommandList.filter { command -> words.all(command.terms::contains) }.map { item ->
        JSONObject().put("kind", "command").put("key", item.route).put("title", item.title)
            .put("url", item.route).put("icon", item.icon).put("subtitle", "Перейти")
    }
}

internal fun paletteHome(response: JSONObject, guest: Boolean): PaletteData {
    val recent = if (guest) emptyList() else response.optJSONArray("recent").searchStrings().map { title ->
        JSONObject().put("kind", "query").put("key", title).put("title", title).put("subtitle", "Повторить поиск")
    }
    val opened = if (guest) emptyList() else response.optJSONArray("opened").list().mapNotNull { item ->
        val key = item.optString("key")
        val url = searchSafeRoute(item.optString("url")) ?: return@mapNotNull null
        JSONObject().put("kind", key.substringBefore(":")).put("key", key.substringAfter(":", ""))
            .put("histKey", key).put("title", item.optString("title")).put("image", item.optString("image"))
            .put("url", url).put("subtitle", item.optString("subtitle"))
    }
    val saved = if (guest) emptyList() else response.optJSONArray("saved").list().take(5).map { item ->
        val id = item.optString("id")
        JSONObject().put("kind", "saved").put("key", id).put("title", item.optString("name"))
            .put("url", searchSavedIdRoute(id)).put("data", JSONObject().put("notify", item.searchFlag("notify")))
    }
    return PaletteData(listOf(
        PaletteSection("Недавние запросы", recent), PaletteSection("Вы открывали", opened),
        PaletteSection("Сохранённые поиски", saved), PaletteSection("Сейчас популярно", response.optJSONArray("trending").list()),
        PaletteSection("Трейдеры в ударе", response.optJSONArray("top_traders").list().take(3)),
        PaletteSection("Команды", paletteCommands("").take(4)),
    ).filter { it.rows.isNotEmpty() })
}

internal fun paletteResults(raw: JSONObject, phrase: String, guest: Boolean): PaletteData {
    val response = if (raw.has("fetched")) raw.optJSONObject("data") ?: raw else raw
    searchSafeRoute(response.optString("go"))?.let { target ->
        val title = if (target.startsWith("/traders/")) "Открыть профиль трейдера " + searchShort(target.substringAfter("/traders/").substringBefore('?'))
            else "Открыть $target"
        val row = JSONObject().put("kind", "command").put("key", target).put("title", title).put("url", target)
            .put("icon", "arrow").put("subtitle", "Распознана ссылка или адрес")
        return PaletteData(listOf(PaletteSection("Переход", listOf(row))))
    }
    val groups = response.optJSONObject("groups")
    val parsed = response.optJSONObject("parsed")
    val kind = parsed?.optString("kind").orEmpty()
    val order = when (kind) {
        "traders" -> listOf("traders", "events", "tags", "mine")
        "mine" -> listOf("mine")
        else -> listOf("events", "mine", "traders", "tags")
    }
    val sections = order.filter { !guest || it != "mine" }.mapNotNull { key ->
        val group = groups?.optJSONObject(key) ?: return@mapNotNull null
        val rows = group.optJSONArray("rows").list()
        if (rows.isEmpty()) return@mapNotNull null
        val count = group.optInt("total", rows.size)
        PaletteSection(searchKinds[key].orEmpty(), if (key == "mine" && kind != "mine") rows.take(3) else rows,
            (count - rows.size).coerceAtLeast(0), searchPhraseRoute(phrase, key))
    }.toMutableList()
    val all = searchPhraseRoute(phrase)
    val trades = response.opt("trades")
    if (trades != null && trades != JSONObject.NULL && trades != false) {
        sections += PaletteSection("Сделки", listOf(paletteAllResult("trades", "Показать сделки по запросу", all,
            "Поиск по последним сделкам на подходящих рынках").put("icon", "bolt")))
    }
    val commands = paletteCommands(phrase).take(3)
    if (commands.isNotEmpty()) sections += PaletteSection("Команды", commands)
    sections += PaletteSection("", listOf(paletteAllResult("all", "Все результаты по «$phrase»", all, "Фильтры, сортировка, сохранение поиска")))
    val chips = parsed?.optJSONArray("chips").list().map { it.optString("label") }.filter(String::isNotBlank)
    val kindLabel = searchKinds[kind] ?: "Сделки"
    return PaletteData(sections, listOf(kindLabel).filter { kind.isNotEmpty() && it !in chips } + chips +
        response.optJSONArray("notes").searchStrings().take(3),
        searchGroups.any { groups?.optJSONObject(it)?.optBoolean("relaxed") == true })
}

private fun paletteAllResult(key: String, title: String, route: String, description: String): JSONObject =
    JSONObject().put("kind", "all").put("key", key).put("title", title).put("url", route).put("subtitle", description)

internal fun paletteForget(row: JSONObject): JSONObject? = when {
    row.optString("kind") == "query" -> JSONObject().put("kind", "query").put("value", row.optString("title"))
    row.optString("histKey").isNotEmpty() -> JSONObject().put("kind", "open").put("value", row.optString("histKey"))
    else -> null
}

internal fun paletteMarkRange(title: String, phrase: String): IntRange? {
    val folded = title.lowercase(Locale.ROOT)
    val word = palettePrefixPattern.replace(phrase, "").trim().lowercase(Locale.ROOT)
        .split(Regex("\\s+")).firstOrNull { it.length > 2 && folded.contains(it) } ?: return null
    val start = folded.indexOf(word)
    return (start until start + word.length).takeIf { it.last < title.length }
}
