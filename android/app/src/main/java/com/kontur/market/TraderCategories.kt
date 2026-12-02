package com.kontur.market

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*
import org.json.JSONObject

private fun category(r: JSONObject) =
    CATEGORIES.firstOrNull { it.first == r.optString("category") }?.second
        ?: r.optString("category")

@Composable
internal fun TraderCategories(d: JSONObject) {
    val rows = d.optJSONArray("rows").list()
    if (rows.isEmpty()) {
        TraderEmpty("Нет данных по категориям", "Игрок почти не торговал в отдельных категориях.")
        return
    }
    if (!d.optBoolean("detail_ready"))
        Text(
            "Ставки по категориям считаются в фоне; результат и место уже есть.",
            fontSize = 12.sp,
            color = Nb.muted,
        )
    val shapeRows = rows.filter { it.portfolioValue("pnl") != null }.take(8)
    if (shapeRows.size >= 3) {
        val measurer = rememberTextMeasurer()
        NbCard {
            Canvas(Modifier.fillMaxWidth().height(218.dp)) {
                val radius = min(size.width * .32f, size.height * .34f)
                val c = center
                val chars = TextStyle(fontSize = 11.sp)
                fun pt(i: Int, ratio: Double): Offset {
                    val a = -PI / 2 + i * 2 * PI / shapeRows.size
                    return Offset(
                        c.x + (cos(a) * radius * ratio).toFloat(),
                        c.y + (sin(a) * radius * ratio).toFloat(),
                    )
                }
                fun poly(r: (Int) -> Double) =
                    Path().apply {
                        shapeRows.indices.forEach { i ->
                            val xy = pt(i, r(i))
                            if (i == 0) moveTo(xy.x, xy.y) else lineTo(xy.x, xy.y)
                        }
                        close()
                    }
                listOf(.33, .66, 1.0).forEach { k ->
                    drawPath(poly { k }, Nb.line, style = Stroke(1.dp.toPx()))
                }
                val max =
                    shapeRows.maxOf { abs(it.optDouble("pnl")) }.let { if (it == 0.0) 1.0 else it }
                val outline = poly { i ->
                    maxOf(.04, shapeRows[i].optDouble("pnl").coerceAtLeast(0.0) / max)
                }
                drawPath(outline, Nb.brand.copy(alpha = .32f))
                drawPath(outline, Nb.brand, style = Stroke(2.dp.toPx()))
                shapeRows.forEachIndexed { i, r ->
                    val xy = pt(i, 1.24)
                    val label =
                        measurer.measure(
                            category(r),
                            chars.copy(color = if (r.optDouble("pnl") < 0) Nb.red else Nb.text2),
                        )
                    drawText(
                        label,
                        topLeft =
                            Offset(
                                (xy.x - label.size.width / 2).coerceIn(
                                    0f,
                                    (size.width - label.size.width).coerceAtLeast(0f),
                                ),
                                xy.y - label.size.height / 2,
                            ),
                    )
                }
            }
            Text(
                "Чем дальше от центра, тем больше заработал в категории (красным — где в минусе).",
                fontSize = 12.sp,
                color = Nb.muted,
            )
        }
    }
    val best = rows.maxByOrNull { it.optDouble("pnl", 0.0) }
    for (r in rows) {
        Gap(7)
        NbCard {
            Row {
                Text(category(r), Modifier.weight(1f))
                if (r === best) Pill("сильнейшая", Nb.green)
                else
                    r.portfolioValue("rank")
                        ?.takeIf { it <= 1000 }
                        ?.let { Text("#" + traderNumber(it), color = Nb.muted, fontSize = 12.sp) }
            }
            val pnl = r.optDouble("pnl", 0.0)
            Text(
                (if (pnl < 0) "−" else "+") + eventCompact(abs(pnl)).removePrefix("$"),
                color = Nb.sign(pnl),
                fontSize = 20.sp,
            )
            r.portfolioValue("gains")?.let { TraderWonLost(it, r.optDouble("losses", 0.0)) }
            r.portfolioValue("win_rate")?.let { Figure("Выигрыши", traderNumber(it) + "%") }
            r.portfolioValue("positions")?.let {
                Figure(
                    "Ставок",
                    traderNumber(it) +
                        (if (r.optInt("active") > 0) " · ${r.optInt("active")} откр." else ""),
                )
            }
            Figure("Оборот", r.portfolioValue("volume")?.let(::eventCompact) ?: "—")
        }
    }
}
