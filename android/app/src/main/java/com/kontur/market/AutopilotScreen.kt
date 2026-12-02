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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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

internal class Pilot(val summary: JSONObject, val state: JSONObject)

private fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private val PERIODS = listOf("1d" to "День", "7d" to "Неделя", "30d" to "Месяц", "all" to "Всё время")

/**
 * Native autopilot overview: on/off, the result by period (net of deposits, as the site counts it), the curve,
 * what needs attention, the open bets and the team. Settings, the journal and player pages open the site's pages.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutopilotScreen(api: Api, onSignedOut: () -> Unit, open: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st = rememberLoad(api.base, onSignedOut = onSignedOut) { Pilot(api.obj("/api/autopilot/summary"), api.obj("/api/autopilot")) }
    var askOff by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf(false) }
    var money by remember { mutableStateOf(false) }

    // 1.44 on the site, 2.3 in the app: «off» can be a pause for some hours — the autopilot switches itself back on
    fun setOn(on: Boolean, hours: Int? = null) {
        switching = true
        scope.launch {
            try {
                api.post("/api/autopilot/enable", JSONObject().put("on", on).apply { if (hours != null) put("hours", hours) })
                Toast.makeText(ctx, if (on) "Автопилот включён" else if (hours != null) "Пауза на $hours ч: потом автопилот включится сам" else "Автопилот выключен: новые покупки остановлены", Toast.LENGTH_SHORT).show()
                st.refresh()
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
    if (money) st.data?.state?.optJSONObject("account")?.let { acc -> MoneySheet(api, acc, onClose = { money = false }, onDone = { st.refresh() }, onSignedOut = onSignedOut) }

    AutopilotBody(st.data, st.error, st.busy, { st.refresh() }, open, switching, onToggle = { on -> if (on) setOn(true) else askOff = true }, onMoney = { money = true })
}

/** What the autopilot overview shows, drawn from data — also used by the screenshot tests. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AutopilotBody(
    data: Pilot?, error: String?, busy: Boolean, refresh: () -> Unit, open: (String) -> Unit,
    switching: Boolean = false, onToggle: (Boolean) -> Unit = {}, onMoney: () -> Unit = {},
) {
    var period by rememberSaveable { mutableStateOf("7d") }
    PullToRefreshBox(isRefreshing = busy && data != null, onRefresh = refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
            item { Eyebrow("Автопилот"); Gap(6) }
            val p = data
            if (p == null) {
                item { if (error != null) ErrorCard(error, refresh) else Placeholder(170) }
                if (error == null) item { Placeholder(120) }
                return@LazyColumn
            }
            val s = p.summary
            val enabled = p.state.optBoolean("enabled")
            val pause = p.state.optDouble("resume_at", 0.0)
            item {
                NbCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("На счёте автопилота", color = Nb.muted, fontSize = 13.sp)
                            Text(Fmt.usd(s.optDouble("equity", 0.0)), style = Big, color = Nb.text)
                        }
                        Switch(
                            checked = enabled, enabled = !switching,
                            onCheckedChange = onToggle,
                            colors = SwitchDefaults.colors(checkedTrackColor = Nb.brand),
                        )
                    }
                    Text(
                        when {
                            enabled -> "Включён: копирует сделки игроков команды"
                            pause > 0 -> "На паузе до ${java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale("ru")).format(java.util.Date((pause * 1000).toLong()))}"
                            else -> "Выключен: новые сделки не копируются"
                        },
                        color = if (enabled) Nb.green else Nb.muted, fontSize = 13.sp,
                    )
                    Gap(10)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.FilledTonalButton(onMoney) { Text("Деньги") }
                        androidx.compose.material3.FilledTonalButton({ open("/ap/rules") }) { Text("Правила") }
                        androidx.compose.material3.FilledTonalButton({ open("/ap/team") }) { Text("Команда") }
                    }
                }
            }
            item {
                val per = s.optJSONObject("periods")?.optJSONObject(period) ?: JSONObject()
                val total = per.optDouble("total", 0.0)
                NbCard(Modifier.animateContentSize()) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        PERIODS.forEachIndexed { i, (key, label) ->
                            SegmentedButton(
                                selected = period == key, onClick = { period = key },
                                shape = SegmentedButtonDefaults.itemShape(i, PERIODS.size),
                                colors = SegmentedButtonDefaults.colors(activeContainerColor = Nb.brandSoft, activeContentColor = Nb.text),
                                icon = {},
                            ) { Text(label, fontSize = 12.sp, maxLines = 1) }
                        }
                    }
                    Gap(12)
                    Text("Итог за период", color = Nb.muted, fontSize = 13.sp)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(Fmt.signedUsd(total), color = Nb.sign(total), fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(10.dp))
                        if (!per.isNull("pct")) Text(Fmt.signedPct(per.optDouble("pct", 0.0)), color = Nb.sign(total), fontSize = 15.sp, modifier = Modifier.padding(bottom = 4.dp))
                    }
                    Text("Без пополнений и выводов", color = Nb.muted, fontSize = 12.sp)
                    Gap(10)
                    Row(Modifier.fillMaxWidth()) {
                        val closed = per.optInt("closed", 0)
                        Figure("Закрыто ставок", "$closed", Modifier.weight(1f))
                        Figure("Выиграно", "${per.optInt("wins", 0)}", Modifier.weight(1f))
                        Figure("Доля побед", if (per.isNull("wr")) "—" else Fmt.pctPlain(per.optDouble("wr", 0.0)), Modifier.weight(1f))
                    }
                    Gap(14)
                    Curve(s.optJSONArray("curve"))
                }
            }
            val attention = s.optJSONArray("attention").objs()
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

            val team = p.state.optJSONObject("players")?.optJSONArray("active").objs().sortedByDescending { it.optDouble("score", 0.0) }
            item { SectionTitle("Команда", if (team.isEmpty()) null else "${team.size}") }
            if (team.isEmpty()) item { Empty("В команде пока никого: автопилот подбирает игроков.") }
            items(team, key = { "t" + it.optString("wallet") }) { pl -> PlayerRow(pl) { open("/traders/" + pl.optString("wallet")) } }
            item {
                Gap(8)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ open("/ap/team") }) { Text("Вся команда") }
                    TextButton({ open("/ap/journal") }) { Text("Журнал") }
                    TextButton({ open("web:/autopilot?tab=bets") }) { Text("Все ставки на сайте") }
                }
                Gap(24)
            }
        }
    }
}

/** The result curve: a line in the brand gradient that draws itself in (600 ms) on first show. */
@Composable
private fun Curve(raw: JSONArray?) {
    val pts = (0 until (raw?.length() ?: 0)).mapNotNull { raw!!.optJSONArray(it) }.filter { it.length() >= 2 }.map { it.optDouble(1) }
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
    val lo = pts.min()
    val hi = pts.max().let { if (it - lo < 1e-9) lo + 1 else it }
    Canvas(Modifier.fillMaxWidth().height(110.dp)) {
        val n = (pts.size * k).toInt().coerceAtLeast(2).coerceAtMost(pts.size)
        val dx = size.width / (pts.size - 1)
        val y = { v: Double -> (size.height - 6f - ((v - lo) / (hi - lo)).toFloat() * (size.height - 12f)) }
        val line = Path()
        pts.take(n).forEachIndexed { i, v -> if (i == 0) line.moveTo(0f, y(v)) else line.lineTo(i * dx, y(v)) }
        val fill = Path().apply { addPath(line); lineTo((n - 1) * dx, size.height); lineTo(0f, size.height); close() }
        drawPath(fill, Brush.verticalGradient(listOf(Nb.brand.copy(alpha = .28f), Nb.brand.copy(alpha = 0f))))
        drawPath(line, Nb.grad, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(Nb.brand3, 3.5.dp.toPx(), Offset((n - 1) * dx, y(pts[n - 1])))
    }
}

@Composable
private fun BetRow(b: JSONObject, onClick: () -> Unit) {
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
private fun PlayerRow(pl: JSONObject, onClick: () -> Unit) {
    val prof = pl.optJSONObject("profile") ?: JSONObject()
    NbCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Fmt.nameOf(pl.optString("name"), pl.optString("wallet")), color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(pl.optString("kind_label"), color = Nb.muted, fontSize = 12.5.sp)
            }
            if (pl.optBoolean("pinned")) { Pill("закреплён"); Spacer(Modifier.width(6.dp)) }
            if (pl.optBoolean("frozen")) { Pill("только продажи", Nb.muted); Spacer(Modifier.width(6.dp)) }
            Column(horizontalAlignment = Alignment.End) {
                Text("${pl.optDouble("score", 0.0).toInt()}", color = Nb.brand3, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("балл", color = Nb.muted, fontSize = 11.sp)
            }
        }
        if (prof.has("wr")) {
            Gap(6)
            Text(
                "Побед ${Fmt.pctPlain(prof.optDouble("wr", 0.0))} · ставок ${prof.optInt("n", 0)} · новых за 14 дней ${prof.optInt("new_14d", 0)}",
                color = Nb.text2, fontSize = 12.5.sp,
            )
        }
    }
}
