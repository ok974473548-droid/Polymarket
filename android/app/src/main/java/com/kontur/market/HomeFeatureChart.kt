package com.kontur.market

import android.graphics.Paint
import androidx.compose.foundation.Canvas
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
import kotlin.math.abs

internal fun homeChartCursor(times: List<Long>, fraction: Float): Long? {
    val first = times.firstOrNull() ?: return null
    val last = times.last()
    val target = first + (last - first) * fraction.coerceIn(0f, 1f).toDouble()
    return times.minByOrNull { abs(it - target) }
}

private val homeAxisColor = Color(0xFF8696B0)
private fun homeChartPercent(ratio: Double): String = NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU")).apply {
    maximumFractionDigits = 1
}.format(ratio * 100) + "%"

@Composable
internal fun HomeFeatureChart(labels: List<String>, colors: List<Color>, history: List<List<Pair<Long, Double>>>?) {
    val usable = history?.mapIndexedNotNull { i, points -> points.takeIf { it.isNotEmpty() }?.let { i to it } }.orEmpty()
    val times = remember(history) { usable.flatMap { (_, points) -> points.map { it.first } }.distinct().sorted() }
    if (history == null || usable.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(250.dp), contentAlignment = Alignment.Center) {
            Text(if (history == null) "Загрузка графика…" else "Нет истории цен за выбранный период", color = Nb.muted, fontSize = 13.sp)
        }
        return
    }
    val start = times.first()
    val span = (times.last() - start).coerceAtLeast(1)
    val minimum = usable.minOf { (_, points) -> points.minOf { it.second } }.coerceIn(0.0, 1.0)
    val maximum = usable.maxOf { (_, points) -> points.maxOf { it.second } }.coerceIn(0.0, 1.0)
    val margin = ((maximum - minimum) * .08).coerceAtLeast(.01)
    val lo = (minimum - margin).coerceAtLeast(0.0)
    val hi = (maximum + margin).coerceAtMost(1.0)
    var cursor by remember(history) { mutableStateOf<Float?>(null) }
    val at = cursor?.let { homeChartCursor(times, it) }
    val tooltip = at?.let { ts -> usable.mapNotNull { (i, points) -> points.firstOrNull { it.first == ts }?.second?.let { i to it } }
        .sortedByDescending { it.second } }.orEmpty()
    val dateFormat = remember { SimpleDateFormat("d MMM", Locale.forLanguageTag("ru-RU")) }
    val detailFormat = remember { SimpleDateFormat("d MMM yyyy, HH:mm", Locale.forLanguageTag("ru-RU")) }
    val density = LocalDensity.current
    val axis = with(density) { 41.dp.toPx() }
    BoxWithConstraints(Modifier.fillMaxWidth().height(250.dp)) {
        Canvas(Modifier.fillMaxSize().handlesOwnPull().pointerInput(history, axis) {
            detectTapGestures(onPress = { p ->
                cursor = (p.x / (size.width - axis).coerceAtLeast(1f)).coerceIn(0f, 1f)
                tryAwaitRelease()
                cursor = null
            })
        }.pointerInput(history, axis) {
            detectHorizontalDragGestures(onDragEnd = { cursor = null }, onDragCancel = { cursor = null }) { change, _ ->
                cursor = (change.position.x / (size.width - axis).coerceAtLeast(1f)).coerceIn(0f, 1f)
            }
        }.pointerInput(history, axis) {
            awaitPointerEventScope {
                while (true) {
                    val mouse = awaitPointerEvent()
                    if (mouse.type == PointerEventType.Exit) cursor = null
                    else if (mouse.type == PointerEventType.Move && mouse.changes.firstOrNull()?.type == PointerType.Mouse) {
                        val x = mouse.changes.first().position.x
                        cursor = (x / (size.width - axis).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    }
                }
            }
        }) {
            val w = (size.width - axis).coerceAtLeast(1f)
            val bottom = size.height - 21.dp.toPx()
            val top = 11.dp.toPx()
            fun x(t: Long) = w * (t - start).toFloat() / span
            fun y(v: Double) = bottom - ((v - lo) / (hi - lo)).toFloat() * (bottom - top)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = homeAxisColor.toArgb(); textSize = 10.sp.toPx() }
            val canvas = drawContext.canvas.nativeCanvas
            repeat(6) { i ->
                val v = lo + (hi - lo) * i / 5
                val y = y(v)
                drawLine(Color(0x8C29374E), Offset.Zero.copy(y = y), Offset(w, y), 1f)
                canvas.drawText(homeChartPercent(v), w + 5.dp.toPx(), y + 3.dp.toPx(), paint)
            }
            repeat(4) { i ->
                val time = start + span * i / 3
                val text = dateFormat.format(Date(time * 1000))
                canvas.drawText(text, (w * i / 3 - paint.measureText(text) / 2).coerceIn(0f, (w - paint.measureText(text)).coerceAtLeast(0f)),
                    size.height - 4.dp.toPx(), paint)
            }
            usable.forEach { (i, points) ->
                val path = Path()
                points.forEachIndexed { j, (t, v) -> if (j == 0) path.moveTo(x(t), y(v)) else path.lineTo(x(t), y(v)) }
                drawPath(path, colors[i], style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                val end = points.last()
                drawCircle(colors[i], 3.dp.toPx(), Offset(x(end.first), y(end.second)))
                at?.let { ts -> points.firstOrNull { it.first == ts }?.let { drawCircle(colors[i], 4.dp.toPx(), Offset(x(ts), y(it.second))) } }
            }
            at?.let { drawLine(Color(0xFF415473), Offset(x(it), 0f), Offset(x(it), bottom), 1.dp.toPx()) }
        }
        if (at != null && tooltip.isNotEmpty()) {
            val horizontal = (maxWidth - 41.dp).coerceAtLeast(0.dp) * ((at - start).toFloat() / span)
            val width = minOf(maxWidth, 174.dp)
            val startX = (if (horizontal + width + 15.dp <= maxWidth) horizontal + 15.dp else horizontal - width - 15.dp)
                .coerceIn(0.dp, maxWidth - width)
            val shape = RoundedCornerShape(12.dp)
            Column(Modifier.offset(x = startX, y = 8.dp).width(width).clip(shape)
                .background(Color(0xF01A1621)).border(1.dp, Nb.line, shape).padding(8.dp),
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
