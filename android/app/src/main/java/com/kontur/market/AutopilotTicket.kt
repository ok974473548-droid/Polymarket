package com.kontur.market

import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
internal fun OverviewTicket(bet: JSONObject, now: Long, open: (Rect?) -> Unit) {
    val shape = RoundedCornerShape(15.dp)
    val payout = bet.optDouble("shares")
    val value = bet.optDouble("value")
    val entry = bet.optDouble("entry")
    val price = bet.optDouble("price")
    val until = pilotSettlement(bet.optLong("end"), now)
    var bounds by remember { mutableStateOf<Rect?>(null) }
    Column(Modifier.fillMaxWidth().clip(shape).background(Nb.cardTop).border(1.dp, Nb.line, shape)
        .onGloballyPositioned { bounds = it.boundsInWindow() }.clickable { open(bounds) }.padding(horizontal = 12.dp, vertical = 9.dp)) {
        PilotBetHeader(bet, false)
        Gap(5)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PilotInline("${pilotPrice(entry)} → ${pilotPrice(price)}")
            BoxWithConstraints(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(Nb.line)) {
                if (entry.isFinite() && price.isFinite()) {
                    val lo = minOf(entry, price).coerceIn(0.0, 1.0).toFloat()
                    val hi = maxOf(entry, price).coerceIn(0.0, 1.0).toFloat()
                    Box(Modifier.offset(x = maxWidth * lo).width(maxWidth * (hi - lo)).fillMaxHeight()
                        .background(if (price >= entry) Nb.green else Nb.red))
                }
            }
        }
        Gap(7)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PilotTicketValue("Ставка", bet.amount("cost"), Modifier.weight(1f))
            PilotTicketValue("Сейчас", bet.amount("value"), Modifier.weight(1f), bet.optDouble("result"))
            PilotPayoutRing(value, payout, 29)
            PilotTicketValue(if (until == "решается") "Итог" else "Выплата",
                if (until == "решается") until else bet.amount("shares", { Fmt.wholeMoney(it) }))
        }
    }
}

/** Lab 13 «Б1»: one bet on one line — small picture, title, side · player · settles; on the right its worth now and the gain or loss. */
@Composable
internal fun OverviewBetRow(bet: JSONObject, now: Long, first: Boolean, open: (Rect?) -> Unit) {
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val result = bet.optDouble("result")
    val until = pilotSettlement(bet.optLong("end"), now)
    val outcome = when (bet.optString("outcome").lowercase()) { "yes" -> "Да"; "no" -> "Нет"; else -> bet.optString("outcome") }
    Column {
        if (!first) Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp))
            .onGloballyPositioned { bounds = it.boundsInWindow() }.clickable { open(bounds) }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RemoteImage(bet.optString("image"), 34.dp, 9.dp)
            Column(Modifier.weight(1f)) {
                Text(bet.optString("title"), color = Nb.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(outcome, color = if (outcome.equals("Нет", true)) Nb.red else Nb.green, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    val tail = listOfNotNull(Fmt.nameOf(bet.optString("player"), bet.optString("wallet")).ifBlank { null },
                        when (until) { "—" -> null; "решается", "сегодня", "завтра" -> until; else -> "через $until" })
                    Text(tail.joinToString(" · ", prefix = "· "), Modifier.weight(1f, fill = false), color = Nb.muted, fontSize = 11.5.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(bet.amount("value"), Modifier.peekAmount(), color = Nb.text, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                if (result.isFinite()) Text(Fmt.signedUsd(result), Modifier.peekAmount(), color = Nb.sign(result), fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PilotBetHeader(bet: JSONObject, full: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RemoteImage(bet.optString("image"), if (full) 44.dp else 34.dp, 8.dp)
        Column(Modifier.weight(1f)) {
            SiteEllipsisText(bet.optString("title"), color = Nb.text, fontSize = if (full) 17.sp else 14.sp, fontWeight = FontWeight.Bold,
                maxLines = if (full) Int.MAX_VALUE else 2)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val outcome = when (bet.optString("outcome").lowercase()) { "yes" -> "Да"; "no" -> "Нет"; else -> bet.optString("outcome") }
                Text(outcome, color = if (outcome.equals("Нет", true)) Nb.red else Nb.green, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
                Text(Fmt.nameOf(bet.optString("player"), bet.optString("wallet")), color = Nb.muted, fontSize = 11.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (bet.optBoolean("leader_out")) Text("игрок вышел", color = PilotGold, fontSize = 11.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun PilotTicketValue(label: String, value: String, modifier: Modifier = Modifier, result: Double = Double.NaN) {
    Column(modifier) {
        Text(label, color = Nb.muted, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(value, Modifier.peekAmount(), color = if (result.isFinite()) Nb.sign(result) else Nb.text, fontSize = 12.sp,
            fontWeight = FontWeight.Bold, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PilotPayoutRing(value: Double, payout: Double, diameter: Int) {
    val share = if (value.isFinite() && payout > 0.0) (value / payout).toFloat().coerceIn(0f, 1f) else 0f
    Canvas(Modifier.size(diameter.dp)) {
        val width = if (diameter > 60) 5.dp.toPx() else 3.5.dp.toPx()
        val inset = width / 2 + 2.dp.toPx()
        val radius = (size.width - inset * 2).coerceAtLeast(0f)
        val bounds = Size(radius, radius)
        val pos = Offset(inset, inset)
        val style = Stroke(width, cap = StrokeCap.Round)
        drawArc(Nb.line, -90f, 360f, false, pos, bounds, style = style)
        if (share > 0) drawArc(Nb.grad, -90f, 360f * share, false, pos, bounds, style = style)
    }
}

@Composable
internal fun PilotBetDetails(api: Api?, bet: JSONObject, now: Long, close: () -> Unit, open: (String) -> Unit, signedOut: () -> Unit, from: Rect? = null) {
    val token = bet.optString("token_id")
    val prices = if (api != null && token.isNotBlank()) rememberLoad(api.base, token, everySec = 3600, onSignedOut = signedOut) {
        val response = api.get("/api/prices?token=${Uri.encode(token)}&window=1w")
        val rows = when (response) { is JSONArray -> response; is JSONObject -> response.optJSONArray("data"); else -> null }
        val out = buildList {
            if (rows != null) for (i in 0 until rows.length()) {
                val pair = rows.optJSONArray(i)
                val obj = rows.optJSONObject(i)
                val t = pair?.optLong(0) ?: obj?.optLong("t") ?: 0L
                val p = pair?.optDouble(1) ?: obj?.optDouble("p") ?: Double.NaN
                if (p.isFinite()) add(t to p)
            }
        }
        out
    }.data else null
    val morph = from != null && !LocalStill.current
    val progress = remember { Animatable(if (morph) 0f else 1f) }
    val scope = rememberCoroutineScope()
    var bounds by remember { mutableStateOf<Rect?>(null) }
    var reversing by remember { mutableStateOf(false) }
    LaunchedEffect(morph, bounds != null) {
        if (morph && bounds != null) progress.animateTo(1f, tween(420, easing = siteEnter))
    }
    fun closeBack() {
        if (reversing) return
        if (!morph) { close(); return }
        reversing = true
        scope.launch {
            progress.animateTo(0f, tween(260, easing = siteExit))
            close()
        }
    }
    val transform = if (!morph || from == null) Modifier else Modifier
        .graphicsLayer {
            val target = bounds
            if (target != null && target.width > 0 && target.height > 0) {
                val rest = 1f - progress.value
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = 1f + (from.width / target.width - 1f) * rest
                scaleY = 1f + (from.height / target.height - 1f) * rest
                translationX = (from.left - target.left) * rest
                translationY = (from.top - target.top) * rest
                alpha = .6f + .4f * progress.value
            }
        }
        .onGloballyPositioned { coordinates ->
            if (bounds == null && coordinates.size.height > 0) bounds = coordinates.boundsInWindow()
        }
    NbSheet(bet.optString("title"), close, hideHeader = true, modifier = transform, enterFromBottom = !morph,
        containerColor = Nb.card, bodySpacing = 0.dp, bodyPadding = PaddingValues(18.dp), onDismissRequest = ::closeBack) {
        val sellBet = LocalPilotSell.current
        PilotBetDetailsBody(bet, now, prices.orEmpty(), ::closeBack, { destination -> close(); open(destination) },
            sell = sellBet?.takeIf { pilotSaleRow(bet) != null }?.let { go -> { close(); go(bet) } })
    }
}

@Composable
internal fun PilotBetDetailsBody(
    bet: JSONObject, now: Long, prices: List<Pair<Long, Double>>, close: () -> Unit, open: (String) -> Unit,
    sell: (() -> Unit)? = null,
) {
    val value = bet.optDouble("value")
    val payout = bet.optDouble("shares")
    val entry = bet.optDouble("entry")
    val price = bet.optDouble("price")
    val result = bet.optDouble("result")
    val until = pilotSettlement(bet.optLong("end"), now)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.weight(1f)) { PilotBetHeader(bet, true) }
        Text("×", Modifier.semantics { contentDescription = "Закрыть" }.clickable(onClick = close).padding(horizontal = 8.dp),
            color = Nb.muted, fontSize = 24.sp)
    }
    Gap(12)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)) {
        PilotPayoutRing(value, payout, 120)
        Column {
            Text(if (payout > 0 && value.isFinite()) "${(value / payout * 100).roundToInt()}%" else "—",
                color = Nb.text, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            Text("выплаты уже стоит", color = Nb.muted, fontSize = 13.sp)
        }
    }
    Gap(12)
    val values = listOf(
        "Вход → сейчас" to "${pilotPrice(entry)} → ${pilotPrice(price)}",
        "Ставка" to bet.amount("cost"),
        "Стоит сейчас" to (bet.amount("value") + if (result.isFinite()) "  " + Fmt.signedUsd(result) else ""),
        "При выигрыше" to (bet.amount("shares") + if (entry > 0) "  ×" + Fmt.shares(1.0 / entry) else ""),
        "Итог" to (if (until in setOf("решается", "—", "сегодня", "завтра")) until else "через $until"),
    )
    values.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (label, data) ->
                val shape = RoundedCornerShape(12.dp)
                Column(Modifier.weight(1f).clip(shape).background(Nb.cardTop).border(1.dp, Nb.line, shape).padding(vertical = 10.dp, horizontal = 12.dp)) {
                    Text(label, color = Nb.muted, fontSize = 11.5.sp)
                    Text(data, Modifier.peekAmount(), color = if (label == "Стоит сейчас") Nb.sign(result) else Nb.text,
                        fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
        Gap(8)
    }
    if (prices.size > 1) {
        Gap(8)
        val lo = prices.minOf { it.second }
        val hi = prices.maxOf { it.second }
        val t0 = prices.first().first
        val range = (prices.last().first - t0).coerceAtLeast(1)
        val priceRange = (hi - lo).takeIf { it > 0 } ?: 1.0
        Box {
            Canvas(Modifier.fillMaxWidth().height(90.dp)) {
                fun y(p: Double) = size.height - 6.dp.toPx() - ((p - lo) / priceRange).toFloat() * (size.height - 14.dp.toPx())
                val curve = Path()
                prices.forEachIndexed { i, (t, p) ->
                    val x = 2.dp.toPx() + ((t - t0).toDouble() / range).toFloat() * (size.width - 4.dp.toPx())
                    if (i == 0) curve.moveTo(x, y(p)) else curve.lineTo(x, y(p))
                }
                drawPath(curve, if (price >= entry) Nb.green else Nb.red, style = Stroke(2.dp.toPx()))
                if (entry in lo..hi) drawLine(Nb.text.copy(alpha = .35f), Offset(0f, y(entry)), Offset(size.width, y(entry)),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
            }
            if (entry in lo..hi) {
                val offset = 78f - ((entry - lo) / priceRange).toFloat() * 76f
                Text("вход ${pilotPrice(entry)}", Modifier.align(Alignment.TopEnd).offset(y = offset.dp).padding(end = 3.dp),
                    color = Nb.muted, fontSize = 10.sp)
            }
        }
    }
    Gap(10)
    val slug = bet.optString("event_slug")
    val route = marketRoute(slug)
    val page = LocalOpenPage.current ?: open
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // А2: the bet can be sold right here, from the autopilot's account
        if (sell != null) NbSheetButton("Продать", Modifier.weight(1f), primary = false, danger = true, onClick = sell)
        if (sell != null) NbSheetButton("Открыть рынок", Modifier.weight(1f).eventLinkPreview(route), enabled = slug.isNotBlank()) { page(route) }
        else BrandButton("Открыть рынок", Modifier.weight(1f).eventLinkPreview(route), enabled = slug.isNotBlank()) { page(route) }
    }
}

private fun pilotPrice(p: Double) = if (p.isFinite()) "${(p * 100).roundToInt()}¢" else "—"

private fun pilotSettlement(end: Long, now: Long): String {
    if (end <= 0) return "—"
    val days = (end - now) / 86400.0
    return when {
        days < 0 -> "решается"
        days < 1 -> "сегодня"
        days < 2 -> "завтра"
        days < 60 -> "${days.roundToInt()} дн."
        else -> "${(days / 30).roundToInt()} мес."
    }
}
