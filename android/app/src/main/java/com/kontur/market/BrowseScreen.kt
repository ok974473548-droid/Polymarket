package com.kontur.market

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

internal val browseMarketCellWidth = 300.dp
internal val browseTileCellWidth = 160.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowseMarketsScreen(
    api: Api, route: String, setRoute: (String) -> Unit, open: (String) -> Unit, signedOut: () -> Unit,
    guest: Boolean = false, login: () -> Unit = {},
) {
    val query = remember(route) { BrowseMarketRoute.from(route) }
    var catalog by rememberMarketSource("catalog", api to query) { mutableStateOf(BrowseCatalog()) }
    var loading by remember(api, query) { mutableStateOf(false) }
    var refreshing by remember(api, query) { mutableStateOf(false) }
    var error by remember(api, query) { mutableStateOf<BrowseMarketFailure?>(null) }
    val scope = key(api, query) { rememberCoroutineScope() }
    val grid = key(query) { rememberLazyGridState() }
    val slug = query.slug
    val label = rememberLoad(api, slug, guest, everySec = 600, onSignedOut = signedOut) {
        if (guest || slug == null) null else api.arr("/api/watchlist").list()
            .firstOrNull { it.optString("kind") == "tag" && it.optString("key") == slug }?.optString("label")
    }

    suspend fun load(refresh: Boolean) {
        if (loading || refreshing || (!refresh && !catalog.hasMore)) return
        if (refresh) refreshing = true else loading = true
        val hadCards = catalog.cards.isNotEmpty()
        try {
            val page = browseMarketPage(api.get(query.endpoint(if (refresh) 0 else catalog.nextOffset)))
            currentCoroutineContext().ensureActive()
            catalog = if (refresh) catalog.refresh(page) else catalog.append(page)
            if (!refresh || !hadCards) error = null
        } catch (_: SignedOut) {
            currentCoroutineContext().ensureActive()
            if (!guest) signedOut() else login()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            if (!refresh || catalog.cards.isEmpty()) error = BrowseMarketFailure(failure.message ?: "Не удалось загрузить данные", refresh)
        } finally {
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(api, query) {
        load(catalog.cards.isNotEmpty())
        while (true) {
            delay(30_000)
            load(true)
        }
    }
    val shelves = slug == null && query.category.isEmpty() && query.order == "oi" && siteQuery(route)["view"] != "list"
    MarketCardHost(api, guest, signedOut) {
        if (shelves) {
            SitePullBox(refreshing, { scope.launch { load(true) } }, Modifier.fillMaxSize()) {
                BrowseShelves(api, catalog.cards, error?.message, { scope.launch { load(true) } }, route, setRoute, open, signedOut)
            }
            return@MarketCardHost
        }
        SitePullBox(refreshing, { scope.launch { load(true) } }, Modifier.fillMaxSize()) {
            val fullWidth: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
            LazyVerticalGrid(GridCells.Adaptive(browseTileCellWidth), Modifier.fillMaxSize(), grid,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp).withPanelInset(),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (slug == null) {
                    // 3.2: the list has the same header as the shelves — a title, the search row and the topics as chips
                    item(key = "heading", span = fullWidth) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Рынки", Modifier.weight(1f), color = Nb.text, fontFamily = Display, fontSize = 24.sp,
                                fontWeight = FontWeight.Bold, letterSpacing = (-.5).sp)
                            NbKey("Обзор", tone = Nb.card, ink = Nb.text, small = true) {
                                setRoute(siteWithQuery(route, "sort" to null, "category" to null, "view" to null))
                            }
                        }
                    }
                    item(key = "search", span = fullWidth) {
                        Row(Modifier.fillMaxWidth().nbWell(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { open("/search") }
                            .padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Ic.Search, null, Modifier.size(16.dp), Nb.muted)
                            Text("Искать рынок или тему", Modifier.weight(1f), color = Nb.muted, fontSize = 15.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            NbKey("Все темы", tone = Nb.card, ink = Nb.text, small = true) { open("/tags") }
                        }
                    }
                    item(key = "categories", span = fullWidth) {
                        val selected = query.category.ifEmpty { if (query.order == "new") "new" else "all" }
                        val options = listOf("all" to "Все", "new" to "Новые") + browseCategories.toList()
                        SiteScrollableSegment(options, selected) { next ->
                            setRoute(when (next) {
                                "all" -> siteWithQuery(route, "sort" to null, "category" to null, "view" to "list")
                                "new" -> siteWithQuery(route, "sort" to "new", "category" to null)
                                else -> siteWithQuery(route, "category" to next)
                            })
                        }
                    }
                } else {
                    item(key = "heading", span = fullWidth) {
                        val title = label.data?.takeIf(String::isNotBlank) ?: slug.replace('-', ' ')
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                PilotButton("Все теги", icon = Ic.Back) { open("/tags") }
                                Gap(6)
                                BrowseHeading(title)
                            }
                            val watch = marketWatch("tag", slug, title, "", login, onChanged = label::refresh)
                            BrowseStar(watch, text = true)
                        }
                    }
                }
                item(key = "list-heading", span = fullWidth) {
                    Row(Modifier.fillMaxWidth().zIndex(1f), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(query.sectionTitle, Modifier.weight(1f), color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sorts = browseMarketSort.filterKeys { slug == null || it != "liquidity" }
                        NbSelect(sorts.toList(), query.order,
                            { setRoute(siteWithQuery(route, "sort" to it.takeUnless { key -> key == "oi" })) },
                            Modifier.width(selectWidth(sorts.toList(), 150.dp)), label = "Сортировка", fieldHeight = 40.dp)
                    }
                }
                // 3.4: «все →» shows the same tiles as the shelves, in a grid; hold a tile for the short sheet
                items(catalog.cards, key = { "market:" + browseCardKey(it) }) { row ->
                    HomeMarketTile(row, open, modifier = Modifier.fillMaxWidth())
                }
                if (catalog.cards.isEmpty() && error == null) item(key = "status", span = fullWidth) {
                    if (loading || catalog.nextOffset == 0) Placeholder(146)
                    else Text("Активных рынков в этой категории нет.", Modifier.padding(16.dp), color = Nb.muted)
                }
                error?.let { failure ->
                    item(key = "error", span = fullWidth) {
                        ErrorCard(failure.message) {
                            scope.launch { if (error === failure) load(failure.refresh) }
                        }
                    }
                }
                if (catalog.cards.isNotEmpty() && catalog.hasMore) item(key = "more", span = fullWidth) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        PilotButton(if (loading) "Загрузка…" else "Загрузить ещё", enabled = !loading && !refreshing) {
                            scope.launch { load(false) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Next (Р3): the catalog as shelves — the hottest markets first, then one shelf per topic, each swiped sideways;
 * «все →» opens the full list of that topic. Search and the phrase screener stay on top.
 */
@Composable
internal fun BrowseShelves(
    api: Api, hot: List<JSONObject>, error: String?, retry: () -> Unit, route: String, setRoute: (String) -> Unit,
    open: (String) -> Unit, signedOut: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp).withPanelInset(),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "title") {
            Text("Рынки", color = Nb.text, fontFamily = Display, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.5).sp)
        }
        item(key = "search") {
            Row(Modifier.fillMaxWidth().nbWell(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { open("/search") }
                .padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Ic.Search, null, Modifier.size(16.dp), Nb.muted)
                Text("Искать рынок или тему", Modifier.weight(1f), color = Nb.muted, fontSize = 15.sp)
                NbKey("Все темы", tone = Nb.card, ink = Nb.text, small = true) { open("/tags") }
            }
        }
        item(key = "screener") { BrowseScreener { open(sitePath("/search", mapOf("q" to it))) } }
        item(key = "shelf:hot") {
            BrowseShelf("Горячие", { setRoute(siteWithQuery(route, "view" to "list")) }) {
                when {
                    hot.isNotEmpty() -> BrowseShelfRow(hot, open)
                    error != null -> ErrorCard(error, retry)
                    else -> Placeholder(190)
                }
            }
        }
        items(browseCategories.toList(), key = { "shelf:" + it.first }) { (key, name) ->
            val rows = rememberMarketLoad("shelf:$key", api.base, everySec = 120, onSignedOut = signedOut) {
                browseMarketPage(api.get(BrowseMarketRoute(null, key, "oi").endpoint(0))).take(8)
            }
            BrowseShelf(name, { setRoute(siteWithQuery("/markets", "category" to key)) }) {
                val data = rows.data
                when {
                    data == null && rows.error != null -> ErrorCard(rows.error!!, rows::refresh)
                    data == null -> Placeholder(190)
                    data.isEmpty() -> Text("Сейчас рынков нет.", color = Nb.muted, fontSize = 13.sp)
                    else -> BrowseShelfRow(data, open)
                }
            }
        }
    }
}

@Composable
private fun BrowseShelf(title: String, all: () -> Unit, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Nb.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("все →", Modifier.clickable(role = Role.Button, onClick = all).padding(vertical = 8.dp, horizontal = 4.dp),
                color = Nb.brandText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        content()
    }
}

@Composable
private fun BrowseShelfRow(rows: List<JSONObject>, open: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 6.dp)) {
        itemsIndexed(rows, key = { _, row -> browseCardKey(row) }) { i, row -> HomeMarketTile(row, open, wide = i == 0) }
    }
}

private data class BrowseMarketFailure(val message: String, val refresh: Boolean)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrowseScreener(search: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var conditions by rememberSaveable { mutableStateOf(hashMapOf<String, String>()) }
    fun choose(key: String, value: String) { conditions = HashMap(conditions + (key to value)) }
    val phrase = screenerPhrase(conditions)
    NbCard {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { expanded = !expanded },
            horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Sliders, null, Modifier.size(16.dp), tint = Nb.brand)
            Text("Подобрать рынки фразой", Modifier.weight(1f), color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(if (expanded) "⌃" else "⌄", color = Nb.muted)
        }
        if (conditions.values.any(String::isNotEmpty)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                screenerChoices.forEach { (key, options) ->
                    val name = options.firstOrNull { it.value.isNotEmpty() && it.value == conditions[key] }?.label
                    if (name != null) {
                        BrowseChip(name, open = { expanded = true }, removeLabel = "Убрать условие") { choose(key, "") }
                    }
                }
            }
        }
        AnimatedVisibility(expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val hints = listOf("Рынки", "где цена", "объём", "закончатся")
                val labels = listOf("Категория", "Цена", "Объём", "Срок")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    screenerChoices.entries.forEachIndexed { index, (key, options) ->
                        Text(hints[index], Modifier.heightIn(min = 42.dp).wrapContentHeight(), color = Nb.text2, fontSize = 14.sp)
                        NbSelect(options.map { it.value to it.label }, conditions[key].orEmpty(),
                            { choose(key, it) }, Modifier.width(if (key == "end" || key == "cat") 176.dp else 134.dp),
                            label = labels[index], fieldHeight = 42.dp)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("«$phrase»", Modifier.weight(1f), color = Nb.text2, fontSize = 12.sp)
                    PilotButton("Найти", icon = Ic.Search, primary = true) { search(phrase) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BrowseTagsScreen(
    api: Api, route: String, replaceRoute: (String) -> Unit, open: (String) -> Unit, signedOut: () -> Unit,
    guest: Boolean = false, login: () -> Unit = {},
) {
    val external = siteQuery(route)["q"].orEmpty()
    val gridColumns = ((LocalConfiguration.current.screenWidthDp - 18) / 240).coerceAtLeast(1)
    var input by rememberSaveable { mutableStateOf(external) }
    var settled by rememberSaveable { mutableStateOf(external.trim()) }
    var data by remember(api) { mutableStateOf<JSONObject?>(null) }
    var error by remember(api) { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val replace by rememberUpdatedState(replaceRoute)
    LaunchedEffect(external) {
        if (settled != external.trim()) input = external
    }
    val pageReads = LocalSitePageReads.current
    LaunchedEffect(api, input, revision, pageReads?.revision) {
        val phrase = input.trim()
        if (phrase != settled) delay(400)
        if (phrase != settled) {
            settled = phrase
            replace(siteWithQuery(route, "q" to phrase.takeIf(String::isNotEmpty)))
        }
        suspend fun refresh(visibleError: Boolean) {
            try {
                val fetched = pageReads.trackRead { api.requireObject(sitePath("/api/tags", mapOf("q" to phrase))) }
                ensureActive()
                data = fetched
                error = null
            } catch (_: SignedOut) {
                ensureActive()
                if (!guest) signedOut() else login()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ensureActive()
                if (visibleError) error = failure.message ?: "Не удалось загрузить данные"
            }
        }
        refresh(true)
        while (true) {
            delay(30_000)
            refresh(false)
        }
    }
    MarketCardHost(api, guest, signedOut) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp).withPanelInset(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                BrowseHeading("Теги", "Темы Polymarket. Число событий считается по 2 000 самых активных событий за сутки и обновляется в фоне.")
                Gap(10)
                BrowseField(input, { input = it }, "Найти тег", "Найти тег") {}
                data?.let { snapshot ->
                    val text = if (!snapshot.isNull("at")) "Просмотрено событий: ${browseInteger(snapshot.optInt("events"))}"
                    else "Подсчёт тегов идёт в фоне…"
                    Text(text, Modifier.padding(top = 6.dp), color = Nb.muted, fontSize = 12.sp)
                }
            }
            val rows = data?.optJSONArray("rows").list().take(300)
            when {
                error != null -> item { ErrorCard(error!!) { revision++ } }
                data == null -> item { Placeholder(160) }
                rows.isEmpty() -> item {
                    Empty(if (settled.isEmpty()) "Теги ещё считаются" else "Теги не найдены",
                        if (settled.isEmpty()) "Обновите страницу через пару минут." else "Попробуйте другое слово.")
                }
                else -> items(rows.chunked(gridColumns)) { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        line.forEach { row ->
                            val slug = row.optString("slug")
                            val label = row.optString("label")
                            val watch = marketWatch("tag", slug, label, "", login)
                            BrowseTagRow(label, row.optInt("count").takeIf { !row.isNull("count") }, watch, Modifier.weight(1f)) {
                                open(watchDestination("tag", slug))
                            }
                        }
                        repeat(gridColumns - line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BrowseTagRow(
    label: String, count: Int?, watch: Watch, modifier: Modifier = Modifier, open: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Row(modifier.heightIn(min = 48.dp).clip(shape).background(Nb.card).border(1.dp, Nb.line, shape)
        .padding(start = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.weight(1f).clickable(role = Role.Button, onClick = open).padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("◇", color = Nb.brand, fontSize = 15.sp)
            SiteEllipsisText(label, Modifier.weight(1f), color = Nb.text, maxLines = 1,
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (count != null) Text("${browseInteger(count)} событ.", color = Nb.muted, fontSize = 11.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        BrowseStar(watch)
    }
}

@Composable
internal fun BrowseStar(watch: Watch, text: Boolean = false) {
    val description = if (watch.on) "Убрать из избранного" else "В избранное"
    Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clip(RoundedCornerShape(12.dp)).toggleable(watch.on, role = Role.Checkbox) { watch.toggle() }
        .semantics { contentDescription = description }.padding(horizontal = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (watch.on) "★" else "☆", color = if (watch.on) Nb.brand else Nb.muted, fontSize = 19.sp)
        if (text) Text(if (watch.on) "В избранном" else "Избранное", color = Nb.text2, fontSize = 12.sp)
    }
}

@Composable
internal fun BrowseHeading(title: String, note: String? = null, kicker: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (kicker != null) Eyebrow(kicker)
        Text(title, color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = 0.sp)
        if (note != null) Text(note, color = Nb.muted, fontSize = 13.sp, lineHeight = 19.sp)
    }
}

@Composable
internal fun BrowseField(
    value: String, change: (String) -> Unit, placeholder: String, label: String,
    modifier: Modifier = Modifier.fillMaxWidth(), framed: Boolean = true, onClear: (() -> Unit)? = null, submit: () -> Unit,
) {
    val shape = RoundedCornerShape(11.dp)
    var editor by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val field = if (editor.text == value) editor else TextFieldValue(value, TextRange(value.length))
    val frame = if (framed) Modifier.clip(shape).background(Nb.well).border(1.dp, Nb.wellLine, shape) else Modifier
    BasicTextField(field, { next ->
        editor = next
        if (next.text != value) change(next.text)
    }, modifier.handlesOwnPull().heightIn(min = 44.dp).then(frame).semantics { contentDescription = label }, singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = Nb.text, fontSize = 15.sp, letterSpacing = 0.sp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { submit() }),
        cursorBrush = SolidColor(Nb.brand), decorationBox = { content ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Search, null, Modifier.size(15.dp), tint = Nb.muted)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, color = Nb.muted, fontSize = 14.sp,
                        softWrap = false, overflow = TextOverflow.Clip, maxLines = 1)
                    content()
                }
                if (value.isNotEmpty() && onClear == null) Text("×", Modifier.clickable { change("") }
                    .semantics { contentDescription = "Очистить" }.padding(horizontal = 4.dp), color = Nb.muted, fontSize = 18.sp)
                if (value.isNotEmpty() && onClear != null) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(Nb.brandSoft).clickable(role = Role.Button, onClick = onClear)
                        .semantics { contentDescription = "Очистить" }, contentAlignment = Alignment.Center) {
                        Text("×", color = Nb.text, fontSize = 18.sp)
                    }
                }
            }
        })
}

@Composable
internal fun BrowseChip(caption: String, open: (() -> Unit)? = null, removeLabel: String = "Убрать условие",
    openModifier: Modifier = Modifier, remove: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(50)
    Row(Modifier.clip(shape).background(Nb.brandSoft).border(1.dp, Nb.line, shape)
        .padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(caption, openModifier.then(if (open != null) Modifier.clickable(onClick = open) else Modifier).padding(vertical = 4.dp), color = Nb.text2, fontSize = 12.sp)
        if (remove != null) Text("×", Modifier.clickable(onClick = remove).semantics { contentDescription = removeLabel }
            .padding(horizontal = 4.dp), color = Nb.text, fontSize = 15.sp)
    }
}

internal fun browseInteger(value: Int): String = NumberFormat.getIntegerInstance(Locale.forLanguageTag("ru-RU")).format(value)
