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
import androidx.compose.ui.text.style.TextOverflow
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
    MarketCardHost(api, guest, signedOut) {
        SitePullBox(refreshing, { scope.launch { load(true) } }, Modifier.fillMaxSize()) {
            val fullWidth: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
            LazyVerticalGrid(GridCells.Adaptive(browseMarketCellWidth), Modifier.fillMaxSize(), grid,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp).withPanelInset(),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (slug == null) {
                    item(key = "heading", span = fullWidth) {
                        BrowseHeading("Рынки Polymarket",
                            "События, исходы, цены и объёмы. Откройте рынок, чтобы изучить правила и совершить виртуальную ставку.",
                            "NEBULA / ПОИСК И СОПОСТАВЛЕНИЕ")
                    }
                    item(key = "categories", span = fullWidth) {
                        val selected = query.category.ifEmpty { if (query.order == "new") "new" else "overview" }
                        val options = listOf("overview" to "Обзор", "new" to "Новые") + browseCategories.toList()
                        SiteScrollableSegment(options, selected) { next ->
                            setRoute(when (next) {
                                "overview" -> siteWithQuery(route, "sort" to null, "category" to null)
                                "new" -> siteWithQuery(route, "sort" to "new", "category" to null)
                                else -> siteWithQuery(route, "category" to next)
                            })
                        }
                    }
                    item(key = "screener", span = fullWidth) { BrowseScreener { open(sitePath("/search", mapOf("q" to it))) } }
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
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(query.sectionTitle, color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        val sorts = browseMarketSort.filterKeys { slug == null || it != "liquidity" }
                        NbSelect(sorts.toList(), query.order,
                            { setRoute(siteWithQuery(route, "sort" to it.takeUnless { key -> key == "oi" })) },
                            label = "Сортировка")
                    }
                }
                items(catalog.cards, key = { "market:" + browseCardKey(it) }) { row ->
                    MarketCard(row, api, guest, open, login, signedOut)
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
    val frame = if (framed) Modifier.clip(shape).background(Color(0xFF110E17)).border(1.dp, Nb.line, shape) else Modifier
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
