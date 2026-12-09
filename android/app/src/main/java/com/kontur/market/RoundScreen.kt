package com.kontur.market

import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.util.TreeMap
import kotlin.math.abs

internal val roundOrange = Color(0xfff7931a)
internal val roundUp = Color(0xff34ca5b)
internal val roundDown = Color(0xffff5c56)

@Composable
internal fun RoundScreen(api: Api, event: JSONObject, onSignedOut: () -> Unit,
    buy: (JSONObject, JSONObject, Int) -> Unit, open: (String) -> Unit, embedded: Boolean, updates: RoundUpdates) {
    val slug = event.optString("slug")
    var round by remember(api, slug) { mutableStateOf<JSONObject?>(null) }
    var error by remember(api, slug) { mutableStateOf<String?>(null) }
    var retry by remember(slug) { mutableIntStateOf(0) }
    LaunchedEffect(api, slug, retry) {
        do {
            try {
                val fresh = api.obj("/api/crypto-round?slug=" + Uri.encode(slug))
                round = fresh
                error = null
                if (fresh.optBoolean("finished")) break
                // 3.7: with the target known, sleep until the round ends, then ask until the result is confirmed
                val left = fresh.optDouble("end") - fresh.optDouble("now", System.currentTimeMillis() / 1000.0)
                if (fresh.portfolioValue("target") != null && left > 5) { delay(((left - 2) * 1000).toLong()); continue }
            } catch (e: CancellationException) { throw e }
            catch (_: SignedOut) { onSignedOut(); break }
            catch (e: Exception) { if (round == null) { error = e.message; break } }
            delay(5000)
        } while (true)
    }
    RoundBody(event, round, error, { retry++ }, buy, open, embedded, updates)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RoundBody(event: JSONObject, r: JSONObject?, error: String?, refresh: () -> Unit,
    buy: (JSONObject, JSONObject, Int) -> Unit, open: (String) -> Unit, embedded: Boolean = false,
    updates: RoundUpdates? = null) {
    val frame = if (embedded) Modifier.fillMaxWidth() else Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)
    Column(frame, verticalArrangement = rowGap) {
        if (!embedded) Text(event.optString("title"), color = Nb.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (r == null) {
            if (error == null) NbCard { SiteLoadingBlock(320) } else if (!embedded) ErrorCard(error, refresh)
            return@Column
        }
        val still = LocalStill.current
        val base = remember(r) { r.portfolioValue("now") ?: System.currentTimeMillis() / 1000.0 }
        var now by remember(r) { mutableDoubleStateOf(base) }
        val start = r.optLong("start")
        val end = r.optLong("end")
        val span = (end - start).coerceAtLeast(1)
        val finished = r.optBoolean("finished")
        if (!still && !finished) LaunchedEffect(r) {
            val received = SystemClock.elapsedRealtime()
            while (now <= end + 3) {
                now = base + (SystemClock.elapsedRealtime() - received) / 1000.0
                delay(150)
            }
        }
        val ended = finished || now >= end
        val full = finished || now >= end + 2.5
        val serverPoints = remember(r) { points(r.optJSONArray("points")).filter { it.second.isFinite() } }
        val ticks = updates?.prices?.toMap().orEmpty()
        val series = remember(serverPoints, ticks, start, end) {
            TreeMap<Long, Double>().apply {
                putAll(serverPoints)
                putAll(ticks.filterKeys { it in (start-30)..(end+2) })
            }.map { it.key to it.value }
        }
        val last = series.lastOrNull()?.second
        val target = r.portfolioValue("target")?.takeIf { it != 0.0 }
        var candles by rememberSaveable(event.optString("slug")) { mutableStateOf(false) }
        NbCard {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Column {
                    RoundNote("Целевая цена"); RoundNumber(target?.let { roundMoney(it) } ?: "—", Nb.text)
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RoundNote(if (ended) "Итоговая цена" else "Текущая цена")
                        if (last != null && target != null) {
                            val d = last - target
                            Spacer(Modifier.width(4.dp))
                            Text((if (d >= 0) "▲ " else "▼ ") + roundMoney(abs(d), if (abs(last) >= 10000) 0 else coinDigits(last)),
                                color = if (d >= 0) roundUp else roundDown, fontSize = 11.sp)
                        }
                    }
                    RoundNumber(last?.let { roundMoney(it) }.orEmpty(), roundOrange)
                }
                if (ended) {
                    val dest = r.optString(if (finished) "live" else "next")
                    if (dest.isNotBlank()) PilotButton("К текущему раунду ›") { open("/event/" + Uri.encode(dest)) }
                } else {
                    val remaining = (end-now).toLong().coerceAtLeast(0)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (span >= 14400) RoundCounter(remaining/3600, "Ч")
                        RoundCounter(if (span >= 14400) remaining/60%60 else remaining/60, "МИН")
                        RoundCounter(remaining%60, "СЕК")
                    }
                }
            }
            if (ended && last != null && target != null) {
                // 3.7: the result says itself; until Polymarket confirms it, it is only the last price against the target
                val up = last >= target
                Gap(8)
                Text((if (finished) "Итог: " else "По последней цене: ") + (if (up) "▲ Вверх" else "▼ Вниз") +
                    (if (finished) "" else " — ждём подтверждения"), color = if (up) roundUp else roundDown, fontSize = 16.sp,
                    fontWeight = FontWeight.Bold)
            }
            Gap(10)
            val trades = if (ended) emptyList() else updates?.trades.orEmpty()
            // 3.21: candles — TradingView Lightweight Charts (zoom, scroll, crosshair); the line stays our own canvas
            if (candles) RoundCandlesChart(series, target, start, end, now, full) { RoundPlot(series, target, start, end, now, full, true, trades) }
            else RoundPlot(series, target, start, end, now, full, false, trades)
            Gap(8)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                RoundNote("Прошлые")
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    r.optJSONArray("past").list().takeLast(5).forEach {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(if (it.optString("outcome") == "up") roundUp else roundDown))
                    }
                }
                listOf(-1, 0, 1).forEach { delta ->
                    val t = start + span * (delta + if (span >= 86400) 1 else 0)
                    val label = roundTime(t, if (span >= 86400) "d MMM" else "HH:mm")
                    val path = if (delta == 0) "" else r.optString(if (delta < 0) "prev" else "next")
                    Text(label, Modifier.clickable(enabled = path.isNotBlank()) { open("/event/" + Uri.encode(path)) }.padding(4.dp),
                        color = if (delta == 0) Nb.text else Nb.muted, fontSize = 12.sp)
                }
                SiteSegment(listOf("Линия", "Свечи"), if (candles) 1 else 0, Modifier.width(145.dp)) { candles = it == 1 }
            }
            Gap(8)
            val interval = (if (span >= 3600) roundTime(start, "d MMM") + ", " else "") + roundTime(start,"HH:mm") + "–" + roundTime(end,"HH:mm")
            val window = if (finished) "Показан весь раунд." else "Видны последние 30 секунд, в режиме «Свечи» — весь известный отрезок раунда."
            RoundNote(r.optString("name") + ", " + interval + ": цена по Chainlink — по ней Polymarket решает исход. " + window +
                " Пунктир «Цель» — цена на старте раунда: если к концу цена выше, исход «Вверх»." +
                if (finished) "" else " Слева внизу всплывают покупки: зелёные — «Вверх», красные — «Вниз».")
        }
        if (!embedded) event.optJSONArray("contracts").list().firstOrNull()?.takeIf { !it.optBoolean("closed") }?.let { c ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                c.optJSONArray("outcomes").list().take(2).forEachIndexed { i, o ->
                    val name = when (val label = o.optString("name")) { "Up" -> "Вверх"; "Down" -> "Вниз"; else -> label }
                    OutcomeButton("$name " + Fmt.cents(o.optDouble("price", 0.0)), if (i == 0) Nb.green else Nb.red, Modifier.weight(1f)) { buy(event, c, i) }
                }
            }
        }
    }
}

@Composable private fun RoundNote(label: String) = Text(label, color = Nb.muted, fontSize = 12.sp, lineHeight = 17.sp)
@Composable private fun RoundNumber(label: String, tint: Color) = RollText(label, tint, TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold))
@Composable private fun RoundCounter(value: Long, unit: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        RoundNumber(value.toString().padStart(2,'0'), Nb.text)
        RoundNote(unit)
    }
}
