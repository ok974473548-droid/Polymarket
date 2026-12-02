package com.kontur.market

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONObject

private data class BookLevel(val price: Double, val shares: Double)

private fun levelCents(price: Double) =
    "%.1f".format(Locale.US, price * 100).removeSuffix(".0") + "¢"

@Composable
internal fun EventBook(book: JSONObject, limit: Double?, pick: (Double) -> Unit) {
    fun levels(side: String): List<BookLevel> {
        val rows = book.optJSONArray(side) ?: return emptyList()
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.optJSONArray(i) ?: return@mapNotNull null
            val p = row.optDouble(0)
            val q = row.optDouble(1)
            if (p.isFinite() && q.isFinite() && p > 0 && q >= 0) BookLevel(p, q) else null
        }
    }
    val asks = levels("asks")
    val bids = levels("bids")
    if (asks.isEmpty() && bids.isEmpty()) {
        Text("Стакан пуст: сейчас никто не ставит заявки.", color = Nb.muted)
        return
    }
    val lo =
        minOf(bids.lastOrNull()?.price ?: 1.0, (asks.firstOrNull()?.price ?: 1.0) - .15)
            .coerceAtLeast(0.0)
    val hi =
        maxOf(asks.lastOrNull()?.price ?: 0.0, (bids.firstOrNull()?.price ?: 0.0) + .15)
            .coerceAtMost(1.0)
    val peak =
        maxOf(asks.sumOf { it.price * it.shares }, bids.sumOf { it.price * it.shares }).takeIf {
            it > 0
        } ?: 1.0
    val mid =
        if (bids.isEmpty() || asks.isEmpty()) null
        else (bids.first().price + asks.first().price) / 2
    Canvas(
        Modifier.fillMaxWidth().height(92.dp).semantics {
            contentDescription = "Глубина стакана: покупатели слева, продавцы справа"
        }
    ) {
        fun x(price: Double) = ((price - lo) / (hi - lo).coerceAtLeast(.01)).toFloat() * size.width
        fun y(value: Double) =
            size.height - 4.dp.toPx() - (value / peak).toFloat() * (size.height - 12.dp.toPx())
        fun drawSide(rows: List<BookLevel>, tone: Color, edge: Float) {
            if (rows.isEmpty()) return
            val path = Path().apply { moveTo(x(rows.first().price), size.height) }
            var cumulative = 0.0
            for (row in rows) {
                path.lineTo(x(row.price), y(cumulative))
                cumulative += row.price * row.shares
                path.lineTo(x(row.price), y(cumulative))
            }
            path.lineTo(edge, y(cumulative))
            path.lineTo(edge, size.height)
            path.close()
            drawPath(path, tone.copy(alpha = .18f))
            drawPath(path, tone, style = Stroke(1.5.dp.toPx()))
        }
        drawSide(bids, Nb.green, 0f)
        drawSide(asks, Nb.red, size.width)
        mid?.let {
            drawLine(
                Nb.brand3,
                Offset(x(it), 0f),
                Offset(x(it), size.height),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 4f)),
            )
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("${(lo * 100).roundToInt()}¢", color = Nb.muted, fontSize = 11.sp)
        if (mid != null) Text("середина " + levelCents(mid), color = Nb.muted, fontSize = 11.sp)
        Text("${(hi * 100).roundToInt()}¢", color = Nb.muted, fontSize = 11.sp)
    }
    val sellers = asks.take(7).reversed()
    val buyers = bids.take(7)
    val largest = (sellers + buyers).maxOf { it.shares }.coerceAtLeast(1.0)
    Column {
        BookColumns("Цена", "Акций", "Сумма", Nb.muted)
        @Composable
        fun level(row: BookLevel, tone: Color) {
            val volume =
                if (row.shares >= 1000) eventCompact(row.shares).removePrefix("$")
                else portfolioShares(row.shares.roundToInt().toDouble())
            val border =
                if (limit != null && abs(limit - row.price) < 1e-6)
                    Modifier.border(1.dp, Nb.brand, RoundedCornerShape(4.dp))
                else Modifier
            Box(Modifier.fillMaxWidth().then(border).clickable { pick(row.price) }) {
                Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                    Spacer(
                        Modifier.fillMaxWidth((row.shares / largest).toFloat())
                            .fillMaxHeight()
                            .background(tone.copy(alpha = .13f))
                    )
                }
                BookColumns(
                    levelCents(row.price),
                    volume,
                    eventCompact(row.price * row.shares),
                    tone,
                )
            }
        }
        sellers.forEach { level(it, Nb.red) }
        val spread =
            if (mid != null) "спред " + levelCents(asks.first().price - bids.first().price) else "—"
        Text(
            spread,
            Modifier.fillMaxWidth(),
            color = Nb.muted,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
        )
        buyers.forEach { level(it, Nb.green) }
    }
    Text(
        "Нажмите на уровень — его цена встанет в лимитную заявку.",
        color = Nb.muted,
        fontSize = 12.sp,
    )
}

@Composable
private fun BookColumns(price: String, shares: String, amount: String, tone: Color) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp)) {
        Text(price, Modifier.weight(1f), color = tone, fontSize = 12.sp)
        Text(
            shares,
            Modifier.weight(1f),
            color = Nb.text2,
            fontSize = 12.sp,
            textAlign = TextAlign.End,
        )
        Text(
            amount,
            Modifier.weight(1f),
            color = Nb.text2,
            fontSize = 12.sp,
            textAlign = TextAlign.End,
        )
    }
}
