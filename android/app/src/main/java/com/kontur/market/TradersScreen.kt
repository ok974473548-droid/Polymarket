@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.kontur.market

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

internal val VIEWS = listOf("pnl" to "Рейтинг", "pnl_15d" to "В форме", "roi" to "Доходность", "score" to "Для копирования", "networth" to "Киты")
internal val PERIODS_T = listOf("day" to "День", "week" to "Неделя", "month" to "Месяц", "all" to "Всё время")
internal val CATEGORIES = listOf(
    "overall" to "Все рынки", "politics" to "Политика", "sports" to "Спорт", "crypto" to "Крипто", "esports" to "Киберспорт",
    "finance" to "Финансы", "economy" to "Экономика", "tech" to "Технологии", "culture" to "Культура", "weather" to "Погода", "mentions" to "Упоминания",
)
private val viewNotes = mapOf(
    "pnl" to "Кто больше всех заработал за выбранный период", "pnl_15d" to "Кто больше всех заработал за последние 15 дней — кто в форме сейчас",
    "roi" to "Больше всего прибыли на каждый вложенный доллар",
    "score" to "Лучшая оценка Nebula: умение, стабильность, копируемость",
    "networth" to "Больше всех денег в открытых ставках сейчас — среди лучших по прибыли за выбранный период",
)
private val periodNotes = mapOf("day" to "за день", "week" to "за неделю", "month" to "за месяц", "all" to "за всё время")
private val sortHints = mapOf(
    "pnl" to "Прибыль — сколько трейдер заработал или потерял за период, по данным рейтинга Polymarket.",
    "roi" to "ROI — прибыль ставок, решённых за период, к деньгам, вложенным в эти ставки. За всё время учитываются и открытые ставки по цене рынка.",
    "pwin" to "Победы — доля решённых ставок, закрытых в плюс. Открытые не считаются.",
    "volume" to "Объём — сумма покупок и продаж за период.", "last" to "Последняя — когда трейдер в последний раз покупал или продавал.",
)

@Composable
fun TradersScreen(api: Api, onSignedOut: () -> Unit, openTrader: (String) -> Unit) =
    TradersScreen(api, onSignedOut, { if (it.startsWith("/traders/")) openTrader(it.substringAfterLast('/')) }, route = "/traders")

@Composable
fun TradersScreen(
    api: Api, onSignedOut: () -> Unit, open: (String) -> Unit, route: String,
    onRouteChange: (String) -> Unit = {}, guest: Boolean = false, onLogin: () -> Unit = onSignedOut,
) {
    var stateRoute by rememberSaveable(api.base) { mutableStateOf(route) }
    val query = remember(stateRoute) { TraderQuery.fromRoute(stateRoute).copy(page = 1) }
    var search by rememberSaveable(api.base) { mutableStateOf(query.search) }
    var board by remember(api.base) { mutableStateOf<TraderBoard?>(null) }
    var error by remember(api.base) { mutableStateOf<String?>(null) }
    var busy by remember(api.base) { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val requests = remember { TraderRequestGate() }
    var editFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var actionRow by remember { mutableStateOf<JSONObject?>(null) }
    val actionSlide = remember { NbPressSlideState() }
    var hover by remember { mutableStateOf<Pair<String, Rect>?>(null) }
    BackHandler(hover != null) { hover = null }
    var compareWallet by rememberSaveable { mutableStateOf<String?>(null) }
    var sorting by rememberSaveable { mutableStateOf(false) }
    val board0 = LocalUndo.current
    val latestQuery by rememberUpdatedState(query)
    // Т6: the next pages come by themselves at the end of the list; page one keeps refreshing on its own
    var extra by remember(api.base, query) { mutableStateOf(emptyList<JSONObject>()) }
    var extraPage by remember(api.base, query) { mutableIntStateOf(1) }
    var moreBusy by remember(api.base, query) { mutableStateOf(false) }
    var moreError by remember(api.base, query) { mutableStateOf<String?>(null) }
    val moreScope = rememberCoroutineScope()

    fun openTrader(wallet: String) { if (wallet.isNotBlank()) open("/traders/${traderEncode(wallet)}") }
    val page = LocalOpenPage.current ?: open
    fun openProfile(wallet: String) { if (wallet.isNotBlank()) page("/traders/${traderEncode(wallet)}") }
    fun copy(wallet: String) {
        if (guest) onLogin() else if (wallet.isNotBlank()) open("/copy-trading/new?leader=${traderEncode(wallet)}")
    }
    fun loadMore() {
        val loaded = board?.takeIf { it.query == query } ?: return
        if (moreBusy || extraPage.toLong() * loaded.size >= loaded.total) return
        val asked = query
        val pageNo = extraPage + 1
        moreBusy = true
        moreError = null
        moreScope.launch {
            try {
                val next = loadTraderBoard(asked.copy(page = pageNo, size = loaded.size), api::obj)
                if (asked == latestQuery) { extra = extra + next.rows; extraPage = pageNo }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: SignedOut) {
                onSignedOut()
            } catch (failure: Exception) {
                if (asked == latestQuery) moreError = failure.message ?: "Ошибка"
            } finally {
                if (asked == latestQuery) moreBusy = false
            }
        }
    }
    fun invalidate(keepResults: Boolean) {
        requests.invalidate()
        error = null
        busy = false
        if (!keepResults) board = null
    }
    fun apply(next: TraderQuery, keepResults: Boolean = false, syncSearch: Boolean = true) {
        val url = next.route()
        if (url == stateRoute) return
        invalidate(keepResults)
        stateRoute = url
        if (syncSearch) search = next.search
        onRouteChange(url)
    }
    LaunchedEffect(route) {
        val incoming = TraderQuery.fromRoute(route).copy(page = 1)
        if (incoming != query) {
            invalidate(false)
            stateRoute = route
            search = incoming.search
        }
    }
    val freshestQuery by rememberUpdatedState(query)
    val latestApply by rememberUpdatedState<(TraderQuery) -> Unit>({ apply(it, keepResults = true, syncSearch = false) })
    LaunchedEffect(search) {
        val phrase = search.trim()
        if (phrase != freshestQuery.search) {
            delay(350)
            latestApply(freshestQuery.copy(search = phrase, page = 1))
        }
    }
    LaunchedEffect(api.base, query, search.trim(), refresh) {
        if (search.trim() != query.search) return@LaunchedEffect
        var first = true
        while (true) {
            val request = requests.next()
            val quiet = board?.query == query && (!first || refresh == 0)
            busy = !quiet
            try {
                val result = loadTraderBoard(query, api::obj)
                if (requests.isCurrent(request)) { board = result; error = null }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: SignedOut) {
                if (requests.isCurrent(request)) onSignedOut()
                return@LaunchedEffect
            } catch (failure: Exception) {
                if (requests.isCurrent(request) && board?.query != query) {
                    board = null
                    error = failure.message ?: "Ошибка"
                }
            } finally {
                if (requests.isCurrent(request)) busy = false
            }
            first = false
            delay(if (board == null && error != null) 15000 else 30000)
        }
    }
    val pulse = rememberLoad(api.base, query.category, onSignedOut = onSignedOut) { fetchTraderPulse(query.category, api::obj) }
    // a pull refreshes the strip in place instead of emptying it first
    LaunchedEffect(refresh) { if (refresh > 0) pulse.refresh() }
    val now by produceState(System.currentTimeMillis() / 1000L) {
        while (true) { delay(15000); value = System.currentTimeMillis() / 1000L }
    }
    val briefCache = remember(api.base) { mutableStateMapOf<String, JSONObject>() }
    MarketCardHost(api, guest, onSignedOut) {
        val shown = board?.query ?: query
        val rows = board?.rows?.let { first -> (first + extra).distinctBy { it.optString("wallet") } }
        val topProfit = ratingTop(rows, shown.sort)
        SiteTourHost(SiteTour.Traders, !pulse.busy && editFilter == null && actionRow == null && compareWallet == null && !sorting) {
            TradersBody(rows, error, busy, { refresh++ }, query.sort, { apply(query.copy(sort = it, direction = "desc", page = 1)) },
                query.period, { apply(query.copy(period = it, page = 1)) }, query.category, { apply(query.copy(category = it, page = 1)) },
                search, { input ->
                    if (input.trim() != search.trim()) { requests.invalidate(); busy = false }
                    search = input
                }, ::openTrader,
                hotStrip = { SiteHotStrip(api, open) },
                controls = { TradersActiveFilters(query, { editFilter = it }, { apply(query.removeFilter(it)) }) },
                pager = { board?.let { TraderBoardMore(rows?.size ?: 0, it.total, moreBusy, moreError, ::loadMore) } },
                pulse = { TraderPulseBody(pulse.data, { kind ->
                    if (kind == "week") apply(query.copy(sort = "pnl", period = "week", direction = "desc", page = 1))
                    else apply(query.copy(sort = kind, direction = "desc", page = 1))
                }, ::openTrader, ::copy, ::openProfile) },
                filterButton = {
                    val count = query.filters.size
                    // Т5: the extra sorts live behind one button next to the filters
                    val sortName = traderSorts.firstOrNull { it.first == query.sort }?.second
                    RatingAction(if (sortName != null && query.sort !in VIEWS.map { it.first }) "$sortName ${if (query.direction == "asc") "↑" else "↓"}" else "Сортировка",
                        selected = sortName != null && query.sort !in VIEWS.map { it.first }) { sorting = true }
                    RatingAction("Фильтры${if (count > 0) " $count" else ""}") { if (board != null) editFilter = "" }
                },
                boardNote = { board?.takeIf { it.complete < it.total }?.let { state ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Ic.Clock, null, Modifier.size(14.dp), Nb.muted)
                        Text("Статистика готова для ${ratingNumber(state.complete.toDouble())} из ${ratingNumber(state.total.toDouble())} трейдеров, остальные досчитываются.",
                            color = Nb.muted, fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
                    }
                } },
                customRow = { row, rank ->
                    val wallet = row.optString("wallet")
                    val watch = marketWatch("trader", wallet, ratingText(row, "name"), ratingText(row, "image"), onLogin)
                    // Т9: the star says what it did and can be taken back
                    val star = {
                        val was = watch.on
                        watch.toggle()
                        if (!guest) board0?.offer(if (was) "Убран из избранного" else "Добавлен в избранное", { watch.toggle() })
                        Unit
                    }
                    TraderRow(row, rank, shown.sort, topProfit, shown.search, watch.on, star, { copy(wallet) }, { hover = null; actionRow = row }, now,
                        pressSlide = actionSlide, onCompare = { compareWallet = wallet },
                        onHover = { anchor ->
                            if (anchor != null) hover = wallet to anchor
                            else if (hover?.first == wallet) hover = null
                        }) { openTrader(wallet) }
                },
            )
        }
        editFilter?.let { field -> TradersFilterSheet(query, board, field, { editFilter = null }) { filters ->
            editFilter = null
            apply(query.copy(filters = filters, page = 1))
        } }
        hover?.let { (wallet, anchor) -> TraderHoverPopup(api, wallet, anchor, briefCache, onSignedOut) }
        actionRow?.let { row ->
            val wallet = row.optString("wallet")
            val watch = marketWatch("trader", wallet, ratingText(row, "name"), ratingText(row, "image"), onLogin)
            TraderActionMenu(actionSlide, api.base, row, watch, now, { actionRow = null },
                { openProfile(wallet) }, { copy(wallet) }, { compareWallet = wallet })
        }
        compareWallet?.let { wallet -> TraderCompareFromRating(api, wallet, onSignedOut) { compareWallet = null } }
        if (sorting) TradersSortSheet(query, { sorting = false }) { key -> sorting = false; apply(query.sorted(key)) }
    }
}

@Composable
internal fun TradersBody(
    rows: List<JSONObject>?, error: String?, busy: Boolean, refresh: () -> Unit,
    view: String, setView: (String) -> Unit, period: String, setPeriod: (String) -> Unit, cat: String, setCat: (String) -> Unit,
    search: String, setSearch: (String) -> Unit, openTrader: (String) -> Unit, controls: @Composable () -> Unit = {}, pager: @Composable () -> Unit = {},
    first: Int = 0, initialPeriodDrag: Float? = null, pulse: (@Composable () -> Unit)? = null,
    filterButton: @Composable () -> Unit = {}, sorts: @Composable () -> Unit = {}, boardNote: @Composable () -> Unit = {},
    hotStrip: (@Composable () -> Unit)? = null,
    customRow: (@Composable (JSONObject, Int) -> Unit)? = null,
) {
    val topProfit = ratingTop(rows, view)
    val list = rememberLazyListState()
    TrackSiteCapsule(list, "Трейдеры Polymarket", firstItemHeight = 103)
    val tour = LocalSiteTour.current
    SideEffect {
        tour?.scrollTo = { id ->
            if (id == "views") {
                val halfViewport = (list.layoutInfo.viewportEndOffset - list.layoutInfo.viewportStartOffset) / 2
                list.animateScrollToItem((if (pulse == null) 2 else 3) + (if (hotStrip == null) 0 else 1), -halfViewport)
            }
        }
    }
    SitePullBox(isRefreshing = busy && rows != null, onRefresh = refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFE0D8EA), Color.Transparent), endY = 440f)),
            state = list, contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 42.dp).withPanelInset(), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            if (hotStrip != null) item("hot") { hotStrip() }
            item("head") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Трейдеры", color = Nb.text, fontFamily = Display, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.5).sp)
                    // Т4: the line under the title follows the view
                    val category = CATEGORIES.firstOrNull { it.first == cat }?.second.orEmpty()
                    val note = viewNotes[view] ?: traderSorts.firstOrNull { it.first == view }?.let { "Сортировка: ${it.second.lowercase()}" } ?: viewNotes.getValue("pnl")
                    Text(note + (if (cat == "overall") "" else " · $category") + ".", color = Nb.text2, fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.sp)
                }
            }
            if (pulse != null) item("pulse") { Box(Modifier.fillMaxWidth().siteTourAnchor("pulse")) { pulse() } }
            item("period") { NbScrubSegment(PERIODS_T, period, setPeriod, initialPeriodDrag, fillWidth = true) }
            item("views") { Box(Modifier.fillMaxWidth().siteTourAnchor("views")) { SiteScrollableSegment(VIEWS, view, setView) } }
            item("search") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RatingSearch(search, setSearch, Modifier.weight(1f))
                    filterButton()
                }
            }
            item("categories") { SiteScrollableSegment(CATEGORIES, cat, setCat) }
            item("filters") { controls() }
            item("board-note") { boardNote() }
            if (rows == null) {
                item("board-state") { if (error != null) RatingError(error, refresh) else Placeholder(320) }
                return@LazyColumn
            }
            if (rows.isEmpty()) item("board-empty") {
                Text("По этим условиям трейдеров нет.", Modifier.padding(14.dp), color = Nb.muted, fontSize = 14.sp)
            }
            // Л1: the first three of the board stand on a podium; the list continues from the fourth.
            // Т3: the podium also stands on the app's own rows
            val podium = first == 0 && search.isBlank() && rows.size >= 3
            if (podium) item("podium") { TradersPodium(rows.take(3), openTrader, view) }
            itemsIndexed(if (podium) rows.drop(3) else rows, key = { index, row -> "rating:${row.optString("wallet")}:$index" }) { i, row ->
                val index = if (podium) i + 3 else i
                if (customRow == null) TraderRow(row, first + index + 1, view, topProfit, search) { openTrader(row.optString("wallet")) }
                else customRow(row, first + index + 1)
            }
            if (rows.isNotEmpty()) item("source-note") {
                val per = periodNotes[period].orEmpty()
                Text("Прибыль и объём — $per, по рейтингу Polymarket; ROI и победы — по ставкам, решённым $per.",
                    color = Nb.muted, fontSize = 11.5.sp, lineHeight = 16.sp, letterSpacing = 0.sp)
            }
            item("pager") { pager() }
        }
    }
}

@Composable
private fun RatingSearch(value: String, change: (String) -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    BasicTextField(value, change, modifier.height(42.dp).clip(shape).background(Nb.well).border(1.dp, Nb.wellLine, shape)
        .semantics { contentDescription = "Поиск трейдера" }, textStyle = LocalTextStyle.current.copy(color = Nb.text, fontSize = 14.sp, letterSpacing = 0.sp),
        singleLine = true, cursorBrush = SolidColor(Nb.brand), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        decorationBox = { field -> Row(Modifier.fillMaxSize().padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Ic.Search, null, Modifier.size(14.dp), Nb.muted)
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) Text("Имя или адрес", color = Nb.muted, fontSize = 14.sp, letterSpacing = 0.sp)
                field()
            }
            if (value.isNotEmpty()) Text("×", Modifier.clickable(role = Role.Button, onClickLabel = "Очистить поиск") { change("") }
                .padding(horizontal = 3.dp), color = Nb.muted, fontSize = 18.sp)
        } })
}

/** Т5: the sorts that are not views — one tap picks, a second tap on the chosen one turns the order around. */
@Composable
private fun TradersSortSheet(query: TraderQuery, close: () -> Unit, select: (String) -> Unit) {
    NbSheet("Сортировка", close) {
        traderSorts.forEach { (key, text) ->
            val selected = key == query.sort
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (selected) Nb.brandSoft else Color.Transparent)
                .clickable(role = Role.Button) { select(key) }.padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(text, color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(sortHints.getValue(key), color = Nb.muted, fontSize = 12.sp, lineHeight = 16.sp)
                }
                if (selected) Text(if (query.direction == "asc") "↑ по возрастанию" else "↓ по убыванию", color = Nb.brand, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold)
            }
        }
        Text("Повторное нажатие на выбранную сортировку меняет порядок.", color = Nb.muted, fontSize = 12.sp)
    }
}

@Composable
private fun TradersActiveFilters(query: TraderQuery, edit: (String) -> Unit, clear: (Set<String>) -> Unit) {
    val chips = query.filterChips()
    if (chips.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        chips.forEach { chip ->
            Row(Modifier.clip(CircleShape).background(Nb.brandSoft).border(1.dp, Nb.line, CircleShape), verticalAlignment = Alignment.CenterVertically) {
                Text(chip.label, Modifier.clickable(role = Role.Button) { edit(chip.edit) }.padding(vertical = 6.dp, horizontal = 8.dp), color = Nb.text2, fontSize = 12.sp)
                Text("✕", Modifier.clickable(role = Role.Button, onClickLabel = "Убрать фильтр") { clear(chip.keys) }.padding(6.dp), color = Nb.muted, fontSize = 12.sp)
            }
        }
        Text("Сбросить всё", Modifier.clickable(role = Role.Button) { clear(chips.flatMap { it.keys }.toSet()) }.padding(6.dp), color = Nb.muted, fontSize = 12.sp)
    }
}

/** Т6: «shown N of M» and the next page loading by itself when this line comes into view. */
@Composable
private fun TraderBoardMore(shown: Int, total: Int, busy: Boolean, error: String?, load: () -> Unit) {
    if (shown == 0) return
    val more = shown < total
    if (more && error == null) LaunchedEffect(shown) { load() }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        if (error != null) NbErrorRow(error, load)
        else if (more) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (busy) Icon(Ic.Clock, null, Modifier.size(13.dp), Nb.muted)
            Text("Загружаем следующих…", color = Nb.muted, fontSize = 12.sp)
        }
        Text("Показано ${ratingNumber(shown.toDouble())} из ${ratingNumber(total.toDouble())}", color = Nb.muted, fontSize = 12.sp, letterSpacing = 0.sp)
        if (total > 0) Box(Modifier.width(120.dp).height(3.dp).clip(CircleShape).background(Nb.line)) {
            Box(Modifier.fillMaxWidth((shown.toFloat() / total).coerceIn(0f, 1f)).fillMaxHeight().background(Nb.brand))
        }
    }
}

@Composable
private fun RatingError(error: String, retry: () -> Unit) {
    NbErrorRow(error, retry)
}

@Composable
private fun TraderActionMenu(slide: NbPressSlideState, base: String, row: JSONObject, watch: Watch, now: Long,
    close: () -> Unit, profile: () -> Unit, copy: () -> Unit, compare: () -> Unit) {
    val context = LocalContext.current
    val name = ratingName(row)
    val pnl = traderValue(row, "pnl") ?: 0.0
    val ready = !row.isNull("stats_at")
    val volume = traderValue(row, "volume")?.takeIf { it != 0.0 }
    val facts = listOfNotNull(
        if (ready) "ROI" to ratingRoi(traderValue(row, "roi")) else null,
        if (ready) "Победы" to (traderValue(row, "pwin")?.let { "${it.roundToInt()}%" } ?: "нет решённых") else null,
        "Объём" to (volume?.let { ratingCompact(it) } ?: "—"),
        if (ready) "Последняя" to (traderValue(row, "last")?.let { ratingAge(it.toLong(), now) } ?: "—") else null,
    )
    val actions = listOf(
        NbPressMenuAction("profile", "Открыть профиль", Ic.Next, profile),
        NbPressMenuAction("star", if (watch.on) "Убрать из избранного" else "В избранное", Ic.Star, watch.toggle),
        NbPressMenuAction("copy", "Копировать сделки", Ic.Grid, copy),
        NbPressMenuAction("share", "Поделиться", Ic.Arrow) {
            val share = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, name)
                .putExtra(Intent.EXTRA_TEXT, base.trimEnd('/') + "/traders/" + traderEncode(row.optString("wallet")))
            context.startActivity(Intent.createChooser(share, null))
        },
        NbPressMenuAction("compare", "Сравнить", Ic.Swap, compare),
    )
    NbPressSlideMenu(slide, name, actions, close) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            RatingAvatar(row, 40.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, color = Nb.text, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                Text(if (abs(pnl) < 1e4) ratingFull(pnl) else ratingCompact(pnl, true), Modifier.peekAmount(),
                    color = Nb.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
        for (pair in facts.chunked(2)) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((label, value) in pair) Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                .background(Color(0x73FFFFFF)).padding(horizontal = 8.dp, vertical = 5.dp)) {
                Text(label, color = Nb.muted, fontSize = 11.5.sp)
                Text(value, color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun TraderCompareFromRating(api: Api, wallet: String, onSignedOut: () -> Unit, close: () -> Unit) {
    val profile = rememberLoad(api.base, wallet, everySec = Int.MAX_VALUE, onSignedOut = onSignedOut) {
        api.obj("/api/trader?wallet=${traderEncode(wallet)}")
    }
    val trader = profile.data
    if (trader == null) NbSheet("Сравнить игроков", close) {
        if (profile.error != null) RatingError(profile.error.orEmpty(), profile::refresh) else Placeholder(120)
    } else TraderCompare(api, trader, onSignedOut, close)
}

internal suspend fun fetchTraderPulse(category: String, load: suspend (String) -> JSONObject): TraderPulse = coroutineScope {
    suspend fun pick(sort: String, period: String): List<JSONObject> = try {
        load("/api/traders?sort=$sort&size=10&category=$category&period=$period").optJSONArray("rows").list()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }
    val week = async { pick("pnl", "week") }
    val best = async { pick("score", "all") }
    val whales = async { pick("networth", "all") }
    TraderPulse(week.await().filter { it.optDouble("pnl", 0.0) > 0 }.take(8),
        best.await().filter { it.optDouble("score", 0.0) > 0 }.take(3),
        whales.await().filter { it.optDouble("networth", 0.0) > 0 }.take(3))
}


/** Л1: the top three — second, first, third — on steps of different height; the winner on a dark hero step. */
@Composable
internal fun TradersPodium(top: List<JSONObject>, openTrader: (String) -> Unit, view: String = "pnl") {
    val order = listOf(1, 0, 2)
    val steps = listOf(112.dp, 84.dp, 64.dp)
    val medals = listOf(Nb.gold, Color(0xFF7D8A9E), Color(0xFFA5603E))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        order.forEach { place ->
            val r = top[place]
            val figure = ratingFigure(r, view)
            val amount = figure.value ?: 0.0
            val first = place == 0
            Column(Modifier.weight(1f).clickable(role = Role.Button) { openTrader(r.optString("wallet")) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    Box(Modifier.clip(CircleShape).border(3.dp, medals[place], CircleShape).padding(3.dp)) { RatingAvatar(r, if (first) 58.dp else 46.dp) }
                    Box(Modifier.size(22.dp).clip(CircleShape).background(medals[place]), contentAlignment = Alignment.Center) {
                        Text("${place + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                Text(ratingName(r), color = Nb.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                NbCard(Modifier.fillMaxWidth().height(steps[place]), hero = first, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        val text = if (view in ratingFigureViews) figure.text else ratingCompact(amount, signed = true)
                        val tone = when {
                            !figure.signed -> if (first) Color.White else Nb.text
                            first -> if (amount < 0) Nb.heroRed else Nb.heroGreen
                            else -> Nb.sign(amount)
                        }
                        Text(text, color = tone, fontFamily = Display, fontSize = if (first) 17.sp else 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        val under = if (view in ratingFigureViews) figure.caption else traderValue(r, "roi")?.let { "ROI " + ratingRoi(it) }
                        under?.let { Text(it, color = if (first) Nb.heroMuted else Nb.muted, fontSize = 11.sp, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}
