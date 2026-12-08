package com.kontur.market

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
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
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    onPeriodChange: (String) -> Unit = {}, initialHint: String? = null, loadedAt: Long = 0L,
) {
    var period by rememberSaveable(initialPeriod) { mutableStateOf(initialPeriod.takeIf { key -> periods.any { it.first == key } } ?: "all") }
    LaunchedEffect(period) { onPeriodChange(period) }
    var fan by rememberListOpen("pilot:open-bets", initialFan)
    var bet by remember { mutableStateOf<Pair<JSONObject, Rect?>?>(null) }
    val hints = remember(initialHint) { NbTooltipState(initialHint) }
    LaunchedEffect(listState.isScrollInProgress, bet) {
        if (listState.isScrollInProgress || bet != null) hints.close()
    }
    BackHandler(fan && bet == null && hints.owner == null) { fan = false }
    NbTooltipHost(hints, Modifier.fillMaxSize()) {
        SitePullBox(isRefreshing = busy && data != null, onRefresh = refresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp).withPanelInset(),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (data == null) {
                    item { if (error != null) PilotLoadError(error, if (includeHeader) refresh else null) else Placeholder(300) }
                    return@LazyColumn
                }
                if (error != null) item(key = "stale") { StaleNote(loadedAt, busy, retry = refresh) }
                val sum = data.summary
                if (includeHeader) item { PilotHeader(data.state, sum, switching, onToggle, onMoney, { open("/ap/rules") }) }
                item { PilotTotals(sum, data.state, period) { period = it } }
                item { OverviewTiles(sum, data.state, period, open, initialDayFlipped) }
                val attention = sum.optJSONArray("attention").list().filter { it.optString("kind") == "leader_out" }
                attention.forEach { row ->
                    item {
                        val shape = RoundedCornerShape(13.dp)
                        val route = marketRoute(row.optString("event_slug"))
                        Row(Modifier.fillMaxWidth().clip(shape).background(PilotGold.copy(alpha = .08f)).border(1.dp, PilotGold.copy(alpha = .19f), shape)
                            .eventLinkPreview(route).clickable { open(route) }.padding(11.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("ⓘ", color = PilotGold, fontSize = 14.sp)
                            Text(Fmt.nameOf(row.optString("player"), row.optString("wallet")) + " вышел из «" + row.optString("title") +
                                "» — наша копия открыта" + if (row.isNull("result")) "" else ": " + row.amount("result", Fmt::signedUsd),
                                Modifier.weight(1f), color = Nb.text2, fontSize = 13.sp)
                            // А3: the player has left — the copy can be sold from here
                            val sell = LocalPilotSell.current
                            val held = pilotLeaderOutBet(row, sum.optJSONArray("open").list())?.takeIf { pilotSaleRow(it) != null }
                            if (sell != null && held != null) NbKey("Продать", small = true, tone = Nb.card, ink = Nb.red) { sell(held) }
                            else Icon(Ic.Next, null, Modifier.size(13.dp), Nb.muted)
                        }
                    }
                }
                val bets = sum.optJSONArray("open").list()
                item {
                    NbCard(Modifier.animateContentSize()) {
                        PilotCardHead("Открытые ставки" + if (bets.isEmpty()) "" else " · ${bets.size}", action = if (bets.size > 3) "Все ${bets.size}" else "Все ставки") {
                            open("/autopilot?tab=bets")
                        }
                        Gap(10)
                        if (bets.isEmpty()) PilotInline("Открытых ставок нет. Новые появятся, когда игроки из состава сделают ставки.")
                        else {
                            // Lab 13 «А1»: totals, three bets, «Ещё 5» opens the list in place (it stays open while the app runs).
                            val cost = bets.sumOf { it.optDouble("cost").takeIf(Double::isFinite) ?: 0.0 }
                            val worth = bets.sumOf { it.optDouble("value").takeIf(Double::isFinite) ?: 0.0 }
                            val payout = bets.sumOf { it.optDouble("shares").takeIf(Double::isFinite) ?: 0.0 }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(Triple("Вложено", Fmt.usd(cost), null), Triple("Стоит сейчас", Fmt.usd(worth), worth - cost),
                                    Triple("При выигрыше", Fmt.usd(payout), null)).forEach { (label, value, sign) ->
                                    Column(Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(Nb.bg2).padding(horizontal = 9.dp, vertical = 7.dp)) {
                                        Text(label, color = Nb.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(value, Modifier.peekAmount(), color = sign?.let(Nb::sign) ?: Nb.text, fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            Gap(6)
                            val shown = if (fan) bets.take(8) else bets.take(3)
                            shown.forEachIndexed { i, row ->
                                OverviewBetRow(row, sum.optLong("at"), i == 0) { bounds -> bet = row to bounds }
                            }
                            if (bets.size > 3) {
                                val extra = minOf(bets.size, 8) - 3
                                NbListToggle(fan, if (fan) "Свернуть" else "Ещё $extra ${pilotPlural(extra, "ставка", "ставки", "ставок")}") { fan = !fan }
                            }
                        }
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
                        ResultDays(raw, api, open, signedOut)
                        ResultWeeks(raw)
                    }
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
    // А2: the result is the large dark tile of the bento; the smaller light tiles follow.
    NbCard(hero = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PilotLabel("Итог", totalHint, Modifier.weight(1f), Nb.heroMuted)
            PeriodScrubber(period, select)
        }
        Gap(3)
        Text(if (total.isFinite()) pilotSigned(total) else "—", Modifier.peekAmount(),
            color = if (!total.isFinite() || total >= 0) Nb.heroGreen else Nb.heroRed, style = Big.copy(fontSize = 34.sp))
        val context = if (period == "all") "закрыто ${if (total.isFinite()) pilotSigned(total - open) else "—"} · открыто ${pilotSigned(open)}"
            else "за " + periods.first { it.first == period }.second.replace("Сутки", "сутки")
        PilotInline((if (percentage.isFinite()) "${Fmt.signedPct(percentage).replace(" ", "")} ${if (period == "all") "к внесённому" else "к капиталу"} · " else "") + context, Nb.heroMuted)
        Gap(3)
        Curve(sum.optJSONArray("curve"), period.removeSuffix("d").toLongOrNull()?.let { sum.optLong("at") - it * 86400 }, hero = true)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            PilotLabel("Спад", riskHint, color = Nb.heroMuted)
            PilotTrack(share, when { share < .6f -> Nb.heroGreen; share < .85f -> Nb.gold; else -> Nb.heroRed }, Modifier.weight(1f), Nb.heroLine)
            Text(current?.let { "${pilotRound(it, 1)}% из ${Fmt.shares(limit)}%" } ?: "ждём оценку",
                color = Nb.heroText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PeriodScrubber(period: String, select: (String) -> Unit) {
    val buttonBounds = remember { mutableStateMapOf<String, Rect>() }
    var hovered by remember { mutableStateOf<String?>(null) }
    var scrubOrigin by remember { mutableStateOf(Offset.Zero) }
    val onPick by rememberUpdatedState(select)
    Row(Modifier.clip(CircleShape).background(Nb.bg2).border(1.dp, Nb.line, CircleShape)
        .onGloballyPositioned { scrubOrigin = it.positionInRoot() }.pointerInput(Unit) {
            fun under(x: Float): String? = buttonBounds.entries.firstOrNull { (_, r) -> x >= r.left && x <= r.right }?.key
            detectHorizontalDragGestures(
                onDragStart = { hovered = under(it.x) },
                onDragEnd = {
                    hovered?.let(onPick)
                    hovered = null
                },
                onDragCancel = { hovered = null },
            ) { change, _ ->
                change.consume()
                hovered = under(change.position.x)
            }
        }.padding(2.dp)) {
        periods.forEach { (key, title) ->
            val active = key == (hovered ?: period)
            Text(title, Modifier.onGloballyPositioned { buttonBounds[key] = it.boundsInRoot().translate(-scrubOrigin) }
                .clip(CircleShape).background(if (active) Nb.brandSoft else Color.Transparent)
                .clickable(role = Role.Tab) { select(key) }.semantics { selected = key == period }.padding(horizontal = 7.dp, vertical = 5.dp),
                color = if (active) Nb.text else Nb.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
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
                        Text(wins?.let { "${(it * 100).roundToInt()}%" } ?: "—", color = Nb.text, fontFamily = Display, fontSize = 20.sp, fontWeight = FontWeight.Bold)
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
                Modifier.peekAmount(), color = Nb.text, fontFamily = Display, fontSize = 24.sp, fontWeight = FontWeight.Bold)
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
                val route = marketRoute(b.optString("event_slug"))
                Row(Modifier.fillMaxWidth().eventLinkPreview(route).clickable { open(route) },
                    horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    SiteEllipsisText(b.optString("title"), Modifier.weight(1f), color = Nb.text2, fontSize = 11.sp, maxLines = 1)
                    Text(b.amount("pnl", Fmt::signedUsd), color = Nb.sign(b.optDouble("pnl")), fontSize = 11.sp)
                }
            }
            Text("Весь журнал ›", Modifier.clickable { open("/autopilot?tab=journal") }, color = Nb.brand, fontSize = 11.sp)
        } else {
            PilotLabel("За сутки", dayHint)
            Text(Fmt.signedUsd(amount), Modifier.peekAmount(), color = Nb.sign(amount), fontFamily = Display, fontSize = 20.sp, fontWeight = FontWeight.Bold)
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
                Text("● $name ${(value / total * 100).roundToInt()}%", color = colors[group * 3 + i], fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    // Lab 13 «В1а»: three best, «Ещё N» opens the rest in place.
    var all by rememberListOpen("pilot:contributions")
    Column(Modifier.animateContentSize(tween(300))) {
    (if (all) rows else rows.take(3)).forEach { (player, copies) ->
        val wallet = player.optString("wallet")
        val pnl = copies.optDouble("pnl")
        Row(Modifier.fillMaxWidth().traderLinkPreview(wallet).clickable { open("/traders/$wallet") }.padding(vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            RemoteImage(player.optString("image"), 24.dp, 12.dp)
            Text(Fmt.nameOf(player.optString("name"), wallet), Modifier.weight(1.3f), color = Nb.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            PilotInline(copies.optDouble("wr").takeIf(Double::isFinite)?.let { "${(it * 100).roundToInt()}%" } ?: "—")
            PilotTrack((abs(pnl) / maximum).toFloat(), Nb.sign(pnl), Modifier.weight(.55f))
            Text(Fmt.signedUsd(pnl), Modifier.peekAmount(), color = Nb.sign(pnl), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    if (rows.size > 3) NbListToggle(all, if (all) "Свернуть" else "Ещё ${rows.size - 3} ${pilotPlural(rows.size - 3, "игрок", "игрока", "игроков")}") { all = !all }
    }
}

@Composable
private fun Curve(raw: JSONArray?, since: Long?, hero: Boolean = false) {
    val all = points(raw)
    val window = if (since == null) all else listOfNotNull(all.lastOrNull { it.first < since }?.let { since to it.second }) + all.filter { it.first >= since }
    val base = if (since == null) 0.0 else window.firstOrNull()?.second ?: 0.0
    val pts = window.map { it.second - base }
    if (pts.size < 2) {
        Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
            PilotInline("Кривая появится после первых часов работы", if (hero) Nb.heroMuted else Nb.muted)
        }
        return
    }
    val lo = minOf(0.0, pts.min())
    val range = (maxOf(0.0, pts.max()) - lo).takeIf { it > 0 } ?: 1.0
    Canvas(Modifier.fillMaxWidth().height(120.dp).blockChartSwipe()) {
        val duration = (window.last().first - window.first().first).coerceAtLeast(1L)
        fun x(i: Int) = 4.dp.toPx() + (size.width - 10.dp.toPx()) * ((window[i].first - window.first().first).toDouble() / duration).toFloat()
        fun y(v: Double) = size.height - 10.dp.toPx() - ((v - lo) / range).toFloat() * (size.height - 24.dp.toPx())
        val line = Path()
        pts.forEachIndexed { i, v -> if (i == 0) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v)) }
        val area = Path().apply { addPath(line); lineTo(x(pts.lastIndex), y(0.0)); lineTo(x(0), y(0.0)); close() }
        val color = if (pts.last() >= 0) (if (hero) Nb.heroGreen else Nb.green) else (if (hero) Nb.heroRed else Nb.red)
        drawLine((if (hero) Nb.heroText else Nb.text).copy(alpha = .16f), Offset(0f, y(0.0)), Offset(size.width, y(0.0)), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = .28f), Color.Transparent)))
        drawPath(line, color, style = Stroke(width = 2.2.dp.toPx(), join = StrokeJoin.Round))
        val last = Offset(x(pts.lastIndex), y(pts.last()))
        drawCircle(if (hero) Nb.heroBottom else Nb.bg, 4.5.dp.toPx(), last)
        drawCircle(color, 3.5.dp.toPx(), last)
    }
}

/** Lab 13 «В2а»: under the bars, weeks that open into their days; three latest weeks, older ones behind «Ещё». */
@Composable
private fun ResultWeeks(days: List<Pair<Long, Double>>) {
    if (days.size < 2) return
    val zone = java.time.ZoneId.systemDefault()
    val weeks = days.groupBy { (t, _) ->
        java.time.Instant.ofEpochSecond(t).atZone(zone).toLocalDate().with(java.time.DayOfWeek.MONDAY)
    }.toSortedMap(compareByDescending { it }).toList()
    var older by rememberListOpen("pilot:weeks:older")
    val months = java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.forLanguageTag("ru-RU"))
    val dayName = java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM", java.util.Locale.forLanguageTag("ru-RU"))
    Gap(8)
    Column(Modifier.animateContentSize(tween(300)).pinchFold(weeks.map { "pilot:week:" + it.first }), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        (if (older) weeks else weeks.take(3)).forEachIndexed { index, (monday, list) ->
            var open by rememberListOpen("pilot:week:$monday", index == 0)
            val total = list.sumOf { it.second }
            val sunday = monday.plusDays(6)
            NbFoldGroup("${monday.format(months)} – ${sunday.format(months)}".replace(".", ""),
                "${list.size} ${pilotPlural(list.size, "день", "дня", "дней")} · ${list.count { it.second > 0 }} в плюс",
                open, { open = !open },
                right = { Text(Fmt.signedUsd(total), Modifier.peekAmount(), color = Nb.sign(total), fontSize = 13.sp, fontWeight = FontWeight.Bold) }) {
                list.sortedByDescending { it.first }.forEach { (t, v) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(java.time.Instant.ofEpochSecond(t).atZone(zone).format(dayName).replaceFirstChar { it.uppercase() },
                            Modifier.weight(1f), color = Nb.text2, fontSize = 13.sp)
                        Text(Fmt.signedUsd(v), Modifier.peekAmount(), color = Nb.sign(v), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if (weeks.size > 3) NbListToggle(older, if (older) "Свернуть" else "Ещё ${weeks.size - 3} ${pilotPlural(weeks.size - 3, "неделя", "недели", "недель")}") { older = !older }
    }
}

/** Ж6: slide a finger along the bars — the day under it is named above with its result, a tick per day; a tap opens its bets. */
@Composable
private fun ResultDays(days: List<Pair<Long, Double>>, api: Api? = null, open: (String) -> Unit = {}, signedOut: () -> Unit = {},
    initialHover: Int? = null) {
    if (days.isEmpty()) { PilotInline("По дням появится после первого дня работы."); return }
    val feel = rememberFeel()
    var hover by remember(days.size) { mutableStateOf(initialHover) }
    var chosen by remember { mutableStateOf<Pair<Long, Double>?>(null) }
    val peak = days.maxOf { abs(it.second) }.coerceAtLeast(.01)
    val shown = hover?.let(days::getOrNull)
    Row(Modifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically) {
        if (shown != null) {
            Text(pilotDate(shown.first, "EEEE, d MMMM").replaceFirstChar { it.uppercase() }, Modifier.weight(1f), color = Nb.text2, fontSize = 12.5.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Fmt.signedUsd(shown.second), Modifier.peekAmount(), color = Nb.sign(shown.second), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        } else PilotInline("Проведите пальцем по дням · нажмите, чтобы увидеть ставки дня")
    }
    Gap(4)
    Canvas(Modifier.fillMaxWidth().height(96.dp)
        .semantics { contentDescription = "Итог по дням: ${days.size} дн., ${days.count { it.second > 0 }} в плюс" }
        .pointerInput(days) {
            fun index(x: Float) = (x * days.size / size.width.coerceAtLeast(1)).toInt().coerceIn(days.indices)
            detectHorizontalDragGestures(onDragEnd = { hover = null }, onDragCancel = { hover = null }) { change, _ ->
                change.consume()
                val i = index(change.position.x)
                if (i != hover) { hover = i; feel(Feel.Tick) }
            }
        }
        .pointerInput(days) {
            detectTapGestures { point ->
                val i = (point.x * days.size / size.width.coerceAtLeast(1)).toInt().coerceIn(days.indices)
                hover = i
                chosen = days[i]
            }
        }) {
        val w = size.width / days.size
        val mid = size.height / 2
        drawLine(Nb.text.copy(alpha = .18f), Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
        days.forEachIndexed { i, (_, v) ->
            val h = ((abs(v) / peak).toFloat() * (mid - 3.dp.toPx())).coerceAtLeast(1.2.dp.toPx())
            val tone = if (v >= 0) Nb.green else Nb.red
            if (i == hover) drawRect(Nb.brand.copy(alpha = .12f), Offset(i * w, 0f), Size(w, size.height))
            drawRect(if (hover == null || i == hover) tone else tone.copy(alpha = .45f), Offset((i + .12f) * w, if (v >= 0) mid - h else mid), Size(w * .76f, h))
        }
    }
    chosen?.let { day -> if (api != null) PilotDayBets(api, day, open, signedOut) { chosen = null; hover = null } }
}

/** Ж6: the autopilot's copies closed on one day, from /api/autopilot/bets. */
@Composable
private fun PilotDayBets(api: Api, day: Pair<Long, Double>, open: (String) -> Unit, signedOut: () -> Unit, close: () -> Unit) {
    val closed = rememberLoad(api.base, everySec = Int.MAX_VALUE, onSignedOut = signedOut) {
        (api.get("/api/autopilot/bets?status=closed") as? JSONArray).list()
    }
    val rows = closed.data?.let { pilotBetsOfDay(it, day.first) }
    NbSheet(pilotDate(day.first, "d MMMM") + " · " + Fmt.signedUsd(day.second), close, tall = true) {
        when {
            rows == null -> if (closed.error != null) PilotLoadError(closed.error ?: "") else TableSkeleton()
            rows.isEmpty() -> PilotInline("В этот день копии не закрывались — итог дня дала переоценка открытых ставок.")
            else -> rows.forEach { b ->
                val pnl = b.optDouble("pnl")
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                    close(); open(marketRoute(b.optString("event_slug")))
                }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(b.optString("title"), color = Nb.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Text(eventOutcome(b.optString("outcome")) + " · " + Fmt.nameOf(b.optString("player"), b.optString("wallet")),
                            color = Nb.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(if (pnl.isFinite()) Fmt.signedUsd(pnl) else "—", Modifier.peekAmount(), color = Nb.sign(pnl), fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** Copies whose «closed» time falls on the same local day as [dayStart] (seconds). */
internal fun pilotBetsOfDay(rows: List<JSONObject>, dayStart: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<JSONObject> {
    val day = java.time.Instant.ofEpochSecond(dayStart).atZone(zone).toLocalDate()
    return rows.filter { b ->
        val at = b.optDouble("closed")
        at.isFinite() && at > 0 && java.time.Instant.ofEpochSecond(at.toLong()).atZone(zone).toLocalDate() == day
    }.sortedByDescending { abs(it.optDouble("pnl", 0.0)) }
}

@Composable
internal fun PilotLabel(label: String, hint: String, modifier: Modifier = Modifier, color: Color = Nb.muted) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        NbHint(label, hint)
    }
}

@Composable
internal fun PilotInline(text: String, color: Color = Nb.muted) = Text(text, color = color, fontSize = 12.sp, lineHeight = 15.sp)

@Composable
private fun PilotCardHead(title: String, hint: String? = null, action: String, open: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        hint?.let { NbHint(title, it) }
        Spacer(Modifier.weight(1f))
        Text("$action ›", Modifier.clickable(onClick = open).padding(vertical = 3.dp), color = Nb.brand, fontSize = 12.sp)
    }
}

@Composable
internal fun PilotTrack(ratio: Float, color: Color, modifier: Modifier = Modifier, track: Color = Nb.line) {
    Box(modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(track)) {
        if (ratio > 0) Box(Modifier.fillMaxWidth(ratio.coerceIn(0f, 1f)).fillMaxHeight().background(color, CircleShape))
    }
}

internal fun pilotRound(value: Double, fraction: Int) =
    Fmt.shares(java.math.BigDecimal.valueOf(value).setScale(fraction, java.math.RoundingMode.HALF_UP).toDouble())

private fun pilotSigned(value: Double) = if (DisplayPrefs.masked) Fmt.usd(value)
    else (if (value >= 0) "+" else "") + Fmt.usd(value)

@Composable
internal fun PilotLoadError(message: String, retry: (() -> Unit)? = null) {
    NbErrorRow(message, retry)
}

private fun Modifier.blockChartSwipe(): Modifier = pointerInput(Unit) {
    detectHorizontalDragGestures { change, _ -> change.consume() }
}

private fun Modifier.pilotFlip(angle: Float, back: Boolean): Modifier = graphicsLayer {
    rotationY = if (back) angle - 180 else angle
    cameraDistance = 12f * density
}
