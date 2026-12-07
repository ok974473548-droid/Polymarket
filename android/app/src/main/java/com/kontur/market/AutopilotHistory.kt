@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.kontur.market

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val betFilters = listOf("open" to "Открытые", "closed" to "Закрытые", "" to "Все")
private val copyFilters = listOf("" to "Все", "filled" to "Скопировано", "waiting" to "Ждут цену", "skipped" to "Пропущено", "failed" to "Ошибка")
private val historyGold = Color(0xFFA17517)
private val historyPurple = Color(0x0F7048E0)
private val historyLocale = Locale.forLanguageTag("ru-RU")

@Composable
internal fun PilotBets(
    api: Api,
    signedOut: () -> Unit,
    uri: Uri,
    open: (String) -> Unit,
    settings: JSONObject = JSONObject(),
    openSettings: () -> Unit = { open("/ap/rules") },
) {
    val activityLink = uri.getQueryParameter("view") in setOf("copies", "signals", "activity") || uri.getQueryParameter("tab") == "activity"
    var activity by rememberSaveable(uri.toString()) { mutableStateOf(activityLink) }
    var status by rememberSaveable(uri.toString()) {
        val raw = uri.getQueryParameter("status")
        mutableStateOf(if (activityLink) raw?.takeIf { key -> copyFilters.any { it.first == key } }.orEmpty() else when (raw) {
            "closed" -> "closed"
            "all" -> ""
            else -> "open"
        })
    }
    var reason by rememberSaveable(uri.toString()) { mutableStateOf(uri.getQueryParameter("reason")) }
    var expanded by rememberSaveable(uri.toString()) { mutableStateOf(emptyList<String>()) }
    val exitQuotes = remember { TradeExitQuotes() }
    val quoteScope = rememberCoroutineScope()
    val wallet = uri.getQueryParameter("wallet")
    val st = rememberLoad(activity, status, wallet, onSignedOut = signedOut) {
        if (activity) api.arr("/api/autopilot/events?status=$status").list()
        else api.arr("/api/autopilot/bets?status=$status" + if (wallet == null) "" else "&wallet=${Uri.encode(wallet)}").list()
    }
    // А4: a new copy (the state is read again only then) shows up in the list at once, not after 30 s
    val events = LocalPilotEvents.current
    var seen by remember { mutableIntStateOf(events) }
    LaunchedEffect(events) { if (events != seen) { seen = events; if (st.data != null) st.refresh() } }

    PilotBetsBody(
        st.data, st.error, settings, activity, status, reason, expanded, exitQuotes.previews,
        onView = { copies ->
            if (activity != copies) {
                activity = copies
                status = if (copies) "" else "open"
            }
        },
        onStatus = { status = it },
        onReason = { key -> reason = key; if (key != null) status = "skipped" },
        onExpand = { key -> expanded = if (key in expanded) expanded - key else expanded + key },
        onQuote = { row -> quoteScope.launch { exitQuotes.load(row, signedOut, api::post) } },
        open = open,
        openSettings = openSettings,
    )
}

internal data class SalePreview(val shares: Double = 0.0, val receive: Double? = null, val error: Boolean = false)
private fun JSONObject.number(key: String): Double? = optDouble(key).takeIf { it.isFinite() }
private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)
private fun historyRowKey(index: Int, row: JSONObject, activity: Boolean) = (if (activity) "ev" else "bet") + row.text("id").ifEmpty { "k$index" }
private fun matchesHistoryReason(row: JSONObject, reason: String?, activity: Boolean) =
    !activity || reason == null || row.text("status") == "skipped" && skippedReason(row.text("reason")).label == reason

@Composable
internal fun PilotBetsBody(
    rows: List<JSONObject>?,
    error: String?,
    settings: JSONObject,
    activity: Boolean,
    status: String,
    reason: String?,
    expanded: List<String>,
    quotes: Map<String, SalePreview>,
    onView: (Boolean) -> Unit,
    onStatus: (String) -> Unit,
    onReason: (String?) -> Unit,
    onExpand: (String) -> Unit,
    onQuote: suspend (JSONObject) -> Unit,
    open: (String) -> Unit,
    openSettings: () -> Unit,
    now: Double = System.currentTimeMillis() / 1000.0,
    listState: LazyListState = rememberLazyListState(),
) {
    val visible = remember(rows, activity, reason) {
        if (!activity) rows.orEmpty() else mergeSkipped(rows.orEmpty().filter { matchesHistoryReason(it, reason, activity) })
    }
    val visibleRowIds = remember(visible, activity) { visible.mapIndexed { index, row -> historyRowKey(index, row, activity) }.toSet() }
    SiteRevealRows(expanded.filter { it in visibleRowIds }, onExpand)
    val slip = when {
        settings.text("copy_mode") == "limit" -> "лимитная заявка по цене игрока, ждёт ${settings.text("limit_wait_min")} мин"
        settings.number("copy_slip") != null -> "до ${historyPrice(settings.number("copy_slip"))} и до ${historyNumber(settings.number("copy_slip_pct"))}% цены игрока"
        else -> ""
    }
    val tableShape = RoundedCornerShape(22.dp)
    LazyColumn(state = listState, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp).withPanelInset()) {
        item {
            SiteScrollableSegment(listOf("bets" to "Ставки", "copies" to "Копии сделок"), if (activity) "copies" else "bets") { onView(it == "copies") }
            Gap(12)
            SiteScrollableSegment(if (activity) copyFilters else betFilters, status, onStatus)
            Gap(6)
            HistoryText(if (activity) "Каждая сделка игроков из состава: сколько вложил игрок и сколько мы. Нажмите на строку — подробности."
                else "Нажмите на строку — подробности и продажа.")
            Gap(10)
        }
        when {
            rows == null -> item { if (error == null) TableSkeleton() else HistoryError(error) }
            visible.isEmpty() -> item {
                Box(Modifier.fillMaxWidth().clip(tableShape).background(Brush.linearGradient(listOf(Nb.cardTop, Nb.bg2)))
                    .border(1.dp, Nb.line, tableShape).padding(20.dp)) {
                    Empty(
                        if (activity) "Событий пока нет" else "Ставок пока нет",
                        if (activity) "Здесь появятся сделки игроков из состава." else "Копии появятся, когда игроки из состава сделают новые ставки.",
                    )
                }
            }
            else -> {
                if (activity) item { HistorySignals(rows, reason, onReason) }
                itemsIndexed(visible, key = { index, row -> historyRowKey(index, row, activity) }) { index, row ->
                    val key = historyRowKey(index, row, activity)
                    val isOpen = key in expanded
                    val rowShape = RoundedCornerShape(
                        topStart = if (index == 0 && !activity) 22.dp else 0.dp,
                        topEnd = if (index == 0 && !activity) 22.dp else 0.dp,
                        bottomStart = if (index == visible.lastIndex) 22.dp else 0.dp,
                        bottomEnd = if (index == visible.lastIndex) 22.dp else 0.dp,
                    )
                    Column(Modifier.fillMaxWidth().clip(rowShape).background(Nb.card).animateContentSize(tween(if (LocalStill.current) 0 else 210, easing = siteEnter))) {
                        if (activity) {
                            HistoryCopyRow(row, isOpen, now, { onExpand(key) }, open)
                            if (isOpen) HistoryCopyDetail(row, slip, open, openSettings)
                        } else {
                            HistoryBetRow(row, isOpen, now, { onExpand(key) }, open)
                            if (isOpen) {
                                val quoteKey = tradeExitKey(row)
                                if (row.text("status") == "open") LaunchedEffect(quoteKey) { onQuote(row) }
                                HistoryBetDetail(row, quotes[quoteKey], open)
                            }
                        }
                        if (index != visible.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
                    }
                }
            }
        }
        item { Gap(24) }
    }
}

@Composable
private fun HistoryBetRow(r: JSONObject, expanded: Boolean, now: Double, toggle: () -> Unit, open: (String) -> Unit) {
    val isOpen = r.text("status") == "open"
    val result = r.number("result")
    val cost = r.number("cost")
    val proceeds = r.number("proceeds") ?: 0.0
    val bought = r.number("bought") ?: 0.0
    val exit = if (isOpen) r.number("price") else (proceeds / bought).takeIf { bought != 0.0 }
    val pnl = r.number("pnl") ?: 0.0
    Column(Modifier.fillMaxWidth().background(if (expanded) historyPurple else Color.Transparent).clickable(onClick = toggle).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HistoryPlayer(r.text("wallet"), r.text("player"), Modifier.weight(1f), open)
            HistoryText("${historyPrice(r.number("entry"))} → ${historyPrice(exit)}", 12, Nb.text2)
            HistoryToggle(expanded, toggle)
        }
        HistoryMarket(r, true, if (isOpen) "${historyShares(r.number("shares"))} акц." else "закрыта ${historyTime(r.number("closed"), now)}", open)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HistoryMoneyCell("Вложено", historyMoney(cost), if (isOpen && proceeds > 1e-6) "продано на ${historyMoney(proceeds)}" else "", modifier = Modifier.weight(1f))
            HistoryMoneyCell(if (isOpen) "Стоимость" else "Получено", historyMoney(if (isOpen) r.number("value") else r.number("proceeds")),
                result?.let { historyResult(it, cost) }.orEmpty(), historyTone(result), Modifier.weight(1.3f))
            if (isOpen) HistoryMoneyCell("Выплата при выигрыше", historyMoney(r.number("shares")), modifier = Modifier.weight(1f))
            else Column(Modifier.weight(1f)) {
                HistoryText("Итог", 11)
                val resolved = r.optBoolean("resolved") || r.optInt("resolved") == 1
                val won = if (resolved) pnl > 0 else pnl >= 0
                HistoryBadge(if (!resolved) "Продана" else if (won) "Выигрыш" else "Проигрыш", if (won) Nb.green else Nb.red)
            }
        }
    }
}

@Composable
private fun HistoryCopyRow(r: JSONObject, expanded: Boolean, now: Double, toggle: () -> Unit, open: (String) -> Unit, trader: Boolean = false) {
    val status = r.text("status")
    val buy = r.text("side") == "buy"
    val leadSize = r.number("leader_size")
    val leadPrice = r.number("leader_price")
    val amount = r.number("amount").takeIf { status == "filled" }
    val trade = historyVerb(buy, r.text("outcome"))
    val group = r.optInt("group_n", 1)
    val badge = when (status) {
        "filled" -> (if (trader) "Исполнено" else "Скопировано") to Nb.green
        "waiting" -> "Ждёт цену" to historyGold
        else -> (copyReason(r).label + if (group > 1) " ×$group" else "") to if (status == "failed") Nb.red else Nb.muted
    }
    Column(Modifier.fillMaxWidth().background(if (expanded) historyPurple else Color.Transparent).clickable(onClick = toggle).padding(horizontal = 14.dp, vertical = if (SettingsDensity.enabled) 7.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HistoryPlayer(r.text("leader"), "", Modifier.weight(1f), open)
            HistoryText(historyTime(r.number("at"), now), 12)
            HistoryBadge(badge.first, badge.second, dot = true, blink = status == "waiting")
        }
        HistoryMarket(r, false, trade, open)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HistoryMoneyCell(if (trader) "У трейдера" else "У игрока", historyMoney(if (leadSize != null && leadPrice != null) leadSize * leadPrice else null),
                if (leadSize == null || leadPrice == null) "" else if (buy) "к выигрышу ${historyMoney(leadSize)}" else "получено", modifier = Modifier.weight(1f))
            HistoryMoneyCell("У нас", historyMoney(amount), if (amount == null) "" else if (buy) "к выигрышу ${historyMoney(r.number("shares"))}" else "получено", modifier = Modifier.weight(1f), bold = true)
            HistoryToggle(expanded, toggle)
        }
    }
}

@Composable
private fun HistoryPlayer(wallet: String, name: String, modifier: Modifier, open: (String) -> Unit, picture: String = "", size: Int = 22) {
    val hues = listOf(210f, 150f, 280f, 20f, 330f, 190f, 45f, 100f)
    val hash = wallet.drop(2).take(4).toIntOrNull(16) ?: 0
    val hue = hues[hash % hues.size]
    Row(modifier.traderLinkPreview(wallet).clickable(enabled = wallet.isNotEmpty(), role = Role.Button) { open("/traders/${Uri.encode(wallet)}") }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (picture.isEmpty()) Box(Modifier.size(size.dp).clip(CircleShape).background(Brush.linearGradient(listOf(
            Color.hsl(hue, .7f, .55f), Color.hsl((hue + 60) % 360, .75f, .45f),
        ))))
        else RemoteImage(picture, size.dp, (size / 2).dp)
        Text(Fmt.nameOf(name.takeUnless { it.matches(Regex("^0x[0-9a-fA-F]{40}.*")) }, wallet),
            color = Nb.text, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun HistoryMarket(r: JSONObject, bet: Boolean, description: String, open: (String) -> Unit) {
    val route = r.historyMarketRoute(bet)
    val outcome = r.text("outcome")
    Row(Modifier.fillMaxWidth().eventLinkPreview(route).clickable(enabled = route != null, role = Role.Button) { route?.let(open) },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val imageSize = if (bet) 32.dp else 28.dp
        val picture = r.text("image")
        if (picture.isEmpty()) Box(Modifier.size(imageSize).clip(RoundedCornerShape(7.dp)).background(Nb.text2.copy(alpha = .10f)), contentAlignment = Alignment.Center) {
            Icon(Ic.Chart, null, Modifier.size(imageSize / 2), tint = Nb.muted)
        } else RemoteImage(picture, imageSize, 7.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SiteEllipsisText(r.text("title").ifEmpty { "Рынок" }, color = if (bet && r.text("status") != "open") Nb.text2 else Nb.text, fontSize = 13.sp,
                lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 2)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (bet) {
                    HistoryBadge(historyOutcome(outcome).ifEmpty { "—" }, if (outcome.equals("no", true)) Nb.red else Nb.green)
                    HistoryText(description, 12)
                } else HistoryBadge(description, if (r.text("side") == "buy") Nb.green else Nb.red)
            }
        }
        if (bet && r.text("status") != "open" && (r.optBoolean("resolved") || r.optInt("resolved") == 1)) {
            val won = (r.number("pnl") ?: 0.0) > 0.0
            val color = if (won) Nb.green else Nb.red
            Text(if (won) "ВЫИГРАЛА" else "ПРОИГРАЛА", Modifier.rotate(-8f)
                .border(2.dp, color, RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 1.dp),
                color = color, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = .6.sp)
        }
    }
}

@Composable
private fun HistoryToggle(expanded: Boolean, toggle: () -> Unit) {
    val angle by animateFloatAsState(if (expanded) 90f else -90f, tween(if (LocalStill.current) 0 else 210, easing = siteEnter), label = "transaction details")
    val shape = RoundedCornerShape(9.dp)
    Box(Modifier.size(30.dp).clip(shape).border(1.dp, if (expanded) Nb.brand.copy(alpha = .35f) else Nb.line, shape)
        .clickable(onClickLabel = "Подробности", role = Role.Button, onClick = toggle), contentAlignment = Alignment.Center) {
        Icon(Ic.Back, "Подробности", Modifier.size(16.dp).rotate(angle), tint = if (expanded) Nb.text else Nb.muted)
    }
}

@Composable
private fun HistoryMoneyCell(label: String, value: String, note: String = "", noteColor: Color = Nb.muted, modifier: Modifier = Modifier, bold: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        HistoryText(label, 11)
        Text(maskedMoneyFigure(value), Modifier.peekMoneyFigure(value), color = Nb.text, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        if (note.isNotEmpty()) Box(Modifier.peekMoneyFigure(note)) { HistoryText(maskedMoneyFigure(note), 12, noteColor) }
    }
}

@Composable
private fun HistoryBadge(label: String, color: Color, dot: Boolean = false, blink: Boolean = false) {
    val opacity = if (blink && !LocalStill.current) {
        val transition = rememberInfiniteTransition(label = "waiting for price")
        val current by transition.animateFloat(1f, .35f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "waiting dot")
        current
    } else 1f
    Row(Modifier.clip(CircleShape).background(color.copy(alpha = .12f)).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (dot) Box(Modifier.size(6.dp).clip(CircleShape).background(color.copy(alpha = opacity)))
        Text(label, color = color, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun HistoryText(text: String, size: Int = 12, color: Color = Nb.muted) {
    Text(text, color = color, fontSize = size.sp, lineHeight = (size * 1.4).sp)
}

@Composable
private fun HistoryBetDetail(r: JSONObject, sale: SalePreview?, open: (String) -> Unit) {
    val cost = r.number("cost")
    val isOpen = r.text("status") == "open"
    val bought = r.number("bought") ?: 0.0
    val shares = r.number("shares") ?: 0.0
    val sold = (bought - shares).coerceAtLeast(0.0)
    val proceeds = r.number("proceeds") ?: 0.0
    val result = r.number("result")
    val pnl = r.number("pnl")
    HistoryDetail {
        HistoryDetailTitle("Покупка")
        HistoryLine("Куплено акций", historyShares(r.number("bought")))
        HistoryLine("Средняя цена с комиссией", historyPrice(r.number("entry")))
        HistoryLine("Вложено", historyMoney(cost))
        HistoryLine("Открыта", historyDateTime(r.number("opened")), divider = false)
        Gap(10)
        if (isOpen) {
            val saleText = when {
                sale == null -> "считаю…"
                sale.error -> "не удалось получить стакан"
                sale.shares == 0.0 -> "сейчас нет покупателей"
                else -> historyMoney(sale.receive)
            }
            val saleNote = tradeExitNote(sale, shares, r.number("value"))
            HistoryDetailTitle("Сейчас")
            HistoryLine("Акций", historyShares(r.number("shares")), if (sold > 1e-6) "продано ${historyShares(sold)}" else "")
            HistoryLine("Цена рынка (середина)", historyPrice(r.number("price")))
            HistoryLine("Стоимость по рынку", historyMoney(r.number("value")))
            HistoryLine("Если продать сейчас", saleText, saleNote)
            if (proceeds > 1e-6) HistoryLine("Уже получено от продаж", historyMoney(proceeds))
            HistoryLine("Результат", result?.let { historyResult(it, cost) } ?: "—", color = historyTone(result), divider = false)
            // А2: «подробности и продажа» — the sale sheet of the portfolio, on the autopilot's account
            val sell = LocalPilotSell.current
            if (sell != null && pilotSaleRow(r) != null) {
                Gap(10)
                HistoryButton("Продать", Ic.Arrow, primary = true) { sell(r) }
            }
            Gap(12)
            HistoryDetailTitle("Как считается результат")
            HistoryText("Стоимость по рынку${if (proceeds > 1e-6) " + уже полученное от продаж" else ""} − вложенное. " +
                "Стоимость — акции × середина между лучшими ценами покупки и продажи; обновляется каждые 15 секунд. " +
                "Продажа прямо сейчас принесёт чуть меньше: по ценам покупателей и за вычетом комиссии — эта сумма в строке «Если продать сейчас». " +
                "Когда рынок разрешится, ставка закроется по итогу (\$1 или \$0 за акцию) в течение 10 минут.", 13, Nb.text2)
        } else {
            val resolved = r.optBoolean("resolved") || r.optInt("resolved") == 1
            val closed = r.number("closed")
            HistoryDetailTitle("Закрытие")
            HistoryLine("Как закрыта", if (resolved) "рынок разрешился" else "продана")
            HistoryLine("Получено", historyMoney(r.number("proceeds")), if (resolved) "выплата по итогу рынка" else "продажа")
            HistoryLine("Результат", pnl?.let { historyResult(it, cost) } ?: "—", color = historyTone(pnl))
            HistoryLine("Закрыта", historyDateTime(closed), divider = closed != null)
            if (closed != null) HistoryLine("Держали", historyDuration(closed - (r.number("opened") ?: closed)), divider = false)
        }
        HistoryLinks(r.historyMarketRoute(true), r.text("wallet"), false, "", open)
    }
}

@Composable
private fun HistoryCopyDetail(
    r: JSONObject,
    slip: String,
    open: (String) -> Unit,
    openSettings: (() -> Unit)?,
    trader: Boolean = false,
) {
    val buy = r.text("side") == "buy"
    val trade = historyVerb(buy, r.text("outcome"))
    val leadPrice = r.number("leader_price")
    val leadSize = r.number("leader_size")
    val leadSum = if (leadSize != null && leadPrice != null) leadSize * leadPrice else null
    val leaderTime = r.number("leader_ts")
    val amount = r.number("amount")
    val shares = r.number("shares")
    val price = r.number("price")
    val status = r.text("status")
    val copied = status == "filled"
    val checks = copyActivityChecks(r.opt("checks"))
    val diff = if (copied && leadPrice != null && leadPrice != 0.0 && price != null) price - leadPrice else null
    HistoryDetail {
        HistoryDetailTitle(if (trader) "Сделка трейдера" else "Сделка игрока")
        HistoryLine("Действие", trade)
        HistoryLine("Акций", historyShares(leadSize))
        HistoryLine("Цена", historyPrice(leadPrice))
        HistoryLine(if (buy) "Вложил" else "Получил", historyMoney(leadSum), divider = buy && leadSize != null || leaderTime != null)
        if (buy && leadSize != null) HistoryLine("Выплата при выигрыше", historyMoney(leadSize), divider = leaderTime != null)
        if (leaderTime != null) HistoryLine("Время", historyDateTime(leaderTime), divider = false)
        Gap(10)
        HistoryDetailTitle("Наша копия")
        if (copied) {
            HistoryLine("Акций", historyShares(shares))
            HistoryLine("Средняя цена", historyPrice(price))
            HistoryLine("Сумма по цене", historyMoney((shares ?: 0.0) * (price ?: 0.0)))
            HistoryLine("Комиссия", historyMoney(r.number("fee")))
            HistoryLine(if (buy) "Всего вложили" else "Получили на счёт", historyMoney(amount), divider = buy)
            if (buy) HistoryLine("Выплата при выигрыше", historyMoney(shares), divider = false)
        } else {
            HistoryLine("Копия", if (status == "failed") "не получилась" else "не делалась", divider = amount != null || shares != null)
            if (amount != null) HistoryLine("Собирались вложить", historyMoney(amount), divider = false)
            else if (shares != null) HistoryLine("Собирались продать", "${historyShares(shares)} акций", divider = false)
        }
        if (checks.isNotEmpty()) {
            Gap(10)
            HistoryDetailTitle(if (status in setOf("filled", "waiting")) "Почему скопировано" else "Какие правила проверены")
            checks.forEachIndexed { index, check ->
                HistoryLine((if (check.passed) "✓ " else "! ") + check.label, check.value, color = if (check.passed) Nb.green else Nb.red,
                    divider = index < checks.lastIndex)
            }
        }
        if (diff != null || leaderTime != null) {
            Gap(10)
            HistoryDetailTitle("Цена и скорость")
            if (diff != null && leadPrice != null) {
                val color = if (abs(diff) <= .0005) Nb.text else if (buy == (diff > 0)) Nb.red else Nb.green
                val comparison = if (abs(diff) <= .0005) if (trader) "та же, что у трейдера" else "та же, что у игрока" else
                    "${if (diff > 0) "дороже" else "дешевле"} на ${historyPrice(abs(diff))} за акцию (${historyPctOf(diff, leadPrice)})"
                HistoryLine("Наша цена", comparison, color = color, divider = slip.isNotEmpty() || leaderTime != null)
                if (slip.isNotEmpty()) HistoryLine("Допуск по цене", slip, divider = leaderTime != null)
            }
            if (leaderTime != null) {
                val delay = ((r.number("at") ?: leaderTime) - leaderTime).coerceAtLeast(0.0)
                HistoryLine("Задержка копии", if (delay < 10) "${historyFixed(delay, 1)} с" else if (delay < 120) "${delay.roundToInt()} с" else "${(delay / 60).roundToInt()} мин")
                HistoryLine("Источник", if (r.text("source") == "stream") "живой поток сделок" else "запасной опрос Data API", divider = false)
            }
        }
        if (!copied) {
            Gap(10)
            HistoryDetailTitle(if (status == "failed") "Что пошло не так" else "Почему пропущено")
            val reason = r.text("reason")
            val limit = Regex("^До разрешения (\\d+) дн\\., лимит (\\d+)").find(reason)
            HistoryText(if (limit != null) "Рынок разрешится через ${limit.groupValues[1]} дн., а в настройках лимит — ${limit.groupValues[2]} дн."
                else reason.ifEmpty { "Причина не записана" }.removeSuffix(".") + ".", 13, Nb.text2)
            if (copyReason(r).setting && openSettings != null) {
                Gap(8)
                HistoryButton(if (trader) "Изменить настройки копии" else "Изменить в настройках", Ic.Sliders, action = openSettings)
            }
        }
        HistoryLinks(r.historyMarketRoute(false), r.text("leader"), true, r.text("leader_tx"), open, trader)
    }
}

@Composable
internal fun TraderCopyActivityRow(row: JSONObject, expanded: Boolean, toggle: () -> Unit, open: (String) -> Unit) {
    val edit = row.optInt("copy_trade_id").takeIf { it > 0 }
    Column(Modifier.fillMaxWidth().animateContentSize(tween(if (LocalStill.current) 0 else 260))) {
        HistoryCopyRow(row, expanded, System.currentTimeMillis() / 1000.0, toggle, open, trader = true)
        if (expanded) HistoryCopyDetail(row, "", open, edit?.let { { open("/copy-trading/new?edit=$it") } }, trader = true)
    }
}

@Composable
private fun HistoryDetail(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.fillMaxWidth().background(historyPurple).padding(start = 10.dp, end = 10.dp, bottom = 12.dp)) {
        Column(Modifier.fillMaxWidth().clip(shape).background(Nb.bg.copy(alpha = .45f)).border(1.dp, Nb.line, shape).padding(horizontal = 14.dp, vertical = 12.dp)) { content() }
    }
}

@Composable
private fun HistoryDetailTitle(text: String) {
    Text(text.uppercase(historyLocale), color = Nb.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .45.sp)
    Gap(4)
}

@Composable
private fun HistoryLine(label: String, value: String, note: String = "", color: Color = Nb.text, divider: Boolean = true) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) { HistoryText(label, 13, Nb.text2) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            Text(maskedMoneyFigure(value), Modifier.peekMoneyFigure(value), color = color, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
            if (note.isNotEmpty()) Text(maskedMoneyFigure(note), Modifier.peekMoneyFigure(note), color = Nb.muted, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.End)
        }
    }
    if (divider) Box(Modifier.fillMaxWidth().height(1.dp).drawBehind {
        drawLine(Nb.line, Offset(0f, center.y), Offset(size.width, center.y), strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())))
    })
}

@Composable
private fun HistoryLinks(market: String?, wallet: String, copy: Boolean, transaction: String, open: (String) -> Unit, trader: Boolean = false) {
    val context = LocalContext.current
    val page = LocalOpenPage.current ?: open
    Gap(10)
    Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
        if (market != null) HistoryLink("Рынок", Ic.Chart, Modifier.eventLinkPreview(market)) { open(market) }
        if (wallet.isNotEmpty()) HistoryLink(if (trader) "Профиль трейдера" else "Профиль игрока", Ic.People, Modifier.traderLinkPreview(wallet)) { page("/traders/${Uri.encode(wallet)}") }
        if (copy && transaction.isNotEmpty()) HistoryLink("Сделка в блокчейне", Ic.Next) {
            val uri = Uri.parse("https://polygonscan.com/tx/${Uri.encode(transaction)}")
            try { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (_: android.content.ActivityNotFoundException) {
                Toast.makeText(context, "Не удалось открыть сделку в блокчейне", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

@Composable
private fun HistoryLink(label: String, icon: ImageVector? = null, modifier: Modifier = Modifier, action: () -> Unit) {
    Row(modifier.clickable(role = Role.Button, onClick = action).padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(14.dp), tint = Nb.brand3)
        HistoryText(label, 13, Nb.brand3)
    }
}

@Composable
private fun HistoryButton(label: String, icon: ImageVector? = null, enabled: Boolean = true, primary: Boolean = false, action: () -> Unit) {
    val shape = CircleShape
    Row(Modifier.clip(shape).background(if (primary) Nb.grad else Brush.linearGradient(listOf(Nb.bg2, Nb.bg2)))
        .border(1.dp, Nb.line, shape).heightIn(min = 44.dp).clickable(enabled = enabled, role = Role.Button, onClick = action).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        val color = if (!enabled) Nb.muted else if (primary) Nb.bg else Nb.text
        if (icon != null) Icon(icon, null, Modifier.size(14.dp), tint = color)
        Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun HistoryError(error: String) {
    val shape = RoundedCornerShape(22.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(Nb.red.copy(alpha = .12f)).border(1.dp, Nb.red.copy(alpha = .35f), shape)
        .padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Ic.Alert, null, Modifier.padding(top = 2.dp).size(18.dp), tint = Nb.red)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Не удалось загрузить данные", color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            HistoryText(error, 13, Nb.text2)
        }
    }
}

private data class ReasonCategory(val regex: Regex, val label: String, val color: Color)
private val historyReasons = listOf(
    ReasonCategory(Regex("меньше \\$|мелк", RegexOption.IGNORE_CASE), "Меньше порога суммы", Color(0xFF9C95A7)),
    ReasonCategory(Regex("цена ушла|допуск", RegexOption.IGNORE_CASE), "Цена ушла", historyGold),
    ReasonCategory(Regex("выигрыш|×|payout", RegexOption.IGNORE_CASE), "Выигрыш меньше порога", Nb.brand2),
    ReasonCategory(Regex("событие|лимит автопилота", RegexOption.IGNORE_CASE), "Лимит на событие", Nb.brand3),
    ReasonCategory(Regex("доля игрока", RegexOption.IGNORE_CASE), "Доля игрока занята", Nb.brand),
    ReasonCategory(Regex("до разрешения|срок", RegexOption.IGNORE_CASE), "Слишком долгий рынок", Color(0xFF5A36C8)),
    ReasonCategory(Regex("вне диапазона|диапазон", RegexOption.IGNORE_CASE), "Цена вне диапазона", Color(0xFFA11763)),
    ReasonCategory(Regex("нет копии", RegexOption.IGNORE_CASE), "Нечего продавать", Color(0xFFB7AEC5)),
)
private val otherHistoryReason = ReasonCategory(Regex(""), "Другое", Color(0xFFCCC6D6))
private fun skippedReason(reason: String) = historyReasons.firstOrNull { it.regex.containsMatchIn(reason) } ?: otherHistoryReason

private data class CopyReason(val regex: Regex, val label: String, val setting: Boolean = false)
private val copyReasons = listOf(
    CopyReason(Regex("^Размер копии меньше"), "Копия меньше \$1", true),
    CopyReason(Regex("^Категория «"), "Категория", true),
    CopyReason(Regex("^Сделка (игрока|лидера) меньше"), "Мелкая сделка", true),
    CopyReason(Regex("без цены"), "Нет цены"),
    CopyReason(Regex("диапазон"), "Цена вне диапазона", true),
    CopyReason(Regex("Краткосрочн"), "Быстрый крипторынок"),
    CopyReason(Regex("^До разрешения"), "Долгий рынок", true),
    CopyReason(Regex("Доля игрока занята"), "Доля игрока занята", true),
    CopyReason(Regex("на одно событие"), "Лимит на событие", true),
    CopyReason(Regex("дневной лимит", RegexOption.IGNORE_CASE), "Дневной лимит", true),
    CopyReason(Regex("Недостаточно (средств|свободных денег)"), "Нет денег"),
    CopyReason(Regex("Цена ушла"), "Цена ушла", true),
    CopyReason(Regex("нет (этой позиции|копии этой позиции)", RegexOption.IGNORE_CASE), "Нет нашей позиции"),
    CopyReason(Regex("маленький объём продажи"), "Мелкая продажа"),
    CopyReason(Regex("Рынок уже закрыт"), "Рынок закрыт"),
    CopyReason(Regex("выведен из состава"), "Игрок вне состава"),
    CopyReason(Regex("копировать поздно"), "Поздно"),
    CopyReason(Regex("Цена не вернулась"), "Цена не вернулась", true),
    CopyReason(Regex("продал раньше|ждала цену игрока"), "Игрок уже продал"),
    CopyReason(Regex("минимальной заявки"), "Мало для заявки"),
)
private fun copyReason(row: JSONObject) = copyReasons.firstOrNull { it.regex.containsMatchIn(row.text("reason")) }
    ?: CopyReason(Regex(""), if (row.text("status") == "failed") "Ошибка" else "Пропущено")

private fun mergeSkipped(rows: List<JSONObject>): List<JSONObject> {
    val grouped = mutableListOf<JSONObject>()
    for (row in rows) {
        val previous = grouped.lastOrNull()
        if (previous != null && row.text("status") == "skipped" && previous.text("status") == "skipped" &&
            previous.text("leader") == row.text("leader") && previous.text("title") == row.text("title") &&
            skippedReason(previous.text("reason")) == skippedReason(row.text("reason"))) {
            grouped[grouped.lastIndex] = JSONObject(previous.toString()).put("group_n", previous.optInt("group_n", 1) + 1)
        } else grouped.add(row)
    }
    return grouped
}

@Composable
private fun HistorySignals(rows: List<JSONObject>, reason: String?, selectReason: (String?) -> Unit) {
    val counts = remember(rows) {
        rows.filter { it.text("status") == "skipped" }.groupingBy { skippedReason(it.text("reason")) }.eachCount().entries.sortedByDescending { it.value }
    }
    val delays = remember(rows) {
        rows.filter { it.text("status") == "filled" }.mapNotNull { row ->
            row.number("leader_ts")?.let { ((row.number("at") ?: it) - it).coerceAtLeast(0.0) }
        }.sorted()
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Nb.card).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (counts.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                HistoryText("Почему пропущено")
                if (reason != null) HistoryLink("· сбросить «$reason»") { selectReason(null) }
            }
            Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for ((category, count) in counts) {
                    val label = "${category.label}: $count"
                    Box(Modifier.weight(count.toFloat()).height(14.dp).background(category.color)
                        .siteDataTip("copy-reason:${category.label}", label, tap = false)
                        .semantics { contentDescription = label }.clickable { selectReason(category.label) })
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((category, count) in counts) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(category.color))
                    HistoryText("${category.label} · ${historyNumber(count.toDouble())}", 12, Nb.text2)
                }
            }
        }
        if (delays.size >= 3) HistoryDelayHistogram(delays)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
}

@Composable
private fun HistoryDelayHistogram(delays: List<Double>) {
    val edges = listOf(1.0, 2.0, 3.0, 5.0, 10.0, 30.0, 60.0, 300.0, Double.POSITIVE_INFINITY)
    val labels = listOf("<1 с", "1–2", "2–3", "3–5", "5–10", "10–30", "30–60", "1–5 мин", ">5 мин")
    val counts = IntArray(edges.size)
    for (delay in delays) counts[edges.indexOfFirst { delay < it }]++
    val median = delays[delays.size / 2]
    val medianBucket = edges.indexOfFirst { median < it }
    val max = counts.max()
    HistoryText("Задержка копии")
    Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (index in edges.indices) {
            val label = "${labels[index]}: ${counts[index]}"
            Box(Modifier.weight(1f).height(46.dp).siteDataTip("copy-delay:$index", label)
                .semantics { contentDescription = label }, contentAlignment = Alignment.BottomCenter) {
                Box(Modifier.fillMaxWidth().height((46f * counts[index] / max).coerceAtLeast(2f).dp)
                    .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                    .background(if (index == medianBucket) Nb.green else Nb.brand.copy(alpha = .55f)))
            }
        }
    }
    HistoryText("медиана ${if (median < 10) historyFixed(median, 1) else median.roundToInt().toString()} с · ${historyNumber(delays.size.toDouble())} копий", 12, Nb.text2)
}

private fun JSONObject.historyMarketRoute(bet: Boolean): String? {
    val slug = text("event_slug")
    if (slug.isEmpty()) return null
    val contract = text("condition_id")
    return "/event/${Uri.encode(slug)}" + if (bet && contract.isNotEmpty()) "?contract=${Uri.encode(contract)}" else ""
}

private fun historyVerb(buy: Boolean, outcome: String) = (if (buy) "Купил" else "Продал") +
    historyOutcome(outcome).let { if (it.isEmpty()) "" else " «$it»" }
private fun historyOutcome(outcome: String) = when (outcome.lowercase(Locale.ROOT)) { "yes" -> "Да"; "no" -> "Нет"; else -> outcome }
private fun historyMoney(amount: Double?, signed: Boolean = false): String = when {
    amount == null -> "—"
    DisplayPrefs.masked -> "••••"
    else -> (if (amount < 0) "-" else if (signed) "+" else "") + "$" + historyNumber(abs(amount), 2, 2)
}
private fun historyNumber(n: Double?, digits: Int = 0, min: Int = 0) = n?.let {
    DecimalFormat("#,##0", DecimalFormatSymbols(historyLocale)).apply {
        maximumFractionDigits = digits
        minimumFractionDigits = min
        roundingMode = RoundingMode.HALF_UP
    }.format(BigDecimal.valueOf(it))
} ?: "—"
private fun historyFixed(n: Double, digits: Int) = historyNumber(n, digits, digits)
private fun historyShares(n: Double?) = historyNumber(n, if (n != null && n < 100) 2 else 0)
private fun historyPrice(n: Double?): String {
    if (n == null) return "—"
    val ticks = (n * 1000).roundToInt()
    if (n > 0 && ticks == 0) return "<\$0,001"
    val digits = if ((ticks < 40 || ticks > 960) && ticks % 10 != 0) 3 else 2
    return "$" + historyFixed(ticks / 1000.0, digits)
}
private fun historyPctOf(value: Double, base: Double?) = if (base == null || base == 0.0) "" else
    (if (value >= 0) "+" else "−") + historyFixed(abs(100 * value / base), if (abs(value / base) < .1) 1 else 0) + "%"
private fun historyResult(value: Double, cost: Double?) = historyMoney(value, true) +
    historyPctOf(value, cost).let { if (it.isEmpty()) "" else " ($it)" }
private fun historyTone(value: Double?) = if (value == null) Nb.muted else if (value >= 0) Nb.green else Nb.red
private fun historyTime(timestamp: Double?, now: Double): String {
    if (timestamp == null || timestamp == 0.0) return "—"
    val date = Date((timestamp * 1000).toLong())
    val day = SimpleDateFormat("yyyyDDD", historyLocale)
    return SimpleDateFormat(if (day.format(date) == day.format(Date((now * 1000).toLong()))) "HH:mm" else "d MMM, HH:mm", historyLocale).format(date)
}
private fun historyDateTime(timestamp: Double?) = if (timestamp == null || timestamp == 0.0) "—" else
    SimpleDateFormat("dd.MM.yyyy, HH:mm:ss", historyLocale).format(Date((timestamp * 1000).toLong()))
private fun historyDuration(seconds: Double) = when {
    seconds < 3600 -> "${(seconds / 60).roundToInt().coerceAtLeast(1)} мин"
    seconds < 172800 -> "${(seconds / 3600).roundToInt()} ч"
    else -> "${(seconds / 86400).roundToInt()} дн."
}

@Composable
internal fun PilotPolicy(
    api: Api,
    signedOut: () -> Unit,
    open: (String) -> Unit,
    state: JSONObject,
    refresh: () -> Unit,
    openMoney: (String) -> Unit,
) {
    val compare = rememberLoad("backtest comparison", everySec = 3600, onSignedOut = signedOut) { api.obj("/api/autopilot/backtest") }
    val drafts = rememberSaveable(api.base, saver = AccountMoneyDrafts.Saver) { AccountMoneyDrafts() }
    var action by rememberSaveable { mutableStateOf<AccountMoneyAction?>(null) }
    val accountId = state.optJSONObject("account")?.optInt("id")?.takeIf { it > 0 }
    PilotPolicyBody(state, compare.data, compare.error, open, openTransfer = { openMoney("in") }, openAccountMoney = { action = it }) {
        PilotBacktest(api, state, signedOut, open)
    }
    val current = action
    if (current != null && accountId != null) {
        AccountMoneyDialog(api, current, accountId, drafts, close = { action = null }, onDone = refresh, signedOut = signedOut)
    }
}

@Composable
internal fun PilotPolicyBody(
    state: JSONObject,
    comparison: JSONObject?,
    comparisonError: String?,
    open: (String) -> Unit,
    openTransfer: () -> Unit,
    openAccountMoney: (AccountMoneyAction) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    backtest: @Composable () -> Unit,
) {
    val settings = state.optJSONObject("settings") ?: JSONObject()
    val account = state.optJSONObject("account") ?: JSONObject()
    val risk = state.optJSONObject("risk") ?: JSONObject()
    val trial = risk.optJSONObject("trial") ?: JSONObject()
    val hasAccount = account.optInt("id") > 0
    LazyColumn(state = listState, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp).withPanelInset(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            NbCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Стратегия", color = Nb.text, fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold)
                    PolicyAction("Все настройки", Ic.Sliders, primary = true) { open("/ap/rules") }
                }
                Gap(10)
                RuleRegulators(state, settings) { group -> open("/ap/rules?group=$group") }
            }
        }
        item {
            NbCard {
                PolicyHeading("Деньги автопилота", size = 14)
                Gap(10)
                HistoryText("капитал ${historyMoney(account.number("total"))} · свободно ${historyMoney(account.number("cash"))} · в ставках ${historyMoney(account.number("positions"))}")
                Gap(10)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PolicyAction("Перевести с основного", Ic.Arrow, enabled = hasAccount, onClick = openTransfer)
                    PolicyAction("Пополнить", Ic.Plus, enabled = hasAccount) { openAccountMoney(AccountMoneyAction.Deposit) }
                    PolicyAction("Вывести", Ic.Bank, enabled = hasAccount) { openAccountMoney(AccountMoneyAction.Withdraw) }
                }
            }
        }
        item {
            NbCard {
                PolicyHeading("Просадка", size = 14)
                Gap(10)
                DrawdownScale(risk, settings)
            }
        }
        item {
            NbCard {
                PolicyHeading("Бюджет испытания", size = 14)
                Gap(10)
                val used = trial.number("used")
                val budget = trial.number("budget")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    HistoryText("Занято новыми игроками", 13, Nb.text2)
                    Text("${historyMoney(used)} из ${historyMoney(budget)}", color = Nb.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Gap(6)
                Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(Nb.bg2)) {
                    if (budget != null && budget > 0 && used != null) {
                        Box(Modifier.fillMaxWidth((used / budget).toFloat().coerceIn(0f, 1f)).height(7.dp).background(Nb.grad))
                    }
                }
                Gap(6)
                HistoryText("Общий для всех игроков на испытании: ${historyNumber(settings.number("trial_budget_pct"))}% капитала.")
            }
        }
        item { PolicyHeading("Подробно", size = 14) }
        val limitOrder = settings.text("copy_mode") == "limit"
        val retentionLegacy = settings.text("retention_mode") == "legacy"
        val tiles = listOf(
            PolicyTile(Ic.Wallet, "Капитал", "${settings.text("active_count")} игроков · копия ${historyNumber(settings.number("copy_pct"))}%",
                "До ${historyMoney((account.number("total") ?: 0.0) * (settings.number("event_cap_pct") ?: 0.0) / 100)} на одно событие"),
            PolicyTile(Ic.Chart, "История", if (settings.text("history_window") == "auto") "Авто: 90 → 180 дней" else "${settings.text("history_window")} дней",
                "От ${settings.text("history_min_events")} завершённых событий; окна 7 и 30 дней — для текущей формы"),
            PolicyTile(Ic.Trophy, "Отбор", if (settings.text("selection") == "skill") "Модельная доходность" else "Доля выигрышей",
                "${settings.text("min_recent")} новых ставок за 14 дней, проскальзывание до ${historyPrice(settings.number("max_slip"))}"),
            PolicyTile(Ic.Trend, "Исполнение", if (limitOrder) "По цене игрока" else "Сразу по рынку", if (limitOrder)
                "Лимитная заявка ждёт ${settings.text("limit_wait_min")} минут" else "Допуск ${historyPrice(settings.number("copy_slip"))} и ${historyNumber(settings.number("copy_slip_pct"))}%"),
            PolicyTile(Ic.People, "Испытание", "До ${historyNumber(settings.number("trial_budget_pct"))}% капитала",
                "Общий бюджет всех новых игроков · на скамейке ${settings.text("probation_days")} дней без вложений"),
            PolicyTile(Ic.Swap, "Удержание", if (retentionLegacy) "Прежние правила" else "Результат собственных копий", if (retentionLegacy)
                "Серия ${settings.text("loss_streak")} проигрышей и доля побед могут вызвать замену"
                else "До порога — наблюдение и снижение доли; возврат ${historyNumber(settings.number("profit_giveback_pct"))}% значимой прибыли → пауза покупок"),
            PolicyTile(Ic.Shield, "Общая просадка", "До ${historyNumber(settings.number("max_portfolio_drawdown_pct"))}%",
                "От пика капитала без учёта пополнений и выводов; превышение останавливает покупки"),
        )
        itemsIndexed(tiles, key = { _, tile -> tile.title }) { _, tile ->
            NbCard(Modifier.heightIn(min = 142.dp)) {
                Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    val iconShape = RoundedCornerShape(14.dp)
                    Box(Modifier.size(40.dp).clip(iconShape).background(Brush.linearGradient(listOf(
                        Nb.brand.copy(alpha = .32f), Nb.brand2.copy(alpha = .16f),
                    ))).border(1.dp, Color(0x337048E0), iconShape), contentAlignment = Alignment.Center) {
                        Icon(tile.icon, null, Modifier.size(18.dp), tint = Color(0xFF1C1726))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(tile.title, color = Nb.muted, fontSize = 11.5.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
                        Text(tile.value, color = Nb.text, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
                        Text(tile.note, color = Nb.text2, fontSize = 12.sp, lineHeight = 18.sp, letterSpacing = 0.sp)
                    }
                }
            }
        }
        item { BacktestComparison(state.optJSONObject("stats") ?: JSONObject(), comparison, comparisonError) }
        item { backtest() }
        item { Gap(24) }
    }
}

private data class PolicyTile(val icon: ImageVector, val title: String, val value: String, val note: String)

@Composable
private fun PolicyHeading(title: String, size: Int = 17, aside: @Composable () -> Unit = {}) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = Nb.text, fontSize = size.sp, lineHeight = (size * 1.4).sp, fontWeight = FontWeight.SemiBold)
        aside()
    }
}

@Composable
private fun PolicyAction(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    Box(modifier.heightIn(min = 48.dp).padding(bottom = 3.dp).alpha(if (enabled) 1f else .55f)
        .nbKeyFace(RoundedCornerShape(12.dp), if (primary) Nb.brand else null)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            val tint = if (primary) Color.White else if (enabled) Nb.text else Nb.muted
            Icon(icon, null, Modifier.size(14.dp), tint)
            Text(label, color = tint, fontSize = 12.5.sp, lineHeight = 17.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Lab 11 «12б»: each rule is a tile — its name, the value large, and a bar for where it sits on its scale. */
@Composable
private fun RuleRegulators(state: JSONObject, settings: JSONObject, openGroup: (Int) -> Unit) {
    val players = settings.optInt("active_count")
    val share = (state.number("share") ?: 0.0) * (settings.number("copy_pct") ?: 0.0) / 100
    val payout = settings.number("min_payout") ?: 1.5
    val limit = settings.text("copy_mode") == "limit"
    val event = settings.number("event_cap_pct") ?: 0.0
    val stop = settings.number("max_portfolio_drawdown_pct") ?: 0.0
    data class Dial(val group: Int, val name: String, val value: String, val fill: Double, val note: String? = null)
    val dials = listOf(
        Dial(0, "Игроков", players.toString(), players / 20.0),
        Dial(0, "На ставку", "~" + historyMoney(share), (settings.number("copy_pct") ?: 0.0) / 100.0),
        Dial(3, "Выигрыш от", "×" + historyNumber(payout, 3), (payout - 1) / 3),
        Dial(3, "Вход", if (limit) "По цене игрока" else "По рынку", if (limit) (settings.number("limit_wait_min") ?: 0.0) / 60 else 1.0,
            if (limit) "жду ${settings.text("limit_wait_min")} мин" else "допуск ${historyPrice(settings.number("copy_slip"))}"),
        Dial(0, "На событие", historyNumber(event) + "%", event / 50),
        Dial(0, "Стоп при спаде", historyNumber(stop) + "%", stop / 50),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        dials.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { dial ->
                    Column(Modifier.weight(1f).fillMaxHeight().padding(bottom = 2.dp).nbTile(RoundedCornerShape(16.dp), edge = 2.dp)
                        .clickable(role = Role.Button, onClickLabel = "Изменить: ${dial.name}") { openGroup(dial.group) }
                        .padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(dial.name, color = Nb.muted, fontSize = 11.5.sp)
                        Text(dial.value, color = Nb.text, fontFamily = Display, fontSize = if (dial.value.length > 9) 14.sp else 17.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        dial.note?.let { Text(it, color = Nb.text2, fontSize = 11.sp, maxLines = 1) }
                        Spacer(Modifier.weight(1f))
                        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Nb.well)) {
                            Box(Modifier.fillMaxWidth(dial.fill.toFloat().coerceIn(.04f, 1f)).fillMaxHeight().clip(CircleShape).background(Nb.grad))
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun DrawdownScale(risk: JSONObject, settings: JSONObject) {
    val limit = (risk.number("limit_pct") ?: settings.number("max_portfolio_drawdown_pct") ?: 10.0).takeIf { it > 0 } ?: 10.0
    val now = (risk.number("drawdown_pct") ?: 0.0).takeIf { (risk.number("updated") ?: 0.0) != 0.0 && !risk.optBoolean("data_paused") }
    BoxWithConstraints(Modifier.fillMaxWidth().height(39.dp)) {
        Box(Modifier.fillMaxWidth().offset(y = 5.dp).height(12.dp).clip(CircleShape).background(Brush.horizontalGradient(listOf(
            Nb.green.copy(alpha = .35f), historyGold.copy(alpha = .35f), Nb.red.copy(alpha = .5f),
        ))))
        Box(Modifier.align(Alignment.TopEnd).width(3.dp).height(23.dp).clip(CircleShape).background(Nb.red))
        if (now != null) {
            val x = maxWidth * (now / limit).toFloat().coerceIn(0f, 1f)
            Box(Modifier.offset(x = x.coerceAtMost(maxWidth - 2.dp)).width(2.dp).height(23.dp).clip(CircleShape).background(Nb.text))
            Box(Modifier.offset(x = (x - 33.dp).coerceIn(0.dp, (maxWidth - 123.dp).coerceAtLeast(0.dp)), y = 23.dp)) {
                HistoryText("сейчас ${historyNumber(now, 1)}%", 11, Nb.text2)
            }
        }
        Box(Modifier.align(Alignment.TopEnd).offset(y = 23.dp)) { HistoryText("пауза ${historyNumber(limit)}%", 11, Nb.red) }
    }
    HistoryText(if (now == null) "Ждём полную оценку открытых позиций — тогда появится текущая просадка."
        else "Пик капитала ${historyMoney(risk.number("high_water"))} (без учёта пополнений и выводов). Ещё ${historyNumber((limit - now).coerceAtLeast(0.0), 1)} п. до паузы покупок.")
}

@Composable
internal fun BacktestComparison(stats: JSONObject, response: JSONObject?, error: String?) {
    NbCard {
        PolicyHeading("Сравнение") { HistoryText("доходность на ставку") }
        Gap(10)
        if (response == null) {
            if (error == null) Placeholder(16) else HistoryText("Проверка на истории ещё не считалась.", 13)
            return@NbCard
        }
        val result = response.optJSONObject("result")
        val roster = result?.optJSONObject("roster")
        val baseline = result?.optJSONObject("baseline")
        val closed = stats.optInt("closed")
        val items = listOf(
            Triple("Ваши копии", stats.number("roi").takeIf { closed > 0 }, if (closed > 0) "${historyNumber(closed.toDouble())} решённых" else "ждём первые результаты"),
            Triple("Состав по правилам", roster?.number("roi").takeIf { (roster?.optInt("bets") ?: 0) > 0 },
                if ((roster?.optInt("bets") ?: 0) > 0) "${historyNumber(roster?.number("bets"))} ставок на истории" else "нет данных"),
            Triple("Копировать всех кандидатов", baseline?.number("roi").takeIf { (baseline?.optInt("bets") ?: 0) > 0 },
                if ((baseline?.optInt("bets") ?: 0) > 0) "${historyNumber(baseline?.number("bets"))} ставок на истории" else "нет данных"),
            Triple("Ничего не делать", 0.0, "деньги лежат"),
        )
        val max = (items.maxOfOrNull { abs(it.second ?: 0.0) } ?: 0.0).coerceAtLeast(.01)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((label, value, note) in items) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1.3f)) {
                    HistoryText(label, 13, Nb.text2)
                    HistoryText(note, 11)
                }
                val ratio = (abs(value ?: 0.0) / max).toFloat().coerceIn(0f, 1f)
                Box(Modifier.weight(.6f).height(10.dp), contentAlignment = Alignment.CenterEnd) {
                    if (value != null && value < 0) Box(Modifier.fillMaxWidth(ratio).height(10.dp).clip(CircleShape).background(Nb.red))
                }
                Box(Modifier.weight(.6f).height(10.dp), contentAlignment = Alignment.CenterStart) {
                    if (value != null && value > 0) Box(Modifier.fillMaxWidth(ratio).height(10.dp).clip(CircleShape).background(Nb.green))
                }
                Text(backtestPct(value, signed = true), Modifier.width(53.dp), color = backtestTone(value), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
            }
        }
        Gap(8)
        HistoryText((if (result?.optBoolean("point_in_time") == true)
            "Отбор сделан только по тому, что было известно на дату проверки; сравнивайте состав с кандидатами — набор кошельков сегодняшний."
        else "История — приближённая проверка правил и завышена (кандидаты взяты из сегодняшних рейтингов).") + " Решает работа на виртуальных деньгах.")
    }
}

@Composable
private fun PilotBacktest(api: Api, state: JSONObject, signedOut: () -> Unit, open: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var requested by rememberSaveable { mutableStateOf(false) }
    NbCard(Modifier.animateContentSize(tween(if (LocalStill.current) 0 else 210, easing = siteEnter))) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded; if (expanded) requested = true },
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Next, null, Modifier.size(13.dp).rotate(if (expanded) 90f else 0f), tint = Nb.text)
            Text("Проверка правил на истории", color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.2f))
            Box(Modifier.weight(1f)) { HistoryText("на дату, без заглядывания вперёд") }
        }
        if (requested) {
            val load = rememberLoad("history check", everySec = 3600, onSignedOut = signedOut) { api.obj("/api/autopilot/backtest") }
            var running by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            val context = LocalContext.current
            val board = LocalUndo.current
            if (expanded) {
                Gap(10)
                PilotBacktestBody(state, load.data, load.error, running, open) {
                    if (!running) {
                        running = true
                        scope.launch {
                            try {
                                api.post("/api/autopilot/backtest")
                                load.data = api.obj("/api/autopilot/backtest")
                                load.error = null
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: SignedOut) {
                                signedOut()
                            } catch (e: Exception) {
                                board.tell(context, e.message ?: "Не удалось запустить проверку", error = true)
                            } finally {
                                running = false
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PilotBacktestBody(
    state: JSONObject,
    response: JSONObject?,
    error: String?,
    running: Boolean,
    open: (String) -> Unit,
    now: Double = System.currentTimeMillis() / 1000.0,
    recalculate: () -> Unit,
) {
    if (response == null) {
        if (error == null) {
            Box(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(8.dp))
                .background(Brush.linearGradient(listOf(Nb.brand.copy(alpha = .11f), Nb.brand.copy(alpha = .045f)))))
        } else HistoryError(error)
        return
    }
    val result = response.optJSONObject("result")
    NbCard {
        PolicyHeading("Проверка на истории · ${result?.optInt("days", 60) ?: 60} дней") {
            HistoryButton(if (running) "Считаю…" else "Пересчитать", if (running) null else Ic.Clock, enabled = !running, action = recalculate)
        }
        Gap(8)
        HistoryText((if (result?.optBoolean("point_in_time") == true)
            "Игроки выбраны только по тому, что было известно на дату: позиции, открытые позже, не видны, закрытые позже считаются открытыми без итога и цены. Потом их копии сравниваются со всеми кандидатами той даты."
        else "Используются сохранённые сегодня позиции и кандидаты.") + " Расчёт помогает исследовать правила, но не доказывает доходность стратегии.", 13)
        Gap(8)
        if (result == null) {
            HistoryText("Проверка ещё не считалась. Для неё нужно хотя бы 20 проверенных игроков (сейчас ${historyNumber(state.optJSONObject("scout")?.number("profiled"))}).", 13)
            return@NbCard
        }
        val players = result.optJSONArray("players").list()
        val roster = result.optJSONObject("roster")
        val baseline = result.optJSONObject("baseline")
        val date = result.number("as_of")?.let { SimpleDateFormat("dd.MM.yyyy", historyLocale).format(Date((it * 1000).toLong())) } ?: "—"
        val minWinRate = (state.optJSONObject("settings")?.number("min_wr") ?: 0.0) / 100
        BacktestCohort("Состав по правилам", roster, "${players.size} игроков из ${historyNumber(result.number("eligible"))} прошедших отбор на $date", minWinRate)
        Gap(10)
        BacktestCohort("Все кандидаты без отбора", baseline, "Для сравнения: все проверенные игроки", minWinRate)
        if (players.isNotEmpty()) {
            Gap(10)
            BacktestPlayers(players, minWinRate, open)
        }
        val rosterRoi = roster?.number("roi")
        val baselineRoi = baseline?.number("roi")
        if (rosterRoi != null && baselineRoi != null) {
            Gap(10)
            HistoryText("Вклад отбора: ${backtestPct(rosterRoi - baselineRoi, signed = true)} на ставку против копирования всех кандидатов.", 13, Nb.text2)
        }
        val limitations = result.optJSONArray("limitations")?.let { values -> (0 until values.length()).map(values::optString) }
            ?: listOf("Оценка завышена: кандидаты берутся из сегодняшних рейтингов.")
        val since = result.number("now")?.let { historyAgo(it, now) }.orEmpty()
        Gap(8)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Ic.Alert, null, Modifier.size(14.dp), tint = Nb.muted)
            HistoryText("${limitations.joinToString(". ")}. Решающая проверка — работа автопилота на виртуальных деньгах. Посчитано $since.", 13, Nb.text2)
        }
    }
}

@Composable
private fun BacktestCohort(title: String, result: JSONObject?, note: String, minWinRate: Double) {
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Nb.bg2).border(1.dp, Nb.line, shape).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        if (result == null || result.optInt("bets") <= 0) HistoryText("Нет данных", 13)
        else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BacktestMetric("Решённых ставок", historyNumber(result.number("bets")), Modifier.weight(1f))
                BacktestMetric("Выиграно", backtestPct(result.number("wr"), 1), Modifier.weight(1f), backtestTone(result.number("wr"), minWinRate, .55))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BacktestMetric("Доходность на ставку", backtestPct(result.number("roi"), signed = true), Modifier.weight(1f), backtestTone(result.number("roi")))
                Column(Modifier.weight(1f)) {
                    HistoryText("Ещё открыто", 12)
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(historyNumber(result.number("open")), color = Nb.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        HistoryText("${backtestPct(result.number("open_roi"), signed = true)} по рынку", 11)
                    }
                }
            }
        }
        HistoryText(note)
    }
}

@Composable
private fun BacktestMetric(label: String, value: String, modifier: Modifier, color: Color = Nb.text) {
    Column(modifier) {
        HistoryText(label, 12)
        Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BacktestPlayers(players: List<JSONObject>, minWinRate: Double, open: (String) -> Unit) {
    val headings = listOf("Игрок", "Балл тогда", "До: ставок", "До: выигрыши", "После: ставок", "После: выигрыши", "После: доходность")
    Column(Modifier.horizontalScroll(rememberScrollState()).width(745.dp)) {
        Row(Modifier.fillMaxWidth().background(Nb.bg2).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((index, title) in headings.withIndex()) Box(Modifier.width(if (index == 0) 145.dp else 95.dp)) { HistoryText(title, 12) }
        }
        for (player in players) {
            val before = player.optJSONObject("before")
            val after = player.optJSONObject("after")
            val cells = listOf(
                historyNumber(player.number("score")) to Nb.text2,
                historyNumber(before?.number("n")) to Nb.text2,
                backtestPct(before?.number("wr")) to Nb.text2,
                historyNumber(after?.number("bets")) to Nb.text2,
                backtestPct(after?.number("wr")) to backtestTone(after?.number("wr"), minWinRate, .55),
                backtestPct(after?.number("roi"), signed = true) to backtestTone(after?.number("roi")),
            )
            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                HistoryPlayer(player.text("wallet"), player.text("name"), Modifier.width(145.dp), open, player.text("image"), 24)
                for ((label, color) in cells) Box(Modifier.width(95.dp)) { HistoryText(label, 13, color) }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
        }
    }
}

private fun backtestPct(value: Double?, digits: Int = 0, signed: Boolean = false): String = if (value == null) "—" else
    (if (signed && value > 0) "+" else "") + historyFixed(value * 100, if (signed) 1 else digits) + "%"
private fun backtestTone(value: Double?, good: Double = .0001, bad: Double = 0.0) = when {
    value == null -> Nb.muted
    value >= good -> Nb.green
    value < bad -> Nb.red
    else -> Nb.text2
}
internal fun historyAgo(timestamp: Double, now: Double): String {
    val seconds = (now - timestamp).coerceAtLeast(0.0)
    return when {
        seconds < 60 -> "меньше минуты назад"
        seconds < 3600 -> "${(seconds / 60).toInt()} мин назад"
        seconds < 86400 -> "${(seconds / 3600).toInt()} ч назад"
        else -> "${(seconds / 86400).toInt()} дн назад"
    }
}
