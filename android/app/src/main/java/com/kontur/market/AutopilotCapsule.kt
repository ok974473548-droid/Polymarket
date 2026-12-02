package com.kontur.market

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import kotlin.math.roundToInt

@Composable
internal fun AutopilotCapsule(
    summary: JSONObject?, period: String, account: JSONObject, expanded: Boolean, copy: JSONObject?,
    toggle: () -> Unit, toTop: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val total = summary?.let { pilotResult(it, period) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).clip(shape)
        .background(Nb.bg).border(1.dp, Nb.line, shape).animateContentSize()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = if (summary != null) toggle else toTop)
            .padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(Nb.green))
            Text("Автопилот", Modifier.weight(1f), color = Nb.text2, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            if (total != null && total.isFinite()) Text(Fmt.signedUsd(total), Modifier.peekAmount(), color = Nb.sign(total),
                fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        if (expanded && summary != null) {
            val rows = summary.optJSONArray("open").list()
            val value = rows.sumOf { row ->
                row.optDouble("value").takeIf(Double::isFinite) ?: row.optDouble("cost", 0.0) *
                    row.optDouble("shares", 0.0) / (row.optDouble("bought", 1.0).takeIf { it != 0.0 } ?: 1.0)
            }
            val wins = summary.optJSONObject("periods")?.optJSONObject(period)?.optDouble("wr") ?: Double.NaN
            Row(Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Figure("Победы", if (wins.isFinite()) "${(wins * 100).roundToInt()}%" else "—", Modifier.weight(1f))
                Figure("Сутки", account.amount("day_change", Fmt::signedUsd), Modifier.weight(1f))
                Figure("В игре", if (value >= 1000) Fmt.wholeMoney(value) else Fmt.usd(value), Modifier.weight(1f))
                Text("↑ Наверх", Modifier.clickable(onClick = toTop).padding(vertical = 8.dp), color = Nb.brand, fontSize = 12.sp)
            }
        }
        if (copy != null) {
            val name = copy.optString("who")
            val outcome = when (val text = copy.optString("outcome")) { "Yes", "yes" -> "Да"; "No", "no" -> "Нет"; else -> text }
            val title = copy.optString("title")
            val label = if (copy.optString("side").equals("sell", true)) "Продажа" else "Копия"
            val message = listOf(label + if (name.isBlank()) "" else ": $name", outcome,
                copy.optDouble("amount").takeIf { it > 0 }?.let(Fmt::usd).orEmpty(), title)
                .filter(String::isNotBlank).joinToString(" · ")
            Text(message, Modifier.padding(horizontal = 11.dp, vertical = 6.dp), color = Nb.text2, fontSize = 12.sp)
        }
    }
}
