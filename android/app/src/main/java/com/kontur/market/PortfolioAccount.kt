package com.kontur.market

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal fun portfolioTotal(accounts: List<JSONObject>) = accounts.sumOf { it.getDouble("total") }

private val panes = listOf("positions" to "Позиции", "orders" to "Открытые заявки", "history" to "История")
private val windows = listOf("1d" to "1Д", "1w" to "7Д", "1m" to "1М", "ytd" to "YTD", "all" to "Всё")

@Composable
internal fun PortfolioScreen(api: Api, signedOut: () -> Unit, open: (String) -> Unit, route: String) {
    val uri = android.net.Uri.parse(route)
    var selected by rememberSaveable(route) { mutableIntStateOf((uri.getQueryParameter("acc") ?: uri.getQueryParameter("id"))?.toIntOrNull() ?: 0) }
    var period by rememberSaveable(route) { mutableStateOf(uri.getQueryParameter("w")?.takeIf { w -> windows.any { it.first == w } } ?: "1w") }
    var section by rememberSaveable(route) { mutableStateOf(uri.getQueryParameter("tab")?.takeIf { t -> panes.any { it.first == t } } ?: "positions") }
    var sub by rememberSaveable(section, route) { mutableStateOf(if (section == "history") "ledger" else "open") }
    var money by remember { mutableStateOf<String?>(null) }
    var position by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val accounts = rememberLoad(api.base, onSignedOut = signedOut) { api.obj("/api/accounts/summary") }
    val all = accounts.data?.optJSONArray("accounts").list()
    val account = all.firstOrNull { it.optInt("id") == selected } ?: all.firstOrNull { it.optString("kind") == "main" }
    val id = account?.optInt("id")
    val history = rememberLoad(id, period, onSignedOut = signedOut) { if (id == null) JSONArray() else api.arr("/api/account/history?id=$id&window=$period") }
    val rows = rememberLoad(id, section, sub, onSignedOut = signedOut) {
        if (id == null) emptyList() else when (section) {
            "orders" -> api.arr("/api/account/orders?id=$id&status=open").list()
            "history" -> api.arr(if (sub == "orders") "/api/account/orders?id=$id&status=done" else "/api/account/activity?id=$id").list()
            else -> api.arr("/api/account/positions?id=$id&status=$sub").list()
        }
    }
    fun refresh() { accounts.refresh(); rows.refresh(); history.refresh() }
    PortfolioAccountBody(all, account, accounts.data?.optInt("autopilot_account_id") ?: -1, accounts.error, accounts::refresh,
        period, { period = it }, history, section, { section = it }, sub, { sub = it }, rows, { selected = it }, { money = it },
        { position = it }, open, error) { o ->
        if (!busy) { busy = true; scope.launch {
            try { api.post("/api/order/cancel", JSONObject().put("id", o.getInt("id"))); error = null; refresh() }
            catch (_: SignedOut) { signedOut() } catch (e: Exception) { error = e.message } finally { busy = false }
        } }
    }
    if (money != null && account != null) MoneySheet(api, account, { money = null }, ::refresh, signedOut, "Деньги счёта", money!!)
    if (position != null && id != null) PositionDetail(api, id, position!!, { position = null }, ::refresh, signedOut, open)
}

@Composable
internal fun PortfolioAccountBody(accounts: List<JSONObject>, account: JSONObject?, pilotId: Int, error: String?, retry: () -> Unit,
    period: String, setPeriod: (String) -> Unit, history: Loaded<JSONArray>, section: String, setSection: (String) -> Unit, sub: String,
    setSub: (String) -> Unit, rows: Loaded<List<JSONObject>>, select: (Int) -> Unit, money: (String) -> Unit,
    inspect: (JSONObject) -> Unit, open: (String) -> Unit, actionError: String?, cancel: (JSONObject) -> Unit) {
    var filter by rememberSaveable(section, sub) { mutableStateOf("") }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item { Eyebrow("NEBULA / Виртуальные средства"); SectionTitle("Портфель")
            Text("Общий капитал всего портфеля и подробности выбранного счёта.", color = Nb.text2)
            Row { TextButton({ open("/copy") }) { Text("Профили копирования") }; TextButton({ open("/autopilot") }) { Text("Автопилот") } }
        }
        if (account == null) { item { if (error != null) ErrorCard(error, retry) else Placeholder(180) }; return@LazyColumn }
        item { NbCard {
            Eyebrow("Все виртуальные счета")
            Text("Счетов: ${accounts.size} · внутренние переводы не прибавляются повторно", color = Nb.muted, fontSize = 12.sp)
            RollingAmount("Капитал сейчас", Fmt.usd(portfolioTotal(accounts)), "Свободные деньги, резерв заявок и стоимость открытых позиций на всех счетах.")
            fun sum(key: String) = accounts.sumOf { it.optDouble(key, 0.0) }
            Row { Figure("Вложено", Fmt.usd(sum("invested")), Modifier.weight(1f)); Figure("Стоимость позиций", Fmt.usd(sum("positions")), Modifier.weight(1f)) }
            Row { Figure("Свободные средства", Fmt.usd(sum("cash")), Modifier.weight(1f)); Figure("Результат", Fmt.signedUsd(sum("profit")), Modifier.weight(1f), Nb.sign(sum("profit"))) }
        } }
        item { NbCard {
            Eyebrow("Выбранный счёт")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(accounts) { a -> FilterChip(a.optInt("id") == account.optInt("id"), { select(a.getInt("id")) },
                    { Text(if (a.optInt("id") == pilotId) "Автопилот" else if (a.optString("kind") == "main") "Собственные ставки" else a.optString("name")) }) }
            }
            Text(account.amount("total"), style = Big, color = Nb.text)
            Row(Modifier.fillMaxWidth()) {
                Figure("Свободно", account.amount("cash"), Modifier.weight(1f))
                Figure("Прибыль", account.amount("profit", Fmt::signedUsd), Modifier.weight(1f))
            }
            if (account.optString("kind") == "main") Row { TextButton({ money("in") }) { Text("Пополнить") }; TextButton({ money("out") }) { Text("Вывести") } }
            else TextButton({ if (account.getInt("id") == pilotId) open("/autopilot") else open("/copy-trading?profile=" + account.getInt("id")) }) {
                Text(if (account.getInt("id") == pilotId) "Управление автопилотом" else "Профиль копирования")
            }
        } }
        item { NbCard {
            SectionTitle("Капитал")
            SiteOptions(windows, period) { setPeriod(it) }
            if (history.data != null) EquityCurve(points(history.data)) else if (history.error == null) Placeholder(110) else ErrorCard(history.error!!, history::refresh)
            Text("Стоимость счёта с учётом денежных переводов.", color = Nb.muted, fontSize = 12.sp)
        } }
        item { SiteOptions(panes, section) { setSection(it) } }
        if (section == "positions") item {
            SiteOptions(listOf("open" to "Активные", "closed" to "Закрытые"), sub) { setSub(it) }
            OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth(), label = { Text("Поиск по рынку") }, singleLine = true)
        } else if (section == "history") item { SiteOptions(listOf("ledger" to "Движение средств", "orders" to "Заявки"), sub) { setSub(it) } }
        if (actionError != null) item { Text(actionError, color = Nb.red) }
        val list = rows.data?.filter { filter.isBlank() || section != "positions" || it.optString("title").contains(filter, ignoreCase = true) }
        if (list == null) item { if (rows.error == null) Placeholder(120) else ErrorCard(rows.error!!, rows::refresh) }
        else if (list.isEmpty()) item { Empty(when (section) { "positions" -> "Позиций нет."; "orders" -> "Открытых заявок нет."; else -> "Операций пока нет." }) }
        else items(list) { row -> when {
            section == "positions" && sub == "open" -> PositionRow(row) { inspect(row) }
            section == "orders" -> OrderRow(row, { cancel(row) }, { row.optString("event_slug").takeIf(String::isNotBlank)?.let { open("/event/$it") } })
            section == "positions" -> NbCard(onClick = { inspect(row) }) { Text(row.optString("title")); Figure("Итог", row.amount("pnl", Fmt::signedUsd)) }
            sub == "orders" -> NbCard { Text(row.optString("title")); Text(row.optString("outcome"), color = Nb.muted); Figure("Цена", row.amount("price", Fmt::cents)) }
            else -> NbCard { Text(Fmt.cleanNames(row.optString("note"))); Figure("Сумма", row.amount("amount", Fmt::signedUsd)); Figure("Остаток", row.amount("balance_after")) }
        } }
    }
}

@Composable
internal fun EquityCurve(data: List<Pair<Long, Double>>) {
    val points = data.filter { it.second.isFinite() }
    if (points.size < 2) { Empty("Истории за этот период пока нет."); return }
    val min = points.minOf { it.second }
    val span = (points.maxOf { it.second } - min).coerceAtLeast(.01)
    val length = (points.last().first - points.first().first).coerceAtLeast(1L)
    Canvas(Modifier.fillMaxWidth().height(110.dp).padding(vertical = 6.dp)) {
        fun point(p: Pair<Long, Double>) = Offset(size.width * ((p.first - points.first().first).toDouble() / length).toFloat(),
            size.height * (1 - (p.second - min) / span).toFloat())
        points.zipWithNext().forEach { (a, b) -> drawLine(Nb.brand, point(a), point(b), 2.dp.toPx()) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PositionDetail(api: Api, id: Int, row: JSONObject, close: () -> Unit, refresh: () -> Unit, signedOut: () -> Unit, open: (String) -> Unit) {
    val shares = row.optDouble("shares", 0.0)
    var fraction by remember { mutableIntStateOf(100) }
    val amount = shares * fraction / 100.0
    val body = JSONObject().put("account", id).put("condition", row.optString("condition")).put("token", row.optString("token"))
        .put("side", "sell").put("type", "market").put("shares", amount)
    val quote = rememberLoad(id, row.optString("token"), fraction, everySec = 5, onSignedOut = signedOut) {
        if (shares <= 0) JSONObject() else api.post("/api/quote", body) as JSONObject
    }
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(close, containerColor = Nb.bg2) {
        Column(Modifier.padding(16.dp), verticalArrangement = rowGap) {
            SectionTitle(row.optString("title"))
            Figure("Итог", row.amount("pnl", Fmt::signedUsd))
            if (shares > 0) {
                SiteSegment(listOf("25%", "50%", "100%"), listOf(25, 50, 100).indexOf(fraction)) { fraction = listOf(25, 50, 100)[it] }
                Figure("Вы получите", quote.data?.amount("receive") ?: "—")
                (error ?: quote.error)?.let { Text(it, color = Nb.red) }
                BrandButton("Продать " + Fmt.shares(amount) + " акц.", enabled = !pending && quote.data != null && quote.error == null) {
                    if (!pending) { pending = true; scope.launch {
                        try { api.post("/api/order", body); refresh(); close() }
                        catch (_: SignedOut) { signedOut() } catch (e: Exception) { error = e.message } finally { pending = false }
                    } }
                }
            }
            TextButton({ close(); open("/event/" + row.optString("event_slug")) }, enabled = row.optString("event_slug").isNotBlank()) { Text("Открыть рынок") }
        }
    }
}
