package com.kontur.market

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The site's price periods (`WINDOWS` in pages/event.js). */
private val WINDOWS = listOf("1h" to "1Ч", "6h" to "6Ч", "1d" to "1Д", "1w" to "1Н", "1m" to "1М", "max" to "ВСЕ")

/** One line of the chart: who, colour, points (time, price). */
internal class Line(val name: String, val color: Color, val points: List<Pair<Long, Double>>, val previous: Boolean = false)


private fun color(hex: String?, i: Int): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrElse {
    listOf(Nb.brand, Nb.brand3, Nb.brand2, Nb.green)[i % 4]
}

/**
 * 2.1: the native event page — title, the chance chart with the site's periods (1Ч…ВСЕ, touch to read a moment),
 * every outcome with «Да»/«Нет» (the native ticket), the rules.
 */
@Composable
fun EventScreen(api: Api, slug: String, onSignedOut: () -> Unit, buy: (JSONObject, JSONObject, Int) -> Unit, open: (String) -> Unit) {
    var window by rememberSaveable(slug) { mutableStateOf("1w") }
    val ev = rememberLoad(slug, everySec = 30, onSignedOut = onSignedOut) { api.obj("/api/event?slug=$slug").optJSONObject("data") ?: JSONObject() }
    val e = ev.data
    val view = e?.optJSONObject("view")
    val tokens = e?.optJSONArray("contracts").list().flatMap { c -> c.optJSONArray("outcomes").list().map { it.optString("token") } }.filter { it.isNotBlank() }.distinct().take(40)
    val quotes = remember(slug) { androidx.compose.runtime.mutableStateMapOf<String, Double>() }
    val coin = remember(slug) { androidx.compose.runtime.mutableStateListOf<Pair<Long, Double>>() }
    val symbol = if (view?.optString("kind") == "asset") view.optString("symbol") else ""
    LaunchedEffect(slug, tokens, symbol) {
        if ((tokens.isNotEmpty() || symbol.isNotEmpty()) && view?.optString("kind") != "round") {
            liveFeed(api, "/api/live?tokens=" + tokens.joinToString(",") + "&crypto=" + android.net.Uri.encode(symbol)).collect { msg ->
                val data = msg.data
                if (msg.kind == "price") data.optDouble("p").takeIf(Double::isFinite)?.let { quotes[data.optString("t")] = it }
                if (msg.kind == "crypto") data.optDouble("v").takeIf(Double::isFinite)?.let { price ->
                    coin.add(data.optLong("t") to price); if (coin.size > 600) coin.removeAt(0)
                }
            }
        }
    }
    val live = remember(e, quotes.toMap()) { e?.let { event ->
        if (quotes.isEmpty()) return@let event
        val copy = JSONObject(event.toString())
        copy.optJSONArray("contracts").list().forEach { c -> c.optJSONArray("outcomes").list().forEach { o ->
            quotes[o.optString("token")]?.let { o.put("price", it) }
        } }
        copy
    } }
    var compare by rememberSaveable(slug, window) { mutableStateOf(false) }
    val lines = rememberLoad(slug, window, compare, view?.optJSONArray("lines")?.length(), everySec = 60, onSignedOut = onSignedOut) {
        val ls = view?.optJSONArray("lines").list().take(4)
        coroutineScope {
            ls.mapIndexed { i, l ->
                async {
                    val pts = runCatching { api.obj("/api/prices?token=${l.optString("token")}&window=$window").optJSONArray("data") }.getOrNull()
                    Line(l.optString("name"), color(l.optString("color"), i), points(pts))
                }
            }.awaitAll().let { current ->
                val span = mapOf("1h" to 3600L, "6h" to 21600L, "1d" to 86400L, "1w" to 604800L, "1m" to 2592000L)[window]
                val token = ls.firstOrNull()?.optString("token")
                if (!compare || span == null || token.isNullOrBlank()) current else {
                    val now = System.currentTimeMillis() / 1000
                    val previous = api.obj("/api/prices?token=$token&start=" + (now - 2 * span) + "&end=" + (now - span))
                    current + Line("Прошлый период", Nb.muted, points(previous.optJSONArray("data")).map { (t, price) -> t + span to price }, true)
                }
            }
        }
    }
    // 2.4: a crypto round has its own native page (live price against the target)
    if (e != null && view?.optString("kind") == "round") return RoundScreen(api, e, onSignedOut, buy, open)
    val watch = rememberWatch(api, "event", slug)
    EventBody(live, ev.error, ev::refresh, lines.data, window, { window = it }, buy, watch, coin.toList(), compare, { compare = !compare }) {
        if (e != null) EventDetails(api, e, onSignedOut, open)
    }
}

internal fun points(a: JSONArray?): List<Pair<Long, Double>> =
    (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONArray(it) }.filter { it.length() >= 2 }.map { it.optLong(0) to it.optDouble(1) }

/** The event page drawn from data — also used by the screenshot tests. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EventBody(
    e: JSONObject?, error: String?, refresh: () -> Unit, lines: List<Line>?, window: String, setWindow: (String) -> Unit,
    buy: (JSONObject, JSONObject, Int) -> Unit, watch: Watch? = null, coin: List<Pair<Long,Double>> = emptyList(), compare: Boolean = false, toggleCompare: () -> Unit = {}, details: @Composable () -> Unit = {},
) {
    var rules by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        if (e == null || !e.has("title")) {
            item { if (error != null) ErrorCard(error, refresh) else Placeholder(120) }
            if (error == null) item { Placeholder(260) }
            return@LazyColumn
        }
        item { EventBroadcast(e) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RemoteImage(e.optString("image"), 52.dp, 14.dp)
                Spacer(Modifier.width(12.dp))
                Text(e.optString("title"), color = Nb.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
            if (e.optJSONObject("view")?.optString("kind") == "match") {
                val teams = e.optJSONArray("teams").list().map { it.optString("name") }
                Text(teams.joinToString(" · "), color = Nb.text2)
                e.optString("score").takeIf { it.isNotBlank() && it != "null" }?.let { Text(it, style = Big) }
            }
            watch?.let { WatchButton(it) }
            Gap(4)
            val end = e.optString("end").take(10).let { runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(it) }.getOrNull() }
            Text(
                listOfNotNull("Объём ${Fmt.compact(e.optDouble("volume", 0.0))}", end?.let { "до " + SimpleDateFormat("d MMMM yyyy", Locale("ru")).format(it) },
                    if (e.optBoolean("live")) "идёт сейчас" else null).joinToString(" · "),
                color = Nb.muted, fontSize = 13.sp,
            )
        }
        if (e.optJSONObject("view")?.optString("kind") != "none") item {
            NbCard {
                if (e.optJSONObject("view")?.optString("kind") == "asset") {
                    Figure("Цена " + e.optJSONObject("view")?.optString("symbol")?.uppercase(), coin.lastOrNull()?.second?.let(Fmt::usd) ?: "Ожидаем котировку")
                    EquityCurve(coin)
                } else if (lines == null) Placeholder(200) else Chart(lines)
                Gap(10)
                if (e.optJSONObject("view")?.optString("kind") != "asset") SiteOptions(WINDOWS, window) { choice -> setWindow(choice) }
                if (window != "max" && e.optJSONObject("view")?.optString("kind") != "asset") TextButton(toggleCompare) { Text(if (compare) "Убрать прошлый период" else "Сравнить с прошлым периодом") }
            }
        }
        val contracts = e.optJSONArray("contracts").list().let { cs -> if (cs.size > 1) cs.sortedByDescending { if (it.optBoolean("closed")) -1.0 else yesPrice(it) } else cs }
        item { SectionTitle(if (contracts.size > 1) "Исходы" else "Ставка", if (contracts.size > 1) "${contracts.size}" else null) }
        items(contracts, key = { "c" + it.optString("condition") }) { c ->
            NbCard(Modifier.animateContentSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (contracts.size > 1) { RemoteImage(c.optString("image"), 34.dp, 10.dp); Spacer(Modifier.width(10.dp)) }
                    Text(c.optString("label").ifBlank { c.optString("question") }, color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Fmt.chance(yesPrice(c)), color = Nb.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        val ch = c.optDouble("change24h", 0.0)
                        if (Math.abs(ch) >= 0.005) Text((if (ch > 0) "▲ " else "▼ ") + Math.round(Math.abs(ch) * 100) + " п. п.", color = Nb.sign(ch), fontSize = 11.5.sp)
                    }
                }
                if (c.optBoolean("closed")) { Gap(6); Text("Рынок закрыт", color = Nb.muted, fontSize = 13.sp) }
                else { Gap(10); YesNo(c) { i -> buy(e, c, i) } }
            }
        }
        val text = e.optString("rules")
        if (text.isNotBlank()) item {
            NbCard(Modifier.animateContentSize(), onClick = { rules = !rules }) {
                Text("Правила", color = Nb.text, fontWeight = FontWeight.SemiBold)
                Gap(6)
                Text(text, color = Nb.text2, fontSize = 13.5.sp, maxLines = if (rules) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
                if (!rules) Text("показать полностью", color = Nb.brand3, fontSize = 13.sp)
            }
        }
        item {
            details()
            Gap(24)
        }
    }
}

/** The chance chart: lines in the outcomes' colours, the % axis at the right, a finger shows the moment and values. */
@Composable
internal fun Chart(lines: List<Line>) {
    val shown = lines.filter { it.points.size >= 2 }
    if (shown.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp)).background(Nb.bg2), contentAlignment = Alignment.Center) {
            Text("Истории цены за этот период нет", color = Nb.muted, fontSize = 13.sp)
        }
        return
    }
    val t0 = shown.minOf { it.points.first().first }
    val t1 = shown.maxOf { it.points.last().first }.coerceAtLeast(t0 + 1)
    val lo0 = shown.minOf { l -> l.points.minOf { it.second } }
    val hi0 = shown.maxOf { l -> l.points.maxOf { it.second } }
    // the axis keeps at least 20 points of range, rounded to 10 — like the site's chart
    val mid = (lo0 + hi0) / 2
    val half = maxOf((hi0 - lo0) / 2 + 0.02, 0.10)
    val lo = (Math.floor((mid - half) * 10) / 10).coerceAtLeast(0.0)
    val hi = (Math.ceil((mid + half) * 10) / 10).coerceAtMost(1.0)
    var touch by remember(lines) { mutableStateOf<Float?>(null) }
    Column {
        // the legend: the value at the finger, or the latest one
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            shown.take(4).forEach { l ->
                val v = touch?.let { f -> l.points.minByOrNull { Math.abs(it.first - (t0 + (t1 - t0) * f)) }?.second } ?: l.points.last().second
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(l.color))
                    Spacer(Modifier.width(5.dp))
                    Text("${l.name.take(14)} ${Fmt.chance(v)}", color = Nb.text2, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
        touch?.let { f ->
            val at = (t0 + (t1 - t0) * f) * 1000
            Text(SimpleDateFormat("d MMM, HH:mm", Locale("ru")).format(Date(at.toLong())), color = Nb.muted, fontSize = 11.5.sp)
        }
        Gap(6)
        Canvas(
            Modifier.fillMaxWidth().height(200.dp)
                .pointerInput(lines) {
                    detectDragGestures(onDragEnd = { touch = null }, onDragCancel = { touch = null }) { ch, _ -> touch = (ch.position.x / size.width).coerceIn(0f, 1f) }
                }
                .pointerInput(lines) { detectTapGestures(onPress = { touch = (it.x / size.width).coerceIn(0f, 1f); tryAwaitRelease(); touch = null }) },
        ) {
            val w = size.width - 34.dp.toPx()
            val h = size.height
            val x = { t: Long -> ((t - t0).toFloat() / (t1 - t0)) * w }
            val y = { v: Double -> (h - 4f - ((v - lo) / (hi - lo)).toFloat() * (h - 8f)) }
            val dash = PathEffect.dashPathEffect(floatArrayOf(4f, 8f))
            var g = lo
            while (g <= hi + 1e-9) {
                drawLine(Nb.line, Offset(0f, y(g)), Offset(w, y(g)), 1f, pathEffect = dash)
                drawContext.canvas.nativeCanvas.drawText("${Math.round(g * 100)}%", w + 6.dp.toPx(), y(g) + 4.dp.toPx(),
                    android.graphics.Paint().apply { color = android.graphics.Color.argb(255, 155, 145, 170); textSize = 10.sp.toPx(); isAntiAlias = true })
                g += if (hi - lo > 0.5) 0.2 else 0.1
            }
            shown.forEach { l ->
                val p = Path()
                l.points.forEachIndexed { i, (t, v) -> if (i == 0) p.moveTo(x(t), y(v)) else p.lineTo(x(t), y(v)) }
                drawPath(p, l.color, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                val last = l.points.last()
                drawCircle(l.color, 3.5.dp.toPx(), Offset(x(last.first), y(last.second)))
            }
            touch?.let { f -> drawLine(Nb.text2, Offset(f * w, 0f), Offset(f * w, h), 1f) }
        }
    }
}

