package com.kontur.market

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Lab 14: the event chart on an even time grid. Every line is resampled to [CHART_STEPS] moments and lightly smoothed
 * (Д1а), so a period change can morph old values into new ones point by point (Д3а).
 */
internal class ChartFrame(
    val t0: Long, val t1: Long, val names: List<String>, val colors: List<Color>, val previous: List<Boolean>,
    /** Values per line, NaN before a line has its first price. */
    val values: List<DoubleArray>, val lo: Double, val hi: Double,
    /** The same moments without smoothing — the numbers shown for a moment are real prices. */
    val raw: List<DoubleArray> = values,
) {
    val leader: Int = values.indices.filter { !previous[it] }.maxByOrNull { values[it].lastFinite() } ?: 0
    fun timeAt(f: Float): Long = t0 + ((t1 - t0) * f.toDouble()).toLong()
}

internal const val CHART_STEPS = 120

private fun DoubleArray.lastFinite(): Double = lastOrNull { it.isFinite() } ?: 0.0

/** The price held at each of [steps] evenly spaced moments; NaN before the first point. */
internal fun chartResample(points: List<Pair<Long, Double>>, t0: Long, t1: Long, steps: Int = CHART_STEPS): DoubleArray {
    var j = -1
    return DoubleArray(steps) { i ->
        val t = t0 + (t1 - t0) * i / (steps - 1).toDouble()
        while (j + 1 < points.size && points[j + 1].first <= t + 1e-6) j++
        if (j < 0) Double.NaN else points[j].second
    }
}

/** A centred average of five steps — removes the saw without lagging; the last value stays exact. */
internal fun chartSmooth(values: DoubleArray): DoubleArray = DoubleArray(values.size) { i ->
    if (!values[i].isFinite() || i == values.lastIndex) values[i]
    else {
        val near = (maxOf(0, i - 2)..minOf(values.lastIndex, i + 2)).map { values[it] }.filter { it.isFinite() }
        near.average()
    }
}

internal fun chartFrame(lines: List<Line>): ChartFrame? {
    val shown = lines.filter { it.points.size >= 2 }
    if (shown.isEmpty()) return null
    val t0 = shown.minOf { it.points.first().first }
    val t1 = shown.maxOf { it.points.last().first }.coerceAtLeast(t0 + 1)
    val raw = shown.map { chartResample(it.points, t0, t1) }
    val values = raw.map(::chartSmooth)
    val lo0 = shown.minOf { l -> l.points.minOf { it.second } }
    val hi0 = shown.maxOf { l -> l.points.maxOf { it.second } }
    // the axis keeps at least 20 points of range, rounded to 10 — like the site's chart
    val mid = (lo0 + hi0) / 2
    val half = maxOf((hi0 - lo0) / 2 + 0.02, 0.10)
    val lo = (floor((mid - half) * 10) / 10).coerceAtLeast(0.0)
    val hi = (ceil((mid + half) * 10) / 10).coerceAtMost(1.0)
    return ChartFrame(t0, t1, shown.map { it.name }, shown.map { it.color }, shown.map { it.previous }, values, lo, hi, raw)
}

/**
 * Shares of each moment for the stacked view: the four largest outcomes at their real prices, everything else —
 * the other lines and the outcomes without a line — as one grey band up to 100%. Only when prices add up to more
 * than 100% are they scaled down.
 */
internal fun chartShares(frame: ChartFrame): Pair<List<Int>, List<DoubleArray>> {
    val current = frame.values.indices.filter { !frame.previous[it] }
    val top = current.sortedByDescending { frame.values[it].lastFinite() }.take(4)
    val bands = top.map { k -> DoubleArray(CHART_STEPS) { i -> frame.values[k][i].takeIf { it.isFinite() } ?: 0.0 } }
    val rest = DoubleArray(CHART_STEPS)
    for (i in 0 until CHART_STEPS) {
        val sum = bands.sumOf { it[i] }
        if (sum > 1) bands.forEach { it[i] = it[i] / sum } else rest[i] = 1 - sum
    }
    return top to (bands + listOf(rest))
}

private val chartRest = Color(0xFF8E86A3)

/**
 * Г1 / Г3: the chance chart on the dark card. Smooth lines with a soft fill under the leader, or — for outcomes that
 * share 100% — bands of shares. The finger moves a cursor; the values of that moment stand in a strip above the chart
 * (Д2а), never under the finger.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EventChart(lines: List<Line>, shares: Boolean, onCursor: ((Double?) -> Unit)? = null, marks: List<ChartMark> = emptyList()) {
    val height = 300.dp
    val target = remember(lines) { chartFrame(lines) }
    if (target == null) {
        Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(12.dp)).background(Color(0x14FFFFFF)),
            contentAlignment = Alignment.Center) {
            Text("Истории цены за этот период нет", color = Nb.heroMuted, fontSize = 13.sp)
        }
        return
    }
    // Д3а: the previous frame flows into the new one over 0.3 s
    val still = LocalStill.current
    var from by remember { mutableStateOf<ChartFrame?>(null) }
    var drawn by remember { mutableStateOf(target) }
    val morph = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (drawn !== target) {
            from = drawn
            drawn = target
            if (still) morph.snapTo(1f) else { morph.snapTo(0f); morph.animateTo(1f, tween(300, easing = siteEnter)) }
        }
    }
    // Доли by default only when the drawn outcomes hold most of the 100%; the switch overrides it
    var chosen by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val bands = shares && target.previous.count { !it } >= 3
    val covered = target.values.indices.filter { !target.previous[it] }.sumOf { target.values[it].lastFinite() }
    val stacked = chosen ?: (covered >= .6)
    val showShares = bands && stacked
    var touch by remember(lines) { mutableStateOf<Float?>(null) }
    val cursorCallback by rememberUpdatedState(onCursor)
    val cursorIndex = touch?.let { Math.round(it * (CHART_STEPS - 1)) }
    val cursor = cursorIndex?.let { i -> target.values.indices.firstOrNull { !target.previous[it] }?.let { target.raw[it][i] } }
        ?.takeIf { it.isFinite() }
    LaunchedEffect(cursor) { cursorCallback?.invoke(cursor) }
    DisposableEffect(Unit) { onDispose { cursorCallback?.invoke(null) } }
    val (topShares, shareBands) = remember(target) { chartShares(target) }
    val labelWidth = 104.dp

    Column {
        // Д2а: the strip — the moment and every outcome's value at it; the same height with or without a finger
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // С9: under the finger near one of the person's trades, the strip names it
            val near = cursorIndex?.let { i -> chartMarkNear(marks, target, i) }
            Text(near?.text ?: cursorIndex?.let { SimpleDateFormat("d MMM, HH:mm", Locale("ru")).format(Date(target.timeAt(touch!!) * 1000)) }
                ?: "Сейчас", Modifier.weight(1f), color = if (near != null) Nb.heroText else Nb.heroMuted, fontSize = 11.5.sp, maxLines = 2)
            if (bands) ChartModeSwitch(stacked) { chosen = it }
        }
        Gap(4)
        val order = if (showShares) topShares else target.values.indices.filter { !target.previous[it] }
            .sortedByDescending { target.values[it].lastFinite() }.take(6)
        // one outcome: the large figure above the chart already follows the finger, the strip keeps only the moment
        if (order.size > 1) FlowRow(Modifier.fillMaxWidth().heightIn(min = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            order.forEachIndexed { rank, k ->
                val i = cursorIndex ?: (CHART_STEPS - 1)
                val v = if (showShares) shareBands[rank][i] else target.raw[k][i]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(target.colors[k]))
                    Spacer(Modifier.width(4.dp))
                    Text(target.names[k].take(16), color = Nb.heroMuted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(4.dp))
                    Text(if (v.isFinite()) eventPercent(v) else "—", color = Nb.heroText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Gap(6)
        Canvas(
            Modifier.fillMaxWidth().height(height)
                .semantics { contentDescription = "График вероятности исходов" }
                .handlesOwnPull().pointerInput(lines) {
                    detectDragGestures(onDragEnd = { touch = null }, onDragCancel = { touch = null }) { ch, _ ->
                        touch = (ch.position.x / (size.width - labelWidth.toPx()).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    }
                }
                .pointerInput(lines) {
                    detectTapGestures(onPress = {
                        touch = (it.x / (size.width - labelWidth.toPx()).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        tryAwaitRelease()
                        touch = null
                    })
                }
                .pointerInput(lines) {
                    // a mouse or stylus hovering moves the cursor too
                    awaitPointerEventScope {
                        while (true) {
                            val input = awaitPointerEvent()
                            val mouse = input.changes.firstOrNull { it.type == PointerType.Mouse } ?: continue
                            when (input.type) {
                                PointerEventType.Exit -> touch = null
                                PointerEventType.Enter, PointerEventType.Move -> touch =
                                    (mouse.position.x / (size.width - labelWidth.toPx()).coerceAtLeast(1f)).coerceIn(0f, 1f)
                            }
                        }
                    }
                },
        ) {
            val p = morph.value
            val old = from?.takeIf { p < 1f }
            val w = (size.width - labelWidth.toPx()).coerceAtLeast(1f)
            val h = size.height - 18.dp.toPx()
            val lo = if (showShares) 0.0 else old?.let { lerp(it.lo, target.lo, p) } ?: target.lo
            val hi = if (showShares) 1.0 else old?.let { lerp(it.hi, target.hi, p) } ?: target.hi
            val x = { i: Int -> i * w / (CHART_STEPS - 1) }
            val y = { v: Double -> (h - 4f - ((v - lo) / (hi - lo)).toFloat() * (h - 8f)) }
            fun value(k: Int, i: Int): Double {
                val now = target.values[k][i]
                val before = old?.let { f -> f.names.indexOf(target.names[k]).takeIf { it >= 0 }?.let { f.values[it][i] } }
                return if (before != null && before.isFinite() && now.isFinite()) lerp(before, now, p) else now
            }
            chartGrid(lo, hi, w, h, y)
            val muted = Nb.heroMuted.toArgb()
            drawContext.canvas.nativeCanvas.drawText(SimpleDateFormat("d MMM", Locale("ru")).format(Date(target.t0 * 1000)), 0f,
                size.height - 2.dp.toPx(), android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = muted; textSize = 10.sp.toPx()
                })
            val tags = mutableListOf<Triple<String, Color, Pair<Float, Double>>>()
            if (showShares) {
                // Г3: bands from the leader at the bottom up, each edge a smooth curve
                var base = DoubleArray(CHART_STEPS)
                shareBands.forEachIndexed { rank, band ->
                    val top = DoubleArray(CHART_STEPS) { base[it] + band[it] }
                    val up = (0 until CHART_STEPS).map { Offset(x(it), y(top[it])) }
                    val down = (0 until CHART_STEPS).reversed().map { Offset(x(it), y(base[it])) }
                    val path = smoothPath(up)
                    path.lineTo(down.first().x, down.first().y)
                    down.drop(1).forEach { path.lineTo(it.x, it.y) }
                    path.close()
                    val color = topShares.getOrNull(rank)?.let { target.colors[it] } ?: chartRest
                    drawPath(path, color.copy(alpha = if (rank == 0) .85f else if (rank >= topShares.size) .22f else .7f))
                    val name = topShares.getOrNull(rank)?.let { target.names[it] } ?: "Остальные"
                    if (band.last() >= .05) tags += Triple(name, color, y((base.last() + top.last()) / 2) to band.last())
                    base = top
                }
            } else {
                val leader = target.leader
                target.values.indices.sortedBy { if (it == leader) 1 else 0 }.forEach { k ->
                    val pts = (0 until CHART_STEPS).mapNotNull { i -> value(k, i).takeIf { it.isFinite() }?.let { Offset(x(i), y(it)) } }
                    if (pts.size < 2) return@forEach
                    val path = smoothPath(pts)
                    val color = target.colors[k]
                    if (k == leader) {
                        val fill = smoothPath(pts).apply { lineTo(pts.last().x, h); lineTo(pts.first().x, h); close() }
                        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = .32f), color.copy(alpha = 0f)), 0f, h))
                    }
                    drawPath(path, if (target.previous[k]) color.copy(alpha = .6f) else color,
                        style = Stroke((if (k == leader) 2.4 else 1.6).dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round,
                            pathEffect = if (target.previous[k]) PathEffect.dashPathEffect(floatArrayOf(4f, 8f)) else null))
                    drawCircle(color, 3.5.dp.toPx(), pts.last())
                    if (!target.previous[k]) tags += Triple(target.names[k], color, pts.last().y to target.values[k].lastFinite())
                }
            }
            chartTags(tags, w, h)
            if (!showShares) marks.forEach { m ->
                val k = target.names.indexOf(m.line).takeIf { it >= 0 && !target.previous[it] } ?: return@forEach
                if (m.at < target.t0 || m.at > target.t1) return@forEach
                val at = Offset(w * (m.at - target.t0).toFloat() / (target.t1 - target.t0).toFloat(), y(m.chance))
                drawCircle(Color(0xFF1C1726), 6.dp.toPx(), at)
                drawCircle(if (m.buy) Nb.heroGreen else Nb.heroRed, 4.dp.toPx(), at)
                drawCircle(target.colors[k], 1.6.dp.toPx(), at)
            }
            cursorIndex?.let { i ->
                drawLine(Nb.heroText.copy(alpha = .7f), Offset(x(i), 0f), Offset(x(i), h), 1.dp.toPx())
                if (!showShares) target.values.indices.forEach { k ->
                    val v = target.values[k][i]
                    if (v.isFinite()) {
                        drawCircle(Color(0xFF1C1726), 5.dp.toPx(), Offset(x(i), y(v)))
                        drawCircle(target.colors[k], 3.5.dp.toPx(), Offset(x(i), y(v)))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChartModeSwitch(stacked: Boolean, choose: (Boolean) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x14FFFFFF)).padding(2.dp)) {
        listOf(false to "Линии", true to "Доли").forEach { (value, label) ->
            val on = stacked == value
            Text(label, Modifier.clip(RoundedCornerShape(8.dp)).background(if (on) Color(0x29FFFFFF) else Color.Transparent)
                .semantics { selected = on }
                .clickable(role = Role.Tab) { choose(value) }.padding(horizontal = 10.dp, vertical = 6.dp),
                color = if (on) Nb.heroText else Nb.heroMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun lerp(a: Double, b: Double, f: Float) = a + (b - a) * f

/** A curve through the points with control points halfway along x — smooth, and it never overshoots a value. */
internal fun smoothPath(pts: List<Offset>): Path = Path().apply {
    moveTo(pts[0].x, pts[0].y)
    for (i in 1 until pts.size) {
        val a = pts[i - 1]
        val b = pts[i]
        val mx = (a.x + b.x) / 2
        cubicTo(mx, a.y, mx, b.y, b.x, b.y)
    }
}

private fun DrawScope.chartGrid(lo: Double, hi: Double, w: Float, h: Float, y: (Double) -> Float) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(4f, 8f))
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = Nb.heroMuted.toArgb(); textSize = 10.sp.toPx()
    }
    val step = if (hi - lo > 0.5) 0.2 else 0.1
    var g = lo
    while (g <= hi + 1e-9) {
        drawLine(Nb.heroLine, Offset(0f, y(g)), Offset(size.width - 32.dp.toPx(), y(g)), 1f, pathEffect = dash)
        drawContext.canvas.nativeCanvas.drawText("${Math.round(g * 100)}%", size.width - 28.dp.toPx(), y(g) + 3.5.sp.toPx(), paint)
        g += step
    }
}

/** Names and chances beside the line ends (at most four), pushed apart so they never sit on each other. */
private fun DrawScope.chartTags(tags: List<Triple<String, Color, Pair<Float, Double>>>, w: Float, h: Float) {
    if (tags.isEmpty()) return
    val name = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 10.sp.toPx() }
    val value = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 14.sp.toPx(); isFakeBoldText = true }
    val tagHeight = 10.sp.toPx() + 14.sp.toPx() + 4.dp.toPx()
    val top = 10.sp.toPx() + 2.dp.toPx()
    val bottom = h - tagHeight + 10.sp.toPx()
    val fits = ((bottom - top) / tagHeight).toInt() + 1
    val items = tags.sortedByDescending { it.third.second }.take(minOf(fits, 4)).sortedBy { it.third.first }
        .map { it to (it.third.first - 4.sp.toPx()).coerceIn(top, bottom) }.toMutableList()
    for (i in 1 until items.size) if (items[i].second - items[i - 1].second < tagHeight)
        items[i] = items[i].first to items[i - 1].second + tagHeight
    for (i in items.indices.reversed()) {
        val limit = if (i == items.lastIndex) bottom else items[i + 1].second - tagHeight
        if (items[i].second > limit) items[i] = items[i].first to limit.coerceAtLeast(top)
    }
    val left = w + 6.dp.toPx()
    val room = size.width - 32.dp.toPx() - left
    items.forEach { (tag, baseline) ->
        val ink = lerpColor(tag.second, Color.White, .25f).toArgb()
        name.color = ink; value.color = ink
        val label = android.text.TextUtils.ellipsize(tag.first, android.text.TextPaint(name), room, android.text.TextUtils.TruncateAt.END)
        drawContext.canvas.nativeCanvas.drawText(label.toString(), left, baseline, name)
        drawContext.canvas.nativeCanvas.drawText(eventPercent(tag.third.second), left, baseline + 14.sp.toPx(), value)
    }
}

@Suppress("unused")
private fun closeEnough(a: Double, b: Double) = abs(a - b) < 1e-9

/** С9: the trade closest to the cursor, within two steps of the grid. */
internal fun chartMarkNear(marks: List<ChartMark>, frame: ChartFrame, index: Int): ChartMark? {
    if (marks.isEmpty()) return null
    val step = (frame.t1 - frame.t0).toDouble() / (CHART_STEPS - 1)
    val at = frame.t0 + step * index
    return marks.filter { it.line in frame.names }.minByOrNull { abs(it.at - at) }?.takeIf { abs(it.at - at) <= step * 2 }
}
