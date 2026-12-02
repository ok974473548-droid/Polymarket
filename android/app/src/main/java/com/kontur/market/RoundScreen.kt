package com.kontur.market

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

private val coin = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale("ru")).apply { groupingSeparator = ' ' })

/**
 * 2.4: a crypto round «вверх или вниз» natively — the coin's live Chainlink price against the round's target (the
 * same data as the site's round chart, /api/crypto-round, every 2 s), time left, the last rounds, «Вверх»/«Вниз» with
 * their prices (the native ticket), and the way to the round that is on now or the next one.
 */
@Composable
fun RoundScreen(api: Api, event: JSONObject, onSignedOut: () -> Unit, buy: (JSONObject, JSONObject, Int) -> Unit, open: (String) -> Unit, embedded:Boolean=false) {
    val slug = event.optString("slug")
    val round = rememberLoad("round", slug, everySec = 10, onSignedOut = onSignedOut) { api.obj("/api/crypto-round?slug=" + android.net.Uri.encode(slug)) }
    val data = round.data
    val symbol = data?.optString("symbol").orEmpty()
    val live = remember(slug) { androidx.compose.runtime.mutableStateMapOf<Long, Double>() }
    LaunchedEffect(slug, symbol, data?.optBoolean("finished")) {
        if (symbol.isNotBlank() && data?.optBoolean("finished") == false) {
            liveFeed(api, "/api/live?crypto=" + android.net.Uri.encode(symbol) + "&round=" + android.net.Uri.encode(slug)).collect { message ->
                if (message.kind == "crypto") {
                    val t = message.data.optLong("t")
                    val v = message.data.optDouble("v")
                    if (v.isFinite() && t in data.optLong("start")..data.optLong("end")) {
                        live[t] = v
                        if (live.size > 3600) live.keys.minOrNull()?.let { live.remove(it) }
                    }
                }
            }
        }
    }
    val fresh = remember(data, live.toMap()) {
        if (data == null || live.isEmpty() || data.optBoolean("finished")) data else {
            val series = java.util.TreeMap<Long, Double>()
            points(data.optJSONArray("points")).forEach { (t, v) -> series[t] = v }; series.putAll(live)
            JSONObject(data.toString()).put("points", org.json.JSONArray().apply { series.forEach { (t, v) -> put(org.json.JSONArray().put(t).put(v)) } })
        }
    }
    RoundBody(event, fresh, round.error, round::refresh, buy, open, embedded)
}

/** The round drawn from data — also used by the screenshot tests. */
@Composable
internal fun RoundBody(event: JSONObject, r: JSONObject?, error: String?, refresh: () -> Unit, buy: (JSONObject, JSONObject, Int) -> Unit, open: (String) -> Unit, embedded:Boolean=false) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    val still = LocalStill.current
    if (!still) LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() / 1000 } }
    val frame = if (embedded) Modifier.fillMaxWidth() else Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)
    Column(frame, verticalArrangement = rowGap) {
        if (!embedded) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RemoteImage(event.optString("image"), 44.dp, 22.dp)
                Spacer(Modifier.width(12.dp))
                Text(event.optString("title"), color = Nb.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
        }
        if (r == null) { if (error != null) ErrorCard(error, refresh) else Placeholder(260); return@Column }
        val pts = r.optJSONArray("points").let { a -> (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONArray(it) }.map { it.optLong(0) to it.optDouble(1) } }
        val target = if (r.isNull("target")) null else r.optDouble("target")
        val price = pts.lastOrNull()?.second
        val end = r.optLong("end")
        val start = r.optLong("start")
        val clock = if (still) r.optDouble("now").toLong() else now
        val left = end - clock
        NbCard {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text("Цель", color = Nb.muted, fontSize = 12.5.sp)
                        Text(target?.let { "$" + coin.format(it) } ?: "ждём начала", color = Nb.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text("${r.optString("name")} сейчас", color = Nb.muted, fontSize = 12.5.sp)
                        val up = price != null && target != null && price >= target
                        Text(price?.let { "$" + coin.format(it) } ?: "—", color = if (target == null || price == null) Nb.text else if (up) Nb.green else Nb.red,
                            fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        if (price != null && target != null) Text((if (up) "▲ " else "▼ ") + "$" + coin.format(Math.abs(price - target)), color = if (up) Nb.green else Nb.red, fontSize = 12.5.sp)
                    }
                }
                Gap(10)
                RoundChart(pts, target, start, end)
                Gap(8)
                Text(
                    when {
                        r.optBoolean("finished") -> "Раунд завершён"
                        clock < start -> "Начнётся через ${mmss(start - clock)}"
                        left > 0 -> "До конца раунда ${mmss(left)}"
                        else -> "Подводим итог…"
                    },
                    color = Nb.text2, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                )
        }
        val c = event.optJSONArray("contracts").list().firstOrNull()
        if (!embedded && c != null && !c.optBoolean("closed")) {
            val outs = c.optJSONArray("outcomes").list()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                outs.take(2).forEachIndexed { i, o ->
                    val name = when (o.optString("name")) { "Up" -> "Вверх"; "Down" -> "Вниз"; else -> o.optString("name") }
                    OutcomeButton("$name ${Fmt.cents(o.optDouble("price", 0.0))}", if (i == 0) Nb.green else Nb.red, Modifier.weight(1f)) { buy(event, c, i) }
                }
            }
        }
        val past = r.optJSONArray("past").list()
        if (past.isNotEmpty()) {
            SectionTitle("Прошлые раунды")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                past.takeLast(12).forEach { p ->
                    val up = p.optString("outcome") == "up"
                    Box(Modifier.size(26.dp).clip(CircleShape).background((if (up) Nb.green else Nb.red).copy(alpha = .22f)), contentAlignment = Alignment.Center) {
                        Text(if (up) "▲" else "▼", color = if (up) Nb.green else Nb.red, fontSize = 11.sp)
                    }
                }
            }
        }
        Row {
                val live = r.optString("live")
                if (live.isNotBlank() && live != event.optString("slug")) TextButton({ open("/event/$live") }) { Text("К текущему раунду") }
                r.optString("next").takeIf { it.isNotBlank() }?.let { TextButton({ open("/event/$it") }) { Text("Следующий") } }
                r.optString("prev").takeIf { it.isNotBlank() }?.let { TextButton({ open("/event/$it") }) { Text("Предыдущий") } }
        }
        if (!embedded) Gap(24)
    }
}

private fun mmss(s: Long): String = if (s >= 3600) "${s / 3600} ч ${(s % 3600) / 60} мин" else "%d:%02d".format(s / 60, s % 60)

/** The coin's price over the round with the target as a dashed line — above it the line is green, below red. */
@Composable
private fun RoundChart(pts: List<Pair<Long, Double>>, target: Double?, start: Long, end: Long) {
    if (pts.size < 2) {
        Box(Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp)).background(Nb.bg2), contentAlignment = Alignment.Center) {
            Text("Цена появится с началом раунда", color = Nb.muted, fontSize = 13.sp)
        }
        return
    }
    val values = pts.map { it.second } + listOfNotNull(target)
    val lo = values.min()
    val hi = values.max().let { if (it - lo < 1e-9) lo + 1 else it }
    val pad = (hi - lo) * 0.12
    // a round being played comes with its last minutes only: the line starts at the left edge, the end of the round is at the right
    val t0 = pts.first().first
    val t1 = maxOf(end, pts.last().first)
    Canvas(Modifier.fillMaxWidth().height(160.dp)) {
        val x = { t: Long -> ((t - t0).toFloat() / (t1 - t0).coerceAtLeast(1)) * size.width }
        val y = { v: Double -> (size.height - ((v - lo + pad) / (hi - lo + 2 * pad)).toFloat() * size.height) }
        target?.let { drawLine(Nb.text2, Offset(0f, y(it)), Offset(size.width, y(it)), 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))) }
        val p = Path()
        pts.forEachIndexed { i, (t, v) -> if (i == 0) p.moveTo(x(t), y(v)) else p.lineTo(x(t), y(v)) }
        val last = pts.last()
        val up = target == null || last.second >= target
        drawPath(p, if (up) Nb.green else Nb.red, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(if (up) Nb.green else Nb.red, 4.dp.toPx(), Offset(x(last.first), y(last.second)))
    }
}

