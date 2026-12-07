package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

internal fun tradeBarShare(value: Double, max: Double): Float =
    if (max.isFinite() && max > 0 && value.isFinite()) (value / max).coerceIn(.02, 1.0).toFloat() else 0f

internal data class TradeTableScale(val amount: Double, val shares: Double) {
    val price: Double get() = 1.0

    companion object {
        fun fromRows(rows: List<JSONObject>): TradeTableScale {
            val amounts = rows.map { (it.portfolioValue("size") ?: 0.0) * (it.portfolioValue("price") ?: 0.0) }
            return TradeTableScale(
                (amounts.filter(Double::isFinite).maxOrNull() ?: 0.0).coerceAtLeast(1.0),
                (rows.maxOfOrNull { it.portfolioValue("size") ?: 0.0 } ?: 0.0).coerceAtLeast(1.0),
            )
        }
    }
}

@Composable
internal fun TradeTableValue(label: String, value: Double, max: Double, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(3.dp)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(54.dp).height(5.dp).clip(shape).background(Color(0xCC38294E))) {
            Box(Modifier.fillMaxWidth(tradeBarShare(value, max)).fillMaxHeight().clip(shape).background(Nb.green))
        }
        Text(label, color = Nb.text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}
