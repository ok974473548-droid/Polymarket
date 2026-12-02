package com.kontur.market

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun pilotResult(summary: JSONObject, period: String) = if (period == "all") summary.optDouble("profit")
    else summary.optJSONObject("periods")?.optJSONObject(period)?.optDouble("total") ?: Double.NaN

internal class Pilot(val summary: JSONObject, val state: JSONObject)

private val periods = listOf("all" to "Всё", "30d" to "30 дн.", "7d" to "7 дн.", "1d" to "Сутки")
private const val totalHint = "Итог — закрытые копии плюс открытые по цене рынка, комиссии уже вычтены. Пополнения, выводы и переводы не входят. Процент — к внесённым деньгам (за всё время) или к капиталу на начало периода."
private const val winsHint = "Доля решённых копий, закрытых в плюс, за выбранный период. Открытые не считаются, пока цена не зафиксирована."
private const val dayHint = "Изменение итога за последние 24 часа: закрытые копии и изменение цены открытых."
private const val playHint = "Сколько стоят открытые ставки сейчас — это и наибольшая возможная потеря. «Можно получить» — выплата, если сыграют все: $1 за акцию."
private const val riskHint = "Насколько капитал опустился от лучшего значения. На пределе автопилот приостанавливает покупки; продажи и погашения продолжаются."
private const val whoHint = "Итог копий каждого игрока за всё время и его доля побед среди решённых копий."

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AutopilotBody(
    data: Pilot?, error: String?, busy: Boolean, refresh: () -> Unit, open: (String) -> Unit,
    switching: Boolean = false, onToggle: (Boolean) -> Unit = {}, onMoney: () -> Unit = {}, includeHeader: Boolean = true,
    initialPeriod: String = "all", api: Api? = null, signedOut: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(), initialFan: Boolean = false, initialDayFlipped: Boolean = false,
    onPeriodChange: (String) -> Unit = {},
) {
    var period by rememberSaveable(initialPeriod) { mutableStateOf(initialPeriod.takeIf { key -> periods.any { it.first == key } } ?: "all") }
    LaunchedEffect(period) { onPeriodChange(period) }
    var fan by rememberSaveable { mutableStateOf(initialFan) }
    var bet by remember { mutableStateOf<Pair<JSONObject, Rect?>?>(null) }
    BackHandler(fan && bet == null) { fan = false }
    PullToRefreshBox(isRefreshing = busy && data != null, onRefresh = refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (data == null) {
                item { if (error != null) PilotLoadError(error, if (includeHeader) refresh else null) else Placeholder(300) }
                return@LazyColumn
            }
            val sum = data.summary
            if (includeHeader) item { PilotHeader(data.state, sum, switching, onToggle, onMoney, { open("/ap/rules") }) }
            item { PilotTotals(sum, data.state, period) { period = it } }
            item { OverviewTiles(sum, data.state, period, open, initialDayFlipped) }
            val attention = sum.optJSONArray("attention").list().filter { it.optString("kind") == "leader_out" }
            attention.forEach { row ->
                item {
                    val shape = RoundedCornerShape(13.dp)
                    Row(Modifier.fillMaxWidth().clip(shape).background(PilotGold.copy(alpha = .08f)).border(1.dp, PilotGold.copy(alpha = .19f), shape)
                        .clickable { open("/event/" + row.optString("event_slug")) }.padding(11.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("ⓘ", color = PilotGold, fontSize = 14.sp)
                        Text(Fmt.nameOf(row.optString("player"), row.optString("wallet")) + " вышел из «" + row.optString("title") +
                            "» — наша копия открыта" + if (row.isNull("result")) "" else ": " + row.amount("result", Fmt::signedUsd),
                            Modifier.weight(1f), color = Nb.text2, fontSize = 13.sp)
                        Icon(Ic.Next, null, Modifier.size(13.dp), Nb.muted)
                    }
                }
            }
            val bets = sum.optJSONArray("open").list()
            item {
                NbCard(Modifier.animateContentSize()) {
                    PilotCardHead("Открытые ставки" + if (bets.isEmpty()) "" else " · ${bets.size}", action = "Все ставки") {
                        open("/autopilot?tab=bets")
                    }
                    Gap(10)
                    if (bets.isEmpty()) PilotInline("Открытых ставок нет. Новые появятся, когда игроки из состава сделают ставки.")
                    else if (!fan && bets.size > 1) Box(Modifier.padding(bottom = 15.dp)) {
                        val sheets = if (bets.size >= 3) 2 else 1
                        for (i in sheets downTo 1) {
                            Box(Modifier.matchParentSize().padding(horizontal = (i * 8).dp).offset(y = (i * 8).dp)
                                .clip(RoundedCornerShape(15.dp)).background(Nb.cardTop).border(1.dp, Nb.line, RoundedCornerShape(15.dp)))
                        }
                        OverviewTicket(bets.first(), sum.optLong("at")) { fan = true }
                    } else {
                        bets.take(8).forEachIndexed { i, row ->
                            if (i > 0) Gap(8)
                            OverviewTicket(row, sum.optLong("at")) { bounds -> bet = row to bounds }
                        }
                        if (bets.size > 1) Text("Свернуть стопку", Modifier.align(Alignment.CenterHorizontally).clickable { fan = false }.padding(8.dp),
                            color = Nb.muted, fontSize = 13.sp)
                    }
                    if (bets.size > 8) PilotButton("Все ставки · ${bets.size}", icon = Ic.Next, onClick = { open("/autopilot?tab=bets") })
                }
            }
            item {
                NbCard {
                    PilotCardHead("Кто принёс", whoHint, "Команда") { open("/autopilot?tab=team") }
                    Gap(8)
                    PilotContributions(data.state, open)
                }
            }
            item {
                val raw = points(sum.optJSONArray("daily"))
                NbCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("По дням", Modifier.weight(1f), color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        PilotInline("${raw.size} дн. · ${raw.count { it.second > 0 }} в плюс")
                    }
                    Gap(8)
                    ResultDays(raw)
                }
            }
        }
    }
    bet?.let { (row, from) -> PilotBetDetails(api, row, data?.summary?.optLong("at") ?: 0, { bet = null }, open, signedOut, from) }
}

@Composable
private fun PilotTotals(sum: JSONObject, state: JSONObject, period: String, select: (String) -> Unit) {
    val p = sum.optJSONObject("periods")?.optJSONObject(period) ?: JSONObject()
    val total = pilotResult(sum, period)
    val open = sum.optJSONArray("open").list().sumOf { it.optDouble("result", 0.0) }
    val percentage = p.optDouble("pct")
    val risk = state.optJSONObject("risk")
    val current = if (risk?.optDouble("updated", 0.0)?.let { it > 0 } == true && !risk.optBoolean("data_paused"))
        risk.optDouble("drawdown_pct", 0.0) else null
    val limit = risk?.optDouble("limit_pct", 0.0) ?: 0.0
    val share = if (current == null || limit <= 0) 0f else (current / limit).toFloat().coerceIn(0f, 1f)
    NbCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PilotLabel("Итог", totalHint, Modifier.weight(1f))
            PeriodScrubber(period, select)
        }
        Gap(3)
        Text(if (total.isFinite()) pilotSigned(total) else "—", Modifier.peekAmount(), color = Nb.sign(total), style = Big.copy(fontSize = 34.sp))
        val context = if (period == "all") "закрыто ${if (total.isFinite()) pilotSigned(total - open) else "—"} · открыто ${pilotSigned(open)}"
            else "за " + periods.first { it.first == period }.second.replace("Сутки", "сутки")
        PilotInline((if (percentage.isFinite()) "${Fmt.signedPct(percentage).replace(" ", "")} ${if (period == "all") "к внесённому" else "к капиталу"} · " else "") + context)
        Gap(3)
        Curve(sum.optJSONArray("curve"), period.removeSuffix("d").toLongOrNull()?.let { sum.optLong("at") - it * 86400 })
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            PilotLabel("Спад", riskHint)
            PilotTrack(share, when { share < .6f -> Nb.green; share < .85f -> PilotGold; else -> Nb.red }, Modifier.weight(1f))
            Text(current?.let { "${pilotRound(it, 1)}% из ${Fmt.shares(limit)}%" } ?: "ждём оценку",
                color = Nb.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PeriodScrubber(period: String, select: (String) -> Unit) {
    var width by remember { mutableIntStateOf(0) }
    val onPick by rememberUpdatedState(select)
    Row(Modifier.clip(CircleShape).background(Nb.bg2).border(1.dp, Nb.line, CircleShape)
        .onSizeChanged { width = it.width }.pointerInput(width) {
            fun pick(x: Float) {
                if (width > 0) onPick(periods[(x * periods.size / width).toInt().coerceIn(periods.indices)].first)
            }
            detectHorizontalDragGestures(onDragStart = { pick(it.x) }) { change, _ ->
                change.consume()
                pick(change.position.x)
            }
        }.padding(2.dp)) {
        periods.forEach { (key, title) ->
            Text(title, Modifier.clip(CircleShape).background(if (key == period) Nb.brandSoft else Color.Transparent)
                .clickable(role = Role.Tab) { select(key) }.padding(horizontal = 7.dp, vertical = 5.dp),
                color = if (key == period) Nb.text else Nb.muted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
internal fun OverviewTiles(sum: JSONObject, state: JSONObject, period: String, open: (String) -> Unit, initialDayFlipped: Boolean = false) {
    val values = sum.optJSONObject("periods")
    val selected = values?.optJSONObject(period) ?: JSONObject()
    val day = values?.optJSONObject("1d") ?: JSONObject()
    val amount = state.optJSONObject("account")?.optDouble("day_change", 0.0) ?: 0.0
    val dayBets = sum.optJSONArray("day_bets").list()
    val bets = sum.optJSONArray("open").list()
    val wins = selected.optDouble("wr").takeIf(Double::isFinite)
    val color = when { wins == null -> Nb.muted; wins >= .55 -> Nb.green; wins >= .45 -> PilotGold; else -> Nb.red }
    val payout = bets.sumOf { it.optDouble("shares", 0.0) }
    val marketValue = bets.sumOf { row ->
        row.optDouble("value").takeIf(Double::isFinite) ?: row.optDouble("cost", 0.0) *
            row.optDouble("shares", 0.0) / (row.optDouble("bought", 1.0).takeIf { it != 0.0 } ?: 1.0)
    }
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            NbCard(Modifier.weight(1f).fillMaxHeight()) {
                PilotLabel("Победы", winsHint)
                Gap(5)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RatioRing(wins, color, 44)
                    Column {
                        Text(wins?.let { "${(it * 100).roundToInt()}%" } ?: "—", color = Nb.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        PilotInline(if (selected.optInt("closed") > 0) "${selected.optInt("wins")} из ${selected.optInt("closed")} решённых" else "решённых копий нет")
                    }
                }
            }
            PilotDayTile(amount, day, dayBets, Modifier.weight(1f), open, initialDayFlipped)
        }
        NbCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PilotLabel("В игре", playHint, Modifier.weight(1f))
                val n = bets.size
                PilotInline(if (n == 0) "открытых ставок нет" else "$n ${pilotPlural(n, "ставка", "ставки", "ставок")} · можно получить ${Fmt.wholeMoney(payout)}")
            }
            Text(if (marketValue >= 1000) Fmt.wholeMoney(marketValue) else Fmt.usd(marketValue),
                Modifier.peekAmount(), color = Nb.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            PilotAllocation(bets)
        }
    }
}

@Composable
private fun PilotDayTile(amount: Double, day: JSONObject, bets: List<JSONObject>, modifier: Modifier, open: (String) -> Unit, initialFlipped: Boolean) {
    var turned by rememberSaveable { mutableStateOf(initialFlipped) }
    BackHandler(turned) { turned = false }
    val still = LocalStill.current
    val rotation = remember { Animatable(if (initialFlipped) 180f else 0f) }
    LaunchedEffect(turned, still) {
        if (still) rotation.snapTo(if (turned) 180f else 0f)
        else rotation.animateTo(if (turned) 180f else 0f, tween(420, easing = siteEnter))
    }
    val back = rotation.value > 90f
    NbCard(modifier.fillMaxHeight().then(Modifier.pilotFlip(rotation.value, back)), onClick = if (bets.isEmpty()) null else ({ turned = !turned })) {
        if (back) {
            PilotInline("Закрыто за сутки")
            bets.forEach { b ->
                Row(Modifier.fillMaxWidth().clickable { open("/event/" + b.optString("event_slug")) },
                    horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(b.optString("title"), Modifier.weight(1f), color = Nb.text2, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(b.amount("pnl", Fmt::signedUsd), color = Nb.sign(b.optDouble("pnl")), fontSize = 10.sp)
                }
            }
            Text("Весь журнал ›", Modifier.clickable { open("/autopilot?tab=journal") }, color = Nb.brand, fontSize = 11.sp)
        } else {
            PilotLabel("За сутки", dayHint)
            Text(Fmt.signedUsd(amount), Modifier.peekAmount(), color = Nb.sign(amount), fontSize = 23.sp, fontWeight = FontWeight.Bold)
            PilotInline(if (day.optInt("closed") > 0) "закрыто ${day.optInt("closed")}, в плюс ${day.optInt("wins")}" else "копии не закрывались")
        }
    }
}

@Composable
private fun PilotAllocation(bets: List<JSONObject>) {
    val categories = bets.groupBy { it.optString("cat_name", "Прочее").ifBlank { "Прочее" } }
        .map { (category, rows) -> category to rows.sumOf { (it.optDouble("value").takeIf(Double::isFinite) ?: it.optDouble("cost", 0.0)).coerceAtLeast(0.0) } }
        .sortedByDescending { it.second }
    val total = categories.sumOf { it.second }
    if (total <= 0.0) return
    val colors = listOf(Nb.brand, Nb.brand2, Nb.brand3, PilotGold, Nb.green, Nb.muted)
    val rest = categories.drop(5).sumOf { it.second }
    val displayed = categories.take(5) + if (rest > 0) listOf("Другие" to rest) else emptyList()
    Gap(6)
    Row(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        displayed.forEachIndexed { i, (_, value) ->
            if (value > 0) Box(Modifier.weight((value / total).toFloat()).fillMaxHeight().background(colors[i]))
        }
    }
    Gap(4)
    displayed.chunked(3).forEachIndexed { group, items ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEachIndexed { i, (name, value) ->
                Text("● $name ${(value / total * 100).roundToInt()}%", color = colors[group * 3 + i], fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun PilotContributions(state: JSONObject, open: (String) -> Unit) {
    val players = state.optJSONObject("players")
    val rows = (players?.optJSONArray("active").list() + players?.optJSONArray("retired").list()).mapNotNull { c ->
        val copies = c.optJSONObject("copies_lifetime") ?: c.optJSONObject("copies") ?: return@mapNotNull null
        if (abs(copies.optDouble("pnl")) >= .005) c to copies else null
    }.sortedByDescending { it.second.optDouble("pnl") }.take(8)
    if (rows.isEmpty()) { PilotInline("Результатов копий пока нет."); return }
    val maximum = rows.maxOf { abs(it.second.optDouble("pnl")) }
    rows.forEach { (player, copies) ->
        val wallet = player.optString("wallet")
        val pnl = copies.optDouble("pnl")
        Row(Modifier.fillMaxWidth().clickable { open("/traders/$wallet") }.padding(vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            RemoteImage(player.optString("image"), 24.dp, 12.dp)
            Text(Fmt.nameOf(player.optString("name"), wallet), Modifier.weight(1.3f), color = Nb.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            PilotInline(copies.optDouble("wr").takeIf(Double::isFinite)?.let { "${(it * 100).roundToInt()}%" } ?: "—")
            PilotTrack((abs(pnl) / maximum).toFloat(), Nb.sign(pnl), Modifier.weight(.55f))
            Text(Fmt.signedUsd(pnl), Modifier.peekAmount(), color = Nb.sign(pnl), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Curve(raw: JSONArray?, since: Long?) {
    val all = points(raw)
    val window = if (since == null) all else listOfNotNull(all.lastOrNull { it.first < since }?.let { since to it.second }) + all.filter { it.first >= since }
    val base = if (since == null) 0.0 else window.firstOrNull()?.second ?: 0.0
    val pts = window.map { it.second - base }
    if (pts.size < 2) {
        Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
            PilotInline("Кривая появится после первых часов работы")
        }
        return
    }
    val lo = minOf(0.0, pts.min())
    val range = (maxOf(0.0, pts.max()) - lo).takeIf { it > 0 } ?: 1.0
    Canvas(Modifier.fillMaxWidth().height(120.dp)) {
        val duration = (window.last().first - window.first().first).coerceAtLeast(1L)
        fun x(i: Int) = 4.dp.toPx() + (size.width - 10.dp.toPx()) * ((window[i].first - window.first().first).toDouble() / duration).toFloat()
        fun y(v: Double) = size.height - 10.dp.toPx() - ((v - lo) / range).toFloat() * (size.height - 24.dp.toPx())
        val line = Path()
        pts.forEachIndexed { i, v -> if (i == 0) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v)) }
        val area = Path().apply { addPath(line); lineTo(x(pts.lastIndex), y(0.0)); lineTo(x(0), y(0.0)); close() }
        val color = if (pts.last() >= 0) Nb.green else Nb.red
        drawLine(Nb.text.copy(alpha = .16f), Offset(0f, y(0.0)), Offset(size.width, y(0.0)), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = .28f), Color.Transparent)))
        drawPath(line, color, style = Stroke(width = 2.2.dp.toPx(), join = StrokeJoin.Round))
        val last = Offset(x(pts.lastIndex), y(pts.last()))
        drawCircle(Nb.bg, 4.5.dp.toPx(), last)
        drawCircle(color, 3.5.dp.toPx(), last)
    }
}

@Composable
private fun ResultDays(days: List<Pair<Long, Double>>) {
    if (days.isEmpty()) { PilotInline("По дням появится после первого дня работы."); return }
    var picked by remember { mutableStateOf<Pair<Long, Double>?>(null) }
    val peak = days.maxOf { abs(it.second) }.coerceAtLeast(.01)
    Box {
        Canvas(Modifier.fillMaxWidth().height(96.dp).pointerInput(days) {
            detectTapGestures { point ->
                picked = days[(point.x * days.size / size.width).toInt().coerceIn(days.indices)]
            }
        }) {
            val w = size.width / days.size
            val mid = size.height / 2
            drawLine(Nb.text.copy(alpha = .18f), Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
            days.forEachIndexed { i, (_, v) ->
                val h = ((abs(v) / peak).toFloat() * (mid - 3.dp.toPx())).coerceAtLeast(1.2.dp.toPx())
                drawRect(if (v >= 0) Nb.green else Nb.red, Offset((i + .12f) * w, if (v >= 0) mid - h else mid), Size(w * .76f, h))
            }
        }
        picked?.let { (t, v) ->
            Popup(Alignment.TopCenter, onDismissRequest = { picked = null }, properties = PopupProperties(focusable = true)) {
                Pill(pilotDate(t, "d MMM") + ": " + Fmt.signedUsd(v))
            }
        }
    }
}

@Composable
internal fun PilotLabel(label: String, hint: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Nb.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        PilotHint(hint)
    }
}

@Composable
internal fun PilotHint(text: String) {
    var visible by remember { mutableStateOf(false) }
    Box(contentAlignment = Alignment.Center) {
        Text("?", Modifier.size(17.dp).clip(CircleShape).border(1.dp, Nb.brand.copy(alpha = .35f), CircleShape)
            .clickable(role = Role.Button) { visible = true }, color = Nb.brand, fontSize = 11.sp,
            lineHeight = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.Bold)
        if (visible) Popup(Alignment.BottomCenter, onDismissRequest = { visible = false }, properties = PopupProperties(focusable = true)) {
            Box(Modifier.widthIn(max = 270.dp).background(Nb.cardTop, RoundedCornerShape(12.dp))
                .border(1.dp, Nb.line, RoundedCornerShape(12.dp)).padding(12.dp)) {
                Text(text, color = Nb.text2, fontSize = 13.sp, lineHeight = 17.sp)
            }
        }
    }
}

@Composable
internal fun PilotInline(text: String) = Text(text, color = Nb.muted, fontSize = 12.sp, lineHeight = 15.sp)

@Composable
private fun PilotCardHead(title: String, hint: String? = null, action: String, open: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        hint?.let { PilotHint(it) }
        Spacer(Modifier.weight(1f))
        Text("$action ›", Modifier.clickable(onClick = open).padding(vertical = 3.dp), color = Nb.brand, fontSize = 12.sp)
    }
}

@Composable
internal fun PilotTrack(ratio: Float, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Nb.line)) {
        if (ratio > 0) Box(Modifier.fillMaxWidth(ratio.coerceIn(0f, 1f)).fillMaxHeight().background(color, CircleShape))
    }
}

internal fun pilotRound(value: Double, fraction: Int) =
    Fmt.shares(java.math.BigDecimal.valueOf(value).setScale(fraction, java.math.RoundingMode.HALF_UP).toDouble())

private fun pilotSigned(value: Double) = if (DisplayPrefs.masked) Fmt.usd(value)
    else (if (value >= 0) "+" else "") + Fmt.usd(value).replace("−", "-")

@Composable
internal fun PilotLoadError(message: String, retry: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(14.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(Nb.red.copy(alpha = .11f)).border(1.dp, Nb.red.copy(alpha = .23f), shape)
        .padding(12.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("⚠", color = Nb.red, fontSize = 17.sp)
        Column(Modifier.weight(1f)) {
            Text("Не удалось загрузить данные", color = Nb.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(message, color = Nb.text2, fontSize = 12.sp)
        }
        if (retry != null) PilotButton("Повторить", onClick = retry)
    }
}

private fun Modifier.pilotFlip(angle: Float, back: Boolean): Modifier = graphicsLayer {
    rotationY = if (back) angle - 180 else angle
    cameraDistance = 12f * density
}

@Composable
internal fun PilotRollText(text: String, color: Color = Nb.text) {
    val style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
    if (LocalStill.current || DisplayPrefs.hideMoney) {
        Text(text, Modifier.peekAmount(), color = color, style = style)
        return
    }
    Row(Modifier.clipToBounds()) {
        text.forEachIndexed { index, char ->
            key(text.length - index) {
                if (char.isDigit()) PilotRollDigit(char.digitToInt(), style, color)
                else Text(char.toString(), color = color, style = style)
            }
        }
    }
}

@Composable
private fun PilotRollDigit(digit: Int, style: TextStyle, color: Color) {
    val position = remember { Animatable(digit.toFloat()) }
    LaunchedEffect(digit) {
        val last = position.value.roundToInt()
        val distance = Math.floorMod(digit - last + 5, 10) - 5
        position.animateTo((last + distance).toFloat(), tween(310, easing = siteEnter))
        position.snapTo(digit.toFloat())
    }
    val current = kotlin.math.floor(position.value).toInt()
    val fraction = position.value - current
    Box(Modifier.height(23.dp).clipToBounds()) {
        Text(Math.floorMod(current, 10).toString(), Modifier.offset(y = (-23 * fraction).dp), color = color, style = style)
        if (fraction > 0) Text(Math.floorMod(current + 1, 10).toString(), Modifier.offset(y = (23 * (1 - fraction)).dp), color = color, style = style)
    }
}
