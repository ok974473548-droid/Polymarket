package com.kontur.market

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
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
    guest: Boolean = false, login: () -> Unit = {}, scrollToTopSignal: Int = 0,
) {
    val query = remember(route) { BrowseMarketRoute.from(route) }
    var catalog by rememberMarketSource("catalog", api to query) { mutableStateOf(BrowseCatalog()) }
    var loading by remember(api, query) { mutableStateOf(false) }
    var refreshing by remember(api, query) { mutableStateOf(false) }
    var error by remember(api, query) { mutableStateOf<BrowseMarketFailure?>(null) }
    val scope = key(api, query) { rememberCoroutineScope() }
    val grid = key(query) { rememberLazyGridState() }
    val shelfList = rememberLazyListState()
    var pull by remember { mutableIntStateOf(0) }
    val slug = query.slug
    val label = rememberLoad(api, slug, guest, everySec = 600, onSignedOut = signedOut) {
        if (guest || slug == null) null else api.arr("/api/watchlist").list()
            .firstOrNull { it.optString("kind") == "tag" && it.optString("key") == slug }?.optString("label")
    }
    // 3.14: the list stops refreshing while the app is in the background
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val started = lifecycleState.isAtLeast(Lifecycle.State.STARTED)

    fun visibleCards(): List<Int> {
        val index = catalog.cards.withIndex().associate { browseCardKey(it.value) to it.index }
        return grid.layoutInfo.visibleItemsInfo.mapNotNull { (it.key as? String)?.removePrefix("market:")?.let(index::get) }
    }

    suspend fun load(refresh: Boolean) {
        if (loading || refreshing || (!refresh && !catalog.hasMore)) return
        if (refresh) refreshing = true else loading = true
        val hadCards = catalog.cards.isNotEmpty()
        try {
            if (refresh && hadCards) {
                // 3.14 (Р3): the first page and the pages on the screen, so prices further down the list move too
                val offsets = catalog.refreshOffsets(visibleCards())
                val pages = coroutineScope {
                    offsets.map { offset -> async { offset to browseMarketPage(api.get(query.endpoint(offset))) } }.awaitAll()
                }
                currentCoroutineContext().ensureActive()
                catalog = pages.fold(catalog) { next, (offset, page) -> next.merge(offset, page) }
            } else {
                val page = browseMarketPage(api.get(query.endpoint(if (refresh) 0 else catalog.nextOffset)))
                currentCoroutineContext().ensureActive()
                catalog = if (refresh) catalog.refresh(page) else catalog.append(page)
            }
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

    LaunchedEffect(api, query, started) {
        if (!started) return@LaunchedEffect
        load(catalog.cards.isNotEmpty())
        while (true) {
            delay(30_000)
            load(true)
        }
    }
    val shelves = slug == null && query.category.isEmpty() && query.order == "oi" && siteQuery(route)["view"] != "list"
    val still = LocalStill.current
    // 3.14 (Р17): «Рынки» pressed again in the dock goes back to the top
    var handledTop by rememberSaveable { mutableIntStateOf(scrollToTopSignal) }
    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal == handledTop) return@LaunchedEffect
        handledTop = scrollToTopSignal
        if (shelves) { if (still) shelfList.scrollToItem(0) else shelfList.animateScrollToItem(0) }
        else if (still) grid.scrollToItem(0) else grid.animateScrollToItem(0)
    }
    // 3.14 (Р12): the next page comes by itself when the end of the list is near
    if (!shelves) LaunchedEffect(grid, catalog.cards.size, catalog.hasMore, error) {
        if (!catalog.hasMore || catalog.cards.isEmpty() || error != null) return@LaunchedEffect
        val shown = catalog.cards.size
        snapshotFlow {
            val info = grid.layoutInfo
            // the layout must already hold these cards: a frame left from before they came would look like «the end»
            info.totalItemsCount > shown && (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - 4
        }.first { it }
        load(false)
    }
    MarketCardHost(api, guest, signedOut) {
        if (shelves) {
            SitePullBox(refreshing, { pull++; scope.launch { load(true) } }, Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize()) {
                    BrowseShelves(api, catalog.cards, error?.message, { scope.launch { load(true) } }, route, setRoute, open, signedOut,
                        list = shelfList, pull = pull, guest = guest, login = login)
                    val showTop by remember { derivedStateOf { shelfList.firstVisibleItemIndex > 4 } }
                    BrowseToTop(showTop, Modifier.align(Alignment.BottomEnd)) { scope.launch { shelfList.animateScrollToItem(0) } }
                }
            }
            return@MarketCardHost
        }
        SitePullBox(refreshing, { scope.launch { load(true) } }, Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                val fullWidth: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                LazyVerticalGrid(GridCells.Adaptive(browseMarketCellWidth), Modifier.fillMaxSize(), grid,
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
                        item(key = "search", span = fullWidth) { BrowseSearchRow(open) }
                        item(key = "categories", span = fullWidth) { BrowseCategoryTabs(query, route, setRoute) }
                    } else {
                        item(key = "heading", span = fullWidth) {
                            val title = browseTagTitle(label.data, route, slug)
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
                        // 3.14 (Р20): topics that come up next to this one
                        val related = browseRelatedTags(catalog.cards, slug)
                        if (related.isNotEmpty()) item(key = "related", span = fullWidth) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(related, key = { it.first }) { (tag, name) ->
                                    BrowseChip(name, open = { open(sitePath("/tags/" + encodeSitePart(tag), mapOf("l" to name))) })
                                }
                            }
                        }
                    }
                    item(key = "list-heading", span = fullWidth) {
                        Row(Modifier.fillMaxWidth().zIndex(1f), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val heading = if (catalog.cards.isEmpty()) query.sectionTitle else browseListTitle(catalog.cards.size, catalog.hasMore)
                            Text(heading, Modifier.weight(1f), color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val sorts = browseMarketSort.filterKeys { slug == null || it != "liquidity" }
                            NbSelect(sorts.toList(), query.order,
                                { setRoute(siteWithQuery(route, "sort" to it.takeUnless { key -> key == "oi" })) },
                                Modifier.width(selectWidth(sorts.toList(), 150.dp)), label = "Сортировка", fieldHeight = 40.dp)
                        }
                    }
                    // 3.14: the large tiles, one per row on a phone; hold a tile for the short sheet
                    items(catalog.cards, key = { "market:" + browseCardKey(it) }) { row ->
                        MarketTile(row, open, Modifier.fillMaxWidth(), login)
                    }
                    if (catalog.cards.isEmpty() && error == null) item(key = "status", span = fullWidth) {
                        if (loading || catalog.nextOffset == 0) Placeholder(220)
                        else Text("Активных рынков в этой категории нет.", Modifier.padding(16.dp), color = Nb.muted)
                    }
                    error?.let { failure ->
                        item(key = "error", span = fullWidth) {
                            ErrorCard(failure.message) {
                                scope.launch { if (error === failure) load(failure.refresh) }
                            }
                        }
                    }
                    if (catalog.cards.isNotEmpty() && catalog.hasMore && error == null) item(key = "more", span = fullWidth) {
                        Placeholder(220)
                    }
                }
                // 3.14 (Р18): the topics stay at the top once their row has scrolled away
                if (slug == null) {
                    val pinned by remember { derivedStateOf { grid.firstVisibleItemIndex >= 3 } }
                    if (pinned) Box(Modifier.fillMaxWidth().background(Nb.bg).padding(horizontal = 14.dp, vertical = 6.dp)) {
                        BrowseCategoryTabs(query, route, setRoute)
                    }
                }
                val showTop by remember { derivedStateOf { grid.firstVisibleItemIndex > 6 } }
                BrowseToTop(showTop, Modifier.align(Alignment.BottomEnd)) { scope.launch { grid.animateScrollToItem(0) } }
            }
        }
    }
}

@Composable
private fun BrowseSearchRow(open: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().nbWell(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { open("/search") }
        .padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Ic.Search, null, Modifier.size(16.dp), Nb.muted)
        Text("Искать рынок или тему", Modifier.weight(1f), color = Nb.muted, fontSize = 15.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        NbKey("Все темы", tone = Nb.card, ink = Nb.text, small = true) { open("/tags") }
    }
}

@Composable
private fun BrowseCategoryTabs(query: BrowseMarketRoute, route: String, setRoute: (String) -> Unit) {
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

/** 3.14 (Р17): back to the top after a long scroll; it sits above the dock. */
@Composable
private fun BrowseToTop(shown: Boolean, modifier: Modifier, onClick: () -> Unit) {
    AnimatedVisibility(shown, modifier.padding(end = 16.dp, bottom = LocalPanelInset.current + 14.dp)) {
        val shape = RoundedCornerShape(50)
        Text("↑ Наверх", Modifier.clip(shape).background(Nb.cardTop).border(1.dp, Nb.line, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
            color = Nb.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

/** The tile width on a shelf: the same large tile as the list, a little narrower so the next one peeks in. */
private val browseShelfTileWidth = 292.dp

/**
 * Next (Р3): the catalog as shelves — the hottest markets first, then one shelf per topic, each swiped sideways;
 * «все →» opens the full list of that topic. Search and the phrase screener stay on top. 3.14: the starred markets
 * and those ending within two days get shelves of their own; a pull refreshes every shelf.
 */
@Composable
internal fun BrowseShelves(
    api: Api, hot: List<JSONObject>, error: String?, retry: () -> Unit, route: String, setRoute: (String) -> Unit,
    open: (String) -> Unit, signedOut: () -> Unit, list: LazyListState? = null, pull: Int = 0, guest: Boolean = false,
    login: () -> Unit = {},
) {
    val state = list ?: rememberLazyListState()
    // the gaps live in the items: a shelf with nothing to show (no starred markets) leaves no hole
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(14.dp).withPanelInset()) {
        item(key = "title") {
            Text("Рынки", Modifier.padding(bottom = 14.dp), color = Nb.text, fontFamily = Display, fontSize = 28.sp,
                fontWeight = FontWeight.Bold, letterSpacing = (-.5).sp)
        }
        item(key = "search") { Box(Modifier.padding(bottom = 12.dp)) { BrowseSearchRow(open) } }
        item(key = "screener") { Box(Modifier.padding(bottom = 18.dp)) { BrowseScreener { open(sitePath("/search", mapOf("q" to it))) } } }
        if (!guest) item(key = "shelf:watched") {
            val cache = remember(api) { mutableMapOf<Pair<String, String>, JSONObject>() }
            val watched = rememberMarketLoad("shelf:watched", api.base, everySec = 120, onSignedOut = signedOut) {
                val keys = api.arr("/api/watchlist").list().filter { it.optString("kind") == "event" }.map { it.optString("key") }.take(8)
                if (keys.isEmpty()) emptyList()
                else watchDetails("event", keys, cache, api::get).let { found -> keys.mapNotNull(found::get) }.filterNot(::browseCardClosed)
            }
            BrowsePulled(pull, watched::refresh)
            val rows = watched.data.orEmpty()
            if (rows.isNotEmpty()) BrowseShelf("Избранные рынки", { open("/watchlist?tab=markets") }) { BrowseShelfRow(rows, open, login) }
        }
        item(key = "shelf:hot") {
            BrowseShelf("Горячие", { setRoute(siteWithQuery(route, "view" to "list")) }) {
                val rows = hot.filterNot(::browseCardClosed)
                when {
                    rows.isNotEmpty() -> BrowseShelfRow(rows, open, login)
                    error != null -> ErrorCard(error, retry)
                    else -> Placeholder(250)
                }
            }
        }
        item(key = "shelf:soon") {
            val soon = rememberMarketLoad("shelf:soon", api.base, everySec = 300, onSignedOut = signedOut) {
                val pages = listOf(0, 20, 40).flatMap { offset ->
                    browseMarketPage(api.get(BrowseMarketRoute(null, "", "volume").endpoint(offset)))
                }
                browseEndingSoon(pages, java.time.Instant.now().epochSecond)
            }
            BrowsePulled(pull, soon::refresh)
            val rows = soon.data.orEmpty()
            if (rows.isNotEmpty()) BrowseShelf("Скоро закончатся", null, "в ближайшие 48 ч") { BrowseShelfRow(rows, open, login) }
        }
        items(browseCategories.toList(), key = { "shelf:" + it.first }) { (key, name) ->
            val rows = rememberMarketLoad("shelf:$key", api.base, everySec = 120, onSignedOut = signedOut) {
                browseMarketPage(api.get(BrowseMarketRoute(null, key, "oi").endpoint(0))).filterNot(::browseCardClosed).take(8)
            }
            BrowsePulled(pull, rows::refresh)
            BrowseShelf(name, { setRoute(siteWithQuery("/markets", "category" to key)) }) {
                val data = rows.data
                when {
                    data == null && rows.error != null -> ErrorCard(rows.error!!, rows::refresh)
                    data == null -> Placeholder(250)
                    data.isEmpty() -> Text("Сейчас рынков нет.", color = Nb.muted, fontSize = 13.sp)
                    else -> BrowseShelfRow(data, open, login)
                }
            }
        }
    }
}

/** 3.14 (Р4): a pull on the shelves reaches every shelf; a shelf scrolled back into view does not count it twice. */
@Composable
private fun BrowsePulled(pull: Int, refresh: () -> Unit) {
    var seen by rememberSaveable { mutableIntStateOf(pull) }
    LaunchedEffect(pull) {
        if (pull != seen) { seen = pull; refresh() }
    }
}

@Composable
private fun BrowseShelf(title: String, all: (() -> Unit)?, note: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Nb.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            if (note != null) Text(note, Modifier.weight(1f), color = Nb.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else Spacer(Modifier.weight(1f))
            if (all != null) Text("все →", Modifier.clickable(role = Role.Button, onClick = all).padding(vertical = 8.dp, horizontal = 4.dp),
                color = Nb.brandText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        content()
    }
}

@Composable
private fun BrowseShelfRow(rows: List<JSONObject>, open: (String) -> Unit, login: () -> Unit = {}) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 6.dp)) {
        items(rows, key = ::browseCardKey) { row -> MarketTile(row, open, Modifier.width(browseShelfTileWidth), login) }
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
    // 3.14 (Р23): folded it is one line with ready phrases under it, not a big empty card
    NbCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button) { expanded = !expanded },
            horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Sliders, null, Modifier.size(16.dp), tint = Nb.brand)
            Text("Подобрать рынки фразой", Modifier.weight(1f), color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(if (expanded) "⌃" else "⌄", color = Nb.muted)
        }
        if (!expanded && conditions.values.none(String::isNotEmpty)) {
            LazyRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(screenerExamples) { phrase -> BrowseChip(phrase, open = { search(phrase) }) }
            }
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
            Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
    var pulling by remember { mutableStateOf(false) }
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
        pulling = false
        // 3.14 (Р22): the counts change slowly — every two minutes is enough
        while (true) {
            delay(120_000)
            refresh(false)
        }
    }
    MarketCardHost(api, guest, signedOut) {
        SitePullBox(pulling, { pulling = true; revision++ }, Modifier.fillMaxSize()) {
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
