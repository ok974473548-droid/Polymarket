package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import org.json.JSONObject

private data class PaletteEntry(
    val id: String, val section: PaletteSection? = null, val row: JSONObject? = null, val index: Int = -1,
)

@Composable
internal fun SearchPalette(
    api: Api, initial: String, guest: Boolean, searchSession: SearchSession,
    close: () -> Unit, open: (String) -> Unit, login: () -> Unit, signedOut: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val mutation = rememberSearchMutations(api, signedOut)
    val notice = rememberSearchNotice()
    val width = LocalConfiguration.current.screenWidthDp
    val compact = width <= 760
    var input by rememberSaveable(initial) { mutableStateOf(initial) }
    val query = input.trim()
    var result by remember(api, guest, query) { mutableStateOf<PaletteData?>(null) }
    var failure by remember(api, guest, query) { mutableStateOf<String?>(null) }
    var attempt by remember(api, guest, query) { mutableIntStateOf(0) }
    var selected by remember(api, guest, query, attempt) { mutableIntStateOf(0) }
    var scrollSelection by remember { mutableIntStateOf(0) }
    var hidden by remember { mutableStateOf(emptySet<String>()) }
    val listState = rememberLazyListState()
    val still = LocalStill.current
    val homeRevision = if (query.isEmpty()) searchSession.homeRevision else 0

    LaunchedEffect(api, query, guest, attempt, homeRevision) {
        failure = null
        when {
            query.startsWith(">") -> result = PaletteData(listOf(PaletteSection("Команды", paletteCommands(query.drop(1)))).filter { it.rows.isNotEmpty() })
            query.isBlank() -> {
                try {
                    val data = searchSession.paletteHome(api, guest)
                    ensureActive()
                    result = paletteHome(data, guest)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    ensureActive()
                    result = paletteHome(JSONObject(), guest)
                }
            }
            else -> {
                if (query != initial.trim() && attempt == 0) delay(140)
                try {
                    val data = api.requireObject(paletteEndpoint(query))
                    ensureActive()
                    result = paletteResults(data, query, guest)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: SignedOut) {
                    ensureActive()
                    signedOut()
                } catch (error: Exception) {
                    ensureActive()
                    failure = error.message ?: "Не удалось выполнить поиск"
                }
            }
        }
    }
    val entries = remember(result, hidden) {
        buildList {
            var index = 0
            for ((sectionIndex, section) in result?.sections.orEmpty().withIndex()) {
                val rows = section.rows.filter { paletteForget(it)?.toString() !in hidden }
                if (rows.isEmpty()) continue
                if (section.title.isNotEmpty()) add(PaletteEntry("heading:$sectionIndex:${section.title}", section = section))
                val occurrences = mutableMapOf<String, Int>()
                rows.forEach { row ->
                    val identity = "$sectionIndex:${row.optString("kind")}:${row.optString("key")}:${row.optString("url")}"
                    val count = (occurrences[identity] ?: 0) + 1
                    occurrences[identity] = count
                    add(PaletteEntry("$identity:$count", row = row, index = index++))
                }
            }
        }
    }
    val flat = remember(entries) { entries.mapNotNull(PaletteEntry::row) }
    val selectedRow = flat.getOrNull(selected)
    LaunchedEffect(query, attempt, result != null) {
        selected = 0
        if (entries.isNotEmpty()) listState.requestScrollToItem(0)
    }
    LaunchedEffect(scrollSelection) {
        if (scrollSelection > 0) {
            val entry = entries.indexOfFirst { it.index == selected }
            val index = entry + if (result?.relaxed == true) 1 else 0
            if (entry >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == index }) listState.animateScrollToItem(index)
        }
    }
    val forget: (JSONObject) -> Unit = { row ->
        if (!guest) paletteForget(row)?.let { body ->
            hidden = hidden + body.toString()
            selected = selected.coerceAtMost((flat.size - 2).coerceAtLeast(0))
            mutation.send(searchForget(body)) { searchSession.invalidate() }
        }
    }
    val firstFocus = remember { mutableStateOf(true) }
    var navigating by remember { mutableStateOf(false) }

    NbSheet("Умный поиск", close, fullScreen = compact, scrollBody = false, hideHeader = true,
        startExpanded = true, fillHeight = true, containerColor = Color(0xFFE3DEE9), bodySpacing = 0.dp,
        pull = if (compact) SheetPull.Surface else SheetPull.Disabled,
        modifier = if (compact) Modifier else Modifier.widthIn(max = 920.dp)) {
        val keyboard = LocalSoftwareKeyboardController.current
        val fill: (String) -> Unit = {
            input = it
            focus.requestFocus()
            if (!still) keyboard?.show()
        }
        fun move(target: String, visited: JSONObject? = null) {
            if (navigating) return
            val path = searchSafeRoute(target) ?: return
            navigating = true
            visited?.let { searchSession.visit(api, it, guest) }
            keyboard?.hide()
            close()
            open(path)
        }
        val choose: (JSONObject) -> Unit = { row ->
            if (row.optString("kind") == "query") fill(row.optString("title"))
            else move(row.optString("url"), row)
        }
        val submit: (Boolean) -> Unit = { all ->
            if (all || selectedRow == null) move(searchPhraseRoute(query)) else choose(selectedRow)
        }
        LaunchedEffect(focus) {
            if (firstFocus.value) {
                firstFocus.value = false
                focus.requestFocus()
                if (!still) keyboard?.show()
            }
        }
        val dismiss = LocalNbSheetDismiss.current
        val closeAnimated: () -> Unit = { keyboard?.hide(); dismiss(null) }
        MarketCardHost(api, guest, signedOut) {
            Column(Modifier.fillMaxSize().onPreviewKeyEvent { key ->
                if (!key.nativeKeyEvent.isPaletteShortcut()) false else {
                    fill(input)
                    true
                }
            }) {
                Column(Modifier.fillMaxWidth().background(Nb.cardTop)) {
                    Row(Modifier.fillMaxWidth().padding(9.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        BrowseField(input, { input = it },
                            "Рынок, трейдер, адрес, ссылка или «киты купили да трамп за сутки»", "Поиск",
                            Modifier.weight(1f).focusRequester(focus).onPreviewKeyEvent { key ->
                                if (key.type != KeyEventType.KeyDown) false else when (key.key) {
                                    Key.DirectionDown, Key.DirectionUp -> {
                                        if (flat.isNotEmpty()) {
                                            val delta = if (key.key == Key.DirectionDown) 1 else -1
                                            selected = (selected + delta + flat.size) % flat.size
                                            scrollSelection++
                                        }
                                        true
                                    }
                                    Key.Enter, Key.NumPadEnter -> { submit(key.isCtrlPressed || key.isMetaPressed); true }
                                    Key.Tab -> {
                                        if (selectedRow?.optString("kind") == "query") { choose(selectedRow); true } else false
                                    }
                                    Key.Escape -> { closeAnimated(); true }
                                    else -> false
                                }
                            }, framed = false, onClear = { fill("") }) { submit(false) }
                        if (compact) Box(Modifier.clickable(role = Role.Button, onClick = closeAnimated)
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
                            Text("Отмена", color = Nb.brand, fontSize = 13.sp)
                        }
                        else SearchIconButton("Закрыть поиск", null, glyph = "×", click = closeAnimated)
                    }
                    if (result == null && failure == null) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = Nb.brand, trackColor = Nb.line)
                }
                if (query.isEmpty()) PaletteQuick(fill)
                val chips = result?.chips.orEmpty()
                if (chips.isNotEmpty()) PaletteChips(chips)
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    val error = failure
                    when {
                        error != null -> Column(Modifier.weight(1f).padding(14.dp)) {
                            ErrorCard(error) {
                                if (failure != null) {
                                    failure = null
                                    attempt++
                                }
                            }
                        }
                        result != null && entries.isEmpty() -> Column(Modifier.weight(1f).padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Ic.Search, null, Modifier.size(19.dp), Nb.brand)
                            Text("Ничего не нашлось", color = Nb.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("Попробуйте другое слово", color = Nb.muted, fontSize = 12.sp)
                            Text("Расширенный поиск с фильтрами", Modifier.clickable { move("/search") }, color = Nb.brand, fontSize = 12.sp)
                        }
                        else -> LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(8.dp)) {
                            if (result?.relaxed == true) item {
                                Text("С учётом категории ничего нет — показаны результаты без неё.", Modifier.padding(8.dp), color = Nb.muted, fontSize = 12.sp)
                            }
                            items(entries, key = PaletteEntry::id) { entry ->
                                val section = entry.section
                                val row = entry.row
                                if (section != null) {
                                    val recent = section.title == "Недавние запросы"
                                    val action = when {
                                        recent -> "Очистить"
                                        section.more > 0 -> "ещё ${section.more}"
                                        else -> null
                                    }
                                    PaletteGroup(section.title, action, enabled = !recent || !mutation.busy(searchClearHistoryKey)) {
                                        if (recent) mutation.send(searchClearHistory()) {
                                            searchSession.invalidate()
                                            notice("История поиска очищена")
                                        } else section.route?.let { move(it) }
                                    }
                                } else if (row != null) {
                                    val canForget = paletteForget(row) != null
                                    val item: @Composable () -> Unit = {
                                        PaletteRow(row, query, selected == entry.index, canForget, !compact,
                                            hover = { selected = entry.index }, choose = { choose(row) }, fill = fill, forget = { forget(row) })
                                    }
                                    if (canForget && !guest && compact) {
                                        SwipeRow("Удалить", { forget(row) }, "", {}, backClosesReveal = false, content = item)
                                    } else item()
                                }
                            }
                        }
                    }
                    if (width > 900) {
                        Box(Modifier.width(1.dp).fillMaxHeight().background(Nb.line))
                        PalettePreview(selectedRow, Modifier.widthIn(min = 236.dp, max = 320.dp).fillMaxHeight(),
                            login, choose, open = { move(it) }, buy = { row, side ->
                                val target = sitePath("/event/${encodeSitePart(row.optString("key"))}", mapOf("outcome" to if (side == 1) "1" else null))
                                move(target, row)
                            }, benchBusy = selectedRow?.let { mutation.busy(searchBench(it.optString("key")).key) } == true, bench = { row ->
                                if (guest) login() else mutation.send(searchBench(row.optString("key"))) {
                                    notice("${row.optString("title")} — на скамейке автопилота")
                                }
                            })
                    }
                }
                PaletteFooter(compact, { fill(palettePrefix(input, it)) }) { submit(true) }
            }
        }
    }
}

@Composable
private fun PaletteQuick(fill: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (phrase in paletteQuickPhrases) BrowseChip(phrase, open = { fill(phrase) })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaletteChips(chips: List<String>) {
    FlowRow(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (chip in chips) BrowseChip(chip)
    }
}

@Composable
private fun PaletteGroup(title: String, action: String?, enabled: Boolean, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Nb.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        if (action != null) Text(action, Modifier.clickable(enabled = enabled, onClick = click).padding(3.dp),
            color = if (enabled) Nb.brand else Nb.muted, fontSize = 11.sp)
    }
}

@Composable
private fun PaletteRow(
    row: JSONObject, query: String, selected: Boolean, history: Boolean, showForget: Boolean, hover: () -> Unit,
    choose: () -> Unit, fill: (String) -> Unit, forget: () -> Unit,
) {
    val interaction = remember(row) { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val currentHover by rememberUpdatedState(hover)
    LaunchedEffect(hovered) { if (hovered) currentHover() }
    val title = row.optString("title")
    val mark = paletteMarkRange(title, query)
    val label = buildAnnotatedString {
        append(title)
        if (mark != null) addStyle(SpanStyle(background = Nb.brand.copy(alpha = 0.3f)), mark.first, mark.last + 1)
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
        .background(if (selected) Color(0xFFDBD3E5) else Color(0xFFE3DEE9)).hoverable(interaction).padding(horizontal = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).selectable(selected, role = Role.Button, onClick = choose)
            .semantics { if (history && !showForget) customActions = listOf(CustomAccessibilityAction("Убрать из истории") { forget(); true }) }
            .padding(vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchIdentityIcon(row, 28.dp)
            Column(Modifier.weight(1f)) {
                Text(label, color = Nb.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = searchItemMeta(row).ifEmpty { row.optString("subtitle") }
                if (meta.isNotBlank()) SiteEllipsisText(meta, color = Nb.muted, fontSize = 11.sp, maxLines = 1)
            }
        }
        SearchBadges(row)
        if (row.optString("kind") == "query") SearchIconButton("Подставить «$title» в поиск, чтобы поправить", Ic.Arrow) { fill(title) }
        if (history && showForget) SearchIconButton("Убрать из истории", null, glyph = "×", click = forget)
    }
}

@Composable
internal fun PaletteFooter(compact: Boolean, prefix: (String) -> Unit, all: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Nb.cardTop).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!compact) Text("Искать только:", color = Nb.muted, fontSize = 11.sp)
            for ((symbol, label) in palettePrefixes) BrowseChip("$symbol $label", open = { prefix(symbol) })
        }
        Row(Modifier.clickable(role = Role.Button, onClick = all).heightIn(min = 48.dp).padding(horizontal = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Все результаты", color = Nb.brand, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Icon(Ic.Arrow, null, Modifier.size(13.dp), Nb.brand)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PalettePreview(
    row: JSONObject?, modifier: Modifier, login: () -> Unit, choose: (JSONObject) -> Unit,
    open: (String) -> Unit, buy: (JSONObject, Int) -> Unit, benchBusy: Boolean, bench: (JSONObject) -> Unit,
) {
    val kind = row?.optString("kind")
    Column(modifier.background(Color(0xFFE4DEEC)).verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (row == null || kind in setOf("query", "command", "all")) {
            Text("Подсказки", color = Nb.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            for (tip in listOf("трамп — по-русски, найдёт Trump", "ьшфьш — неверная раскладка → miami",
                "трейдеры политика винрейт > 70%", "рынки дешевле $0,20 до конца недели",
                "киты купили да франция за сутки", "мои позиции биткоин", "Адрес 0x… или ссылка на Polymarket — сразу переход")) {
                Text(tip, color = Nb.muted, fontSize = 12.sp)
            }
            return@Column
        }
        val data = row.searchData()
        val key = row.optString("key")
        val title = row.optString("title")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchIdentityIcon(row, 44.dp)
            Column {
                Text(title, color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                if (kind == "trader") Text(searchShort(key), color = Nb.muted, fontSize = 11.sp)
            }
        }
        val outcomes = data.optJSONArray("top").list()
        if (kind == "event") {
            for (outcome in outcomes) {
                val change = browseFinite(outcome, "change")?.takeIf { it != 0.0 }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(searchOutcome(outcome.optString("name")), Modifier.weight(1f), color = Nb.text, fontSize = 12.sp)
                    Text(searchPrice(browseFinite(outcome, "price")), color = Nb.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    if (change != null) Text((if (change >= 0) "+" else "−") + "$" +
                        String.format(java.util.Locale.forLanguageTag("ru-RU"), "%.3f", kotlin.math.abs(change)),
                        color = if (change >= 0) Nb.green else Nb.red, fontSize = 11.sp)
                }
            }
            PalettePreviewMetric("Объём", browseFinite(data, "volume")?.let { browseCompact(it) } ?: "—")
            PalettePreviewMetric("За 24 ч", browseFinite(data, "volume24h")?.let { browseCompact(it) } ?: "—")
            val end = data.optString("end")
            if (end.isNotBlank()) PalettePreviewMetric("Окончание", searchDate(end))
            if (data.optInt("count") > 1) PalettePreviewMetric("Исходов", data.optString("count"))
            val tags = data.optJSONArray("tag_labels").searchStrings().take(4)
            if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                for (tag in tags) BrowseChip(tag)
            }
        } else if (kind == "trader") {
            val behaviour = data.optString("behaviour").takeIf(String::isNotBlank)?.let { searchStyles[it] ?: it }
            SearchTagChips(data.optJSONArray("tags").searchStrings(), Modifier, detail = behaviour)
            val pnl = browseFinite(data, "pnl")
            PalettePreviewMetric("Прибыль", pnl?.let { browseCompact(it, true) } ?: "—", if (pnl != null && pnl < 0) Nb.red else Nb.green)
            searchWinRate(data)?.let { PalettePreviewMetric(if (it.copied) "Винрейт копии" else "Винрейт", formatSearchPercent(it.value)) }
            browseFinite(data, "networth")?.let { PalettePreviewMetric("Капитал", browseCompact(it)) }
            if (!data.isNull("active")) PalettePreviewMetric("Открытых позиций", data.optString("active"))
            if (data.optInt("rank") > 0) PalettePreviewMetric("Место в рейтинге", "#${data.optInt("rank")}")
            browseFinite(data, "ap_score")?.let { PalettePreviewMetric("Оценка автопилота", Math.round(it).toString()) }
        } else Text(searchItemMeta(row), color = Nb.muted, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (kind == "event" && outcomes.size == 2 && outcomes.first().optString("name") == "Yes") {
                PilotButton("Купить Да") { buy(row, 0) }
                PilotButton("Купить Нет") { buy(row, 1) }
            }
            PilotButton(if (kind == "trader") "Профиль" else "Открыть", primary = true) { choose(row) }
            if (kind == "trader") {
                PilotButton("Копировать", icon = Ic.Swap) { open(sitePath("/copy-trading/new", mapOf("leader" to key))) }
                PilotButton("На скамейку", icon = Ic.Helm, enabled = !benchBusy) { bench(row) }
            }
            if (kind in setOf("event", "trader", "tag") && key.isNotEmpty()) {
                BrowseStar(marketWatch(kind.orEmpty(), key, title, row.optString("image"), login))
            }
        }
    }
}

@Composable
private fun PalettePreviewMetric(label: String, value: String, color: Color = Nb.text) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Nb.muted, fontSize = 12.sp)
        Text(value, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
