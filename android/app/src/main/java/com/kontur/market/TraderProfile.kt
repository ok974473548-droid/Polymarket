package com.kontur.market

import android.net.Uri
import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import kotlin.math.abs
import kotlinx.coroutines.*
import org.json.JSONObject

internal val profileTabs =
    listOf(
        "chart" to "Обзор",
        "positions" to "Ставки",
        "categories" to "Категории",
        "trades" to "Сделки",
    )

internal data class ProfileRequest(
    val tab: String = "chart",
    val window: String = "max",
    val series: String = "total",
    val status: String = "OPEN",
    val sort: String = "CURRENT_VALUE",
    val title: String = "",
    val side: String = "",
)

internal fun profileRequest(route: String): ProfileRequest {
    val u = Uri.parse(route)
    fun p(k: String) = u.getQueryParameter(k).orEmpty()
    val status = if (p("status") == "closed") "CLOSED" else "OPEN"
    return ProfileRequest(
        profileTabs.find { it.first == p("tab") }?.first ?: "chart",
        traderWindows.find { it.first == p("w") }?.first ?: "max",
        if (p("series") == "realized") "realized" else "total",
        status,
        p("sort").takeIf { it in listOf("CURRENT_VALUE", "TOTAL_PNL", "TIMESTAMP") }
            ?: if (status == "OPEN") "CURRENT_VALUE" else "TIMESTAMP",
        p("title"),
        p("side").takeIf { it in listOf("BUY", "SELL") }.orEmpty(),
    )
}

internal data class TraderPanelData(
    val profile: JSONObject? = null,
    val player: JSONObject? = null,
    val curve: List<JSONObject>? = null,
    val month: List<JSONObject> = emptyList(),
    val rows: List<JSONObject>? = null,
    val next: Boolean = false,
    val categories: JSONObject? = null,
    val prices: Map<String, JSONObject> = emptyMap(),
    val error: String? = null,
    val panelError: String? = null,
)

internal class TraderActions(
    val change: (ProfileRequest) -> Unit = {},
    val open: (String) -> Unit = {},
    val compare: () -> Unit = {},
    val copy: () -> Unit = {},
    val why: () -> Unit = {},
    val act: (String) -> Unit = {},
    val more: () -> Unit = {},
    val retry: () -> Unit = {},
    val menu: () -> Unit = {},
    val watch: Watch = Watch(false, {}),
)

private fun positionKey(r: JSONObject) =
    r.optString("token_id").ifBlank {
        "c:" + r.optString("condition_id") + ":" + r.optInt("outcome_index")
    }

private fun tradeKey(r: JSONObject) =
    listOf("transaction_hash", "token_id", "timestamp", "side", "size", "price").joinToString(":") {
        r.optString(it)
    }

@Composable
internal fun TraderScreen(
    api: Api,
    route: String,
    user: String,
    guest: Boolean,
    onSignedOut: () -> Unit,
    open: (String) -> Unit,
    menu: () -> Unit,
) {
    val wallet = remember(route) { Uri.parse(route).lastPathSegment.orEmpty().lowercase() }
    val initial = remember(route) { profileRequest(route) }
    var tab by rememberSaveable(route) { mutableStateOf(initial.tab) }
    var window by rememberSaveable(route) { mutableStateOf(initial.window) }
    var series by rememberSaveable(route) { mutableStateOf(initial.series) }
    var status by rememberSaveable(route) { mutableStateOf(initial.status) }
    var sort by rememberSaveable(route) { mutableStateOf(initial.sort) }
    var filter by rememberSaveable(route) { mutableStateOf(initial.title) }
    var side by rememberSaveable(route) { mutableStateOf(initial.side) }
    val selection = ProfileRequest(tab, window, series, status, sort, filter, side)
    var title by remember(route) { mutableStateOf(initial.title) }
    LaunchedEffect(filter) {
        delay(450)
        title = filter.trim()
    }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val board = LocalUndo.current
    val profile =
        rememberLoad(wallet, everySec = 120, onSignedOut = onSignedOut) {
            api.obj("/api/trader?wallet=$wallet")
        }
    val player =
        rememberLoad(wallet, guest, everySec = 120, onSignedOut = onSignedOut) {
            if (guest) null else api.obj("/api/autopilot/player?wallet=$wallet")
        }
    val month =
        rememberLoad(wallet, tab, everySec = 120, onSignedOut = onSignedOut) {
            if (tab == "chart")
                api.obj("/api/trader/pnl?wallet=$wallet&window=1m").optJSONArray("data").list()
            else emptyList()
        }
    val curve =
        rememberLoad(wallet, tab, window, everySec = 120, onSignedOut = onSignedOut) {
            if (tab == "chart" && window != "1m")
                api.obj("/api/trader/pnl?wallet=$wallet&window=$window").optJSONArray("data").list()
            else emptyList()
        }
    val categories =
        rememberLoad(wallet, tab, everySec = 120, onSignedOut = onSignedOut) {
            if (tab == "categories") api.obj("/api/trader/categories?wallet=$wallet") else null
        }
    var cursor by remember(wallet, tab, status, sort, title, side) { mutableStateOf("") }
    var previous by
        remember(wallet, tab, status, sort, title, side) { mutableStateOf(emptyList<JSONObject>()) }
    val page =
        rememberLoad(
            wallet,
            tab,
            status,
            sort,
            title,
            side,
            cursor,
            everySec = 120,
            onSignedOut = onSignedOut,
        ) {
            val path =
                when (tab) {
                    "positions" ->
                        "/api/trader/positions?wallet=$wallet&status=$status&sort=$sort&limit=50&cursor=" +
                            Uri.encode(cursor) +
                            "&title=" +
                            Uri.encode(title)
                    "trades" ->
                        "/api/trader/trades?wallet=$wallet&side=$side&cursor=" + Uri.encode(cursor)
                    else -> null
                }
            path?.let { api.obj(it).getJSONObject("data") }
        }
    val marks =
        rememberLoad(wallet, tab, everySec = 120, onSignedOut = onSignedOut) {
            if (tab != "trades") emptyMap()
            else
                coroutineScope {
                    listOf("OPEN" to "CURRENT_VALUE", "CLOSED" to "TIMESTAMP")
                        .map { (s, k) ->
                            async {
                                try {
                                    api.obj(
                                            "/api/trader/positions?wallet=$wallet&status=$s&sort=$k&limit=50"
                                        )
                                        .optJSONObject("data")
                                        ?.optJSONArray("rows")
                                        .list()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: ApiError) {
                                    emptyList()
                                }
                            }
                        }
                        .awaitAll()
                        .flatten()
                        .flatMap { r ->
                            listOf(
                                positionKey(r) to r,
                                "c:" +
                                    r.optString("condition_id") +
                                    ":" +
                                    r.optInt("outcome_index") to r,
                            )
                        }
                        .toMap()
                }
        }
    val next = page.data?.takeUnless { it.isNull("next") }?.optString("next").orEmpty()
    val rows =
        if (previous.isEmpty() && page.data == null) null
        else
            (previous + page.data?.optJSONArray("rows").list()).distinctBy {
                if (tab == "trades") tradeKey(it) else positionKey(it)
            }
    val watch =
        if (guest) Watch(false, menu)
        else
            rememberWatch(
                api,
                "trader",
                wallet,
                profile.data?.let(::traderName).orEmpty(),
                profile.data?.optJSONObject("stats")?.optString("image").orEmpty(),
            )
    var compare by rememberSaveable(wallet) { mutableStateOf(false) }
    var why by rememberSaveable(wallet) { mutableStateOf(false) }
    var acting by remember(wallet) { mutableStateOf(false) }
    val actions =
        TraderActions(
            change = { q ->
                tab = q.tab
                window = q.window
                series = q.series
                sort = q.sort
                status = q.status
                filter = q.title
                side = q.side
            },
            open = open,
            menu = menu,
            compare = { compare = true },
            copy = { if (guest) menu() else open("/copy-trading/new?leader=$wallet") },
            why = { why = true },
            act = { action ->
                if (!acting) {
                    acting = true
                    scope.launch {
                        try {
                            val reply =
                                api.post(
                                    "/api/autopilot/action",
                                    JSONObject().put("wallet", wallet).put("action", action),
                                ) as? JSONObject
                            val message =
                                when {
                                    action == "remove" -> "Игрок убран со скамейки"
                                    action == "bench" ->
                                        "Игрок на скамейке автопилота: начато испытание"
                                    reply?.optJSONObject("card")?.optString("state") == "active" ->
                                        "Игрок вернулся в состав автопилота"
                                    else ->
                                        "Состав заполнен: игрок на скамейке, войдёт после испытания"
                                }
                            // Т9, Т11: the answer in the strip at the bottom; a bench can be taken back at once
                            if (action == "bench" && board != null)
                                board.offer(message, {
                                    scope.launch {
                                        try {
                                            api.post("/api/autopilot/action", JSONObject().put("wallet", wallet).put("action", "remove"))
                                            board.say("Игрок убран со скамейки")
                                        } catch (e: SignedOut) {
                                            onSignedOut()
                                        } catch (e: ApiError) {
                                            board.say(e.message ?: "Не получилось вернуть", true)
                                        }
                                        player.refresh()
                                    }
                                })
                            else board.tell(ctx, message)
                            player.refresh()
                        } catch (e: SignedOut) {
                            onSignedOut()
                        } catch (e: ApiError) {
                            board.tell(ctx, e.message, true)
                        } finally {
                            acting = false
                        }
                    }
                }
            },
            more = {
                if (!page.busy && next.isNotEmpty() && cursor != next) {
                    previous = rows.orEmpty()
                    cursor = next
                }
            },
            retry = {
                profile.refresh()
                page.refresh()
                month.refresh()
                curve.refresh()
                categories.refresh()
            },
            watch = watch,
        )
    val graph = if (window == "1m") month else curve
    TraderProfileBody(
        TraderPanelData(
            profile.data,
            player.data,
            graph.data,
            month.data.orEmpty(),
            rows,
            next.isNotEmpty(),
            categories.data,
            marks.data.orEmpty(),
            profile.error,
            when (tab) {
                "chart" -> graph.error
                "categories" -> categories.error
                else -> page.error
            },
        ),
        selection,
        actions,
        user,
        guest,
        acting,
        insights = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TraderBehaviourCard(api, wallet, onSignedOut)
                TraderLinksCard(api, wallet, onSignedOut, open)
            }
        },
    )
    if (compare) profile.data?.let { TraderCompare(api, it, onSignedOut) { compare = false } }
    if (why)
        PilotPlayer(api, wallet, onSignedOut, open, { why = false }, onDone = { player.refresh() })
}

@Composable
internal fun TraderProfileBody(
    d: TraderPanelData,
    q: ProfileRequest,
    a: TraderActions,
    user: String = "",
    guest: Boolean = false,
    acting: Boolean = false,
    list: LazyListState = rememberLazyListState(),
    initialCrumbs: Boolean = false,
    initialHint: String? = null,
    initialStake: Int = 20,
    initialChartPoint: Int? = null,
    insights: @Composable () -> Unit = {},
) {
    val h = d.profile
    val hints = remember { NbTooltipState(initialHint) }
    val scope = rememberCoroutineScope()
    val heading = remember(h?.optString("wallet")) { PageHeadingBounds() }
    // On restored scroll the offscreen profile card has no measured bounds yet.
    // Its avatar and two action rows already exceed the 120 dp collapse threshold.
    val compact = h != null && (pageCapsuleShown(list, heading, 1) || list.firstVisibleItemIndex > 1)
    var crumbs by rememberSaveable { mutableStateOf(initialCrumbs) }
    fun changeTab(next: String) {
        if (next == q.tab) return
        a.change(q.copy(tab = next, status = "OPEN", sort = "CURRENT_VALUE", title = ""))
        if (list.firstVisibleItemIndex >= 4) scope.launch { list.scrollToItem(4) }
    }
    val trackCrumbs = rememberSiteRevealLayer(crumbs) { crumbs = false }
    val selectTab by rememberUpdatedState<(Int) -> Unit>({ i -> profileTabs.getOrNull(i)?.let { changeTab(it.first) } })
    val currentIndex = profileTabs.indexOfFirst { it.first == q.tab }.coerceAtLeast(0)
    var drag by remember(q.tab) { mutableStateOf<SiteTabDrag?>(null) }
    val still = LocalStill.current
    val pageShift by animateFloatAsState(if (still) 0f else drag?.translation ?: 0f,
        tween(if (still || drag != null) 0 else 300, easing = siteEnter), label = "trader pane")
    val pageOpacity by animateFloatAsState(if (still) 1f else drag?.opacity ?: 1f,
        tween(if (still || drag != null) 0 else 300, easing = siteEnter), label = "trader pane opacity")
    val swipe = Modifier.pointerInput(q.tab) {
        var distance = 0f
        var started = 0L
        detectHorizontalDragGestures(
            onDragStart = { distance = 0f; started = SystemClock.uptimeMillis() },
            onDragCancel = { drag = null },
            onDragEnd = {
                val width = size.width.coerceAtLeast(1).toFloat()
                siteTabDragTarget(currentIndex, profileTabs.size, distance, width, SystemClock.uptimeMillis() - started)?.let(selectTab)
                drag = null
            },
        ) { _, dx ->
            distance += dx
            drag = siteTabDrag(currentIndex, profileTabs.size, distance, size.width.coerceAtLeast(1).toFloat())
        }
    }.graphicsLayer { translationX = pageShift; alpha = pageOpacity }
    CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Nb.text) {
        NbTooltipHost(hints, Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Nb.cardTop, Nb.bg, Nb.bg)))
            ) {
                if (guest && compact)
                    Row(
                        Modifier.fillMaxWidth()
                            .background(Nb.bg)
                            .statusBarsPadding()
                            .padding(end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            PortfolioCapsule(
                                h?.let { Fmt.wholeMoney(traderValue(it), true) },
                                h?.let(::traderName) ?: "Трейдер",
                            ) {
                                scope.launch { list.animateScrollToItem(0) }
                            }
                        }
                        PilotButton("Войти", primary = true, onClick = a.menu)
                    }
                else if (guest)
                    Row(
                        Modifier.fillMaxWidth().background(Nb.bg).padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Nebula", Modifier.clickable { a.open("/") })
                        Spacer(Modifier.width(7.dp))
                        PilotButton("Поиск рынков и трейдеров", Modifier.weight(1f)) {
                            a.open("/search")
                        }
                        PilotButton("Войти", primary = true, onClick = a.menu)
                    }
                else
                    EventTop(
                        user,
                        if (compact) h?.let(::traderName) ?: "Трейдер" else null,
                        if (compact) h?.let { Fmt.wholeMoney(traderValue(it), true) } else null,
                        { a.open("/") },
                        { a.open("/search") },
                        { a.open("/notify") },
                        a.menu,
                    ) {
                        scope.launch { list.animateScrollToItem(0) }
                    }
                // 2.6.3: the floating «Копировать» appears once the header's own button has scrolled away — two
                // identical buttons on one screen covered the figures under the header
                val headerGone by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
                FloatingPanelLayout(Modifier.weight(1f), panel = {
                    // И5: the bar returns on the way up and steps aside while scrolling down
                    val showBar = rememberShowOnScrollUp(list)
                    androidx.compose.animation.AnimatedVisibility(h != null && headerGone && showBar,
                        enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
                        exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut()) {
                        Row(
                            Modifier.padding(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            PilotButton("Копировать", glyph = "▢", primary = true, onClick = a.copy)
                            PilotButton(
                                "В избранное",
                                glyph = if (a.watch.on) "★" else "☆",
                                iconOnly = true,
                                onClick = a.watch.toggle,
                            )
                        }
                    }
                }) {
                    LazyColumn(
                        Modifier.fillMaxSize().then(heading.viewport),
                        state = list,
                        contentPadding =
                            PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp).withPanelInset(),
                        verticalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        item("crumbs") {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Трейдеры",
                                        Modifier.clickable { a.open("/traders") },
                                        color = Nb.muted,
                                        fontSize = 12.sp,
                                    )
                                    Text(
                                        "   ▾   ",
                                        Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button,
                                            onClickLabel = if (crumbs) "Свернуть разделы трейдеров" else "Разделы трейдеров") {
                                            crumbs = !crumbs
                                            trackCrumbs(crumbs)
                                        },
                                        color = Nb.text2,
                                    )
                                    Text("/    Профиль", color = Nb.muted, fontSize = 12.sp)
                                }
                                if (crumbs)
                                    listOf(
                                            "Рейтинг" to "/traders",
                                            "В форме" to "/traders?sort=pnl_15d",
                                            "Для копирования" to "/traders?sort=score",
                                            "Киты" to "/traders?sort=networth",
                                        )
                                        .forEach { (label, path) ->
                                            Text(
                                                label,
                                                Modifier.clickable { a.open(path) }.padding(6.dp),
                                                fontSize = 13.sp,
                                            )
                                        }
                            }
                        }
                        item("hero") {
                            if (h != null)
                                TraderLead(h, a.watch, a.copy, a.compare, heading.title) { changeTab("positions") }
                            else if (d.error != null) ErrorCard(d.error, a.retry)
                            else Placeholder(200)
                        }
                        item("stats") { if (h != null) TraderStats(h) }
                        item("nebula") {
                            if (h != null)
                                TraderVerdict(
                                    h,
                                    d.player,
                                    guest,
                                    acting,
                                    a.why,
                                    a.act,
                                    initialStake,
                                ) {
                                    a.open("/autopilot")
                                }
                        }
                        item("tabs") { NbFolderOptions(profileTabs, q.tab, previewIndex = drag?.indicator, select = ::changeTab) }
                        when (q.tab) {
                            "chart" -> {
                                item("chart") {
                                    Column(swipe) {
                                        TraderChart(
                                            d.curve,
                                            d.month,
                                            q.window,
                                            q.series,
                                            { a.change(q.copy(window = it)) },
                                            { a.change(q.copy(series = it)) },
                                            d.panelError,
                                            initialPoint = initialChartPoint,
                                        )
                                    }
                                }
                                // 3.20: «Как торгует» и связанные кошельки — те же данные, что у сайта 1.51
                                item("insights") { Column(swipe) { insights() } }
                            }
                            "positions" -> {
                                item("betControls") {
                                    Column(swipe) {
                                        TraderBetControls(
                                            q.status,
                                            { s ->
                                                a.change(
                                                    q.copy(
                                                        status = s,
                                                        sort =
                                                            if (s == "OPEN") "CURRENT_VALUE"
                                                            else "TIMESTAMP",
                                                    )
                                                )
                                            },
                                            q.title,
                                            { a.change(q.copy(title = it)) },
                                            q.sort,
                                            { a.change(q.copy(sort = it)) },
                                        )
                                    }
                                }
                                item("betSummary") {
                                    if (!d.rows.isNullOrEmpty())
                                        Column(swipe) {
                                            TraderBetSummary(d.rows, q.status == "OPEN", d.next)
                                            Gap(5)
                                            TraderEntryHistogram(d.rows)
                                        }
                                }
                                if (d.rows.isNullOrEmpty())
                                    item("noBets") {
                                        Column(swipe) {
                                            when {
                                                d.panelError != null ->
                                                    ErrorCard(d.panelError, a.retry)
                                                d.rows == null -> Placeholder(120)
                                                else ->
                                                    TraderEmpty(
                                                        if (q.status == "OPEN")
                                                            "Открытых ставок нет"
                                                        else "Закрытых ставок нет",
                                                        if (q.title.isNotBlank())
                                                            "Попробуйте другое название рынка."
                                                        else if (q.status == "OPEN")
                                                            "Сейчас игрок ни на что не ставит."
                                                        else "История закрытых ставок пуста.",
                                                    )
                                            }
                                        }
                                    }
                                items(d.rows.orEmpty(), key = { positionKey(it) }) { r ->
                                    Column(swipe) {
                                        TraderBetRow(r, q.status == "OPEN") { a.open(if (it.startsWith("/")) it else marketRoute(it)) }
                                    }
                                }
                            }
                            "categories" ->
                                item("categories") {
                                    Column(swipe) {
                                        when {
                                            d.categories != null -> TraderCategories(d.categories)
                                            d.panelError != null -> ErrorCard(d.panelError, a.retry)
                                            else -> Placeholder(120)
                                        }
                                    }
                                }
                            "trades" -> {
                                item("filter") {
                                    Column(swipe) {
                                        SiteOptions(
                                            listOf(
                                                "" to "Все",
                                                "BUY" to "Покупки",
                                                "SELL" to "Продажи",
                                            ),
                                            q.side,
                                        ) {
                                            a.change(q.copy(side = it))
                                        }
                                        Text(
                                            "Каждая покупка и продажа отдельно. Итог по рынку — во вкладке «Ставки».",
                                            fontSize = 12.sp,
                                            color = Nb.muted,
                                        )
                                    }
                                }
                                if (d.rows.isNullOrEmpty())
                                    item("noTrades") {
                                        Column(swipe) {
                                            when {
                                                d.panelError != null ->
                                                    ErrorCard(d.panelError, a.retry)
                                                d.rows == null -> Placeholder(120)
                                                else ->
                                                    TraderEmpty(
                                                        "Сделок нет",
                                                        "Игрок пока ничего не покупал и не продавал.",
                                                    )
                                            }
                                        }
                                    }
                                itemsIndexed(d.rows.orEmpty(), key = { _, r -> tradeKey(r) }) { i, r
                                    ->
                                    Column(swipe) {
                                        val day = tradeDay(r.optLong("timestamp"))
                                        if (
                                            i == 0 ||
                                                tradeDay(d.rows!![i - 1].optLong("timestamp")) !=
                                                    day
                                        )
                                            Text(day, color = Nb.muted, fontSize = 12.sp)
                                        TraderTradeRow(
                                            r,
                                            d.prices[positionKey(r)]
                                                ?: d.prices[
                                                        "c:" +
                                                            r.optString("condition_id") +
                                                            ":" +
                                                            r.optInt("outcome_index")],
                                        ) {
                                            a.open(marketRoute(it))
                                        }
                                    }
                                }
                            }
                        }
                        if (!d.rows.isNullOrEmpty() && d.panelError != null && q.tab in listOf("trades","positions"))
                            item("pageError") { ErrorCard(d.panelError, a.retry) }
                        if (d.next && q.tab in listOf("positions", "trades"))
                            // Т7: the next page comes by itself once the end of the list is in view
                            item("more") {
                                LaunchedEffect(d.rows?.size) { a.more() }
                                Text("Загружаем ещё…", Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "Показать ещё", onClick = a.more).padding(vertical = 6.dp), color = Nb.muted, fontSize = 12.sp,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                        item("footer") { SiteFooter(a.open, java.time.LocalDate.now().year) }
                    }
                }
            }
        }
    }
}

private fun tradeDay(epoch: Long): String {
    val today = java.time.LocalDate.now()
    val day =
        java.time.Instant.ofEpochSecond(epoch)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDate()
    return when (day) {
        today -> "Сегодня"
        today.minusDays(1) -> "Вчера"
        else -> pilotDate(epoch, if (today.year == day.year) "d MMMM" else "d MMMM yyyy")
    }
}
