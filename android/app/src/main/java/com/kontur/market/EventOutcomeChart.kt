package com.kontur.market

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** The event page's client, for parts of its body that load their own data (Ж14). Null in snapshots. */
internal val LocalEventApi = staticCompositionLocalOf<Api?> { null }

/** Ж14: opens one outcome's chart; the sheet lives at the page level, outside the tiles' intrinsic-height rows. */
internal val LocalOutcomeChart = staticCompositionLocalOf<((JSONObject) -> Unit)?> { null }

@Composable
internal fun OutcomeChartHost(api: Api?, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf<JSONObject?>(null) }
    CompositionLocalProvider(LocalEventApi provides api, LocalOutcomeChart provides { shown = it }, content = content)
    shown?.let { c -> CompositionLocalProvider(LocalEventApi provides api) { EventOutcomeChartSheet(c) { shown = null } } }
}

private val OUTCOME_WINDOWS = listOf("1d" to "1Д", "1w" to "1Н", "1m" to "1М", "max" to "ВСЕ")

/** Ж14: one outcome's own chart, out of the shared one — its «Да» price over a period, scrubbed with a finger (Н1). */
@Composable
internal fun EventOutcomeChartSheet(c: JSONObject, close: () -> Unit) {
    val api = LocalEventApi.current
    val outcome = c.optJSONArray("outcomes")?.optJSONObject(0)
    val token = outcome?.optString("token").orEmpty()
    var window by rememberSaveable(token) { mutableStateOf("1w") }
    var points by remember(token, window) { mutableStateOf<List<Pair<Long, Double>>?>(null) }
    LaunchedEffect(api, token, window) {
        if (api == null || token.isBlank()) { points = emptyList(); return@LaunchedEffect }
        points = try {
            peekPrices(api.get("/api/prices?token=" + Uri.encode(token) + "&window=" + window))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    val scrub = rememberMoneyScrub()
    val title = c.optString("label").ifBlank { c.optString("question") }
    NbSheet(title.ifBlank { "Исход" }, close) {
        val shown = scrub.point
        val now = points?.lastOrNull()?.second ?: outcome?.portfolioValue("price")
        Text(if (shown != null) moneyScrubDate(shown.first, outcomeSpan(points)) else "Шанс «Да» сейчас",
            color = Nb.muted, fontSize = 12.sp)
        Text(eventPercent(shown?.second ?: now), color = Nb.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        val list = points
        when {
            list == null -> Box(Modifier.fillMaxWidth().height(160.dp).shimmerWell(RoundedCornerShape(16.dp)))
            list.size < 2 -> Text("Истории цены пока нет", color = Nb.muted, fontSize = 13.sp)
            else -> OutcomeLine(list, shown, Modifier.moneyScrub(scrub, list))
        }
        NbScrubSegment(OUTCOME_WINDOWS, window, { window = it }, fillWidth = true)
        Text("Удерживайте график и ведите пальцем, чтобы увидеть цену в прошлом", color = Nb.muted, fontSize = 11.5.sp)
    }
}

internal fun outcomeSpan(points: List<Pair<Long, Double>>?): Long {
    if (points.isNullOrEmpty()) return 0
    return moneyScrubMillis(points.last().first) - moneyScrubMillis(points.first().first)
}

@Composable
private fun OutcomeLine(points: List<Pair<Long, Double>>, cursor: Pair<Long, Double>?, modifier: Modifier) {
    val values = points.map { it.second }
    val low = (values.min() - .02).coerceAtLeast(0.0)
    val high = (values.max() + .02).coerceAtMost(1.0)
    val tint = if (values.last() >= values.first()) Nb.green else Nb.red
    Canvas(modifier.fillMaxWidth().height(160.dp).semantics {
        contentDescription = "Шанс: ${eventPercent(values.first())} → ${eventPercent(values.last())}"
    }) {
        val span = (high - low).takeIf { it > 0 } ?: 1.0
        fun x(i: Int) = size.width * i / (points.size - 1).coerceAtLeast(1)
        fun y(v: Double) = (size.height * (1 - (v - low) / span)).toFloat()
        val path = Path()
        points.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(i), y(p.second)) else path.lineTo(x(i), y(p.second)) }
        drawPath(path, tint, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        cursor?.let { at ->
            val i = points.indexOfFirst { it.first == at.first }.takeIf { it >= 0 } ?: return@let
            drawLine(Nb.line, Offset(x(i), 0f), Offset(x(i), size.height), 1.dp.toPx())
            drawCircle(tint, 5.dp.toPx(), Offset(x(i), y(at.second)))
        }
    }
}
