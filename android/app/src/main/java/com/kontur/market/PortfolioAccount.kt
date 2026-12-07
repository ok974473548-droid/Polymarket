package com.kontur.market

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.mutableStateOf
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
    var cancel by remember { mutableStateOf<JSONObject?>(null) }
    val drafts = rememberSaveable(api.base, saver = AccountMoneyDrafts.Saver) { AccountMoneyDrafts() }
    val accounts = rememberLoad(api.base, onSignedOut = signedOut) { api.obj("/api/accounts/summary") }
    val all = accounts.data?.optJSONArray("accounts").list()
    val main = all.firstOrNull { it.optString("kind") == "main" }
    val account = main?.let { all.firstOrNull { it.optInt("id") == selected } ?: it }
    val accountError = accounts.error ?: if (accounts.data != null && main == null) "Основной счёт не найден" else null
    val id = account?.optInt("id")?.takeIf { it > 0 }
    val sub = if (section == "history") historyKind else positionStatus
    val history = rememberLoad(id, period, everySec = 60, onSignedOut = signedOut) {
        if (id == null) JSONArray() else api.arr("/api/account/history?id=$id&window=$period")
    }
    val rows = rememberLoad(id, section, sub, onSignedOut = signedOut) {
        if (id == null) emptyList() else when (section) {
            "orders" -> api.arr("/api/account/orders?id=$id&status=open").list()
            "history" -> api.arr(if (sub == "orders") "/api/account/orders?id=$id&status=done" else "/api/account/activity?id=$id").list()
            else -> api.arr("/api/account/positions?id=$id&status=$sub").list()
        }
    }
    val allocation = rememberLoad(id, onSignedOut = signedOut) {
        if (id == null) emptyList() else api.arr("/api/account/positions?id=$id&status=open").list()
    }
    fun refresh() {
        accounts.refresh()
        rows.refresh()
        history.refresh()
        allocation.refresh()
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
        inspect = { row -> id?.let { sale.open(it, row) } }, open = open, actionError = null, cancel = { cancel = it },
        extras = PortfolioBodyExtras(api, signedOut, query, { query = it }, sort, { sort = it }, allocation.data, onHeaderAmount),
        list = list, hotStrip = { SiteHotStrip(api, open) },
    )
    money?.let { action ->
        AccountMoneyDialog(api, action, accountId = null, drafts = drafts, close = { money = null }, onDone = ::refresh, signedOut = signedOut)
    }
    PortfolioSaleDraftSheet(sale, api, id, accounts.data != null,
        if (section == "positions" && positionStatus == "open") rows.data else emptyList(), ::refresh, signedOut)
    cancel?.let { PortfolioCancelOrder(api, it, { cancel = null }, ::refresh, signedOut) }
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
) {
    val accountId = account?.optInt("id")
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
            LazyColumn(modifier = Modifier.fillMaxSize().then(heading.viewport), state = list, contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 12.dp).withPanelInset(),
                verticalArrangement = Arrangement.spacedBy(15.dp)) {
                if (hotStrip != null) item(key = "hot") { hotStrip() }
                if (account == null || accountId == null) {
                    item { if (error == null) PortfolioScreenLoading() else PortfolioScreenError(error, retry) }
                    return@LazyColumn
                }
                // Ф2: the total on a dark hero tile, then the accounts as a stack — the chosen one lies on top, whole.
                item { PortfolioNextHeader(open, heading.title) }
                item { PortfolioTotalHero(accounts) }
                item { PortfolioStack(accounts, account, pilotId, select) { PortfolioCapitalCard(account, pilotId, pts, money, open, period, setPeriod,
                    pilotTotal = accounts.firstOrNull { it.optInt("id") == pilotId }?.portfolioValue("total")) } }
                item { PortfolioCapitalChart(account, label, period, setPeriod, pts, share) }
                item { PortfolioBreakdown(account) }
                item { PortfolioWhere(extras.allocation ?: rows.data.takeIf { section == "positions" && sub == "open" }, account, open) }
                item { PortfolioGoal(account, extras.api?.base.orEmpty()) }
                item { SiteScrollableSegment(portfolioPanes, section, setSection) }
                if (actionError != null) item { PortfolioScreenError(actionError, rows::refresh) }
                when (section) {
                    "positions" -> portfolioPositions(rows.data, rows.error, extras.api, extras.signedOut, accountId, account.portfolioValue("total") ?: 0.0,
                        sub, setSub, extras.query ?: previewQuery,
                        if (extras.query == null) ({ previewQuery = it }) else extras.setQuery,
                        extras.sort ?: previewSort, if (extras.sort == null) ({ previewSort = it }) else extras.setSort,
                        open, inspect, positionDrawers)
                    "orders" -> portfolioOrderRows(rows.data, rows.error, history = false, open = open, requestCancel = cancel)
                    "history" -> {
                        item { SiteScrollableSegment(portfolioHistoryKinds, sub, setSub) }
                        if (sub == "orders") portfolioOrderRows(rows.data, rows.error, history = true, open = open)
                        else portfolioLedgerRows(rows.data, rows.error)
                    }
                }
            }
        }
    }
}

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
