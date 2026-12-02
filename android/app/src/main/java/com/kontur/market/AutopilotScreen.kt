package com.kontur.market

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal fun pilotResult(summary: JSONObject, period: String) = if (period == "all") summary.optDouble("profit")
    else summary.optJSONObject("periods")?.optJSONObject(period)?.optDouble("total") ?: Double.NaN

internal class Pilot(val summary: JSONObject, val state: JSONObject)

private fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private val PERIODS = listOf("all" to "Всё", "30d" to "30 дн.", "7d" to "7 дн.", "1d" to "Сутки")

/**
 * Native autopilot overview: on/off, the result by period (net of deposits, as the site counts it), the curve,
 * what needs attention, the open bets and the team. Settings, the journal and player pages open the site's pages.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AutopilotScreen(api: Api, onSignedOut: () -> Unit, open: (String) -> Unit, section: String, select: (String) -> Unit, otherSection: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = rememberLoad(api.base, onSignedOut = onSignedOut) { api.obj("/api/autopilot") }
    val summary = rememberLoad(api.base, section == "overview", onSignedOut = onSignedOut) { if (section == "overview") api.obj("/api/autopilot/summary") else JSONObject() }
    fun refresh() { state.refresh(); summary.refresh() }
    var askOff by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf(false) }
    var money by remember { mutableStateOf(false) }

    // 1.44 on the site, 2.3 in the app: «off» can be a pause for some hours — the autopilot switches itself back on
    fun setOn(on: Boolean, hours: Int? = null) {
        if (switching) return
        switching = true
        scope.launch {
            try {
                api.post("/api/autopilot/enable", JSONObject().put("on", on).apply { if (hours != null) put("hours", hours) })
                Toast.makeText(ctx, if (on) "Автопилот включён" else if (hours != null) "Пауза на $hours ч: потом автопилот включится сам" else "Автопилот выключен: новые покупки остановлены", Toast.LENGTH_SHORT).show()
                refresh()
            } catch (e: SignedOut) {
                onSignedOut()
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show()
            } finally {
                switching = false
            }
        }
    }

    if (askOff) AlertDialog(
        onDismissRequest = { askOff = false },
        title = { Text("Выключить автопилот?") },
        text = {
            Column {
                Text("Новые сделки игроков копироваться не будут. Открытые ставки останутся и будут закрываться, когда игроки продают или рынки решаются.")
                Gap(10)
                Text("Пауза на время:", color = Nb.muted, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(1, 6, 24).forEach { h -> TextButton({ askOff = false; setOn(false, h) }) { Text("$h ч") } }
                }
            }
        },
        confirmButton = { TextButton({ askOff = false; setOn(false) }) { Text("Выключить совсем", color = Nb.red) } },
        dismissButton = { TextButton({ askOff = false }) { Text("Отмена") } },
    )
    if (money) state.data?.optJSONObject("account")?.let { acc -> MoneySheet(api, acc, onClose = { money = false }, onDone = ::refresh, onSignedOut = onSignedOut) }
    val loaded = state.data
    Column(Modifier.fillMaxSize()) {
        if (loaded != null) PilotHeader(loaded, summary.data, switching, { on -> if (on) setOn(true) else askOff = true }, { money = true }, { open("/ap/rules") })
        else if (state.error != null) ErrorCard(state.error!!, state::refresh) else Placeholder(80)
        ScrollablePilotTabs(section, select)
        if (section == "overview") AutopilotBody(loaded?.let { d -> summary.data?.let { Pilot(it, d) } }, summary.error, summary.busy, ::refresh, open, includeHeader = false)
        else otherSection()
    }
}

@Composable
private fun PilotHeader(state: JSONObject, summary: JSONObject?, switching: Boolean, toggle: (Boolean) -> Unit, money: () -> Unit, rules: () -> Unit) {
    val enabled = state.optBoolean("enabled")
    val pause = state.optLong("resume_at")
    NbCard(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Автопилот", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(if (enabled) "Включён · игроков " + state.optJSONObject("players")?.optJSONArray("active").list().size
                    else if (pause > 0) "Пауза до " + java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale("ru")).format(java.util.Date(pause * 1000)) else "Выключен",
                    color = Nb.muted, fontSize = 12.sp)
            }
            Switch(enabled, toggle, enabled = !switching, colors = SwitchDefaults.colors(checkedTrackColor = Nb.brand2))
            androidx.compose.material3.IconButton(money, enabled = state.optJSONObject("account") != null) { androidx.compose.material3.Icon(Ic.Wallet, "Деньги") }
            androidx.compose.material3.IconButton(rules) { androidx.compose.material3.Icon(Ic.Sliders, "Правила") }
        }
        Text("Капитал   " + (state.optJSONObject("account")?.amount("total") ?: summary?.amount("equity") ?: "—"), modifier = Modifier.peekAmount(), color = Nb.text)
    }
}

/** What the autopilot overview shows, drawn from data — also used by the screenshot tests. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AutopilotBody(
    data: Pilot?, error: String?, busy: Boolean, refresh: () -> Unit, open: (String) -> Unit,
    switching: Boolean = false, onToggle: (Boolean) -> Unit = {}, onMoney: () -> Unit = {}, includeHeader: Boolean = true,
) {
    var period by rememberSaveable { mutableStateOf("all") }
    PullToRefreshBox(isRefreshing = busy && data != null, onRefresh = refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
            val p = data
            if (p == null) {
                item { if (error != null) ErrorCard(error, refresh) else Placeholder(170) }
                if (error == null) item { Placeholder(120) }
                return@LazyColumn
            }
            val s = p.summary
            if (includeHeader) item { PilotHeader(p.state, s, switching, onToggle, onMoney) { open("/ap/rules") } }
            item {
                val per = s.optJSONObject("periods")?.optJSONObject(period) ?: JSONObject()
                val total = pilotResult(s, period)
                NbCard(Modifier.animateContentSize()) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Итог", color = Nb.muted, modifier = Modifier.weight(.23f)); SiteOptions(PERIODS, period, Modifier.weight(.77f)) { choice -> period = choice } }
                    Gap(12)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(if (total.isFinite()) Fmt.signedUsd(total) else "—", color = Nb.sign(total), fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(10.dp))
                        if (!per.isNull("pct")) Text(Fmt.signedPct(per.optDouble("pct", 0.0)), color = Nb.sign(total), fontSize = 15.sp, modifier = Modifier.padding(bottom = 4.dp))
                    }
                    if (period == "all" && total.isFinite()) {
                        val openResult = s.optJSONArray("open").list().sumOf { it.optDouble("result", 0.0) }
                        Text("К внесённому · закрыто " + Fmt.signedUsd(total - openResult) + " · открыто " + Fmt.signedUsd(openResult), color = Nb.muted, fontSize = 12.sp)
                    } else Text("К капиталу за период", color = Nb.muted, fontSize = 12.sp)
                    Gap(10)
                    val days = period.removeSuffix("d").toIntOrNull()
                    val since = days?.let { s.optLong("at") - it * 86400L }
                    Curve(s.optJSONArray("curve"), since)
                    val risk = p.state.optJSONObject("risk")
                    val drawdown = if (risk != null && risk.optDouble("updated", 0.0) > 0 && !risk.optBoolean("data_paused")) risk.amount("drawdown_pct") { Fmt.shares(it) + "%" } else "ждём оценку"
                    Figure("Спад", drawdown)
                }
            }
            item { PilotOverviewTiles(s, p.state, period, open) }
            val attention = s.optJSONArray("attention").objs().filter { it.optString("kind") == "leader_out" }
            if (attention.isNotEmpty()) {
                item { SectionTitle("Требует внимания", "${attention.size}") }
                items(attention) { a ->
                    NbCard(onClick = { a.optString("event_slug").takeIf { it.isNotBlank() }?.let { open("/event/$it") } }) {
                        Text(a.optString("title"), color = Nb.text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Gap(4)
                        Text("${Fmt.nameOf(a.optString("player"), a.optString("wallet"))} уже вышел из ставки, а копия ещё открыта", color = Nb.brand2, fontSize = 13.sp)
                    }
                }
            }
            val bets = s.optJSONArray("open").objs()
            item { SectionTitle("Открытые ставки", if (bets.isEmpty()) null else "${bets.size}") }
            if (bets.isEmpty()) item { Empty("Открытых ставок нет: автопилот ждёт сделок игроков.") }
            items(bets, key = { "b" + it.optInt("id") }) { b -> BetRow(b) { b.optString("event_slug").takeIf { it.isNotBlank() }?.let { open("/event/$it") } } }

            val players = p.state.optJSONObject("players")
            val team = (players?.optJSONArray("active").list() + players?.optJSONArray("retired").list()).mapNotNull { player ->
                val copies = player.optJSONObject("copies_lifetime") ?: player.optJSONObject("copies")
                val pnl = copies?.optDouble("pnl") ?: Double.NaN
                if (kotlin.math.abs(pnl) >= .005) player to pnl else null
            }.sortedByDescending { it.second }.take(8)
            item { SectionTitle("Кто принёс") }
            if (team.isEmpty()) item { Empty("Результатов копий пока нет.") }
            items(team, key = { "t" + it.first.optString("wallet") }) { (player, pnl) ->
                NbCard(onClick = { open("/traders/" + player.optString("wallet")) }) {
                    Row { Text(Fmt.nameOf(player.optString("name"), player.optString("wallet")), Modifier.weight(1f))
                        Text(Fmt.signedUsd(pnl), color = Nb.sign(pnl)) }
                }
            }
            item { SectionTitle("По дням"); ResultDays(s.optJSONArray("daily")) }
            item {
                Gap(8)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ open("/ap/team") }) { Text("Вся команда") }
                    TextButton({ open("/ap/journal") }) { Text("Журнал") }
                    TextButton({ open("/ap/bets") }) { Text("Все ставки") }
                }
                Gap(24)
            }
        }
    }
}

/** The result curve: a line in the brand gradient that draws itself in (600 ms) on first show. */
@Composable
private fun Curve(raw: JSONArray?, since: Long?) {
    val all = points(raw)
    val window = if (since == null) all else listOfNotNull(all.lastOrNull { it.first < since }?.let { since to it.second }) + all.filter { it.first >= since }
    val base = if (since == null) 0.0 else window.firstOrNull()?.second ?: 0.0
    val pts = window.map { it.second - base }
    if (pts.size < 2) {
        Box(Modifier.fillMaxWidth().height(90.dp).clip(RoundedCornerShape(12.dp)).background(Nb.bg2), contentAlignment = Alignment.Center) {
            Text("Кривая появится после первых сделок", color = Nb.muted, fontSize = 13.sp)
        }
        return
    }
    // in a preview or a screenshot test the curve is drawn whole at once; on the phone it draws itself in
    val still = androidx.compose.ui.platform.LocalInspectionMode.current || LocalStill.current
    var shown by remember { mutableStateOf(still) }
    val k by animateFloatAsState(if (shown) 1f else 0f, tween(600), label = "curve")
    androidx.compose.runtime.LaunchedEffect(Unit) { shown = true }
    val lo = minOf(0.0, pts.min())
    val hi = maxOf(0.0, pts.max()).let { if (it - lo < 1e-9) lo + 1 else it }
    Canvas(Modifier.fillMaxWidth().height(110.dp)) {
        val n = (pts.size * k).toInt().coerceAtLeast(2).coerceAtMost(pts.size)
        val duration = (window.last().first - window.first().first).coerceAtLeast(1L)
        fun x(i: Int) = size.width * ((window[i].first - window.first().first).toDouble() / duration).toFloat()
        val y = { v: Double -> (size.height - 6f - ((v - lo) / (hi - lo)).toFloat() * (size.height - 12f)) }
        val line = Path()
        pts.take(n).forEachIndexed { i, v -> if (i == 0) line.moveTo(0f, y(v)) else line.lineTo(x(i), y(v)) }
        val fill = Path().apply { addPath(line); lineTo(x(n - 1), size.height); lineTo(0f, size.height); close() }
        val color = if (pts.last() >= 0) Nb.green else Nb.red
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = .22f), color.copy(alpha = 0f))))
        drawPath(line, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color, 3.5.dp.toPx(), Offset(x(n - 1), y(pts[n - 1])))
    }
}

@Composable
internal fun BetRow(b: JSONObject, onClick: () -> Unit) {
    val res = b.optDouble("result", 0.0)
    NbCard(onClick = onClick) {
        Text(b.optString("title"), color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Gap(6)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(b.optString("outcome"), Nb.text)
            Spacer(Modifier.width(8.dp))
            Text(Fmt.nameOf(b.optString("player"), b.optString("wallet")), color = Nb.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (!b.isNull("end")) Text(Fmt.until(b.optDouble("end")), color = Nb.muted, fontSize = 12.sp)
        }
        Gap(8)
        Row(Modifier.fillMaxWidth()) {
            Figure("Поставлено", Fmt.usd(b.optDouble("cost", 0.0)), Modifier.weight(1f))
            Figure("Стоит сейчас", Fmt.usd(b.optDouble("value", 0.0)), Modifier.weight(1f))
            Figure("Итог", Fmt.signedUsd(res), Modifier.weight(1f), Nb.sign(res))
        }
    }
}

@Composable
private fun ResultDays(raw: JSONArray?) {
    val days = points(raw)
    if (days.isEmpty()) { Empty("Данных по дням пока нет."); return }
    Text("${days.size} дн. · ${days.count { it.second > 0 }} в плюс", color = Nb.muted)
    Canvas(Modifier.fillMaxWidth().height(64.dp)) {
        val peak = days.maxOf { kotlin.math.abs(it.second) }.coerceAtLeast(.01)
        val w = size.width / days.size
        days.forEachIndexed { i, (_, v) ->
            val h = (kotlin.math.abs(v) / peak).toFloat() * (size.height / 2 - 2)
            drawRect(Nb.sign(v), androidx.compose.ui.geometry.Offset(i * w, if (v > 0) size.height / 2 - h else size.height / 2),
                androidx.compose.ui.geometry.Size(w * .8f, h.coerceAtLeast(1f)))
        }
    }
}
