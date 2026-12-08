package com.kontur.market

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal fun portfolioTotal(accounts: List<JSONObject>) = aggregatePortfolioAccounts(accounts).total

private val portfolioPanes = listOf("positions" to "Позиции", "orders" to "Открытые заявки", "history" to "История")
private val portfolioHistoryKinds = listOf("ledger" to "Движение средств", "orders" to "Заявки")
private val portfolioPeriods = setOf("1d", "1w", "1m", "ytd", "all")
private val portfolioSorts = setOf("value", "pnl", "ret", "cost", "name", "recent")

@Composable
internal fun PortfolioScreen(
    api: Api,
    signedOut: () -> Unit,
    open: (String) -> Unit,
    route: String,
    onHeaderAmount: (String?) -> Unit = {},
    scrollToTopSignal: Int = 0,
) {
    val list = rememberLazyListState()
    var handledScrollToTop by rememberSaveable { mutableIntStateOf(scrollToTopSignal) }
    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal == handledScrollToTop) return@LaunchedEffect
        handledScrollToTop = scrollToTopSignal
        list.animateScrollToItem(0)
    }
    val uri = remember(route) { Uri.parse(route) }
    var selected by rememberSaveable(route) { mutableIntStateOf((uri.getQueryParameter("acc") ?: uri.getQueryParameter("id"))?.toIntOrNull() ?: 0) }
    var period by rememberSaveable(route) { mutableStateOf(uri.getQueryParameter("w")?.takeIf { it in portfolioPeriods } ?: "1w") }
    var section by rememberSaveable(route) { mutableStateOf(uri.getQueryParameter("tab")?.takeIf { key -> portfolioPanes.any { it.first == key } } ?: "positions") }
    var positionStatus by rememberSaveable(route) { mutableStateOf(if (uri.getQueryParameter("status") == "closed") "closed" else "open") }
    var historyKind by rememberSaveable(route) { mutableStateOf(if (uri.getQueryParameter("kind") == "orders") "orders" else "ledger") }
    var query by rememberSaveable(route) { mutableStateOf(uri.getQueryParameter("q").orEmpty()) }
    var sort by rememberSaveable(route) { mutableStateOf(uri.getQueryParameter("sort")?.takeIf { it in portfolioSorts } ?: "value") }
    var money by rememberSaveable { mutableStateOf<AccountMoneyAction?>(null) }
    val sale = rememberSaveable(route, api.base, saver = PortfolioSaleDraft.Saver) { PortfolioSaleDraft() }
    val undo = LocalUndo.current
    val pageScope = rememberCoroutineScope()
    val cancelled = remember { mutableStateListOf<Int>() }
    var cancelError by remember { mutableStateOf<String?>(null) }
    val drafts = rememberSaveable(api.base, saver = AccountMoneyDrafts.Saver) { AccountMoneyDrafts() }
    val accounts = rememberRepo(api, { it.accounts }, onSignedOut = signedOut) { it.raw }
    val all = accounts.data?.optJSONArray("accounts").list()
    val main = all.firstOrNull { it.optString("kind") == "main" }
    val account = main?.let { all.firstOrNull { it.optInt("id") == selected } ?: it }
    val accountError = accounts.error ?: if (accounts.data != null && main == null) "Основной счёт не найден" else null
    val id = account?.optInt("id")?.takeIf { it > 0 }
    val sub = if (section == "history") historyKind else positionStatus
    // 3.17: the account's lists come from the shared stores — an order placed anywhere shows here at once, and the last
    // copy opens without a network
    val historyPath = "/api/account/history?id=$id&window=$period"
    val history = rememberRepo(api, { it.account(historyPath) }, everySec = 60, onSignedOut = signedOut, enabled = id != null,
        key = historyPath) { it as? JSONArray ?: JSONArray() }
    val rowsPath = when (section) {
        "orders" -> "/api/account/orders?id=$id&status=open"
        "history" -> if (sub == "orders") "/api/account/orders?id=$id&status=done" else "/api/account/activity?id=$id"
        else -> "/api/account/positions?id=$id&status=$sub"
    }
    val rows = rememberRepo(api, { it.account(rowsPath) }, onSignedOut = signedOut, enabled = id != null, key = rowsPath) {
        (it as? JSONArray).list()
    }
    // П7: the open positions are fetched for «Где деньги» only when that fold is open and the list below is not already them
    val moreOpen by rememberListOpen(PORTFOLIO_MORE, false)
    val reuse = section == "positions" && positionStatus == "open"
    val allocation = rememberLoad(id, moreOpen && !reuse, onSignedOut = signedOut) {
        if (id == null || !moreOpen || reuse) null else api.arr("/api/account/positions?id=$id&status=open").list()
    }
    fun refresh() {
        accounts.refresh()
        rows.refresh()
        history.refresh()
        allocation.refresh()
    }

    // П8: a swiped-away order disappears at once; the server hears of it when «Вернуть» lapses
    fun cancelOrder(order: JSONObject) {
        val orderId = order.optInt("id").takeIf { it > 0 } ?: return
        cancelled.add(orderId)
        cancelError = null
        undo.offerOrCommit("Заявка отменена", undo = { cancelled.remove(orderId) }) {
            (undo?.scope ?: pageScope).launch {
                try {
                    api.post("/api/order/cancel", JSONObject().put("id", orderId))
                    refresh()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: SignedOut) {
                    signedOut()
                } catch (e: Exception) {
                    cancelled.remove(orderId)
                    cancelError = e.message ?: "Не удалось отменить заявку"
                }
            }
        }
    }
    PortfolioAccountBody(all, account, accounts.data?.optInt("autopilot_account_id") ?: -1, accountError, accounts::refresh,
        period, { period = it }, history, section, { section = it }, sub,
        { if (section == "history") historyKind = it else positionStatus = it }, rows,
        select = { selection ->
            if (selection != selected) {
                selected = selection
                section = "positions"
            }
        },
        money = { money = if (it == "out") AccountMoneyAction.Withdraw else AccountMoneyAction.Deposit },
        inspect = { row -> id?.let { sale.open(it, row) } }, open = open, actionError = cancelError, cancel = ::cancelOrder,
        extras = PortfolioBodyExtras(api, signedOut, query, { query = it }, sort, { sort = it },
            if (reuse) rows.data else allocation.data, onHeaderAmount, cancelled.toSet()),
        list = list, hotStrip = { SiteHotStrip(api, open) }, loadedAt = accounts.loadedAt,
    )
    money?.let { action ->
        AccountMoneyDialog(api, action, accountId = null, drafts = drafts, close = { money = null }, onDone = ::refresh, signedOut = signedOut)
    }
    PortfolioSaleDraftSheet(sale, api, id, accounts.data != null,
        if (section == "positions" && positionStatus == "open") rows.data else emptyList(), ::refresh, signedOut, open)
}

internal data class PortfolioBodyExtras(
    val api: Api? = null,
    val signedOut: () -> Unit = {},
    val query: String? = null,
    val setQuery: (String) -> Unit = {},
    val sort: String? = null,
    val setSort: (String) -> Unit = {},
    val allocation: List<JSONObject>? = null,
    val onHeaderAmount: (String?) -> Unit = {},
    val hiddenOrders: Set<Int> = emptySet(),
)

@Composable
internal fun PortfolioAccountBody(
    accounts: List<JSONObject>,
    account: JSONObject?,
    pilotId: Int,
    error: String?,
    retry: () -> Unit,
    period: String,
    setPeriod: (String) -> Unit,
    history: Loaded<JSONArray>,
    section: String,
    setSection: (String) -> Unit,
    sub: String,
    setSub: (String) -> Unit,
    rows: Loaded<List<JSONObject>>,
    select: (Int) -> Unit,
    money: (String) -> Unit,
    inspect: (JSONObject) -> Unit,
    open: (String) -> Unit,
    actionError: String?,
    cancel: (JSONObject) -> Unit,
    extras: PortfolioBodyExtras = PortfolioBodyExtras(),
    list: LazyListState = rememberLazyListState(),
    hotStrip: (@Composable () -> Unit)? = null,
    loadedAt: Long = 0L,
) {
    val accountId = account?.optInt("id")
    val moreOpen by rememberListOpen(PORTFOLIO_MORE, false)
    var ledgerFilter by rememberSaveable { mutableStateOf("main") }
    var closedShown by rememberSaveable(accountId, sub) { mutableIntStateOf(PORTFOLIO_CLOSED_PAGE) }
    val scope = rememberCoroutineScope()
    fun pick(next: String) {
        setSection(next)
        val at = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "segment" }?.index ?: return
        if (list.firstVisibleItemIndex >= at) scope.launch { list.scrollToItem(at) }
    }
    var previewQuery by rememberSaveable { mutableStateOf("") }
    var previewSort by rememberSaveable { mutableStateOf("value") }
    val positionDrawers = remember(accountId) { PortfolioPositionDrawers() }
    if (section == "positions" && sub == "open") positionDrawers.BackLayers()
    val heading = remember { PageHeadingBounds() }
    val showCapsule = pageCapsuleShown(list, heading, if (hotStrip == null) 0 else 1)
    val onHeader by rememberUpdatedState(extras.onHeaderAmount)
    val capital = account?.portfolioValue("total")?.let { portfolioMoney(it) }
    LaunchedEffect(showCapsule, capital) { onHeader(if (showCapsule) capital else null) }
    DisposableEffect(Unit) { onDispose { onHeader(null) } }
    val pts = history.data?.let(::points)
    val label = account?.let { portfolioAccountLabel(it, pilotId) }.orEmpty()
    val share = rememberPortfolioShare(label, account?.portfolioValue("profit"), account?.portfolioValue("total"))
    val tooltip = remember { NbTooltipState() }
    NbTooltipHost(tooltip, Modifier.fillMaxSize()) {
        FloatingPanelLayout(Modifier.background(Brush.verticalGradient(listOf(Color(0xFFE2DBEC), Nb.bg, Nb.bg), endY = 450f)), panel = {
            if (account != null) PortfolioFloatingActions(account, pilotId, money, open, Modifier.padding(bottom = 7.dp))
        }) {
            @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
            LazyColumn(modifier = Modifier.fillMaxSize().then(heading.viewport), state = list, contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 12.dp).withPanelInset(),
                verticalArrangement = Arrangement.spacedBy(15.dp)) {
                if (hotStrip != null) item(key = "hot") { hotStrip() }
                if (account == null || accountId == null) {
                    item { if (error == null) PortfolioScreenLoading() else PortfolioScreenError(error, retry) }
                    return@LazyColumn
                }
                // Ф2: the total on a dark hero tile, then the accounts as a stack — the chosen one lies on top, whole.
                item { PortfolioNextHeader(open, heading.title) }
                if (error != null) item(key = "stale") { StaleNote(loadedAt, false, retry = retry) }
                item { PortfolioTotalHero(accounts) }
                item { PortfolioStack(accounts, account, pilotId, select) { PortfolioCapitalCard(account, pilotId, pts, money, open, period, setPeriod,
                    pilotTotal = accounts.firstOrNull { it.optInt("id") == pilotId }?.portfolioValue("total")) } }
                // П1: the chart, where the money is and the goal fold away under one row, closed at first
                item(key = "more") {
                    var more by rememberListOpen(PORTFOLIO_MORE, false)
                    NbFoldGroup("График, распределение и цель", "Как менялся капитал, где деньги, к чему идёте", more, { more = !more }) {}
                }
                if (moreOpen) {
                    item(key = "more-chart") { PortfolioCapitalChart(account, label, period, setPeriod, pts, share) }
                    item(key = "more-where") { PortfolioWhere(extras.allocation ?: rows.data.takeIf { section == "positions" && sub == "open" }, account, open) }
                    item(key = "more-goal") { PortfolioGoal(account, extras.api?.base.orEmpty()) }
                }
                // П2: the section switch stays under the header while the list scrolls
                stickyHeader(key = "segment") {
                    Box(Modifier.fillMaxWidth().background(Nb.bg).padding(vertical = 6.dp)) {
                        SiteScrollableSegment(portfolioPanes, section, ::pick)
                    }
                }
                if (actionError != null) item { PortfolioScreenError(actionError, rows::refresh) }
                when (section) {
                    "positions" -> portfolioPositions(rows.data, rows.error, extras.api, extras.signedOut, accountId, account.portfolioValue("total") ?: 0.0,
                        sub, setSub, extras.query ?: previewQuery,
                        if (extras.query == null) ({ previewQuery = it }) else extras.setQuery,
                        extras.sort ?: previewSort, if (extras.sort == null) ({ previewSort = it }) else extras.setSort,
                        open, inspect, positionDrawers, closedShown) { closedShown += PORTFOLIO_CLOSED_PAGE }
                    "orders" -> portfolioOrderRows(rows.data?.filter { it.optInt("id") !in extras.hiddenOrders }, rows.error, history = false, open = open, requestCancel = cancel)
                    "history" -> {
                        item(key = "history-kind") { SiteScrollableSegment(portfolioHistoryKinds, sub, setSub) }
                        if (sub == "orders") portfolioOrderRows(rows.data, rows.error, history = true, open = open)
                        else portfolioLedgerRows(rows.data, rows.error, ledgerFilter) { ledgerFilter = it }
                    }
                }
            }
        }
    }
}

internal const val PORTFOLIO_MORE = "portfolio:more"

/** The existing compact line is also used on an event, independently of the portfolio chart. */
@Composable
internal fun EquityCurve(data: List<Pair<Long, Double>>) {
    val points = data.filter { it.second.isFinite() }
    if (points.size < 2) {
        Empty("Истории за этот период пока нет.")
        return
    }
    val min = points.minOf { it.second }
    val span = (points.maxOf { it.second } - min).coerceAtLeast(.01)
    val length = (points.last().first - points.first().first).coerceAtLeast(1L)
    Canvas(Modifier.fillMaxWidth().height(110.dp).padding(vertical = 6.dp)) {
        fun point(p: Pair<Long, Double>) = Offset(size.width * ((p.first - points.first().first).toDouble() / length).toFloat(),
            size.height * (1 - (p.second - min) / span).toFloat())
        points.zipWithNext().forEach { (a, b) -> drawLine(Nb.brand, point(a), point(b), 2.dp.toPx()) }
    }
}
