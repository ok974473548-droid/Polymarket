package com.kontur.market

import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.Collator
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

private val portfolioStatuses = listOf("open" to "Активные", "closed" to "Закрытые")
private val portfolioSorts = listOf(
    "value" to "По стоимости", "pnl" to "По прибыли, $", "ret" to "По прибыли, %",
    "cost" to "По вложенному", "name" to "По алфавиту", "recent" to "Недавние",
)
private val portfolioGold = Color(0xFFA17517)
private val portfolioEdge = Color(0x2E7048E0)
private val portfolioPanel = Brush.linearGradient(listOf(Color(0xD1FFFFFF), Color(0xBFFFFFFF)))
private val portfolioLocale = Locale("ru", "RU")

internal class PortfolioPositionDrawers {
    private val expanded = mutableStateListOf<String>()
    val prices = mutableStateMapOf<String, List<Pair<Long, Double>>>()
    @Composable
    fun BackLayers() {
        SiteRevealRows(expanded) { expanded.remove(it) }
    }

    fun isOpen(token: String) = token in expanded
    fun toggle(token: String) {
        if (!expanded.remove(token)) expanded.add(token)
    }
}

internal fun LazyListScope.portfolioPositions(
    rows: List<JSONObject>?,
    error: String?,
    api: Api?,
    signedOut: () -> Unit,
    accountId: Int,
    accountTotal: Double,
    status: String,
    onStatus: (String) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    sort: String,
    onSort: (String) -> Unit,
    open: (String) -> Unit,
    sell: (JSONObject) -> Unit,
    drawers: PortfolioPositionDrawers,
) {
    item("portfolio-positions") {
        PortfolioPositionPane(rows, error, api, signedOut, accountId, accountTotal, status, onStatus,
            query, onQuery, sort, onSort, open, sell, drawers)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PortfolioPositionPane(
    rows: List<JSONObject>?,
    error: String?,
    api: Api?,
    signedOut: () -> Unit,
    accountId: Int,
    accountTotal: Double,
    status: String,
    onStatus: (String) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    sort: String,
    onSort: (String) -> Unit,
    open: (String) -> Unit,
    sell: (JSONObject) -> Unit,
    drawers: PortfolioPositionDrawers,
    now: Long = System.currentTimeMillis() / 1000,
    openedPicker: String? = null,
    initialSwipe: SwipeReveal? = null,
) {
    val search = remember { FocusRequester() }
    val active = status != "closed"
    val filtered = rows?.let { positionsFor(it, query, sort) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(
            modifier = Modifier.zIndex(if (openedPicker != null) 1f else 0f),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PortfolioSearch(query, onQuery, search)
            // 2.6.3: the pickers are as wide as their longest option at the current font size (no «Закрыт‑ые»)
            NbSelect(portfolioStatuses, status, onStatus, Modifier.width(selectWidth(portfolioStatuses, 114.dp)), label = "Статус позиции",
                fieldHeight = 44.dp, initiallyOpen = openedPicker == "status", preferBelow = true)
            if (active) NbSelect(portfolioSorts, sort, onSort, Modifier.width(selectWidth(portfolioSorts, 160.dp)), label = "Сортировка позиций",
                fieldHeight = 44.dp, initiallyOpen = openedPicker == "sort", preferBelow = true)
        }
        when {
            rows == null && error != null -> PortfolioPositionsError(error)
            filtered == null -> TableSkeleton()
            filtered.isEmpty() && !rows.isNullOrEmpty() && query.trim().isNotEmpty() -> PortfolioPositionsEmpty(
                "По запросу ничего не найдено", "Попробуйте другое название рынка или очистите поиск.", "Очистить поиск",
            ) {
                onQuery("")
                search.requestFocus()
            }
            filtered.isEmpty() -> if (active) PortfolioPositionsEmpty(
                "Нет открытых позиций", "Откройте любой рынок и купите исход в тикете.", "Открыть рынки", primary = true,
            ) { open("/markets") } else PortfolioPositionsEmpty("Нет закрытых позиций")
            else -> {
                val shape = RoundedCornerShape(23.dp)
                // Н4: pinch the open positions to fold every event group, spread to open them
                val foldKeys = if (active) positionGroups(filtered).filter { it.size > 1 }.map { "portfolio:event:" + it[0].optString("event_slug") } else emptyList()
                Column(Modifier.fillMaxWidth().pinchFold(foldKeys).then(if (active) Modifier else Modifier.clip(shape).background(portfolioPanel).border(1.dp, Nb.line, shape)),
                    verticalArrangement = Arrangement.spacedBy(if (active) 10.dp else 0.dp)) {
                    if (active) {
                        // Lab 13 «В3а»: several positions in one event become one row that opens in place
                        positionGroups(filtered).forEachIndexed { index, group ->
                            if (group.size == 1) key(accountId, group[0].optString("token")) {
                                PortfolioOpenPosition(group[0], api, signedOut, accountTotal, now, drawers, { sell(group[0]) }, open,
                                    initialSwipe = initialSwipe.takeIf { index == 0 })
                            } else key(accountId, "event:" + group[0].optString("event_slug")) {
                                var unfolded by rememberListOpen("portfolio:event:" + group[0].optString("event_slug"), filtered.size <= 4)
                                val value = group.sumOf { it.optDouble("value", 0.0) }
                                val pnl = group.sumOf { it.optDouble("pnl", 0.0) }
                                // the header is its own row; the positions stay full width under it
                                Column(Modifier.fillMaxWidth().animateContentSize(tween(if (LocalStill.current) 0 else 300)),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    NbFoldGroup(group[0].optString("title"),
                                        "${group.size} ${pilotPlural(group.size, "позиция", "позиции", "позиций")} в событии",
                                        unfolded, { unfolded = !unfolded },
                                        right = {
                                            Column(horizontalAlignment = Alignment.End) {
                                                PortfolioPositionValue(portfolioMoney(value))
                                                PortfolioPositionValue(portfolioMoney(pnl, true), portfolioTone(pnl), small = true)
                                            }
                                        }) {}
                                    if (unfolded) group.forEachIndexed { i, row ->
                                        key(row.optString("token")) {
                                            PortfolioOpenPosition(row, api, signedOut, accountTotal, now, drawers, { sell(row) }, open,
                                                initialSwipe.takeIf { index == 0 && i == 0 })
                                        }
                                    }
                                }
                            }
                        }
                    } else filtered.forEachIndexed { index, row ->
                        if (index > 0) PortfolioPositionDivider()
                        key(accountId, row.optString("token")) { PortfolioClosedPosition(row, open) }
                    }
                }
            }
        }
    }
}

/** Positions of one event kept together, in the order the first of them appears in the sorted list. */
internal fun positionGroups(rows: List<JSONObject>): List<List<JSONObject>> {
    val groups = LinkedHashMap<String, MutableList<JSONObject>>()
    rows.forEach { row -> groups.getOrPut(row.optString("event_slug").ifBlank { "token:" + row.optString("token") }) { mutableListOf() }.add(row) }
    return groups.values.toList()
}

internal fun positionsFor(rows: List<JSONObject>, query: String, sort: String): List<JSONObject> {
    val phrase = query.trim().lowercase(portfolioLocale)
    val matching = rows.filter { p ->
        phrase.isEmpty() || p.optString("title").lowercase(portfolioLocale).contains(phrase) ||
            p.optString("outcome").lowercase(portfolioLocale).contains(phrase)
    }
    if (sort == "name") {
        val collator = Collator.getInstance(portfolioLocale)
        return matching.sortedWith { a, b -> collator.compare(a.optString("title"), b.optString("title")) }
    }
    return matching.sortedByDescending { p ->
        if (sort == "ret") p.optDouble("cost", 0.0).takeIf { it != 0.0 }?.let { p.optDouble("pnl", 0.0) / it } ?: 0.0
        else p.optDouble(if (sort == "recent") "updated" else sort, 0.0)
    }
}

@Composable
private fun PortfolioSearch(query: String, change: (String) -> Unit, focusRequester: FocusRequester) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    BasicTextField(
        query, change, Modifier.widthIn(min = 202.dp).heightIn(min = 46.dp).focusRequester(focusRequester).onFocusChanged { focused = it.hasFocus }
            .clip(shape).background(Nb.well).border(if (focused) 2.dp else 1.dp, if (focused) Nb.brand else Nb.wellLine, shape)
            .semantics { contentDescription = "Поиск по рынку" },
        textStyle = TextStyle(color = Nb.text, fontSize = 16.sp), singleLine = true, cursorBrush = SolidColor(Nb.brand),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        decorationBox = { field ->
            Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Search, null, Modifier.size(15.dp), tint = Nb.muted)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Поиск по рынку", color = Nb.muted, fontSize = 16.sp, maxLines = 1, softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    field()
                }
                if (focused && query.isNotEmpty()) Text("×", Modifier.clickable(role = Role.Button) { change("") }
                    .semantics { contentDescription = "Очистить поиск" }.padding(horizontal = 5.dp), color = Nb.text, fontSize = 19.sp)
            }
        },
    )
}

@Composable
internal fun PortfolioOpenPosition(
    row: JSONObject,
    api: Api?,
    signedOut: () -> Unit,
    accountTotal: Double,
    now: Long,
    drawers: PortfolioPositionDrawers,
    sell: () -> Unit,
    open: (String) -> Unit,
    initialSwipe: SwipeReveal?,
) {
    val token = row.optString("token")
    val route = positionMarket(row, includeCondition = true)
    val expanded = drawers.isOpen(token)
    Column(Modifier.fillMaxWidth().animateContentSize(tween(if (LocalStill.current) 0 else 340, easing = siteEnter))) {
        SwipeRow("Продать", sell, "На рынок", { open(route) }, initialReveal = initialSwipe) {
            // Lab 11 «13б»: a ticket — the question and the stake on the left, a perforation, the payout large on the right
            val dense = SettingsDensity.enabled
            val cost = row.portfolioValue("cost")
            val payout = row.portfolioValue("to_win")
            Column(Modifier.fillMaxWidth().padding(bottom = 3.dp).nbTile(RoundedCornerShape(18.dp))) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    Column(Modifier.weight(1f).padding(if (dense) 10.dp else 13.dp),
                        verticalArrangement = Arrangement.spacedBy(if (dense) 5.dp else 8.dp)) {
                        PortfolioMarketHeading(row, route, { open(route) }, accountTotal, now)
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Column {
                                Text("Поставлено", color = Nb.muted, fontSize = 11.sp)
                                PortfolioPositionValue(portfolioMoney(cost))
                            }
                            Column {
                                Text("Стоит сейчас", color = Nb.muted, fontSize = 11.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                                    PortfolioPositionValue(portfolioMoney(row.portfolioValue("value")))
                                    row.portfolioValue("pnl")?.let { pnl ->
                                        val pct = cost?.takeIf { it != 0.0 }?.let { String.format(Locale.ROOT, "%.1f", pnl / it * 100) + "%" }
                                        if (pct != null) PortfolioPositionValue(pct, portfolioTone(pnl), small = true)
                                    }
                                }
                            }
                        }
                    }
                    TicketPerforation()
                    Column(Modifier.width(128.dp).padding(horizontal = 8.dp, vertical = 13.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("выигрыш", color = Nb.muted, fontSize = 11.sp)
                        Text(if (DisplayPrefs.masked) "••••" else portfolioMoney(payout), Modifier.peekAmount(), color = Nb.text,
                            fontFamily = Display, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        if (payout != null && cost != null) PortfolioPositionValue(portfolioMoney(payout - cost, true),
                            portfolioTone(payout - cost), small = true)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NbSoftKey("Продать", Modifier.weight(1f), small = true, onClick = sell)
                    val down by animateFloatAsState(if (expanded) 90f else -90f, tween(if (LocalStill.current) 0 else 210), label = "position drawer")
                    Box(Modifier.size(48.dp, 39.dp).padding(bottom = 3.dp).nbKeyFace(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { drawers.toggle(token) }
                        .semantics { contentDescription = if (expanded) "Свернуть подробности о позиции" else "Подробнее о позиции" },
                        contentAlignment = Alignment.Center) {
                        Icon(Ic.Back, null, Modifier.size(16.dp).rotate(down), tint = Nb.muted)
                    }
                }
            }
        }
        if (expanded) PortfolioDrawer(row, api, signedOut, drawers, sell) { open(route) }
    }
}

@Composable
private fun PortfolioClosedPosition(row: JSONObject, open: (String) -> Unit) {
    val dense = SettingsDensity.enabled
    Column(Modifier.fillMaxWidth().padding(if (dense) 10.dp else 13.dp),
        verticalArrangement = Arrangement.spacedBy(if (dense) 6.dp else 10.dp)) {
        val route = positionMarket(row, includeCondition = false)
        PortfolioMarketHeading(row, route, { open(route) })
        PortfolioPositionCell("Итог") {
            val paid = row.optDouble("payout", 0.0) > 0
            val redeemed = row.optString("status") == "redeemed"
            val value = if (!redeemed) "Продана" else if (paid) "Выигрыш" else "Проигрыш"
            val color = if (!redeemed) Nb.text2 else if (paid) Nb.green else Nb.red
            Pill(value, color, color.copy(alpha = .15f))
        }
        PortfolioPositionCell("Реализовано") {
            val value = row.portfolioValue("realized")
            PortfolioPositionValue(portfolioMoney(value, true), portfolioTone(value))
        }
        PortfolioPositionCell("Закрыта") { PortfolioPositionValue(portfolioDate(row.optLong("updated")), hideMoney = false) }
    }
}

@Composable
private fun PortfolioMarketHeading(row: JSONObject, route: String, open: () -> Unit, accountTotal: Double? = null, now: Long = 0L) {
    val outcome = portfolioOutcome(row.optString("outcome"))
    Row(Modifier.fillMaxWidth().eventLinkPreview(route).clickable(role = Role.Button, onClick = open),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        if (row.optString("image").isBlank() || LocalStill.current) {
            Box(Modifier.size(if (accountTotal == null) 28.dp else 32.dp).clip(RoundedCornerShape(8.dp))
                .background(Color(0x207048E0)), contentAlignment = Alignment.Center) {
                Icon(Ic.Chart, null, Modifier.size(15.dp), tint = Nb.muted)
            }
        } else RemoteImage(row.optString("image"), if (accountTotal == null) 28.dp else 32.dp, 8.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (accountTotal == null) {
                androidx.compose.material3.Text(
                    androidx.compose.ui.text.buildAnnotatedString {
                        append(row.optString("title") + " ")
                        pushStyle(androidx.compose.ui.text.SpanStyle(color = Nb.muted, fontSize = 11.sp))
                        append(outcome)
                        pop()
                    }, color = Nb.text, fontSize = 13.sp, lineHeight = 19.sp,
                )
            } else {
                Text(row.optString("title"), color = Nb.text, fontSize = 13.sp, lineHeight = 19.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val color = if (outcome == "Нет") Nb.red else Nb.green
                    Pill(outcome, color, color.copy(alpha = .15f))
                    Text(portfolioShares(row.portfolioValue("shares")) + " акц.", color = Nb.muted, fontSize = 11.5.sp)
                    if (accountTotal > 0) PortfolioRiskLight(row, accountTotal, now)
                }
                val avg = row.portfolioValue("avg")
                val price = row.portfolioValue("price")
                if (avg != null && price != null) TeamTooltip("Вход ${portfolioPrice(avg)} → сейчас ${portfolioPrice(price)}") {
                    PortfolioPriceTrack(avg, price)
                }
            }
        }
    }
}

@Composable
private fun PortfolioRiskLight(row: JSONObject, total: Double, now: Long) {
    val share = row.optDouble("value", 0.0) / total
    val lowPrice = row.portfolioValue("price")?.let { it < .15 } == true
    val end = runCatching { Instant.parse(row.optString("end")).epochSecond }.getOrNull()
    val days = end?.let { (it - now) / 86400.0 }
    val risk = when {
        share > .20 || lowPrice -> 2
        share > .08 || (days != null && days > 60) -> 1
        else -> 0
    }
    val why = "${(share * 100).roundToInt()}% счёта" +
        (days?.let { ", до конца ${it.roundToInt().coerceAtLeast(0)} дн." } ?: "") +
        if (lowPrice) ", исход маловероятен" else ""
    TeamTooltip("${listOf("Низкий", "Средний", "Высокий")[risk]} риск: $why") {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(Nb.green, portfolioGold, Nb.red).forEachIndexed { i, color ->
                Box(Modifier.size(7.dp).background(if (i == risk) color else Color(0x191C1726), CircleShape))
            }
        }
    }
}

@Composable
private fun PortfolioPriceTrack(avg: Double, price: Double) {
    val color = if (price >= avg) Nb.green else Nb.red
    Canvas(Modifier.width(220.dp).height(12.dp)) {
        val half = center.y
        drawLine(Color(0x121C1726), Offset(3.dp.toPx(), half), Offset(size.width - 3.dp.toPx(), half), 6.dp.toPx(), StrokeCap.Round)
        val filled = size.width * price.coerceIn(0.0, 1.0).toFloat()
        if (filled > 0f) drawLine(color, Offset(3.dp.toPx(), half), Offset(filled, half), 6.dp.toPx(), StrokeCap.Round)
        val entry = size.width * avg.coerceIn(0.0, 1.0).toFloat()
        drawLine(Nb.text, Offset(entry, 1.dp.toPx()), Offset(entry, size.height - 1.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
private fun PortfolioDrawer(row: JSONObject, api: Api?, signedOut: () -> Unit, drawers: PortfolioPositionDrawers, sell: () -> Unit, market: () -> Unit) {
    val token = row.optString("token")
    LaunchedEffect(api, token) {
        if (api == null || token.isBlank() || token in drawers.prices) return@LaunchedEffect
        try {
            val response = api.get("/api/prices?token=${Uri.encode(token)}&window=1w")
            val values = when (response) {
                is JSONArray -> response
                is JSONObject -> response.optJSONArray("data")
                else -> null
            }
            drawers.prices[token] = points(values)
        } catch (e: CancellationException) {
            throw e
        } catch (_: SignedOut) {
            signedOut()
        } catch (_: Exception) {
            drawers.prices[token] = emptyList()
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, start = 6.dp, end = 6.dp).nbWell(RoundedCornerShape(16.dp))
        .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Цена за неделю", color = Nb.muted, fontSize = 11.sp, lineHeight = 16.sp)
        val values = drawers.prices[token].orEmpty()
        if (values.size >= 2) PortfolioPositionChart(values, row.portfolioValue("avg"))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NbSoftKey("Продать", small = true, onClick = sell)
            NbSoftKey("На рынок", small = true, onClick = market)
        }
        Spacer(Modifier.height(1.dp))
    }
}

@Composable
private fun PortfolioPositionChart(points: List<Pair<Long, Double>>, entry: Double?) {
    val values = points.mapNotNull { it.second.takeIf(Double::isFinite) }
    if (values.size < 2) return
    val lowest = minOf(values.min(), entry ?: 1.0) - .01
    val highest = maxOf(values.max(), entry ?: 0.0) + .01
    val tint = if (values.last() >= (entry ?: values.first())) Nb.green else Nb.red
    Canvas(Modifier.fillMaxWidth().height(64.dp).semantics {
        contentDescription = "Цена за неделю: ${portfolioPrice(values.first())} → ${portfolioPrice(values.last())}"
    }) {
        val pad = 4.dp.toPx()
        fun y(value: Double) = size.height - pad - ((value - lowest) / (highest - lowest)).toFloat() * (size.height - 2 * pad)
        if (entry != null) drawLine(Color(0xFF5F5676), Offset(0f, y(entry)), Offset(size.width, y(entry)), 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
        val curve = Path().apply {
            values.forEachIndexed { index, value ->
                val x = size.width * index / values.lastIndex
                if (index == 0) moveTo(x, y(value)) else lineTo(x, y(value))
            }
        }
        drawPath(curve, tint, style = Stroke(width = 2.dp.toPx()))
    }
}

/** The dashed tear line of a ticket, with the half-circle notches top and bottom. */
@Composable
internal fun TicketPerforation(dark: Boolean = false) {
    Box(Modifier.width(14.dp).fillMaxHeight().drawBehind {
        val x = size.width / 2
        drawLine(if (dark) Nb.heroLine else Nb.tileLine, androidx.compose.ui.geometry.Offset(x, 10.dp.toPx()),
            androidx.compose.ui.geometry.Offset(x, size.height - 10.dp.toPx()), 1.5.dp.toPx(),
            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
        val r = 7.dp.toPx()
        drawCircle(Nb.bg, r, androidx.compose.ui.geometry.Offset(x, 0f))
        drawCircle(Nb.bg, r, androidx.compose.ui.geometry.Offset(x, size.height))
    })
}

@Composable
private fun PortfolioPositionCell(label: String, values: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.weight(.9f), color = Nb.muted, fontSize = 12.sp, lineHeight = 18.sp)
        Column(Modifier.weight(1.1f), horizontalAlignment = Alignment.End, content = values)
    }
}

@Composable
private fun PortfolioPositionValue(text: String, color: Color = Nb.text, small: Boolean = false, hideMoney: Boolean = true) {
    Text(if (hideMoney && DisplayPrefs.masked) "••••" else text,
        if (hideMoney) Modifier.peekAmount() else Modifier, color = color,
        fontSize = if (small) 11.5.sp else 13.5.sp, lineHeight = if (small) 16.sp else 19.sp, textAlign = TextAlign.End,
        maxLines = 1, softWrap = false)
}

@Composable
private fun PortfolioPositionButton(text: String, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    if (primary) {
        NbSheetButton(text, modifier, onClick = onClick)
    } else {
        Box(modifier.heightIn(min = 44.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(Color(0x241C1726), Color(0x0B1C1726))))
            .border(1.dp, portfolioEdge, CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 11.dp),
            contentAlignment = Alignment.Center) {
            Text(text, color = Nb.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PortfolioPositionDivider() = Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))

@Composable
private fun PortfolioPositionsEmpty(title: String, description: String? = null, button: String? = null, primary: Boolean = false, act: () -> Unit = {}) {
    val shape = RoundedCornerShape(23.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(portfolioPanel).border(1.dp, Nb.line, shape).padding(26.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Empty(title, description)
        if (button != null) PortfolioPositionButton(button, primary = primary, onClick = act)
    }
}

@Composable
private fun PortfolioPositionsError(message: String) {
    val shape = RoundedCornerShape(23.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(Nb.red.copy(alpha = .11f)).border(1.dp, Nb.red.copy(alpha = .35f), shape)
        .padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("⚠", color = Nb.red, fontSize = 18.sp)
        Column {
            Text("Не удалось загрузить данные", color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(message, color = Nb.text2, fontSize = 13.sp)
        }
    }
}

@Composable
internal fun PortfolioSale(
    api: Api,
    accountId: Int,
    row: JSONObject,
    close: () -> Unit,
    onDone: () -> Unit,
    signedOut: () -> Unit,
    onSubmissionChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val maxShares = row.portfolioValue("shares") ?: 0.0
    val token = row.optString("token")
    val condition = row.optString("condition")
    var sending by remember { mutableStateOf(false) }
    var shares by rememberSaveable(token, accountId,
        stateSaver = Saver<String, String>(save = { it.takeUnless { sending } }, restore = { it }),
    ) { mutableStateOf(portfolioDecimal(maxShares)) }
    var selected by rememberSaveable(token, accountId,
        stateSaver = Saver<Int?, Int>(save = { it.takeUnless { sending } }, restore = { it }),
    ) { mutableStateOf<Int?>(null) }
    val quantity = validPortfolioSaleShares(shares, maxShares)
    var quoteAttempt by remember(api, token, condition, accountId) { mutableIntStateOf(0) }
    var quote by remember(api, token, condition, accountId, quantity, quoteAttempt) { mutableStateOf<JSONObject?>(null) }
    var quoteError by remember(api, token, condition, accountId, quantity, quoteAttempt) { mutableStateOf<String?>(null) }
    var actionError by remember(token, accountId) { mutableStateOf<String?>(null) }
    LaunchedEffect(api, token, condition, accountId, quantity, quoteAttempt) {
        val value = quantity ?: return@LaunchedEffect
        delay(250)
        try {
            val response = api.post("/api/quote", portfolioSalePayload(accountId, row, value)) as? JSONObject
            quote = response?.takeIf { it.portfolioValue("receive") != null }
                ?: throw ApiError("Сервер вернул неожиданный ответ")
        } catch (e: CancellationException) {
            throw e
        } catch (_: SignedOut) {
            signedOut()
        } catch (e: Exception) {
            quoteError = e.message ?: "Не удалось рассчитать продажу"
        }
    }

    fun send() {
        if (sending) return
        val value = validPortfolioSaleShares(shares, maxShares) ?: return
        if (value != quantity || quote == null) return
        sending = true
        onSubmissionChanged(true)
        actionError = null
        scope.launch {
            var completed = false
            try {
                val result = api.post("/api/order", portfolioSalePayload(accountId, row, value)) as? JSONObject
                completed = true
                Toast.makeText(context, "Продано ${portfolioShares(result?.portfolioValue("filled"))} акц. по ${portfolioPrice(result?.portfolioValue("avg"))}",
                    Toast.LENGTH_SHORT).show()
                onDone()
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                actionError = e.message ?: "Не удалось продать позицию"
            } finally {
                if (!completed && currentCoroutineContext().isActive) {
                    sending = false
                    onSubmissionChanged(false)
                }
            }
        }
    }

    PortfolioSaleSheet(
        row, shares, {
            if (!sending) {
                shares = it
                selected = null
                actionError = null
            }
        }, selected,
        { fraction ->
            if (!sending) {
                shares = portfolioDecimal(saleShares(maxShares, fraction))
                selected = fraction
                actionError = null
            }
        },
        quote, quoteError, actionError, sending, close, ::send,
        ready = quote != null, quoting = quantity != null && quote == null && quoteError == null,
        retryQuote = {
            if (quoteError != null) {
                quoteError = null
                quoteAttempt++
            }
        },
        canDismiss = { !sending },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PortfolioSaleSheet(
    row: JSONObject,
    shares: String,
    editShares: (String) -> Unit,
    selected: Int?,
    fraction: (Int) -> Unit,
    quote: JSONObject?,
    quoteError: String?,
    actionError: String?,
    sending: Boolean,
    close: () -> Unit,
    sell: () -> Unit,
    ready: Boolean = true,
    quoting: Boolean = false,
    retryQuote: (() -> Unit)? = null,
    canDismiss: () -> Boolean = { !sending },
) {
    val max = row.portfolioValue("shares") ?: 0.0
    val canSell = ready && !sending && validPortfolioSaleShares(shares, max) != null
    NbSheet("Продать позицию", close, canDismiss = canDismiss, bodySpacing = 12.dp, footer = {
        SheetActionFooter {
            NbSheetButton("Продать по рынку", Modifier.fillMaxWidth(), enabled = canSell, danger = true, onClick = sell)
        }
    }) {
        // Lab 11 «6а»: the result first — a dark tile with what the sale brings, then the fields
        NbCard(Modifier.fillMaxWidth(), hero = true, contentPadding = PaddingValues(16.dp)) {
            when {
                quote != null -> {
                    Text("Вы получите", color = Nb.heroMuted, fontSize = 12.sp)
                    Text(if (DisplayPrefs.masked) "••••" else portfolioMoney(quote.portfolioValue("receive")),
                        Modifier.peekAmount(), color = Nb.heroGreen, fontFamily = Display, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                        letterSpacing = (-.6).sp)
                    val fees = quote.portfolioValue("fees")
                    val parts = listOfNotNull("ср. цена " + portfolioPrice(quote.portfolioValue("avg")),
                        fees?.takeIf { it != 0.0 }?.let { "комиссия " + portfolioMoney(it) })
                    Text(parts.joinToString(" · "), Modifier.peekAmount(), color = Nb.heroMuted, fontSize = 12.sp)
                }
                quoting -> Text("Рассчитываем продажу…", color = Nb.heroMuted, fontSize = 13.sp)
                else -> Text("Укажите, сколько акций продать", color = Nb.heroMuted, fontSize = 13.sp)
            }
        }
        val heading = androidx.compose.ui.text.buildAnnotatedString {
            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold))
            append(row.optString("title"))
            pop()
            append(" · " + portfolioOutcome(row.optString("outcome")))
        }
        Text(heading, color = Nb.text, fontSize = 14.sp, lineHeight = 20.sp)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            val caption = "Акции (у вас ${portfolioShares(max)})"
            Text(caption, color = Nb.text2, fontSize = 13.sp, lineHeight = 19.sp)
            val shape = RoundedCornerShape(13.dp)
            BasicTextField(shares, editShares, Modifier.fillMaxWidth().heightIn(min = 38.dp).clip(shape)
                .background(Nb.well).border(1.dp, Nb.wellLine, shape).semantics { contentDescription = caption },
                enabled = !sending, singleLine = true, cursorBrush = SolidColor(Nb.brand),
                textStyle = TextStyle(color = Nb.text, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                decorationBox = { field -> Box(Modifier.fillMaxSize().padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) { field() } },
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(25, 50, 75, 100).forEach { part ->
                if (part == selected) NbKey(if (part == 100) "Макс." else "$part%", Modifier.heightIn(min = 44.dp),
                    enabled = !sending, small = true) { fraction(part) }
                else NbSoftKey(if (part == 100) "Макс." else "$part%", Modifier.heightIn(min = 44.dp),
                    enabled = !sending, small = true) { fraction(part) }
            }
        }
        if (quoteError != null) {
            Text(quoteError, color = Nb.red, fontSize = 13.sp)
            if (retryQuote != null) NbSheetButton("Повторить расчёт", primary = false, onClick = retryQuote)
        }
        if (actionError != null) Text(actionError, color = Nb.red, fontSize = 13.sp)
    }
}

internal fun portfolioSalePayload(accountId: Int, row: JSONObject, shares: Double) = JSONObject()
    .put("account", accountId).put("condition", row.optString("condition")).put("token", row.optString("token"))
    .put("side", "sell").put("type", "market").put("shares", shares)

internal fun validPortfolioSaleShares(text: String, max: Double): Double? {
    val amount = text.replace(',', '.').toBigDecimalOrNull()?.stripTrailingZeros() ?: return null
    val available = BigDecimal.valueOf(max)
    return amount.takeIf { it >= BigDecimal("0.01") && it <= available && (it.scale() <= 2 || it.compareTo(available) == 0) }?.toDouble()
}

internal fun saleShares(max: Double, part: Int) = if (part == 100) max else floor(max * part) / 100.0
internal fun portfolioDecimal(value: Double) = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
private fun portfolioOutcome(value: String) = when (value.lowercase(Locale.ROOT)) { "yes" -> "Да"; "no" -> "Нет"; else -> value }
private fun positionMarket(row: JSONObject, includeCondition: Boolean): String {
    val slug = Uri.encode(row.optString("event_slug"))
    val condition = row.optString("condition")
    return "/event/$slug" + if (includeCondition && condition.isNotBlank()) "?contract=${Uri.encode(condition)}" else ""
}
private fun portfolioNumber(value: Double, decimals: Int, fixed: Boolean = true) = NumberFormat.getNumberInstance(portfolioLocale).apply {
    minimumFractionDigits = if (fixed) decimals else 0
    maximumFractionDigits = decimals
    roundingMode = RoundingMode.HALF_UP
}.format(BigDecimal.valueOf(value))
internal fun portfolioShares(shares: Double?): String =
    if (shares == null) "—" else portfolioNumber(shares, if (shares < 100) 2 else 0, fixed = false)
internal fun portfolioPrice(value: Double?): String {
    if (value == null) return "—"
    val mills = (value * 1000).roundToInt()
    if (value > 0 && mills == 0) return "<$0,001"
    val rounded = mills / 1000.0
    val digits = if ((rounded < .04 || rounded > .96) && mills % 10 != 0) 3 else 2
    return "$" + portfolioNumber(rounded, digits)
}
private fun portfolioDate(timestamp: Long): String = if (timestamp == 0L) "—" else
    SimpleDateFormat("dd.MM.yyyy, HH:mm:ss", portfolioLocale).format(Date(timestamp * 1000))

/** Width of a picker that shows its longest option whole at the current font size, never below [min]. */
@Composable
internal fun selectWidth(options: List<Pair<String, String>>, min: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val style = TextStyle(fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
    val widest = with(androidx.compose.ui.platform.LocalDensity.current) {
        options.maxOfOrNull { measurer.measure(it.second, style).size.width.toDp() } ?: 0.dp
    }
    return maxOf(min, widest + 52.dp)
}

