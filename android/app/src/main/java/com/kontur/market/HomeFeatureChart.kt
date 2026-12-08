package com.kontur.market

import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun homeChartCursor(sortedTimes: List<Long>, fraction: Float): Long? {
    val first = sortedTimes.firstOrNull() ?: return null
    val last = sortedTimes.last()
    val target = first + (last - first) * fraction.coerceIn(0f, 1f).toDouble()
    if (target.isNaN() || target <= first) return first
    if (target >= last) return last

    var lower = 1
    var upper = sortedTimes.lastIndex
    while (lower < upper) {
        val middle = lower + (upper - lower) / 2
        if (sortedTimes[middle] < target) lower = middle + 1 else upper = middle
    }
    val before = sortedTimes[lower - 1]
    val after = sortedTimes[lower]
    return if (target - before <= after - target) before else after
}

// homePrices keeps the last finite sample at each timestamp before sorting.
internal fun homeChartPrice(sortedPoints: List<Pair<Long, Double>>, time: Long): Double? =
    sortedPoints.getOrNull(sortedPoints.binarySearchBy(time) { it.first })?.second

private val homeAxisColor = Color(0xFF5F5676)
private fun homeChartPercent(ratio: Double): String = NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU")).apply {
    maximumFractionDigits = 1
}.format(ratio * 100) + "%"

@Composable
internal fun HomeFeatureChart(labels: List<String>, colors: List<Color>, history: List<List<Pair<Long, Double>>>?) {
    val usable = remember(history) {
        history?.mapIndexedNotNull { i, points -> points.takeIf { it.isNotEmpty() }?.let { i to it } }.orEmpty()
    }
    if (history == null || usable.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(250.dp), contentAlignment = Alignment.Center) {
            Text(if (history == null) "Загрузка графика…" else "Нет истории цен за выбранный период", color = Nb.muted, fontSize = 13.sp)
        }
        return
    }
    val times = remember(usable) { usable.flatMap { (_, points) -> points.map { it.first } }.distinct().sorted() }
    val start = times.first()
    val span = (times.last() - start).coerceAtLeast(1)
    val (lo, hi) = remember(usable) {
        val minimum = usable.minOf { (_, points) -> points.minOf { it.second } }.coerceIn(0.0, 1.0)
        val maximum = usable.maxOf { (_, points) -> points.maxOf { it.second } }.coerceIn(0.0, 1.0)
        val margin = ((maximum - minimum) * .08).coerceAtLeast(.01)
        (minimum - margin).coerceAtLeast(0.0) to (maximum + margin).coerceAtMost(1.0)
    }
    val cursor = remember(history) { mutableStateOf<Float?>(null) }
    val selectedTime = remember(cursor, times) {
        derivedStateOf(structuralEqualityPolicy()) { cursor.value?.let { homeChartCursor(times, it) } }
    }
    val selectedPoint = remember(usable, selectedTime) {
        derivedStateOf(structuralEqualityPolicy()) {
            selectedTime.value?.let { time ->
                time to buildMap {
                    usable.forEach { (i, points) ->
                        homeChartPrice(points, time)?.let { put(i, it) }
                    }
                }
            }
        }
    }
    val dateFormat = remember { SimpleDateFormat("d MMM", Locale.forLanguageTag("ru-RU")) }
    val detailFormat = remember { SimpleDateFormat("d MMM yyyy, HH:mm", Locale.forLanguageTag("ru-RU")) }
    val density = LocalDensity.current
    val axis = with(density) { 41.dp.toPx() }
    val drawing = remember(usable, colors, start, span, lo, hi, dateFormat, axis, selectedPoint) {
        Modifier.drawWithCache {
            val w = (size.width - axis).coerceAtLeast(1f)
            val bottom = size.height - 21.dp.toPx()
            val top = 11.dp.toPx()
            fun x(t: Long) = w * (t - start).toFloat() / span
            fun y(v: Double) = bottom - ((v - lo) / (hi - lo)).toFloat() * (bottom - top)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = homeAxisColor.toArgb()
                textSize = 11.sp.toPx()
            }
            val percentLabels = List(6) { i ->
                val v = lo + (hi - lo) * i / 5
                homeChartPercent(v) to y(v)
            }
            val percentX = w + 5.dp.toPx()
            val percentOffset = 3.dp.toPx()
            val dateLabels = List(4) { i ->
                val time = start + span * i / 3
                val text = dateFormat.format(Date(time * 1000))
                val textWidth = paint.measureText(text)
                val x = (w * i / 3 - textWidth / 2).coerceIn(0f, (w - textWidth).coerceAtLeast(0f))
                text to x
            }
            val dateY = size.height - 4.dp.toPx()
            val paths = usable.map { (i, points) ->
                val path = Path()
                points.forEachIndexed { j, (t, v) ->
                    if (j == 0) path.moveTo(x(t), y(v)) else path.lineTo(x(t), y(v))
                }
                val end = points.last()
                Triple(i, path, Offset(x(end.first), y(end.second)))
            }
            val lineStroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val endRadius = 3.dp.toPx()
            val markerRadius = 4.dp.toPx()
            val cursorWidth = 1.dp.toPx()
            onDrawBehind {
                val canvas = drawContext.canvas.nativeCanvas
                percentLabels.forEach { (text, y) ->
                    drawLine(Color(0x541C1726), Offset(0f, y), Offset(w, y), 1f)
                    canvas.drawText(text, percentX, y + percentOffset, paint)
                }
                dateLabels.forEach { (text, x) -> canvas.drawText(text, x, dateY, paint) }
                // Observe the cursor in the draw pass so it does not invalidate the paths and axis labels.
                val active = selectedPoint.value
                val cursorX = active?.let { x(it.first) }
                val prices = active?.second.orEmpty()
                paths.forEach { (i, path, end) ->
                    drawPath(path, colors[i], style = lineStroke)
                    drawCircle(colors[i], endRadius, end)
                    if (cursorX != null) {
                        prices[i]?.let { drawCircle(colors[i], markerRadius, Offset(cursorX, y(it))) }
                    }
                }
                if (cursorX != null) {
                    drawLine(Color(0xFFAE9CC7), Offset(cursorX, 0f), Offset(cursorX, bottom), cursorWidth)
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(250.dp)) {
        Spacer(Modifier.fillMaxSize().handlesOwnPull().pointerInput(history, axis) {
            detectTapGestures(onPress = { p ->
                cursor.value = (p.x / (size.width - axis).coerceAtLeast(1f)).coerceIn(0f, 1f)
                tryAwaitRelease()
                cursor.value = null
            })
        }.pointerInput(history, axis) {
            detectHorizontalDragGestures(onDragEnd = { cursor.value = null }, onDragCancel = { cursor.value = null }) { change, _ ->
                cursor.value = (change.position.x / (size.width - axis).coerceAtLeast(1f)).coerceIn(0f, 1f)
            }
        }.pointerInput(history, axis) {
            awaitPointerEventScope {
                while (true) {
                    val mouse = awaitPointerEvent()
                    if (mouse.type == PointerEventType.Exit) cursor.value = null
                    else if (mouse.type == PointerEventType.Move && mouse.changes.firstOrNull()?.type == PointerType.Mouse) {
                        val x = mouse.changes.first().position.x
                        cursor.value = (x / (size.width - axis).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    }
                }
            }
        }.then(drawing))
        val active = selectedPoint.value
        if (active != null && active.second.isNotEmpty()) {
            val (at, prices) = active
            val tooltip = remember(prices) { prices.entries.sortedByDescending { it.value } }
            val horizontal = (maxWidth - 41.dp).coerceAtLeast(0.dp) * ((at - start).toFloat() / span)
            val width = minOf(maxWidth, 174.dp)
            val startX = (if (horizontal + width + 15.dp <= maxWidth) horizontal + 15.dp else horizontal - width - 15.dp)
                .coerceIn(0.dp, maxWidth - width)
            val shape = RoundedCornerShape(12.dp)
            Column(Modifier.offset(x = startX, y = 8.dp).width(width).clip(shape)
                .background(Color(0xF0FFFFFF)).border(1.dp, Nb.line, shape).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(detailFormat.format(Date(at * 1000)), color = Nb.muted, fontSize = 11.sp)
                tooltip.forEach { (i, v) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(colors[i]))
                        Text(labels.getOrElse(i) { "" }, Modifier.weight(1f), color = Nb.text2, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(homeChartPercent(v), color = Nb.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
