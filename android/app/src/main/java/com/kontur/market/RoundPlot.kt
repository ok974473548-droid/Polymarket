package com.kontur.market

import android.graphics.Paint
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.*

private val timeSteps = listOf(1,2,5,10,15,30,60,120,300,600,900,1800,3600,7200,14400)
private val roundAxis = Color(0xFF5F5676)
private fun priceStep(range: Double, count: Int): Double {
    val raw = range / count
    val base = 10.0.pow(floor(log10(raw)))
    return (listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it * base >= raw * .999 }) * base
}

@Composable
internal fun RoundPlot(points: List<Pair<Long, Double>>, target: Double?, start: Long, end: Long,
    now: Double, finished: Boolean, candles: Boolean, trades: List<RoundTrade>) {
    var cursor by remember(candles, start) { mutableStateOf<Float?>(null) }
    val liveLine = !finished && !candles
    val tip = now - 1.6
    val from = if (liveLine) tip - 30 else (points.firstOrNull()?.first ?: start).coerceIn(start, maxOf(start,end)).toDouble()
    val to = when { liveLine -> tip + .9; finished -> end.toDouble(); else -> maxOf(from + 60, now + 1) }.coerceAtLeast(from + 1)
    val bucket = roundCandleSize(from.toLong(), to.toLong())
    val bars = remember(points, from.toLong(), to.toLong(), candles) {
        if (candles) roundCandles(points, from.toLong(), to.toLong(), bucket) else emptyList()
    }
    val line = remember(points, from, to, candles) {
        when {
            candles || points.isEmpty() -> emptyList()
            liveLine -> (0..150).mapNotNull { i ->
                val t = from + i * (tip-from) / 150
                roundValueAt(points,t,true)?.let { t to it }
            }
            else -> points.filter { it.first.toDouble() in from..to }.map { it.first.toDouble() to it.second }
        }
    }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val labelFor = { bar: RoundCandle ->
        val pattern = if (bucket < 60) "HH:mm:ss" else "HH:mm"
        roundTime(bar.time,pattern) + "–" + roundTime(bar.time + bucket,pattern) + "   " +
            listOf("Откр." to bar.open, "Макс." to bar.high, "Мин." to bar.low, "Закр." to bar.close)
                .joinToString("   ") { (label,v) -> "$label " + roundMoney(v,coinDigits(bar.close)) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(300.dp)) {
        val axisDp = if ((points.lastOrNull()?.second ?: 0.0) >= 10000) 80.dp else 72.dp
        val time = cursor?.let { fraction -> from + (to-from) * fraction }
        val bar = if (candles && time != null) bars.firstOrNull { time >= it.time && time < it.time + bucket } else null
        val selected = if (bar != null) bar.close else if (!candles && time != null) roundValueAt(points, if (liveLine) minOf(tip,time) else time, liveLine) else null
        Canvas(Modifier.fillMaxSize().handlesOwnPull().semantics {
            contentDescription = when {
                bar != null -> labelFor(bar)
                selected != null && time != null -> roundTime(time.toLong(), "HH:mm:ss") + " · " + roundMoney(selected)
                candles -> "Свечной график"
                else -> "Линейный график"
            }
        }.pointerInput(candles, start) {
            awaitEachGesture {
                val first = awaitFirstDown(requireUnconsumed = false)
                val width = (size.width - axisDp.toPx()).coerceAtLeast(1f)
                fun set(x: Float) { cursor = (x / width).takeIf { it in 0f..1f } }
                set(first.position.x)
                try {
                    do {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
                        if (abs(change.position.y-first.position.y) > viewConfiguration.touchSlop &&
                            abs(change.position.y-first.position.y) > abs(change.position.x-first.position.x)) break
                        set(change.position.x)
                        if (abs(change.position.x-first.position.x) > viewConfiguration.touchSlop) change.consume()
                    } while (change.pressed)
                } finally { cursor = null }
            }
        }) {
            val right = (size.width-axisDp.toPx()).coerceAtLeast(1f)
            val top = 14.dp.toPx()
            val bottom = size.height - 26.dp.toPx()
            paint.textSize = 11.sp.toPx()
            fun text(label: String, x: Float, y: Float, tint: Color = roundAxis) {
                paint.color = tint.toArgb()
                drawContext.canvas.nativeCanvas.drawText(label,x,y - (paint.ascent()+paint.descent())/2,paint)
            }
            if (points.isEmpty()) {
                val label = "Цена монеты появится через несколько секунд"
                text(label, ((size.width-paint.measureText(label))/2).coerceAtLeast(0f), (bottom+top)/2)
                return@Canvas
            }
            val min = if (candles) bars.minOfOrNull { it.low } else line.minOfOrNull { it.second }
            val max = if (candles) bars.maxOfOrNull { it.high } else line.maxOfOrNull { it.second }
            val lowPrice = min ?: points.last().second
            val highPrice = max ?: lowPrice
            val mid = (highPrice+lowPrice)/2
            val span = maxOf(highPrice-lowPrice, abs(highPrice)*.00012, 1e-9)
            val lo = mid-span*.68
            val hi = mid+span*.68
            fun y(v: Double) = top + ((hi-v)/(hi-lo)).toFloat()*(bottom-top)
            fun x(t: Double) = ((t-from)/(to-from)).toFloat()*right
            val step = priceStep(hi-lo, ((bottom-top)/46.dp.toPx()).toInt().coerceIn(3,6))
            val places = (0..8).firstOrNull { abs(step*10.0.pow(it) - round(step*10.0.pow(it))) < 1e-6 } ?: 8
            val targetY = target?.let { y(it).coerceIn(top - 5.dp.toPx(), bottom) }
            for (idx in ceil(lo/step).toLong()..floor(hi/step).toLong()) {
                val v = idx*step
                drawLine(roundAxis.copy(alpha=.15f), Offset(0f,y(v)), Offset(right,y(v)),1.dp.toPx())
                if (targetY == null || abs(y(v)-targetY) > 12.dp.toPx()) text(roundMoney(v,places),right+5.dp.toPx(),y(v))
            }
            val tick = timeSteps.firstOrNull { it/(to-from)*right >= 74.dp.toPx() } ?: timeSteps.last()
            var t = ceil(from/tick).toLong()*tick
            while (t <= to) {
                val label = roundTime(t, if (tick < 60) "HH:mm:ss" else "HH:mm")
                val left = x(t.toDouble())-paint.measureText(label)/2
                if (left >= 0 && left+paint.measureText(label)<=right) text(label,left,size.height-10.dp.toPx())
                t += tick
            }
            val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),5.dp.toPx()))
            fun badge(label: String, at: Float, bg: Color, fg: Color) {
                val h = 18.dp.toPx()
                val yy = at.coerceIn(h/2,bottom)
                val w = (paint.measureText(label)+10.dp.toPx()).coerceAtMost(size.width-right)
                drawRoundRect(bg, Offset(right, yy-h/2), Size(w,h),CornerRadius(5.dp.toPx()))
                text(label,right+4.dp.toPx(),yy,fg)
            }
            if (target != null && targetY != null) {
                drawLine(Color.LightGray.copy(alpha=.55f),Offset(0f,targetY),Offset(right,targetY),1.dp.toPx(),pathEffect=dash)
                badge(when {target>hi -> "Цель ⌃"; target<lo -> "Цель ⌄"; else -> "Цель"},targetY,Color(0xff64748b),Color.White)
            }
            clipRect(right=right,bottom=bottom+5.dp.toPx()) {
                if (candles) {
                    val width = maxOf(1f,(bucket/(to-from)*right*.68).toFloat())
                    for (c in bars) {
                        val xx = x(c.time+bucket*.5)
                        val color = if (c.close>=c.open) roundUp else roundDown
                        drawLine(color,Offset(xx,y(c.high)),Offset(xx,y(c.low)),1.dp.toPx())
                        drawRect(color,Offset(xx-width/2,y(maxOf(c.close,c.open))),Size(width,maxOf(1f,abs(y(c.open)-y(c.close)))))
                    }
                } else if (line.size >= 2) {
                    val path = Path()
                    line.forEachIndexed { i,(time,value) -> if(i==0) path.moveTo(x(time),y(value)) else path.lineTo(x(time),y(value)) }
                    val area = Path().apply { addPath(path); lineTo(x(line.last().first),bottom); lineTo(x(line.first().first),bottom); close() }
                    drawPath(area,Brush.verticalGradient(listOf(roundOrange.copy(alpha=.16f),Color.Transparent),top,bottom))
                    drawPath(path,roundOrange,style=Stroke(2.2.dp.toPx()))
                    drawCircle(roundOrange,4.5.dp.toPx(), Offset(x(line.last().first), y(line.last().second)))
                }
            }
            val latest = if (candles) bars.lastOrNull()?.close else line.lastOrNull()?.second
            latest?.let { drawLine(roundOrange.copy(alpha=.55f), Offset(0f,y(it)),Offset(right,y(it)),1.dp.toPx(),pathEffect=dash) }
            if (selected != null && time != null) {
                val selectionTime = bar?.time?.toDouble() ?: if(liveLine) minOf(tip,time) else time
                val xx = x(selectionTime + if(bar != null) bucket*.5 else 0.0)
                drawLine(roundAxis,Offset(xx,top),Offset(xx,bottom),1.dp.toPx())
                if (!candles) drawCircle(roundOrange,4.dp.toPx(),Offset(xx,y(selected)))
                badge(roundMoney(selected), y(selected),roundOrange,Color.Black)
                val label = roundTime(selectionTime.toLong(),if (to-from<14400) "HH:mm:ss" else "HH:mm")
                val w = paint.measureText(label)+12.dp.toPx()
                val lx = (xx-w/2).coerceIn(0f,maxOf(right-w,0f))
                drawRoundRect(Color(0xff1e293b), Offset(lx,bottom+3.dp.toPx()),Size(w,19.dp.toPx()),CornerRadius(5.dp.toPx()))
                text(label,lx+6.dp.toPx(),bottom+12.dp.toPx(),Color.White)
            }
        }
        if (bar != null) Text(labelFor(bar), Modifier.align(Alignment.TopStart).background(Nb.bg2.copy(alpha=.93f),RoundedCornerShape(6.dp)).padding(5.dp),
            color=Nb.text, fontSize=12.sp, lineHeight=15.sp)
        if (trades.isNotEmpty()) Column(Modifier.align(Alignment.BottomStart).padding(start=10.dp,bottom=32.dp)) {
            val elapsed = SystemClock.elapsedRealtime()
            trades.filter { elapsed-it.arrived < 4500 }.forEach {
                val amount = if(it.dollars<1000) maxOf(1L,Math.round(it.dollars)).toString() else
                    NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU")).apply { maximumFractionDigits = 1 }.format(it.dollars/1000) + " тыс."
                Text("+ $$amount",color=(if(it.up) roundUp else roundDown).copy(alpha=((4500-(elapsed-it.arrived))/700f).coerceIn(0f,1f)),fontSize=13.sp)
            }
        }
    }
}
