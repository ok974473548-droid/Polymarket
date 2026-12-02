package com.kontur.market

import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Everything the profile shows: the trader, the profit curve, the positions of the chosen tab. */
internal class TraderData(val t: JSONObject, val curve: List<Double>, val positions: List<JSONObject>)

/**
 * 2.2: the trader's native profile — who it is (kind, Nebula score), own statistics by period (bets settled, wins,
 * profit, return), the profit curve for a month, risk (drawdown, months in profit) and positions (open / closed).
 * «Копировать» opens the copy sheet: a copy profile, the size of each copied trade and limits.
 */
@Composable
fun TraderScreen(api: Api, wallet: String, onSignedOut: () -> Unit, openEvent: (String) -> Unit) {
    var tab by rememberSaveable(wallet) { mutableStateOf("OPEN") }
    var copying by remember { mutableStateOf(false) }
    val st = rememberLoad(wallet, tab, everySec = 120, onSignedOut = onSignedOut) {
        val t = api.obj("/api/trader?wallet=$wallet")
        val curve = runCatching { api.obj("/api/trader/pnl?wallet=$wallet&window=1m").optJSONArray("data").list().map { it.optDouble("pnl") } }.getOrDefault(emptyList())
        val sort = if (tab == "OPEN") "CURRENT_VALUE" else "TIMESTAMP"
        val pos = runCatching { api.obj("/api/trader/positions?wallet=$wallet&status=$tab&sort=$sort&limit=30").optJSONObject("data")?.optJSONArray("rows").list() }.getOrDefault(emptyList())
        TraderData(t, curve, pos)
    }
    val watch = rememberWatch(api, "trader", wallet)
    TraderBody(st.data, st.error, { st.refresh() }, tab, { tab = it }, openEvent, copy = { copying = true }, watch = watch)
    if (copying) st.data?.let { d -> CopySheet(api, d.t, onClose = { copying = false }, onSignedOut = onSignedOut) }
}

/** The profile drawn from data — also used by the screenshot tests. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TraderBody(
    d: TraderData?, error: String?, refresh: () -> Unit, tab: String, setTab: (String) -> Unit, openEvent: (String) -> Unit, copy: () -> Unit,
    watch: Watch? = null,
) {
    var period by rememberSaveable { mutableStateOf("month") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        if (d == null) {
            item { if (error != null) ErrorCard(error, refresh) else Placeholder(120) }
            if (error == null) item { Placeholder(220) }
            return@LazyColumn
        }
        val t = d.t
        val stats = t.optJSONObject("stats") ?: JSONObject()
        val scout = t.optJSONObject("scout") ?: JSONObject()
        val ps = t.optJSONObject("pstats") ?: JSONObject()
        val hist = t.optJSONObject("history") ?: JSONObject()
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RemoteImage(stats.optString("image"), 56.dp, 28.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(Fmt.nameOf(stats.optString("name"), t.optString("wallet")), color = Nb.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t.optString("wallet").let { it.take(6) + "…" + it.takeLast(4) }, color = Nb.muted, fontSize = 12.5.sp)
                }
            }
            Gap(8)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                scout.optString("kind_label").takeIf { it.isNotBlank() }?.let { Pill(it) }
                if (scout.optDouble("score", 0.0) > 0) Pill("оценка Nebula ${Math.round(scout.optDouble("score"))}", Nb.brand3)
            }
            watch?.let { WatchButton(it) }
            BrandButton("Копировать сделки", Modifier.fillMaxWidth(), onClick = copy)
        }
        item {
            val p = ps.optJSONObject(period) ?: JSONObject()
            val pnl = p.optDouble("pnl", 0.0)
            val cost = p.optDouble("cost", 0.0)
            val n = p.optInt("n", 0)
            NbCard(Modifier.animateContentSize()) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    PERIODS_T.forEachIndexed { i, (k, l) ->
                        SegmentedButton(period == k, { period = k }, SegmentedButtonDefaults.itemShape(i, PERIODS_T.size), icon = {},
                            colors = SegmentedButtonDefaults.colors(activeContainerColor = Nb.brandSoft, activeContentColor = Nb.text)) { Text(l, fontSize = 12.sp, maxLines = 1) }
                    }
                }
                Gap(12)
                Text("Прибыль по решённым ставкам", color = Nb.muted, fontSize = 13.sp)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(Fmt.signedUsd(pnl), color = Nb.sign(pnl), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    if (cost > 0) { Spacer(Modifier.width(8.dp)); Text(Fmt.signedPct(pnl / cost), color = Nb.sign(pnl), fontSize = 14.sp, modifier = Modifier.padding(bottom = 4.dp)) }
                }
                Gap(10)
                Row(Modifier.fillMaxWidth()) {
                    Figure("Решено ставок", Fmt.shares(n.toDouble()), Modifier.weight(1f))
                    Figure("Выиграно", if (n > 0) Fmt.pctPlain(p.optInt("wins", 0).toDouble() / n) else "—", Modifier.weight(1f))
                    Figure("Вложено", Fmt.compact(cost), Modifier.weight(1f))
                }
                if (d.curve.size >= 2) { Gap(14); Text("Прибыль за месяц", color = Nb.muted, fontSize = 12.sp); Gap(4); Spark(d.curve) }
            }
        }
        item {
            NbCard {
                Row(Modifier.fillMaxWidth()) {
                    Figure("Сейчас в игре", Fmt.compact(t.optDouble("networth", 0.0)), Modifier.weight(1f))
                    Figure("Средняя ставка", Fmt.usd(ps.optDouble("avg_bet", 0.0)), Modifier.weight(1f))
                    Figure("Вход в среднем", Fmt.cents(ps.optDouble("avg_entry", 0.0)), Modifier.weight(1f))
                }
                Gap(10)
                Row(Modifier.fillMaxWidth()) {
                    val dd = hist.optDouble("max_dd", 0.0)
                    Figure("Худший спад", if (dd < 0) "\u2212" + Fmt.compact(-dd) else "—", Modifier.weight(1f), if (dd < 0) Nb.red else Nb.text)
                    Figure("Месяцев в плюсе", if (hist.optInt("months", 0) > 0) "${hist.optInt("months_up")} из ${hist.optInt("months")}" else "—", Modifier.weight(1f))
                    Figure("Держит", if (scout.has("hold_days")) "${Math.round(scout.optDouble("hold_days"))} дн" else "—", Modifier.weight(1f))
                }
            }
        }
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                listOf("OPEN" to "Открытые", "CLOSED" to "Закрытые").forEachIndexed { i, (k, l) ->
                    SegmentedButton(tab == k, { setTab(k) }, SegmentedButtonDefaults.itemShape(i, 2), icon = {},
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = Nb.brandSoft, activeContentColor = Nb.text)) { Text(l) }
                }
            }
        }
        if (d.positions.isEmpty()) item { Empty(if (tab == "OPEN") "Открытых ставок нет." else "Закрытых ставок пока нет.") }
        items(d.positions, key = { "p" + it.optString("token_id") + it.optString("status") }) { p ->
            val pnl = p.optDouble("total_pnl", 0.0)
            NbCard(onClick = { p.optString("event_slug").takeIf { it.isNotBlank() }?.let(openEvent) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RemoteImage(p.optString("icon"), 34.dp, 10.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(p.optString("title"), color = Nb.text, fontSize = 14.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
                Gap(6)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Pill(when (p.optString("outcome")) { "Yes" -> "Да"; "No" -> "Нет"; else -> p.optString("outcome") }, if (p.optString("outcome") == "No") Nb.red else Nb.green)
                    Spacer(Modifier.width(8.dp))
                    Text("${Fmt.cents(p.optDouble("avg_price", 0.0))} → ${Fmt.cents(p.optDouble("current_price", 0.0))}", color = Nb.muted, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        if (tab == "OPEN") Text(Fmt.usd(p.optDouble("current_value", 0.0)), color = Nb.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(Fmt.signedUsd(pnl), color = Nb.sign(pnl), fontSize = 12.5.sp)
                    }
                }
            }
        }
        item { Gap(24) }
    }
}

@Composable
private fun Spark(v: List<Double>) {
    val lo = v.min()
    val hi = v.max().let { if (it - lo < 1e-9) lo + 1 else it }
    val up = v.last() >= v.first()
    Canvas(Modifier.fillMaxWidth().height(70.dp)) {
        val dx = size.width / (v.size - 1)
        val y = { x: Double -> size.height - 3f - ((x - lo) / (hi - lo)).toFloat() * (size.height - 6f) }
        val p = Path()
        v.forEachIndexed { i, x -> if (i == 0) p.moveTo(0f, y(x)) else p.lineTo(i * dx, y(x)) }
        drawPath(p, if (up) Nb.green else Nb.red, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(if (up) Nb.green else Nb.red, 3.dp.toPx(), Offset((v.size - 1) * dx, y(v.last())))
    }
}

/**
 * Copy a trader: into which copy profile (an existing one or a new one), how big each copied trade is (a fixed sum or
 * a percent of the trader's trade), limits per trade and per day, a price window. The server checks everything
 * (/api/copy/trade, the same rules as the site's wizard).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CopySheet(api: Api, t: JSONObject, onClose: () -> Unit, onSignedOut: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val profiles = rememberLoad("copy-profiles", everySec = 600, onSignedOut = onSignedOut) { api.arr("/api/copy/profiles").list() }
    var profile by remember { mutableStateOf<Int?>(null) }
    var sizing by remember { mutableStateOf("fixed") }
    var amount by remember { mutableStateOf("5") }
    var percent by remember { mutableStateOf("10") }
    var perTrade by remember { mutableStateOf("") }
    var perDay by remember { mutableStateOf("") }
    var notify by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    val name = Fmt.nameOf(t.optJSONObject("stats")?.optString("name"), t.optString("wallet"))
    val list = profiles.data.orEmpty()
    val chosen = profile ?: list.firstOrNull()?.optInt("id")

    fun start() {
        if (sending) return
        sending = true
        error = null
        scope.launch {
            try {
                val acc = chosen ?: (api.post("/api/copy/profile", JSONObject().put("name", "Копии: $name")) as JSONObject).optInt("id")
                val body = JSONObject().put("account", acc).put("leader", t.optString("wallet")).put("nickname", name).put("sizing", sizing)
                    .put("notify", notify).put("slippage", "any")
                if (sizing == "fixed") body.put("amount", amount.replace(',', '.').toDoubleOrNull() ?: 0.0)
                else body.put("percent", percent.replace(',', '.').toDoubleOrNull() ?: 0.0)
                perTrade.replace(',', '.').toDoubleOrNull()?.let { body.put("max_per_trade", it) }
                perDay.replace(',', '.').toDoubleOrNull()?.let { body.put("daily_limit", it) }
                api.post("/api/copy/trade", body)
                Toast.makeText(ctx, "Копирование запущено: новые сделки $name будут повторяться", Toast.LENGTH_LONG).show()
                sheet.hide()
                onClose()
            } catch (e: SignedOut) {
                onSignedOut()
            } catch (e: Exception) {
                error = e.message
            } finally {
                sending = false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = Nb.card) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Копировать $name", color = Nb.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("Каждая новая сделка трейдера повторится на вашем виртуальном счёте за ~1 секунду — по живой цене, с комиссией.", color = Nb.text2, fontSize = 13.5.sp)
            Text("Профиль копирования", color = Nb.muted, fontSize = 12.5.sp)
            if (list.isEmpty()) Text("Будет создан профиль «Копии: $name». Пополните его в разделе «Копирование».", color = Nb.text2, fontSize = 13.sp)
            list.forEach { p ->
                val on = chosen == p.optInt("id")
                androidx.compose.material3.Surface(
                    onClick = { profile = p.optInt("id") }, shape = RoundedCornerShape(12.dp), color = if (on) Nb.brandSoft else Nb.bg2,
                    border = androidx.compose.foundation.BorderStroke(1.dp, if (on) Nb.brand else Nb.line), modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(12.dp)) {
                        Text(p.optString("name"), color = Nb.text, modifier = Modifier.weight(1f))
                        Text("свободно ${Fmt.usd(p.optDouble("cash", 0.0))}", color = Nb.muted, fontSize = 13.sp)
                    }
                }
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("fixed" to "Сумма на сделку", "percent" to "% от сделки").forEachIndexed { i, (k, l) ->
                    SegmentedButton(sizing == k, { sizing = k }, SegmentedButtonDefaults.itemShape(i, 2), icon = {},
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = Nb.brandSoft, activeContentColor = Nb.text)) { Text(l, fontSize = 13.sp) }
                }
            }
            if (sizing == "fixed") Field(amount, { amount = it }, "Сумма на каждую сделку, $", "От $1,10")
            else Field(percent, { percent = it }, "Процент от сделки трейдера", "От 1 до 1000 %")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box1(Modifier.weight(1f)) { Field(perTrade, { perTrade = it }, "Не больше на сделку, $", "Пусто — без лимита") }
                Box1(Modifier.weight(1f)) { Field(perDay, { perDay = it }, "Не больше в день, $", "Пусто — без лимита") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Сообщать о каждой копии", color = Nb.text, modifier = Modifier.weight(1f))
                Switch(notify, { notify = it }, colors = SwitchDefaults.colors(checkedTrackColor = Nb.brand))
            }
            error?.let { Text(it, color = Nb.red, fontSize = 13.5.sp) }
            BrandButton(if (sending) "Запускаем…" else "Начать копировать", Modifier.fillMaxWidth(), enabled = !sending) { start() }
            TextButton(onClose, Modifier.align(Alignment.CenterHorizontally)) { Text("Отмена", color = Nb.muted) }
        }
    }
}

@Composable
private fun Field(v: String, set: (String) -> Unit, label: String, hint: String) {
    OutlinedTextField(
        v, { s -> set(s.filter { it.isDigit() || it == ',' || it == '.' }.take(9)) }, Modifier.fillMaxWidth(), label = { Text(label, fontSize = 12.sp) },
        singleLine = true, shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        supportingText = { Text(hint, fontSize = 11.sp) },
    )
}

@Composable
private fun Box1(modifier: Modifier, content: @Composable () -> Unit) = Column(modifier) { content() }
