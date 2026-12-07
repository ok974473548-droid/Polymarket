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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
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
    // Lab 11 «14б»: a bento — the strongest category on the dark tile, the rest as small tiles two in a row
    val best = rows.maxByOrNull { it.optDouble("pnl", 0.0) }
    fun signed(pnl: Double) = (if (pnl < 0) "−" else "+") + eventCompact(abs(pnl)).removePrefix("$")
    if (best != null) {
        Gap(8)
        NbCard(Modifier.fillMaxWidth(), hero = true, contentPadding = PaddingValues(16.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(category(best), Modifier.weight(1f), color = Nb.heroText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Pill("сильнейшая", Nb.heroGreen, Nb.heroGreen.copy(alpha = .16f))
            }
            val pnl = best.optDouble("pnl", 0.0)
            Text(signed(pnl), color = if (pnl < 0) Nb.heroRed else Nb.heroGreen, fontFamily = Display, fontSize = 30.sp,
                fontWeight = FontWeight.Bold, letterSpacing = (-.6).sp)
            best.portfolioValue("gains")?.let { TraderWonLost(it, best.optDouble("losses", 0.0), track = Nb.heroLine) }
            Gap(6)
            Text(categoryFacts(best), color = Nb.heroMuted, fontSize = 12.sp)
        }
    }
    val rest = rows.filter { it !== best }
    rest.chunked(2).forEach { pair ->
        Gap(8)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEach { r ->
                val pnl = r.optDouble("pnl", 0.0)
                Column(Modifier.weight(1f).fillMaxHeight().padding(bottom = 3.dp).nbTile(RoundedCornerShape(18.dp))
                    .padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(category(r), Modifier.weight(1f), color = Nb.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        r.portfolioValue("rank")?.takeIf { it <= 1000 }
                            ?.let { Text("#" + traderNumber(it), color = Nb.muted, fontSize = 11.sp) }
                    }
                    Text(signed(pnl), color = Nb.sign(pnl), fontFamily = Display, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(categoryFacts(r), color = Nb.muted, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

private fun categoryFacts(r: JSONObject): String = listOfNotNull(
    r.portfolioValue("win_rate")?.let { "выигрыши " + traderNumber(it) + "%" },
    r.portfolioValue("positions")?.let { "ставок " + traderNumber(it) + (if (r.optInt("active") > 0) " · ${r.optInt("active")} откр." else "") },
    "оборот " + (r.portfolioValue("volume")?.let(::eventCompact) ?: "—"),
).joinToString(" · ")
