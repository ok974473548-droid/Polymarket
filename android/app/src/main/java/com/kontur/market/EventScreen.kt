package com.kontur.market

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.conflate
import org.json.JSONArray
import org.json.JSONObject

/** The site's price periods (`WINDOWS` in pages/event.js). */
private val WINDOWS =
    listOf("1h" to "1Ч", "6h" to "6Ч", "1d" to "1Д", "1w" to "1Н", "1m" to "1М", "max" to "ВСЕ")

/** One line of the chart: who, colour, points (time, price). */
internal class Line(
    val name: String,
    val color: Color,
    val points: List<Pair<Long, Double>>,
    val previous: Boolean = false,
)

private fun color(hex: String?, i: Int): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }
        .getOrElse { listOf(Nb.brand, Nb.brand3, Nb.brand2, Nb.green)[i % 4] }

/**
 * 2.1: the native event page — title, the chance chart with the site's periods (1Ч…ВСЕ, touch to
 * read a moment), every outcome with «Да»/«Нет» (the native ticket), the rules.
 */
@Composable
fun EventScreen(
    api: Api,
    route: String,
    onSignedOut: () -> Unit,
    open: (String) -> Unit,
    guest: Boolean = false,
    login: () -> Unit = {},
    username: String = "",
    menu: () -> Unit = login,
) {
    val uri = remember(route) { Uri.parse(route) }
    val slug = uri.lastPathSegment.orEmpty()
    val heroPreview = rememberMarketHeroPreview(slug)
    var tab by
        rememberSaveable(route) {
            mutableStateOf(
                uri.getQueryParameter("tab")?.takeIf { it in setOf("holders", "trades") } ?: "chart"
            )
        }
    var window by
        rememberSaveable(route) {
            mutableStateOf(
                uri.getQueryParameter("w")?.takeIf { w -> WINDOWS.any { it.first == w } } ?: "max"
            )
        }
    var start by rememberSaveable(route) { mutableStateOf(uri.getQueryParameter("from").orEmpty()) }
    var end by rememberSaveable(route) { mutableStateOf(uri.getQueryParameter("to").orEmpty()) }
    var compare by remember { mutableStateOf<String?>(null) }
    val ev =
        rememberLoad(slug, everySec = 30, onSignedOut = onSignedOut) {
            api.obj("/api/event?slug=" + Uri.encode(slug)).optJSONObject("data") ?: JSONObject()
        }
    val e = ev.data
    val view = e?.optJSONObject("view")
    val tokens =
        e?.optJSONArray("contracts")
            .list()
            .flatMap { c -> c.optJSONArray("outcomes").list().map { it.optString("token") } }
            .filter { it.isNotBlank() }
            .distinct()
            .take(40)
    val quotes = remember(slug) { androidx.compose.runtime.mutableStateMapOf<String, Double>() }
    val lastTick = remember(slug) { mutableStateMapOf<String, Long>() }
    val roundUpdates = remember(slug) { RoundUpdates() }
    val symbol = view?.takeIf { it.optString("kind") == "round" }?.optString("symbol").orEmpty()
    val stream = if (e?.optBoolean("closed") == false) eventStreamPath(tokens, symbol, slug) else null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val still = LocalStill.current
    LaunchedEffect(api, stream, lifecycle, still) {
        if (stream == null || still) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            liveFeed(api, stream).collect { msg ->
                if (msg.kind == "price") {
                    val token = msg.data.optString("t")
                    if (token in tokens) msg.data.portfolioValue("p")?.let { price ->
                        quotes[token] = price
                        lastTick[token] = System.currentTimeMillis() / 1000
                    }
                } else if (symbol.isNotBlank()) roundUpdates.accept(msg)
            }
        }
    }
    // С13: live prices are put into a copy of the event at most twice a second and off the main thread
    var live by remember(e) { mutableStateOf(e) }
    LaunchedEffect(e) {
        val event = e ?: return@LaunchedEffect
        snapshotFlow { quotes.toMap() }.conflate().collect { q ->
            if (q.isNotEmpty()) {
                live = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { eventWithQuotes(event, q) }
                kotlinx.coroutines.delay(500)
            }
        }
    }
    // С5–С7, С9: what the person has in this event, from every account
    val settledEvent = e?.optBoolean("closed") == true
    val mine =
        if (guest) null
        else rememberLoad(slug, settledEvent, everySec = 30, onSignedOut = onSignedOut) {
            loadEventMine(api, slug, settledEvent)
        }
    var request by remember(slug) { mutableStateOf<TicketRequest?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val noticeBoard = LocalUndo.current
    val specs = view?.optJSONArray("lines").list()
    val seriesKeys = specs.map { it.optString("token") }
    val history =
        rememberLoad(
            slug,
            tab,
            window,
            start,
            end,
            seriesKeys,
            everySec = 60,
            onSignedOut = onSignedOut,
        ) {
            if (tab != "chart") emptyList()
            else
                coroutineScope {
                    val range =
                        eventHistoryRange(
                            window,
                            start,
                            end,
                            e?.optString("created")?.ifBlank { e.optString("start") }.orEmpty(),
                        )
                    specs
                        .mapIndexed { i, l ->
                            async {
                                val token = l.optString("token")
                                val pts =
                                    if (token.isBlank()) null
                                    else
                                        try {
                                            api.obj(
                                                    "/api/prices?token=" +
                                                        Uri.encode(token) +
                                                        "&window=$window" +
                                                        range
                                                )
                                                .optJSONArray("data")
                                        } catch (
                                            cancelled: kotlinx.coroutines.CancellationException) {
                                            throw cancelled
                                        } catch (auth: SignedOut) {
                                            throw auth
                                        } catch (_: ApiError) {
                                            null
                                        }
                                Line(
                                    l.optString("name"),
                                    color(l.optString("color"), i),
                                    points(pts),
                                )
                            }
                        }
                        .awaitAll()
                }
        }
    val hidden =
        remember(route) {
            mutableStateListOf<Int>().apply {
                addAll(
                    uri.getQueryParameter("hide")
                        .orEmpty()
                        .split(",")
                        .mapNotNull(String::toIntOrNull)
                )
            }
        }
    var all by rememberSaveable(route) { mutableStateOf(uri.getQueryParameter("all") == "1") }
    val first = specs.indices.firstOrNull { it !in hidden && (all || it < 4) }
    val previous =
        rememberLoad(compare, first, seriesKeys, onSignedOut = onSignedOut) {
            val span =
                mapOf(
                    "1h" to 3600L,
                    "6h" to 21600L,
                    "1d" to 86400L,
                    "1w" to 604800L,
                    "1m" to 2592000L,
                )[compare]
            if (span == null || first == null) emptyList()
            else {
                val now = System.currentTimeMillis() / 1000
                val pts =
                    api.obj(
                            "/api/prices?token=" +
                                Uri.encode(seriesKeys[first]) +
                                "&start=" +
                                (now - 2 * span) +
                                "&end=" +
                                (now - span)
                        )
                        .optJSONArray("data")
                listOf(
                    Line(
                        "Прошлый период",
                        Nb.muted,
                        points(pts).map { (t, v) -> t + span to v },
                        true,
                    )
                )
            }
        }
    val shown =
        history.data
            ?.mapIndexedNotNull { i, line ->
                if (i in hidden || (!all && i >= 4)) return@mapIndexedNotNull null
                val price = quotes[seriesKeys.getOrNull(i)]
                val tick = lastTick[seriesKeys.getOrNull(i)]
                if (
                    price == null ||
                        tick == null ||
                        start.isNotBlank() ||
                        line.points.isEmpty() ||
                        tick < line.points.last().first
                )
                    line
                else
                    Line(
                        line.name,
                        line.color,
                        line.points.dropLastWhile { it.first == tick } + (tick to price),
                    )
            }
            ?.plus(previous.data.orEmpty())
    val page = rememberLazyListState()
    val heading = remember(slug) { PageHeadingBounds() }
    val compact = pageCapsuleShown(page, heading, 1)
    val scope = rememberCoroutineScope()
    var cursorPrice by remember(slug, tab, window, start, end) { mutableStateOf<Double?>(null) }
    val singleChart = tab == "chart" && view?.optString("kind") == "single"
    val chartPrice = if (singleChart) cursorPrice ?: specs.firstOrNull()?.let { first ->
        quotes[first.optString("token")] ?: first.portfolioValue("price")
    } else null
    val latestChartPrice by rememberUpdatedState(chartPrice)
    var compactPrice by remember(slug) { mutableStateOf<Double?>(null) }
    LaunchedEffect(page, slug, singleChart) {
        snapshotFlow {
            Triple(page.firstVisibleItemIndex, page.firstVisibleItemScrollOffset, page.layoutInfo.viewportSize)
        }.collect { compactPrice = latestChartPrice }
    }
    MarketCardHost(api, guest, onSignedOut) {
        val watch = marketWatch("event", slug, e?.optString("title").orEmpty(), e?.optString("image").orEmpty(), login)
        Column(Modifier.fillMaxSize()) {
            val title = e?.optString("title")?.takeIf { compact }
            EventTop(
                username,
                title,
                compactPrice?.takeIf { singleChart }?.let(::eventPercent),
                { open("/") },
                { open("/search") },
                { open("/notify") },
                menu,
            ) {
                scope.launch { page.animateScrollToItem(0) }
            }
            var sheet by rememberSaveable(route) { mutableStateOf(uri.getQueryParameter("ticket") == "1") }
            val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp > 760
            val selected =
                live?.let {
                    eventTicket(
                        it,
                        uri.getQueryParameter("contract"),
                        uri.getQueryParameter("outcome")?.toIntOrNull() ?: 0,
                    )
                }
            val content:
                @Composable
                (@Composable (Boolean) -> Unit, (JSONObject, Int) -> Unit) -> Unit =
                { form, select ->
                    val pick: (JSONObject, JSONObject, Int) -> Unit = { _, contract, index ->
                        select(contract, index)
                        sheet = true
                    }
                    Box(Modifier.fillMaxSize()) {
                    EventBody(
                        live,
                        ev.error,
                        ev::refresh,
                        shown,
                        window,
                        {
                            window = it
                            start = ""
                            end = ""
                        },
                        pick,
                        watch,
                        tab = tab,
                        list = page, headingBounds = heading,
                        setTab = { tab = it },
                        route = uri,
                        open = open,
                        allLines = all,
                        setAll = { all = it },
                        hidden = hidden,
                        toggleLine = { if (!hidden.remove(it)) hidden.add(it) },
                        customPeriod = start.isNotBlank(),
                        holdPeriod = { compare = it },
                        round = {
                            if (e != null) RoundScreen(api, e, onSignedOut, pick, open, embedded = true, updates = roundUpdates)
                        },
                        // С3: on a phone the floating keys and the sheet are the ticket; a wide screen keeps it inline
                        inlineTicket = { if (wide) { if (!sheet) form(false) else Spacer(Modifier.height(540.dp)) } },
                        mine = mine?.data,
                        ticketOpen = sheet,
                        mineCard = { m ->
                            if (live != null) EventMineCard(live!!, m,
                                sell = { p ->
                                    val c = eventAllContracts(live!!).firstOrNull { it.optString("condition") == p.row.optString("condition") }
                                    request = TicketRequest(p.row.optString("condition"), mineOutcome(c, p.row), "sell", p.accountId,
                                        p.row.optDouble("shares"))
                                    sheet = true
                                },
                                more = { p ->
                                    val c = eventAllContracts(live!!).firstOrNull { it.optString("condition") == p.row.optString("condition") }
                                    request = TicketRequest(p.row.optString("condition"), mineOutcome(c, p.row), "buy", null)
                                    sheet = true
                                },
                                cancel = { o ->
                                    scope.launch {
                                        try {
                                            api.post("/api/order/cancel", JSONObject().put("id", o.row.optInt("id")))
                                        } catch (c: kotlinx.coroutines.CancellationException) {
                                            throw c
                                        } catch (x: Exception) {
                                            noticeBoard.tell(ctx, x.message ?: "Не удалось отменить заявку", error = true)
                                        }
                                        mine?.refresh()
                                    }
                                })
                        },
                        news = {
                            // 3.20: аналитика события (объём за сутки, поток денег) и другие площадки — как на сайте 1.51
                            if (e != null) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                EventInsights(api, e, onSignedOut, open)
                                EventNews(api, e, onSignedOut)
                            }
                        },
                        chartPrice = chartPrice,
                        onChartCursor = if (singleChart) ({ cursorPrice = it }) else null,
                        heroPreview = heroPreview,
                    ) {
                        if (e != null)
                            when (tab) {
                                "holders" ->
                                    EventHolders(
                                        api,
                                        e,
                                        uri.getQueryParameter("contract"),
                                        if (uri.getQueryParameter("side") == "1") 1 else 0,
                                        onSignedOut,
                                        open,
                                    )
                                "trades" -> EventTrades(api, e, uri, onSignedOut, open)
                            }
                    }
                    }
                    if (sheet) form(true)
                }
            OutcomeChartHost(api) {
            if (selected == null) content({}, { _, _ -> })
            else
                TicketSheet(
                    api,
                    selected,
                    { sheet = false },
                    onSignedOut,
                    guest = guest,
                    login = login,
                    layout = content,
                    request = request,
                    mine = mine?.data,
                    afterOrder = { mine?.refresh() },
                )
            }
        }
    }
}

/** The event with live prices put into its outcomes — a copy, the loaded event stays as it came. */
internal fun eventWithQuotes(event: JSONObject, quotes: Map<String, Double>): JSONObject {
    val copy = JSONObject(event.toString())
    copy.optJSONArray("contracts").list().forEach { c ->
        c.optJSONArray("outcomes").list().forEach { o -> quotes[o.optString("token")]?.let { o.put("price", it) } }
    }
    return copy
}

internal fun points(a: JSONArray?): List<Pair<Long, Double>> =
    (0 until (a?.length() ?: 0))
        .mapNotNull { a!!.optJSONArray(it) }
        .filter { it.length() >= 2 }
        .map { it.optLong(0) to it.optDouble(1) }

private class EventPanePosition {
    var top = 0f
    var tabsBottom = Float.POSITIVE_INFINITY
}

/** The event page drawn from data — also used by the screenshot tests. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EventBody(
    e: JSONObject?,
    error: String?,
    refresh: () -> Unit,
    lines: List<Line>?,
    window: String,
    setWindow: (String) -> Unit,
    buy: (JSONObject, JSONObject, Int) -> Unit,
    watch: Watch? = null,
    tab: String = "chart",
    setTab: (String) -> Unit = {},
    route: Uri = Uri.EMPTY,
    open: (String) -> Unit = {},
    allLines: Boolean = false,
    setAll: (Boolean) -> Unit = {},
    hidden: List<Int> = emptyList(),
    toggleLine: (Int) -> Unit = {},
    customPeriod: Boolean = false,
    holdPeriod: (String?) -> Unit = {},
    round: @Composable () -> Unit = {},
    list: LazyListState = rememberLazyListState(),
    initialRules: Boolean = false,
    inlineTicket: (@Composable (TicketFor) -> Unit)? = null,
    news: @Composable () -> Unit = {},
    chartPrice: Double? = null,
    onChartCursor: ((Double?) -> Unit)? = null,
    heroPreview: MarketHeroPreview? = null,
    headingBounds: PageHeadingBounds? = null,
    mine: EventMine? = null,
    mineCard: @Composable (EventMine) -> Unit = {},
    ticketOpen: Boolean = false,
    details: @Composable () -> Unit = {},
) {
    val slug = e?.optString("slug")
    var tags by
        rememberSaveable(slug, route.toString()) {
            mutableStateOf(route.getQueryParameter("alltags") == "1")
        }
    var rules by rememberSaveable(slug) { mutableStateOf(initialRules) }
    var allRows by
        rememberSaveable(slug, route.toString()) {
            mutableStateOf(route.getQueryParameter("rows") == "all")
        }
    var closed by rememberSaveable(slug) { mutableStateOf(false) }
    val markets = e?.let(::eventContracts).orEmpty()
    val ticket =
        e?.let {
            eventTicket(
                it,
                route.getQueryParameter("contract"),
                route.getQueryParameter("outcome")?.toIntOrNull() ?: 0,
            )
        }
    val active =
        ticket?.contract?.let { !it.optBoolean("closed") && it.optBoolean("accepting", true) } ==
            true && e?.optBoolean("closed") != true
    val kind = e?.optJSONObject("view")?.optString("kind")
    val tabs =
        listOf(
            "chart" to (if (kind in listOf(null, "none", "asset")) "Исходы" else "График"),
            "holders" to "Крупные держатели",
            "trades" to "Сделки",
        )
    val changeTab by rememberUpdatedState(setTab)
    val eventPhone = LocalConfiguration.current.screenWidthDp <= 760
    val pane = remember { EventPanePosition() }
    var tabDrag by remember(tab) { mutableStateOf<SiteTabDrag?>(null) }
    val swipe =
        if (!eventPhone) Modifier else Modifier.onGloballyPositioned { pane.top = it.positionInRoot().y }
            .pointerInput(tab, list) {
                val index = tabs.indexOfFirst { it.first == tab }
                val slop = 10.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // The tab strip can scroll and handle taps. Only the pane begins a page swipe.
                    if (down.type != PointerType.Touch ||
                        list.firstVisibleItemIndex <= 2 && pane.top + down.position.y < pane.tabsBottom
                    ) return@awaitEachGesture
                    var dragging = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.singleOrNull()?.takeIf { it.id == down.id && !it.isConsumed }
                            ?: break
                        val dx = change.position.x - down.position.x
                        val dy = change.position.y - down.position.y
                        if (!change.pressed) {
                            if (dragging) {
                                val elapsed = change.uptimeMillis - down.uptimeMillis
                                siteTabDragTarget(index, tabs.size, dx.toDp().value, size.width.toDp().value, elapsed)
                                    ?.let { changeTab(tabs[it].first) }
                                change.consume()
                            }
                            break
                        }
                        if (!dragging) {
                            if (kotlin.math.abs(dx) < slop && kotlin.math.abs(dy) < slop) continue
                            if (kotlin.math.abs(dx) <= kotlin.math.abs(dy) * 1.4f) break
                            dragging = true
                        }
                        tabDrag = siteTabDrag(index, tabs.size, dx, size.width.toFloat())
                        change.consume()
                    }
                    tabDrag = null
                }
            }
    FloatingPanelLayout(
        Modifier.fillMaxSize()
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(Nb.cardTop, Nb.bg, Nb.bg)
                )
            ),
        panel = {
            // И5: the page's action bar steps aside while scrolling down and returns on the way up
            val shareApi = LocalEventApi.current
            val share = rememberShareText()
            androidx.compose.animation.AnimatedVisibility(active && !ticketOpen && rememberShowOnScrollUp(list),
                enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut()) {
                val e = e ?: return@AnimatedVisibility
                val ticket = ticket ?: return@AnimatedVisibility
                FlowRow(
                    Modifier.padding(bottom = 6.dp)
                        .clip(RoundedCornerShape(30.dp))
                        .background(Nb.card)
                        .padding(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (markets.size > 1)
                        PilotButton("Сделать ставку", Modifier.heightIn(min = 48.dp), glyph = "+", primary = true) {
                            buy(e, ticket.contract, ticket.outcome)
                        }
                    else
                        ticket.contract.optJSONArray("outcomes").list().take(2).forEachIndexed {
                            index,
                            o ->
                            PilotButton(
                                eventOutcome(o.optString("name")) +
                                    " " +
                                    portfolioPrice(o.portfolioValue("price")),
                                Modifier.heightIn(min = 48.dp),
                                labelLines = 2,
                            ) {
                                buy(e, ticket.contract, index)
                            }
                        }
                    watch?.let {
                        MarketStar(it, text = false)
                    }
                    if (shareApi != null)
                        PilotButton("Поделиться", Modifier.heightIn(min = 48.dp), glyph = "↗", iconOnly = true) {
                            share(e.optString("title") + "\n" + shareApi.base.trimEnd('/') + "/event/" + e.optString("slug"))
                        }
                }
            }
    }) {
        LazyColumn(
            Modifier.fillMaxSize().then(headingBounds?.viewport ?: Modifier).then(swipe),
            state = list,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp).withPanelInset(),
            verticalArrangement = rowGap,
        ) {
            item {
                // С8: the path — the markets, then the event's own section
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Рынки", Modifier.clickable { open("/markets") }.padding(vertical = 6.dp), color = Nb.muted, fontSize = 12.sp)
                    eventCrumb(e)?.let { (label, path) ->
                        Text("  /  ", color = Nb.muted, fontSize = 12.sp)
                        Text(label, Modifier.clickable { open(path) }.padding(vertical = 6.dp), color = Nb.brandText, fontSize = 12.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (e == null || !e.has("title")) {
                item {
                    if (error != null) PortfolioScreenError(error, refresh)
                    else {
                        if (heroPreview != null) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.marketHero(heroPreview.slug)) { RemoteImage(heroPreview.image, 48.dp, 12.dp, label = heroPreview.title) }
                                Text(heroPreview.title, color = Nb.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            }
                            Gap(12)
                        }
                        Placeholder(320)
                        Gap(12)
                        Placeholder(40)
                        Gap(8)
                        Placeholder(40)
                    }
                }
                return@LazyColumn
            }
            item {
                EventBroadcast(e)
                EventHeader(e, watch, tags, { tags = it }, open, headingBounds?.title ?: Modifier, shareThumbnail = heroPreview != null)
            }
            if (e.optBoolean("closed")) item(key = "result") { EventResultCard(e) }
            if (mine != null && !mine.empty) item(key = "mine") { mineCard(mine) }
            item {
                Box(Modifier.onGloballyPositioned { pane.tabsBottom = it.boundsInRoot().bottom }) {
                    NbFolderOptions(tabs, tab, previewIndex = tabDrag?.indicator, select = setTab)
                }
            }
            if (tab != "chart") item { details() }
            else {
                if (kind == "round") item { round() }
                if (kind in listOf("multi", "match", "single"))
                    item {
                        // Lab 11 «15а»: the chart on the dark tile — the leader's chance large, glowing lines,
                        // the periods along the bottom
                        NbCard(hero = true) {
                            val specs = e.optJSONObject("view")?.optJSONArray("lines").list()
                            fun linePrice(l: JSONObject) = markets
                                .firstOrNull { it.optString("condition") == l.optString("condition") }
                                ?.optJSONArray("outcomes")?.optJSONObject(l.optInt("index"))
                                ?.portfolioValue("price") ?: l.optDouble("price")
                            val leader = if (kind == "single") specs.firstOrNull() else specs.maxByOrNull { linePrice(it) }
                            leader?.let { l ->
                                Text(eventOutcome(l.optString("name")), color = Nb.heroMuted, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                                Text(
                                    eventPercent(if (kind == "single") chartPrice ?: l.portfolioValue("price") else linePrice(l)) +
                                        if (kind == "single") " вероятность" else "",
                                    color = Nb.heroText,
                                    fontFamily = Display,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 28.sp,
                                )
                            }
                            if (kind == "multi" || kind == "match") {
                                Gap(6)
                                // 3.2: outcome chips wrap onto the next line instead of running off the card edge
                                FlowRow(
                                    Modifier.fillMaxWidth().animateContentSize(),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    specs.take(if (allLines) specs.size else 4).forEachIndexed {
                                        i,
                                        l ->
                                        EventChip(
                                            l.optString("name") + " " + eventPercent(linePrice(l)),
                                            i !in hidden,
                                            dark = true,
                                            toggle = true,
                                        ) {
                                            toggleLine(i)
                                        }
                                    }
                                    if (specs.size > 4)
                                        EventChip(
                                            if (allLines) "− Меньше" else "+${specs.size-4} ещё",
                                            dark = true,
                                        ) {
                                            setAll(!allLines)
                                        }
                                }
                            }
                            Gap(8)
                            if (lines == null) Box(Modifier.fillMaxWidth().height(300.dp).shimmerWell(RoundedCornerShape(16.dp)))
                            // Lab 14: Г1 smooth lines (Г3 shares for outcomes that split 100%), values above, 0.3 s morph
                            else EventChart(lines, shares = kind == "multi", onCursor = onChartCursor,
                                marks = remember(mine, specs) { chartMarks(e, specs, mine?.fills.orEmpty()) })
                            Gap(8)
                            EventPeriods(
                                WINDOWS,
                                if (customPeriod) "" else window,
                                setWindow,
                                holdPeriod,
                                dark = true,
                            )
                        }
                    }
                val multiple = markets.size > 1
                val rows =
                    if (multiple) markets.map { it to 0 }
                    else
                        markets.flatMap { c ->
                            c.optJSONArray("outcomes").list().indices.map { c to it }
                        }
                // Next (С2): outcomes as tiles — the leader on a dark hero tile, the rest two in a row;
                // a single question is two big halves, Yes and No.
                if (multiple) {
                    val shown = markets.take(if (allRows) markets.size else 7)
                    shown.firstOrNull()?.let { lead -> item(key = "lead") { EventOutcomeTile(e, lead, buy, lead = true) } }
                    items(shown.drop(1).chunked(2)) { pair ->
                        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { EventOutcomeTile(e, it, buy, Modifier.weight(1f).fillMaxHeight()) }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else markets.firstOrNull()?.let { c ->
                    item(key = "halves") {
                        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            c.optJSONArray("outcomes").list().take(2).forEachIndexed { i, o ->
                                EventHalfTile(e, c, o, i, buy, Modifier.weight(1f).fillMaxHeight())
                            }
                        }
                    }
                }
                if (multiple && markets.size > 7)
                    item {
                        EventChip(
                            if (allRows) "Свернуть" else "Показать все исходы (${markets.size})"
                        ) {
                            allRows = !allRows
                        }
                    }
                val resolved = e.optJSONArray("contracts").list().filter { it.optBoolean("closed") }
                if (resolved.isNotEmpty() && multiple)
                    item {
                        EventChip("Завершённые рынки (${resolved.size})") { closed = !closed }
                        if (closed)
                            resolved.forEach { c ->
                                Text(
                                    c.optString("label") +
                                        "   " +
                                        c.optJSONArray("outcomes").list().joinToString(" · ") {
                                            eventOutcome(it.optString("name")) +
                                                " " +
                                                Fmt.chance(it.optDouble("price"))
                                        },
                                    color = Nb.text2,
                                )
                            }
                    }
                if (e.optString("rules").isNotBlank())
                    item { EventRules(e, rules) { rules = !rules } }
            }
            if (ticket != null)
                item {
                    if (inlineTicket != null) inlineTicket(ticket)
                    else
                        PilotButton(
                            ticket.contract.optString("label").ifBlank { e.optString("title") } +
                                " · " +
                                eventOutcome(
                                    ticket.contract
                                        .getJSONArray("outcomes")
                                        .getJSONObject(ticket.outcome)
                                        .optString("name")
                                ),
                            Modifier.fillMaxWidth(),
                        ) {
                            buy(e, ticket.contract, ticket.outcome)
                        }
                }
            item { news() }
        }

    }
}

internal fun chartCursorPrice(lines: List<Line>, timestamp: Double): Double? =
    lines.firstOrNull { !it.previous && it.points.isNotEmpty() }
        ?.points?.minByOrNull { kotlin.math.abs(it.first - timestamp) }?.second


/** С2: one outcome of a many-outcome event — chance large, a bar of the chance, Yes / No keys. */
@Composable
private fun EventOutcomeTile(e: JSONObject, c: JSONObject, buy: (JSONObject, JSONObject, Int) -> Unit, modifier: Modifier = Modifier, lead: Boolean = false) {
    val outs = c.optJSONArray("outcomes").list()
    val price = outs.firstOrNull()?.portfolioValue("price")
    val open = !c.optBoolean("closed") && c.optBoolean("accepting")
    val ink = if (lead) Nb.heroText else Nb.text
    val muted = if (lead) Nb.heroMuted else Nb.muted
    val chartOf = LocalOutcomeChart.current
    // Ж14: swipe right buys «Да», swipe left buys «Нет»; a hold opens this outcome's own chart.
    Box(modifier) {
    SwipeRow(if (open) "Купить Нет" else "", { buy(e, c, 1) }, if (open) "Купить Да" else "", { buy(e, c, 0) },
        enabled = open && outs.size >= 2) {
    NbCard(Modifier.fillMaxSize(), hero = lead, contentPadding = PaddingValues(if (lead) 16.dp else 12.dp),
        onClick = chartOf?.let { { it(c) } }, onLongClick = chartOf?.let { { it(c) } }, longClickLabel = "График исхода") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RemoteImage(c.optString("image"), if (lead) 34.dp else 26.dp, 8.dp)
            Text(c.optString("label").ifBlank { c.optString("question") }, Modifier.weight(1f), color = ink,
                fontSize = if (lead) 16.sp else 13.5.sp, lineHeight = if (lead) 20.sp else 17.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Gap(if (lead) 10 else 6)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RollText(eventPercent(price), color = ink, style = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold,
                fontSize = if (lead) 40.sp else 24.sp))
            c.portfolioValue("change24h")?.takeIf { kotlin.math.abs(it) >= .005 }?.let {
                val up = it > 0
                Text((if (up) "▲ " else "▼ ") + Math.round(kotlin.math.abs(it) * 100) + "%", Modifier.padding(bottom = if (lead) 8.dp else 4.dp),
                    color = if (lead) (if (up) Nb.heroGreen else Nb.heroRed) else (if (up) Nb.green else Nb.red),
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (lead) Text(eventDollars(c.optDouble("volume", 0.0)) + " объём · лидер", color = muted, fontSize = 11.5.sp)
        Gap(8)
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(if (lead) Nb.heroLine else Nb.well)) {
            Box(Modifier.fillMaxWidth(((price ?: 0.0).toFloat()).coerceIn(.02f, 1f)).fillMaxHeight().clip(CircleShape)
                .background(if (lead) Nb.heroGreen else Nb.brand))
        }
        Spacer(Modifier.weight(1f, fill = false))
        Gap(10)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            outs.take(2).forEachIndexed { i, o ->
                NbKey(eventOutcome(o.optString("name")) + if (lead) " " + marketCents(o.portfolioValue("price")) else "", Modifier.weight(1f),
                    tone = if (i == 0) Nb.green else Nb.red, enabled = open, small = !lead) { buy(e, c, i) }
            }
        }
    }
    }
    }
}

/** С2: one half of a yes-or-no question — the chance and a key to buy it. */
@Composable
private fun EventHalfTile(e: JSONObject, c: JSONObject, o: JSONObject, i: Int, buy: (JSONObject, JSONObject, Int) -> Unit, modifier: Modifier) {
    val price = o.portfolioValue("price")
    val tone = if (i == 0) Nb.green else Nb.red
    NbCard(modifier, hero = i == 0, contentPadding = PaddingValues(14.dp)) {
        Text(eventOutcome(o.optString("name")), color = if (i == 0) Nb.heroMuted else Nb.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        RollText(eventPercent(price), color = if (i == 0) Nb.heroText else Nb.text, style = TextStyle(fontFamily = Display,
            fontWeight = FontWeight.Bold, fontSize = 34.sp))
        Text("шанс", color = if (i == 0) Nb.heroMuted else Nb.muted, fontSize = 11.5.sp)
        Gap(12)
        NbKey("Купить " + marketCents(price), Modifier.fillMaxWidth(), tone = tone,
            enabled = !c.optBoolean("closed") && c.optBoolean("accepting")) { buy(e, c, i) }
    }
}
