package com.kontur.market

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlin.math.abs
import org.json.JSONObject

internal val traderWindows =
    listOf(
        "7d" to "7Д",
        "1m" to "1М",
        "3m" to "3М",
        "ytd" to LocalDate.now().year.toString(),
        "1y" to "1Г",
        "max" to "Всё",
    )

internal fun traderMoney(n: Double, signed: Boolean = false): String =
    if (abs(n) >= 1000) Fmt.wholeMoney(n, signed) else if (signed) Fmt.signedUsd(n) else Fmt.usd(n)

internal fun traderDeltaText(month: List<JSONObject>, days: Int): String {
    val change = traderChange(month, days)
    return if (change == null || abs(change) < .5) "без изменений" else traderMoney(change, true)
}

@Composable
internal fun TraderChart(
    data: List<JSONObject>?,
    month: List<JSONObject>,
    window: String,
    series: String,
    setWindow: (String) -> Unit,
    setSeries: (String) -> Unit,
    error: String? = null,
    now: java.time.Instant = java.time.Instant.now(),
    initialPoint: Int? = null,
) {
    val from =
        when (window) {
            "3m" -> now.epochSecond - 92 * 86400L
            "1y" -> now.epochSecond - 366 * 86400L
            "ytd" ->
                now.atZone(java.time.ZoneOffset.UTC)
                    .toLocalDate()
                    .withDayOfYear(1)
                    .atStartOfDay(java.time.ZoneOffset.UTC)
                    .toEpochSecond()
            else -> Long.MIN_VALUE
        }
    val key = if (series == "realized") "realized" else "pnl"
    val points =
        remember(data, from, key) {
            data?.mapNotNull { p ->
                val time = p.optLong("t")
                p.portfolioValue(key)?.takeIf { time >= from }?.let { v -> time to v }
            }
        }
    val tint =
        if (points.isNullOrEmpty() || points.last().second >= points.first().second) Nb.green
        else Nb.red
    NbCard {
        SiteOptions(
            listOf("total" to "Весь результат", "realized" to "Только закрытые"),
            series,
            select = setSeries,
        )
        Gap(8)
        SiteOptions(traderWindows, window, select = setWindow)
        Gap(12)
        if (error != null && points == null) {
            Text("Не удалось загрузить данные", color = Nb.red)
            Text(error, color = Nb.muted)
        } else {
            MoneyHistoryPlot(
                points,
                if (window == "7d") "1d" else window,
                initialPoint = initialPoint,
                label = if (series == "realized") "Закрытые ставки" else "Результат",
                empty = "Истории результата нет",
                height = 300.dp,
                tint = tint,
                description = "График результата трейдера",
            )
            TraderDrawdown(points.orEmpty().map { it.second })
            Gap(10)
            TraderReturns(month)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TraderReturns(month: List<JSONObject>) {
    FlowRow(
        Modifier.fillMaxWidth().background(Nb.bg2, RoundedCornerShape(10.dp)).padding(9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Изменение за", color = Nb.muted, fontSize = 12.sp)
        for ((d, label) in listOf(2 to "2 дня", 7 to "неделю", 14 to "2 недели", 30 to "месяц")) {
            val v = traderChange(month, d)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(label + "  ", color = Nb.muted, fontSize = 12.sp)
                Text(
                    traderDeltaText(month, d),
                    color = if (v == null || abs(v) < .5) Nb.muted else Nb.sign(v),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    letterSpacing = 0.sp,
                )
            }
        }
    }
}

@Composable
internal fun TraderDrawdown(values: List<Double>) {
    if (values.size < 3) return
    var peak = Double.NEGATIVE_INFINITY
    val drops =
        values.map { v ->
            peak = maxOf(peak, v)
            v - peak
        }
    val worst = drops.min()
    val span = (values.max() - values.min()).takeIf { it > 0 } ?: 1.0
    if (worst > -span * .01) {
        Text(
            "Результат почти не падал от своего лучшего значения.",
            color = Nb.muted,
            fontSize = 12.sp,
        )
        return
    }
    Text(
        "Падение от лучшего значения: худшее −" + eventCompact(-worst).removePrefix("$"),
        color = Nb.muted,
        fontSize = 12.sp,
    )
    Canvas(Modifier.fillMaxWidth().height(48.dp)) {
        val top = 3.dp.toPx()
        fun x(i: Int) = size.width * i / drops.lastIndex
        fun y(v: Double) = top + (v / worst).toFloat() * (size.height - 2 * top)
        val path =
            Path().apply {
                moveTo(0f, top)
                drops.forEachIndexed { i, v -> lineTo(x(i), y(v)) }
            }
        val area =
            Path().apply {
                addPath(path)
                lineTo(size.width, top)
                close()
            }
        drawLine(Nb.line, Offset(0f, top), Offset(size.width, top))
        drawPath(area, Nb.red.copy(alpha = .22f))
        drawPath(path, Nb.red, style = Stroke(1.6.dp.toPx()))
        drawCircle(Nb.red, 2.4.dp.toPx(), Offset(x(drops.indexOf(worst)), y(worst)))
    }
}
