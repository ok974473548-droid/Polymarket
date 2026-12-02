package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.util.Locale

private val searchExamples = listOf("трамп", "трейдеры политика винрейт > 70% активные", "рынки дешевле $0,20 до конца недели",
    "киты купили да за сутки", "биткоин горячие", "@", "мои позиции", "ьшфьш")
private const val searchHomeTip = "Пишите фразой: «киты купили да трамп за сутки», «крипто 30–70¢ до конца недели», «@ трейдеры политика винрейт > 70%». Поиск сам разберёт тему, цену и срок."
private const val searchFacetsTip = "Выберите вкладку, чтобы уточнить поиск фильтрами. Условия можно писать и прямо в строке: «рынки до конца недели», «трейдеры капитал от 1 млн»."

@Composable
internal fun SearchScreen(
    api: Api, signedOut: () -> Unit, open: (String) -> Unit, route: String,
    replace: (String) -> Unit = open, guest: Boolean = false, login: () -> Unit = {}, session: SearchSession? = null,
    initialHome: JSONObject? = null,
) {
    val fallbackSession = rememberSearchSession()
    val history = session ?: fallbackSession
    val request = remember(route) { SearchRoute.from(route) }
    val providedHome = initialHome?.takeIf { request.home && request.saved == null }
    val context = LocalContext.current
    val wide = LocalConfiguration.current.screenWidthDp > 900
    val focus = LocalFocusManager.current
    val mutation = rememberSearchMutations(api, signedOut)
    val notice = rememberSearchNotice()
    val catalog = remember(context) {
        JSONObject(context.assets.open("search-facets.json").bufferedReader().use { it.readText() })
    }
    var input by rememberSaveable(route) { mutableStateOf(request.phrase) }
    var response by remember(api, request, guest) { mutableStateOf<JSONObject?>(null) }
    var error by remember(api, request, guest) { mutableStateOf<String?>(null) }
    var retry by remember(api, request, guest) { mutableIntStateOf(0) }
    var save by remember(request) { mutableStateOf(false) }
    val homeRevision = if (request.home && request.saved == null) history.homeRevision else 0
    val reload: () -> Unit = {
        if (response != null || error != null) {
            response = null
            error = null
            retry++
        }
    }
    val submit: () -> Unit = {
        focus.clearFocus()
        val target = searchSubmitRoute(route, input)
        if (target != route) open(target) else reload()
    }
    val follow: (JSONObject) -> Unit = { row ->
        searchSafeRoute(row.optString("url"))?.let {
            history.visit(api, row, guest)
            open(it)
        }
    }
    val bench: (JSONObject) -> Unit = { row ->
        mutation.send(searchBench(row.optString("key"))) {
            notice("${row.optString("title")} — на скамейке автопилота")
        }
    }
    val pageReads = LocalSitePageReads.current
    LaunchedEffect(api, request, guest, retry, homeRevision, providedHome, pageReads?.revision) {
        if (providedHome != null) return@LaunchedEffect
        error = null
        try {
            val saved = request.saved
            if (saved != null) {
                if (guest) {
                    replace("/search")
                    return@LaunchedEffect
                }
                val data = pageReads.trackRead { api.requireObject("/api/search/saved") }
                ensureActive()
                val row = data.optJSONArray("rows").list().firstOrNull { it.optString("id") == saved }
                if (row == null) {
                    notice("Сохранённый поиск не найден")
                    replace("/search")
                } else {
                    history.markSaved(row.optString("query"))
                    replace(searchSavedRoute(row))
                }
            } else if (request.home) {
                val refreshed = pageReads.trackRead { api.requireObject("/api/search/home") }
                ensureActive()
                if (history.homeRevision == homeRevision) response = refreshed
            } else {
                val record = history.record(request.phrase, guest)
                val data = pageReads.trackRead { api.requireObject(request.endpoint(record)) }
                ensureActive()
                val link = searchSafeRoute(data.optString("go"))
                if (link != null) replace(link) else response = data
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: SignedOut) {
            ensureActive()
            signedOut()
        } catch (failure: Exception) {
            ensureActive()
            if (request.home && request.saved == null) response = JSONObject()
            else error = failure.message ?: "Не удалось загрузить результаты поиска"
        }
    }
    MarketCardHost(api.takeIf { providedHome == null }, guest, signedOut) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalSiteDockClearance.current).padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (request.saved == null) {
                BrowseHeading("Поиск", "Пишите как думаете: по-русски, с опечатками, в любой раскладке, с условиями — «трейдеры политика винрейт > 70%».")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    BrowseField(input, { input = it }, "Трейдер, адрес 0x…, ссылка, рынок или условие", "Поиск", Modifier.weight(1f), submit = submit)
                    PilotButton("Найти", primary = true, onClick = submit)
                }
            }
            val data = providedHome ?: response
            val failure = error
            when {
                failure != null -> ErrorCard(failure, reload)
                request.saved != null -> Placeholder(110)
                request.home -> {
                    if (wide) SearchTip(searchHomeTip)
                    if (data == null) Placeholder(140)
                    else SearchHome(data, guest, follow, open, login, mutation::busy) { command ->
                        mutation.send(command) {
                            response = searchHomeAfterWrite(response ?: data, command)
                            history.invalidate()
                        }
                    }
                }
                data == null -> Placeholder(138)
                else -> {
                    val kind = data.optString("kind", request.kind.ifBlank { "all" })
                    val facets = searchFacets(catalog, kind)
                    SearchChips(route, request, data, facets, open)
                    SiteScrollableSegment(searchKinds.entries.filter { !guest || it.key != "mine" }.map { it.key to it.value }, kind) {
                        open(siteWithQuery(route, "kind" to it, "offset" to null))
                    }
                    val resultContent: @Composable ColumnScope.() -> Unit = {
                        SearchCountBar(data, kind, route, open) { if (guest) login() else save = true }
                        SearchNotes(data)
                        SearchResults(data, kind, request, route, guest, login, follow, open,
                            benchBusy = { mutation.busy(searchBenchKey(it)) }, bench = bench)
                    }
                    if (wide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.width(210.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SearchFacetBar(route, request, data, facets, true, open)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), content = resultContent)
                    } else {
                        SearchFacetBar(route, request, data, facets, false, open)
                        resultContent()
                    }
                }
            }
        }
    }
    if (save) {
        val kind = response?.optString("kind")?.takeIf(String::isNotEmpty) ?: request.kind.ifBlank { "all" }
        SearchSaveSheet(request, kind, busy = mutation.busy(searchCreateKey), close = { save = false }) { command ->
            mutation.send(command) {
                history.invalidate()
                save = false
                notice("Поиск сохранён")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchChips(route: String, request: SearchRoute, result: JSONObject, facets: List<SearchFacet>, open: (String) -> Unit) {
    val parsed = result.optJSONObject("parsed")
    val chips = parsed?.optJSONArray("chips").list()
    val words = parsed?.optJSONArray("words").list().filter { it.optString("en").isNotBlank() }
    val explicit = request.facets.filter { (name, value) -> name != "sort" && value != "none" }
    if (chips.isEmpty() && explicit.isEmpty() && words.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (chip in chips) BrowseChip(chip.optString("label"), remove = { open(searchRemoveChip(route, request.phrase, chip)) })
        for ((key, value) in explicit) {
            val facet = facets.firstOrNull { key in it.keys }
            val label = facet?.options?.firstOrNull { it.key == key && it.value == value }?.label ?: value
            BrowseChip(if (facet == null) label else "${facet.label}: $label", removeLabel = "Убрать фильтр",
                remove = { open(siteWithQuery(route, key to null, "offset" to null)) })
        }
        for (word in words) BrowseChip("${word.optString("word")} → ${word.optString("en")}")
    }
}

@Composable
private fun SearchFacetBar(
    route: String, request: SearchRoute, result: JSONObject, facets: List<SearchFacet>, stacked: Boolean, open: (String) -> Unit,
) {
    if (facets.isEmpty()) {
        if (stacked) SearchTip(searchFacetsTip)
        return
    }
    val filters = result.optJSONObject("filters")
    val controls: @Composable () -> Unit = {
        for (facet in facets) {
            val selected = facet.selection(request.facets, filters)
            val custom = selected?.takeUnless { it in facet.options }
            val options = listOf("" to "Любой") + listOfNotNull(custom?.let { it.id to it.label }) + facet.options.map { it.id to it.label }
            Column(if (stacked) Modifier.fillMaxWidth() else Modifier.width(170.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(facet.label.uppercase(Locale.ROOT), color = Nb.muted, fontSize = 11.sp)
                NbSelect(options, selected?.id.orEmpty(), { open(facet.updateRoute(route, it, filters)) }, label = facet.label)
            }
        }
        PilotButton("Сбросить фильтры") { open(searchReset(route)) }
    }
    if (stacked) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { controls() }
    else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom) { controls() }
}

@Composable
private fun SearchTip(text: String) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Nb.brandSoft).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Ic.Bolt, null, Modifier.size(16.dp), Nb.brand)
        Text(text, color = Nb.text2, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchCountBar(result: JSONObject, kind: String, route: String, open: (String) -> Unit, save: () -> Unit) {
    val sortOptions = searchSorts[kind].orEmpty()
    val rows = result.optJSONArray("rows").list()
    val count = searchCount(result, kind, rows.size)
    val scanned = result.optJSONArray("scanned").list().size
    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(if (kind == "trades") "Сделок: $count" + if (scanned > 0) " на $scanned рынках" else ""
            else "Найдено: $count", color = Nb.muted, fontSize = 12.sp)
        if (sortOptions.isNotEmpty()) NbSelect(sortOptions, result.optString("sort").takeIf { selected -> sortOptions.any { it.first == selected } }.orEmpty(), { choice ->
            val fromPhrase = result.optJSONObject("parsed")?.optString("sort").orEmpty().takeUnless { it == "null" }.orEmpty()
            val value = choice.ifEmpty { if (fromPhrase.isNotEmpty()) "none" else "" }
            open(siteWithQuery(route, "sort" to value.takeIf(String::isNotEmpty), "offset" to null))
        }, Modifier.widthIn(min = 128.dp, max = 172.dp), label = "Сортировка")
        PilotButton("Сохранить поиск", icon = Ic.Bell, onClick = save)
    }
}

@Composable
private fun SearchNotes(result: JSONObject) {
    val notes = result.optJSONArray("notes").searchStrings().take(4)
    val groups = result.optJSONObject("groups")
    val relaxed = result.optBoolean("relaxed") || searchGroups.any { groups?.optJSONObject(it)?.optBoolean("relaxed") == true }
    if (notes.isNotEmpty()) SearchTip("Понял как: " + notes.joinToString(", "))
    if (relaxed) SearchTip("В выбранной категории ничего нет — показаны результаты без неё.")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchResults(
    data: JSONObject, kind: String, request: SearchRoute, route: String, guest: Boolean, login: () -> Unit,
    follow: (JSONObject) -> Unit, open: (String) -> Unit, benchBusy: (String) -> Boolean, bench: (JSONObject) -> Unit,
) {
    val render: @Composable (List<JSONObject>) -> Unit = { rows ->
        SearchList { rows.forEach { SearchResultItem(it, guest, login, follow, open, benchBusy, bench) } }
    }
    when (kind) {
        "all" -> {
            val groups = data.optJSONObject("groups")
            var any = false
            for (group in searchGroups.filter { !guest || it != "mine" }) {
                val section = groups?.optJSONObject(group)
                val rows = section?.optJSONArray("rows").list()
                if (rows.isEmpty()) continue
                any = true
                val title = searchKinds[group].orEmpty()
                val total = section?.optInt("total", rows.size) ?: rows.size
                SearchGroupHeading("$title  $total", if (total > rows.size || group != "mine") "Все ${title.lowercase(Locale.ROOT)} →" else null) {
                    open(siteWithQuery(route, "kind" to group, "offset" to null))
                }
                render(rows)
            }
            if (!any) Empty("Ничего не найдено", "По «${request.phrase}» нет совпадений. Проверьте написание или упростите запрос.")
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Nb.brandSoft)
                .clickable { open(siteWithQuery(route, "kind" to "trades", "offset" to null)) }.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Bolt, null, Modifier.size(17.dp), Nb.brand)
                Column(Modifier.weight(1f)) {
                    Text("Сделки по запросу", color = Nb.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Последние сделки на подходящих рынках — с фильтрами по сумме, стороне и периоду", color = Nb.muted, fontSize = 11.sp)
                }
                Icon(Ic.Arrow, null, Modifier.size(14.dp), Nb.brand)
            }
        }
        "trades" -> {
            val scanned = data.optJSONArray("scanned").list()
            if (scanned.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Рынки:", color = Nb.muted, fontSize = 11.sp)
                for (row in scanned) {
                    val route = marketRoute(row.optString("slug"))
                    BrowseChip(row.optString("title"), open = { open(route) }, openModifier = Modifier.eventLinkPreview(route))
                }
            }
            val rows = data.optJSONArray("rows").list()
            if (rows.isEmpty()) Empty("Сделок не найдено", "Ослабьте условия: уменьшите сумму или увеличьте период.")
            else SearchTradeTable(rows, open)
        }
        else -> {
            val rows = data.optJSONArray("rows").list()
            if (rows.isEmpty()) Empty("Ничего не найдено", "Попробуйте убрать часть условий или поискать во вкладке «Всё».")
            else render(rows)
            val total = data.optInt("total", rows.size)
            if (total > 50) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                if (request.offset > 0) PilotButton("‹ Назад") {
                    open(siteWithQuery(route, "offset" to (request.offset - 50).takeIf { it > 0 }?.toString()))
                }
                Text("${request.offset + 1}–${minOf(total, request.offset + 50)} из $total", Modifier.padding(horizontal = 7.dp),
                    color = Nb.muted, fontSize = 12.sp)
                if (request.offset + 50 < total) PilotButton("Дальше ›") {
                    open(siteWithQuery(route, "offset" to (request.offset + 50).toString()))
                }
            }
        }
    }
}

@Composable
internal fun SearchGroupHeading(title: String, action: String? = null, enabled: Boolean = true, click: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, color = Nb.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        if (action != null) Text(action, Modifier.clickable(enabled = enabled, onClick = click).padding(4.dp),
            color = if (enabled) Nb.brand else Nb.muted, fontSize = 12.sp)
    }
}

@Composable
private fun SearchList(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Nb.card).border(1.dp, Nb.line, shape), content = content)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchHome(
    data: JSONObject, guest: Boolean, follow: (JSONObject) -> Unit, open: (String) -> Unit, login: () -> Unit,
    busy: (String) -> Boolean, change: (SearchWrite) -> Unit,
) {
    SearchGroupHeading("Попробуйте")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        for (example in searchExamples) BrowseChip(example, open = { open(searchPhraseRoute(example)) })
    }
    val saved = if (guest) emptyList() else data.optJSONArray("saved").list()
    if (saved.isNotEmpty()) {
        SearchGroupHeading("Сохранённые поиски")
        SearchList { saved.forEach { row ->
            val id = row.optString("id")
            val notify = row.searchFlag("notify")
            val sending = busy(searchSavedKey(id))
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable { open(searchSavedIdRoute(id)) }, horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    SearchIdentityIcon(JSONObject())
                    Column {
                        Text(row.optString("name"), color = Nb.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(searchSavedMeta(row), color = Nb.muted, fontSize = 11.sp, maxLines = 2)
                    }
                }
                SearchIconButton(if (notify) "Оповещения вкл." else "Оповещать", Ic.Bell, checked = notify, enabled = !sending) {
                    change(searchSavedNotify(id, !notify))
                }
                SearchIconButton("Удалить", null, glyph = "×", enabled = !sending) { change(searchSavedDelete(id)) }
            }
        } }
    }
    val recent = if (guest) emptyList() else data.optJSONArray("recent").searchStrings()
    if (recent.isNotEmpty()) {
        SearchGroupHeading("Недавние запросы", "Очистить историю", enabled = !busy(searchClearHistoryKey)) { change(searchClearHistory()) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            for (query in recent) BrowseChip(query, open = { open(searchPhraseRoute(query)) })
        }
    }
    val trending = data.optJSONArray("trending").list()
    if (trending.isNotEmpty()) {
        SearchGroupHeading("Сейчас популярно")
        SearchList { trending.forEach { SearchResultItem(it, guest, login, follow, open) {} } }
    }
    val index = data.optJSONObject("index")
    val counts = index?.let { "${it.optInt("events")} рынков, ${it.optInt("traders")} трейдеров, ${it.optInt("tags")} тегов" } ?: "—"
    Text("В индексе: $counts. Индекс обновляется в фоне.", color = Nb.muted, fontSize = 11.sp)
}

@Composable
private fun SearchSaveSheet(request: SearchRoute, kind: String, busy: Boolean, close: () -> Unit, save: (SearchWrite) -> Unit) {
    val label = searchKinds[kind] ?: "Сделки"
    var name by rememberSaveable { mutableStateOf(request.phrase.ifEmpty { if (kind == "all") "Поиск" else label }.take(80)) }
    var notify by rememberSaveable { mutableStateOf(kind == "events" || kind == "trades") }
    var pinned by rememberSaveable { mutableStateOf(true) }
    val submit: () -> Unit = {
        if (!busy) saveSearch(request, kind, name, notify, pinned)?.let(save)
    }
    NbSheet("Сохранить поиск", close, canDismiss = { !busy }) {
        Text("Название", color = Nb.muted, fontSize = 12.sp)
        BrowseField(name, { if (!busy) name = it.take(80) }, "Название", "Название", submit = submit)
        val detail = "Запрос: ${request.phrase.ifEmpty { "—" }}" +
            (if (kind == "all") "" else " · $label") + (if (request.facets.isEmpty()) "" else " · фильтров: ${request.facets.size}")
        Text(detail, color = Nb.text2, fontSize = 12.sp)
        CandidateToggle(notify, { if (!busy) notify = it }, "Оповещать о новых результатах")
        Text("Проверка раз в 5 минут. Уведомление придёт в колокольчик, когда появится новый рынок, трейдер или сделка.",
            color = Nb.muted, fontSize = 11.sp, lineHeight = 16.sp)
        CandidateToggle(pinned, { if (!busy) pinned = it }, "Показывать в быстром поиске")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            PilotButton("Отмена", enabled = !busy, onClick = close)
            PilotButton("Сохранить", enabled = !busy && name.isNotBlank(), primary = true, onClick = submit)
        }
    }
}
