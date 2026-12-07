package com.kontur.market

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun RatioRing(ratio: Double?, color: Color, size: Int = 32) {
    Canvas(Modifier.size(size.dp)) {
        val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
        val pad = Offset(stroke.width / 2, stroke.width / 2)
        val bounds = Size(this.size.width - stroke.width, this.size.height - stroke.width)
        drawArc(Nb.line, -90f, 360f, false, pad, bounds, style = stroke)
        if (ratio != null && ratio.isFinite() && ratio > 0) drawArc(color, -90f, (360 * ratio.coerceIn(0.0, 1.0)).toFloat(), false, pad, bounds, style = stroke)
    }
}

@Composable
internal fun TraderRanges(filters: String, histogram: JSONArray?, set: (String) -> Unit) {
    var show by rememberSaveable { mutableStateOf(false) }
    if (!show) { TextButton({ show = true }) { Text("Фильтры") }; return }
    val draft = remember(show) { mutableStateMapOf<String, String>().apply { val values = JSONObject(filters); values.keys().forEach { put(it, values.getString(it)) } } }
    val ranges = listOf("win" to "Выигрыши, %", "pnl" to "Прибыль", "networth" to "Капитал", "active" to "Активные позиции", "gains" to "Прибыльные позиции", "losses" to "Убыточные позиции", "positions" to "Число позиций")
    val valid = ranges.all { (key, _) ->
        val lo = draft[key + "_min"].orEmpty(); val hi = draft[key + "_max"].orEmpty()
        (lo.isEmpty() || lo.toDoubleOrNull()?.isFinite() == true) && (hi.isEmpty() || hi.toDoubleOrNull()?.isFinite() == true) && (lo.isEmpty() || hi.isEmpty() || lo.toDouble() <= hi.toDouble())
    }
    AlertDialog(onDismissRequest = { show = false }, title = { Text("Фильтры рейтинга") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            if (histogram != null && histogram.length() > 0) {
                Text("Распределение доли побед", color = Nb.muted)
                Canvas(Modifier.fillMaxWidth().height(42.dp)) {
                    val bins = (0 until histogram.length()).map { histogram.optDouble(it, 0.0) }
                    val max = bins.max().coerceAtLeast(1.0)
                    val width = size.width / bins.size
                    bins.forEachIndexed { i, v -> val h = size.height * (v / max).toFloat(); drawRect(Nb.brand, Offset(i * width, size.height - h), Size((width - 1).coerceAtLeast(0f), h)) }
                }
            }
            ranges.forEach { (key, label) -> Text(label); Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((ending, title) in listOf("_min" to "От", "_max" to "До")) { val field = key + ending
                    OutlinedTextField(draft[field].orEmpty(), { draft[field] = it.replace(',', '.') }, Modifier.weight(1f), singleLine = true, colors = nbFieldColors(), label = { Text(title) })
                }
            } }
        } }, confirmButton = { TextButton({ set(JSONObject(draft.filterValues(String::isNotBlank)).toString()); show = false }, enabled = valid) { Text("Применить") } },
        dismissButton = { TextButton({ set("{}"); show = false }) { Text("Сбросить") } })
}
