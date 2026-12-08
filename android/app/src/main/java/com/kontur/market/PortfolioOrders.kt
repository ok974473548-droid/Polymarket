package com.kontur.market

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

private val ledgerNames = mapOf(
    "deposit" to "Пополнение", "withdraw" to "Вывод", "transfer_in" to "Перевод на счёт", "transfer_out" to "Перевод со счёта",
    "trade" to "Сделка", "reserve" to "Резерв заявки", "release" to "Возврат резерва", "redeem" to "Погашение",
)

internal fun LazyListScope.portfolioOrderRows(
    rows: List<JSONObject>?, error: String?, history: Boolean, open: (String) -> Unit, requestCancel: (JSONObject) -> Unit = {},
) {
    // П6: one item per day / per order, so a long list is composed only as far as it is seen
    when {
        rows.isNullOrEmpty() -> item(key = if (history) "orders-history" else "orders-open") {
            PortfolioOrderBody(rows, error, history, open, requestCancel)
        }
        history -> {
            val days = portfolioOrderDays(rows)
            val keys = days.map { "portfolio:orders:" + it.first }
            days.forEachIndexed { index, (day, orders) ->
                item(key = "orders-day:$day") { PortfolioOrderDay(day, orders, index == 0, keys, open) }
            }
        }
        else -> items(rows, key = { "order:" + it.optInt("id") }) { order ->
            PortfolioOpenOrder(order, open) { requestCancel(order) }
        }
    }
}

internal fun portfolioOrderDays(rows: List<JSONObject>): List<Pair<String, List<JSONObject>>> =
    rows.groupBy { pilotDate(it.optLong("created"), "yyyy-MM-dd") }.entries.map { it.key to it.value }

@Composable
internal fun PortfolioOrderBody(
    rows: List<JSONObject>?, error: String?, history: Boolean, open: (String) -> Unit, requestCancel: (JSONObject) -> Unit = {},
) {
    when {
        rows == null -> if (error == null) TableSkeleton() else PilotLoadError(error)
        rows.isEmpty() && history -> Empty("Заявок ещё не было")
        rows.isEmpty() -> NbCard {
            Empty("Открытых заявок нет", "Лимитные заявки, которые ещё не исполнились, появятся здесь.")
            NbSheetButton("Открыть рынки", Modifier.align(Alignment.CenterHorizontally), primary = false) { open("/markets") }
        }
        // Lab 13 «В4а»: history by day — a day row with how many orders and the money moved, opened in place
        history -> {
            val days = portfolioOrderDays(rows)
            val keys = days.map { "portfolio:orders:" + it.first }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                days.forEachIndexed { index, (day, orders) -> key(day) { PortfolioOrderDay(day, orders, index == 0, keys, open) } }
            }
        }
        else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEach { order -> key(order.optInt("id")) { PortfolioOpenOrder(order, open) { requestCancel(order) } } }
        }
    }
}

@Composable
private fun PortfolioOrderDay(day: String, orders: List<JSONObject>, first: Boolean, keys: List<String>, open: (String) -> Unit) {
    var unfolded by rememberListOpen("portfolio:orders:$day", first)
    val moved = orders.sumOf { o ->
        val sum = o.optDouble("filled", 0.0) * o.optDouble("avg", 0.0)
        if (!sum.isFinite()) 0.0 else if (o.optString("side") == "buy") -sum else sum
    }
    NbFoldGroup(pilotDate(orders[0].optLong("created"), "d MMMM"),
        "${orders.size} ${pilotPlural(orders.size, "заявка", "заявки", "заявок")}", unfolded, { unfolded = !unfolded },
        Modifier.pinchFold(keys),
        right = { Text(portfolioSigned(moved), Modifier.peekAmount(), color = Nb.sign(moved), fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold) }) {
        Column(Modifier.padding(bottom = 2.dp)) {
            orders.forEachIndexed { i, order ->
                if (i > 0) {
                    Gap(10)
                    HorizontalDivider(color = Nb.line)
                    Gap(10)
                }
                PortfolioHistoryRow(order, open)
            }
        }
    }
}

/** П8: an open order in one line — what, how many, at what price, how much filled, until when. */
internal fun portfolioOpenOrderLine(order: JSONObject): String {
    val side = if (order.optString("side") == "buy") "Купить" else "Продать"
    val outcome = when (val name = order.optString("outcome")) { "Yes", "yes" -> "Да"; "No", "no" -> "Нет"; else -> name }
    val shares = order.portfolioValue("shares") ?: 0.0
    val filled = order.portfolioValue("filled") ?: 0.0
    val until = order.optLong("expires").takeIf { it > 0 }?.let { "до " + pilotDate(it, "d MMM, HH:mm") } ?: "без срока"
    return "$side «$outcome» · ${portfolioShares(shares)} акц. по ${portfolioPrice(order.portfolioValue("price"))} · " +
        "исполнено ${portfolioShares(filled)} из ${portfolioShares(shares)} · $until"
}

/** П8: swipe left cancels (with «Вернуть»), right or a tap opens the market. */
@Composable
private fun PortfolioOpenOrder(order: JSONObject, open: (String) -> Unit, cancel: () -> Unit) {
    val market = "/event/" + Uri.encode(order.optString("event_slug"))
    val condition = order.optString("condition")
    val route = if (condition.isBlank()) market else "$market?contract=${Uri.encode(condition)}"
    val toMarket = { if (order.optString("event_slug").isNotBlank()) open(route) }
    SwipeRow("Отменить", cancel, "На рынок", toMarket) {
        Row(Modifier.fillMaxWidth().nbTile(RoundedCornerShape(16.dp)).eventLinkPreview(route)
            .clickable(onClickLabel = "На рынок", onClick = toMarket).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
            RemoteImage(order.optString("image"), 32.dp, 8.dp, label = order.optString("title"))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(order.optString("title"), color = Nb.text, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(portfolioOpenOrderLine(order), Modifier.peekAmount(), color = Nb.text2, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
    }
}

/** Ж5: swipe right — to the market, left — copy the sum; a hold opens the same actions plus «Поделиться». */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PortfolioHistoryRow(order: JSONObject, open: (String) -> Unit) {
    val route = marketRoute(order.optString("event_slug"))
    val copy = rememberCopyText()
    val share = rememberShareText()
    var menu by remember { mutableStateOf(false) }
    val text = portfolioOrderText(order)
    val sum = portfolioOrderSum(order)
    val toMarket = { if (order.optString("event_slug").isNotBlank()) open(route) }
    SwipeRow("Скопировать", { copy(sum) }, "На рынок", toMarket) {
        Column(Modifier.fillMaxWidth().background(Nb.card)
            .combinedClickable(onClickLabel = "На рынок", onLongClickLabel = "Действия", onLongClick = { menu = true }, onClick = toMarket)) {
            PortfolioHistoryOrder(order, open)
        }
    }
    if (menu) RowActionsSheet(order.optString("title"), text, listOf(
        RowAction("Открыть рынок", Ic.Next, toMarket),
        RowAction("Скопировать сумму · $sum", Ic.Grid) { copy(sum) },
        RowAction("Поделиться", Ic.Arrow) { share(text) },
    )) { menu = false }
}

internal fun portfolioOrderSum(order: JSONObject): String {
    val sum = order.optDouble("filled", 0.0) * order.optDouble("avg", 0.0)
    return if (sum.isFinite()) Fmt.usd(sum) else "—"
}

/** One line a person can paste: side, shares, price, market. */
internal fun portfolioOrderText(order: JSONObject): String {
    val side = if (order.optString("side") == "buy") "Покупка" else "Продажа"
    val outcome = when (val name = order.optString("outcome")) { "Yes", "yes" -> "Да"; "No", "no" -> "Нет"; else -> name }
    return "$side «$outcome»: ${order.amount("filled", Fmt::shares)} акц. по ${order.amount("avg", { portfolioPrice(it) })} = " +
        portfolioOrderSum(order) + " — " + order.optString("title")
}

@Composable
private fun PortfolioHistoryOrder(order: JSONObject, open: (String) -> Unit) {
    val route = marketRoute(order.optString("event_slug"))
    OrderMarket(order, 24, route) { open(route) }
    Gap(8)
    PortfolioValue("Время", portfolioDate(order.optLong("created")))
    PortfolioCell("Тип") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OrderSide(order)
            val type = if (order.optString("type") == "limit") "лимит" else "рынок"
            Text(type + if (order.optString("source") == "copy") " · копия" else "", color = Nb.muted, fontSize = 11.5.sp)
        }
    }
    PortfolioValue("Акции", order.amount("filled", Fmt::shares))
    PortfolioValue("Ср. цена", order.amount("avg", { portfolioPrice(it) }))
    PortfolioValue("Комиссия", order.amount("fees"))
    PortfolioCell("Статус") {
        val status = order.optString("status")
        val (value, color) = when (status) {
            "filled" -> "Исполнена" to Nb.green
            "cancelled" -> "Отменена" to Nb.muted
            "expired" -> "Истекла" to Nb.muted
            "rejected" -> "Отклонена" to Nb.red
            else -> status to Nb.muted
        }
        Column(horizontalAlignment = Alignment.End) {
            Pill(value, color, color.copy(alpha = .12f))
            val reason = order.optString("reason")
            if (reason.isNotBlank()) Text(reason, color = Nb.muted, fontSize = 11.5.sp, textAlign = TextAlign.End)
        }
    }
}

@Composable
private fun OrderMarket(order: JSONObject, imageSize: Int, route: String, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().eventLinkPreview(route).clickable(enabled = order.optString("event_slug").isNotBlank(), onClick = open),
        verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RemoteImage(order.optString("image"), imageSize.dp, 8.dp, label = order.optString("title"))
        val outcome = when (val name = order.optString("outcome")) { "Yes", "yes" -> "Да"; "No", "no" -> "Нет"; else -> name }
        Text(order.optString("title") + " " + outcome, color = Nb.text2, fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.sp)
    }
}

@Composable
private fun OrderSide(order: JSONObject) {
    val buy = order.optString("side") == "buy"
    val color = if (buy) Nb.green else Nb.red
    NbBadge(if (buy) "Покупка" else "Продажа", if (buy) BadgeTone.SUCCESS else BadgeTone.ERROR)
}

internal val portfolioLedgerFilters = listOf("main" to "Главное", "money" to "Пополнения и выводы", "trade" to "Сделки",
    "redeem" to "Выплаты", "all" to "Все")

/** П10: «Главное» hides the reserve of limit orders and its return; «Все» shows them too. */
internal fun portfolioLedgerShown(rows: List<JSONObject>, filter: String): List<JSONObject> = rows.filter { row ->
    when (row.optString("kind")) {
        "reserve", "release" -> filter == "all"
        "deposit", "withdraw", "transfer_in", "transfer_out" -> filter in setOf("main", "money", "all")
        "trade" -> filter in setOf("main", "trade", "all")
        "redeem" -> filter in setOf("main", "redeem", "all")
        else -> filter in setOf("main", "all")
    }
}

/** П9: one line of the money log, as a person would say it. */
internal fun portfolioLedgerLine(row: JSONObject): String {
    val kind = row.optString("kind")
    return (ledgerNames[kind] ?: kind) + " · " + row.amount("amount", ::portfolioSigned) + " · баланс " + row.amount("balance_after")
}

internal fun LazyListScope.portfolioLedgerRows(rows: List<JSONObject>?, error: String?, filter: String = "main", setFilter: (String) -> Unit = {}) {
    item(key = "ledger-filter") { SiteScrollableSegment(portfolioLedgerFilters, filter, setFilter) }
    val shown = rows?.let { portfolioLedgerShown(it, filter) }
    if (shown.isNullOrEmpty()) item(key = "portfolio-ledger") { PortfolioLedgerState(rows, shown, error) }
    else {
        val days = portfolioLedgerDays(shown)
        val keys = days.map { "portfolio:ledger:" + it.first }
        days.forEachIndexed { index, (day, list) -> item(key = "ledger-day:$day") { PortfolioLedgerDay(day, list, index == 0, keys) } }
    }
}

internal fun portfolioLedgerDays(rows: List<JSONObject>): List<Pair<String, List<JSONObject>>> =
    rows.groupBy { pilotDate(it.optLong("at"), "yyyy-MM-dd") }.entries.map { it.key to it.value }

@Composable
internal fun PortfolioLedgerBody(rows: List<JSONObject>?, error: String?) {
    var filter by remember { mutableStateOf("main") }
    val shown = rows?.let { portfolioLedgerShown(it, filter) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!rows.isNullOrEmpty()) SiteScrollableSegment(portfolioLedgerFilters, filter) { filter = it }
        if (shown.isNullOrEmpty()) PortfolioLedgerState(rows, shown, error)
        else {
            val days = portfolioLedgerDays(shown)
            val keys = days.map { "portfolio:ledger:" + it.first }
            days.forEachIndexed { index, (day, list) -> key(day) { PortfolioLedgerDay(day, list, index == 0, keys) } }
        }
    }
}

@Composable
private fun PortfolioLedgerState(rows: List<JSONObject>?, shown: List<JSONObject>?, error: String?) = when {
    rows == null -> if (error == null) TableSkeleton() else PilotLoadError(error)
    rows.isEmpty() -> Empty("Операций нет")
    else -> Empty("Таких операций нет", "Выберите «Все», чтобы увидеть и резервы заявок.")
}

@Composable
private fun PortfolioLedgerDay(day: String, rows: List<JSONObject>, first: Boolean, keys: List<String>) {
    var unfolded by rememberListOpen("portfolio:ledger:$day", first)
    val moved = rows.sumOf { it.optDouble("amount", 0.0).takeIf(Double::isFinite) ?: 0.0 }
    NbFoldGroup(pilotDate(rows[0].optLong("at"), "d MMMM"),
        "${rows.size} ${pilotPlural(rows.size, "операция", "операции", "операций")}", unfolded, { unfolded = !unfolded },
        Modifier.pinchFold(keys),
        right = { Text(portfolioSigned(moved), Modifier.peekAmount(), color = Nb.sign(moved), fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }) {
        rows.forEachIndexed { i, row ->
            if (i > 0) HorizontalDivider(color = Nb.line)
            val operation = row.optString("kind")
            PortfolioLedgerRow(row, ledgerNames[operation] ?: operation)
        }
    }
}

/** Ж5: a ledger line — swipe left copies the sum, a hold offers copy and share. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PortfolioLedgerRow(row: JSONObject, name: String) {
    val copy = rememberCopyText()
    val share = rememberShareText()
    var menu by remember { mutableStateOf(false) }
    val sum = row.amount("amount", ::portfolioSigned)
    val text = "$name: $sum · ${portfolioDate(row.optLong("at"))}" + row.optString("note").takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
    SwipeRow("Скопировать", { copy(sum) }, "", {}) {
        Row(Modifier.fillMaxWidth().background(Nb.cardTop)
            .combinedClickable(onLongClickLabel = "Действия", onLongClick = { menu = true }, onClick = { menu = true })
            .padding(vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, color = Nb.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                val note = row.optString("note")
                Text(pilotDate(row.optLong("at"), "HH:mm") + if (note.isNotBlank()) " · $note" else "", color = Nb.muted,
                    fontSize = 11.5.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(sum, Modifier.peekAmount(), color = Nb.sign(row.optDouble("amount")), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("баланс " + row.amount("balance_after"), Modifier.peekAmount(), color = Nb.muted, fontSize = 11.5.sp)
            }
        }
    }
    if (menu) RowActionsSheet(name, text, listOf(
        RowAction("Скопировать сумму · $sum", Ic.Grid) { copy(sum) },
        RowAction("Поделиться", Ic.Arrow) { share(text) },
    )) { menu = false }
}

@Composable
private fun PortfolioCell(name: String, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(name, Modifier.weight(.85f), color = Nb.muted, fontSize = 12.sp, lineHeight = 15.sp, letterSpacing = 0.sp)
        Box(Modifier.weight(1.15f), contentAlignment = Alignment.TopEnd) { value() }
    }
}

@Composable
private fun PortfolioValue(name: String, value: String, color: Color = Nb.text, money: Boolean = false) =
    PortfolioCell(name) {
        Text(value, if (money) Modifier.peekAmount() else Modifier, color = color, fontSize = 13.sp, lineHeight = 17.sp,
            textAlign = TextAlign.End, letterSpacing = 0.sp)
    }

@Composable
internal fun PortfolioCancelOrder(api: Api, order: JSONObject, close: () -> Unit, onDone: () -> Unit, signedOut: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val noticeBoard = LocalUndo.current
    val id = order.optInt("id")
    var sending by remember(id) { mutableStateOf(false) }
    var failure by remember(id) { mutableStateOf<String?>(null) }
    PortfolioCancelPrompt(close, sending = sending, failure = failure, canDismiss = { !sending }, confirm = {
        if (!sending) {
            sending = true
            failure = null
            scope.launch {
                var completed = false
                try {
                    api.post("/api/order/cancel", JSONObject().put("id", order.getInt("id")))
                    completed = true
                    noticeBoard.tell(ctx, "Заявка отменена")
                    onDone()
                    close()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: SignedOut) {
                    signedOut()
                } catch (error: Exception) {
                    failure = error.message ?: "Не удалось отменить заявку"
                } finally {
                    if (!completed) sending = false
                }
            }
        }
    })
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun PortfolioCancelPrompt(
    close: () -> Unit,
    confirm: () -> Unit,
    sending: Boolean = false,
    failure: String? = null,
    canDismiss: () -> Boolean = { !sending },
) = NbSheet("Отменить заявку?", close, canDismiss = canDismiss) {
        val dismiss = LocalNbSheetDismiss.current
        Text("Зарезервированные средства вернутся на счёт.", color = Nb.muted, fontSize = 14.sp, lineHeight = 21.sp)
        failure?.let { Text(it, color = Nb.red, fontSize = 13.sp) }
        FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NbSheetButton("Отмена", Modifier.weight(1f), enabled = !sending, primary = false) { dismiss(null) }
            NbSheetButton(if (sending) "Отменяем…" else "Отменить заявку", Modifier.weight(1f), enabled = !sending,
                danger = true, onClick = confirm)
        }
    }

private fun portfolioDate(epoch: Long) = if (epoch > 0) pilotDate(epoch, "dd.MM.yyyy, HH:mm:ss") else "—"
