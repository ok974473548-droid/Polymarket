package com.kontur.market

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One rule the app edits: the server's key, its name (as `NAMES` in autopilot/config.py), the limits and the step. */
internal class Rule(val key: String, val name: String, val hint: String, val min: Double, val max: Double, val step: Double, val unit: String = "")

/** The rules people change most; every other rule stays on the site («Все правила на сайте»). */
internal val RULES = listOf(
    Rule("active_count", "Игроков в составе", "Сколько трейдеров копируется одновременно", 3.0, 20.0, 1.0),
    Rule("bench_size", "Мест на скамейке", "Запасные: проходят испытание и заменяют выбывших", 0.0, 12.0, 1.0),
    Rule("copy_pct", "Копия ставки", "Доля денег игрока, которой автопилот повторяет его ставку", 2.0, 50.0, 1.0, "%"),
    Rule("event_cap_pct", "Лимит на одно событие", "Не больше этой доли бюджета в одном событии", 2.0, 50.0, 1.0, "%"),
    Rule("max_portfolio_drawdown_pct", "Предельная просадка", "При таком спаде от пика новые покупки останавливаются", 1.0, 50.0, 1.0, "%"),
    Rule("profit_giveback_pct", "Возврат прибыли игрока", "Сколько заработанного игроку можно отдать, прежде чем его снимут", 5.0, 90.0, 5.0, "%"),
    Rule("min_payout", "Выигрыш при успехе, не меньше", "Копировать только ставки, где выигрыш хотя бы во столько раз больше ставки", 1.1, 10.0, 0.1, "×"),
    Rule("min_leader_trade", "Сделка игрока, от", "Мелкие сделки игрока не копируются", 1.0, 1000.0, 5.0, "$"),
    Rule("max_days_to_end", "До разрешения рынка, дней", "Не покупать рынки, которые решатся позже (0 — без ограничения)", 0.0, 730.0, 5.0),
    Rule("max_swaps_per_day", "Замен в сутки, не больше", "Чтобы состав не менялся слишком часто", 1.0, 10.0, 1.0),
)

private val num = DecimalFormat("0.##", DecimalFormatSymbols(Locale("ru")))
private fun Double.near(o: Double) = Math.abs(this - o) < 1e-9

/**
 * 2.3: the autopilot's main rules in the app — a stepper per rule (within the server's limits), how copies are
 * bought (limit at the player's price or at market), rotation of the team. «Сохранить» sends only what changed;
 * the server checks the values and records the change in the autopilot's decisions, as on the site.
 */
@Composable
fun RulesScreen(api: Api, onSignedOut: () -> Unit, openWeb: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st = rememberLoad("ap-rules", everySec = 3600, onSignedOut = onSignedOut) { api.obj("/api/autopilot").optJSONObject("settings") ?: JSONObject() }
    val edits = remember { mutableStateMapOf<String, Any>() }
    var saving by remember { mutableStateOf(false) }
    RulesBody(st.data, st.error, { st.refresh() }, edits, saving, openWeb) {
        saving = true
        scope.launch {
            try {
                val body = JSONObject()
                edits.forEach { (k, v) -> body.put(k, v) }
                api.post("/api/autopilot/settings", body)
                edits.clear()
                Toast.makeText(ctx, "Правила сохранены", Toast.LENGTH_SHORT).show()
                st.refresh()
            } catch (e: SignedOut) {
                onSignedOut()
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show()
            } finally {
                saving = false
            }
        }
    }
}

/** The rules drawn from data — also used by the screenshot tests. */
@Composable
internal fun RulesBody(
    s: JSONObject?, error: String?, refresh: () -> Unit, edits: MutableMap<String, Any>, saving: Boolean, openWeb: (String) -> Unit, save: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
            item { Eyebrow("Правила автопилота"); Gap(6) }
            if (s == null) {
                item { if (error != null) ErrorCard(error, refresh) else Placeholder(300) }
                return@LazyColumn
            }
            items(RULES, key = { it.key }) { r ->
                val v = (edits[r.key] as? Number)?.toDouble() ?: s.optDouble(r.key, r.min)
                val changed = edits.containsKey(r.key)
                NbCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.name, color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(r.hint, color = Nb.muted, fontSize = 12.5.sp)
                        }
                        Spacer(Modifier.width(8.dp))
                        Stepper(v, r, changed) { nv ->
                            val orig = s.optDouble(r.key, r.min)
                            if (nv.near(orig)) edits.remove(r.key) else edits[r.key] = if (r.step >= 1 && r.key != "min_leader_trade") nv.toInt() else nv
                        }
                    }
                }
            }
            item {
                val mode = edits["copy_mode"] as? String ?: s.optString("copy_mode", "limit")
                NbCard {
                    Text("Как покупать копию", color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (mode == "limit") "По цене игрока: заявка ждёт до ${s.optInt("limit_wait_min", 2)} мин, иначе копия не делается"
                        else "Сразу по рынку, если цена не хуже цены игрока больше чем на ${num.format(s.optDouble("copy_slip_pct", 3.0))} %",
                        color = Nb.muted, fontSize = 12.5.sp)
                    Gap(8)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf("limit" to "По цене игрока", "market" to "По рынку").forEachIndexed { i, (k, l) ->
                            SegmentedButton(mode == k, { if (k == s.optString("copy_mode")) edits.remove("copy_mode") else edits["copy_mode"] = k },
                                SegmentedButtonDefaults.itemShape(i, 2), icon = {},
                                colors = SegmentedButtonDefaults.colors(activeContainerColor = Nb.brandSoft, activeContentColor = Nb.text)) { Text(l, fontSize = 13.sp) }
                        }
                    }
                }
            }
            item {
                val rot = edits["rotation"] as? Boolean ?: s.optBoolean("rotation", true)
                NbCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Менять состав на лучших", color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("Игрок со скамейки заметно сильнее — он сменит слабого в составе", color = Nb.muted, fontSize = 12.5.sp)
                        }
                        Switch(rot, { if (it == s.optBoolean("rotation", true)) edits.remove("rotation") else edits["rotation"] = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = Nb.brand))
                    }
                }
            }
            item { TextButton({ openWeb("/autopilot?tab=settings") }) { Text("Все правила (отбор, испытание, защита) — на сайте") }; Gap(16) }
        }
        if (s != null) Box(Modifier.fillMaxWidth().padding(16.dp)) {
            BrandButton(
                if (saving) "Сохраняем…" else if (edits.isEmpty()) "Изменений нет" else "Сохранить (${edits.size})",
                Modifier.fillMaxWidth(), enabled = edits.isNotEmpty() && !saving, onClick = save,
            )
        }
    }
}

@Composable
private fun Stepper(v: Double, r: Rule, changed: Boolean, set: (Double) -> Unit) {
    fun clamp(x: Double) = (Math.round(x / r.step) * r.step).coerceIn(r.min, r.max).let { Math.round(it * 100) / 100.0 }
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton({ set(clamp(v - r.step)) }, enabled = v > r.min + 1e-9) { Text("−", fontSize = 18.sp) }
        val shown = when (r.unit) { "$" -> "$" + num.format(v); "×" -> "×" + num.format(v); "%" -> num.format(v) + " %"; else -> num.format(v) }
        Text(shown, color = if (changed) Nb.brand3 else Nb.text, fontWeight = FontWeight.Bold, fontSize = 15.sp,
            modifier = Modifier.width(62.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        FilledTonalIconButton({ set(clamp(v + r.step)) }, enabled = v < r.max - 1e-9) { Text("+", fontSize = 18.sp) }
    }
}

/** What the team screen shows: players by state and the size limits. */
internal class Team(val state: JSONObject)

private val ACTIONS = mapOf(
    "active" to listOf("pin" to "Закрепить", "unpin" to "Открепить", "replace" to "Заменить", "ban" to "Исключить"),
    "bench" to listOf("promote" to "Перевести в состав", "ban" to "Исключить"),
    "retired" to listOf("restore" to "Вернуть"),
    "banned" to listOf("restore" to "Вернуть"),
)

/**
 * 2.3: the team — the roster, the bench (on trial), those who left and those excluded. Each player has the site's
 * actions (pin, replace, move to the roster, exclude, bring back) and opens the trader's profile.
 */
@Composable
fun TeamScreen(api: Api, onSignedOut: () -> Unit, openTrader: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st = rememberLoad("ap-team", everySec = 60, onSignedOut = onSignedOut) { Team(api.obj("/api/autopilot")) }
    TeamBody(st.data, st.error, st.busy, { st.refresh() }, openTrader) { wallet, what ->
        scope.launch {
            try {
                api.post("/api/autopilot/action", JSONObject().put("wallet", wallet).put("action", what))
                Toast.makeText(ctx, "Готово", Toast.LENGTH_SHORT).show()
                st.refresh()
            } catch (e: SignedOut) { onSignedOut() } catch (e: Exception) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
        }
    }
}

/** The team drawn from data — also used by the screenshot tests. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TeamBody(team: Team?, error: String?, busy: Boolean, refresh: () -> Unit, openTrader: (String) -> Unit, act: (String, String) -> Unit) {
    PullToRefreshBox(isRefreshing = busy && team != null, onRefresh = refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
            item { Eyebrow("Команда"); Gap(6) }
            if (team == null) {
                item { if (error != null) ErrorCard(error, refresh) else Placeholder(300) }
                return@LazyColumn
            }
            val players = team.state.optJSONObject("players") ?: JSONObject()
            val s = team.state.optJSONObject("settings") ?: JSONObject()
            listOf(
                Triple("active", "Состав", "${players.optJSONArray("active")?.length() ?: 0} из ${s.optInt("active_count")}"),
                Triple("bench", "Скамейка — на испытании", "${players.optJSONArray("bench")?.length() ?: 0} из ${s.optInt("bench_size")}"),
                Triple("retired", "Выбыли", null),
                Triple("banned", "Исключены", null),
            ).forEach { (state, title, count) ->
                val list = players.optJSONArray(state).list().sortedByDescending { it.optDouble("score", 0.0) }
                if (list.isEmpty() && state !in setOf("active", "bench")) return@forEach
                item(key = "h$state") { SectionTitle(title, count ?: "${list.size}") }
                if (list.isEmpty()) item(key = "e$state") { Empty(if (state == "active") "В составе пока никого: автопилот подбирает игроков." else "Скамейка пуста.") }
                items(list, key = { state + it.optString("wallet") }) { p -> MemberRow(p, state, { openTrader(p.optString("wallet")) }) { act(p.optString("wallet"), it) } }
            }
            item { Gap(24) }
        }
    }
}

@Composable
private fun MemberRow(p: JSONObject, state: String, open: () -> Unit, act: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val prof = p.optJSONObject("profile") ?: JSONObject()
    NbCard(onClick = open) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemoteImage(p.optString("image"), 38.dp, 19.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(Fmt.nameOf(p.optString("name"), p.optString("wallet")), color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(p.optString("kind_label").takeIf { it.isNotBlank() }, if (prof.has("wr")) "побед ${Fmt.pctPlain(prof.optDouble("wr"))}" else null,
                        p.optString("reason").takeIf { it.isNotBlank() && state != "active" }).joinToString(" · "),
                    color = Nb.muted, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            if (p.optBoolean("pinned")) { Pill("закреплён"); Spacer(Modifier.width(6.dp)) }
            if (p.optBoolean("frozen")) { Pill("только продажи", Nb.muted); Spacer(Modifier.width(6.dp)) }
            Text("${p.optDouble("score", 0.0).toInt()}", color = Nb.brand3, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Box {
                TextButton({ menu = true }) { Text("⋮", fontSize = 20.sp, color = Nb.text2) }
                DropdownMenu(menu, { menu = false }) {
                    ACTIONS[state].orEmpty().filter { (k, _) -> !(k == "pin" && p.optBoolean("pinned")) && !(k == "unpin" && !p.optBoolean("pinned")) }.forEach { (k, l) ->
                        DropdownMenuItem({ Text(l, color = if (k == "ban") Nb.red else Nb.text) }, { menu = false; act(k) })
                    }
                }
            }
        }
    }
}

/** 2.3: the autopilot's journal — every decision and event in time order, newest first. */
@Composable
fun JournalScreen(api: Api, onSignedOut: () -> Unit, openTrader: (String) -> Unit) {
    val st = rememberLoad("ap-log", everySec = 60, onSignedOut = onSignedOut) { api.arr("/api/autopilot/log").list() }
    JournalBody(st.data, st.error, { st.refresh() }, openTrader)
}

@Composable
internal fun JournalBody(rows: List<JSONObject>?, error: String?, refresh: () -> Unit, openTrader: (String) -> Unit) {
    val fmt = SimpleDateFormat("d MMM, HH:mm", Locale("ru"))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Eyebrow("Журнал автопилота"); Gap(6) }
        if (rows == null) {
            item { if (error != null) ErrorCard(error, refresh) else Placeholder(300) }
            return@LazyColumn
        }
        if (rows.isEmpty()) item { Empty("Записей пока нет.") }
        items(rows, key = { "l" + it.optLong("id") }) { r ->
            val w = r.optString("wallet")
            NbCard(onClick = if (w.isNotBlank()) ({ openTrader(w) }) else null) {
                Row {
                    Text(fmt.format(Date((r.optDouble("at") * 1000).toLong())), color = Nb.muted, fontSize = 12.sp, modifier = Modifier.width(96.dp))
                    Text(Fmt.cleanNames(r.optString("text")), color = Nb.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                }
            }
        }
        item { Gap(24) }
    }
}

/**
 * 2.3: money of the autopilot — put in from the main account or as new virtual money, or take out. The server's own
 * rules (/api/account/transfer, /deposit, /withdraw); a withdrawal cannot take money that is in open bets.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoneySheet(api: Api, account: JSONObject, onClose: () -> Unit, onDone: () -> Unit, onSignedOut: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var mode by remember { mutableStateOf("in") }
    var src by remember { mutableStateOf("main") }
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val amount = text.replace(',', '.').toDoubleOrNull()
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = Nb.card) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Деньги автопилота", color = Nb.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("Свободно ${Fmt.usd(account.optDouble("cash", 0.0))} · всего ${Fmt.usd(account.optDouble("total", 0.0))}", color = Nb.text2, fontSize = 13.5.sp)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("in" to "Пополнить", "out" to "Вывести").forEachIndexed { i, (k, l) ->
                    SegmentedButton(mode == k, { mode = k; error = null }, SegmentedButtonDefaults.itemShape(i, 2), icon = {},
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = Nb.brandSoft, activeContentColor = Nb.text)) { Text(l) }
                }
            }
            if (mode == "in") SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("main" to "С основного счёта", "new" to "Новые деньги").forEachIndexed { i, (k, l) ->
                    SegmentedButton(src == k, { src = k }, SegmentedButtonDefaults.itemShape(i, 2), icon = {},
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = Nb.brandSoft, activeContentColor = Nb.text)) { Text(l, fontSize = 13.sp) }
                }
            }
            OutlinedTextField(
                text, { s -> text = s.filter { it.isDigit() || it == ',' || it == '.' }.take(10) }, Modifier.fillMaxWidth(), label = { Text("Сумма, $") },
                singleLine = true, shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = { Text(if (mode == "out") "Вывести можно только свободные деньги, не вложенные в ставки" else "Пополнение не входит в итог автопилота") },
            )
            error?.let { Text(it, color = Nb.red, fontSize = 13.5.sp) }
            BrandButton(if (busy) "Переводим…" else if (mode == "in") "Пополнить" else "Вывести", Modifier.fillMaxWidth(), enabled = !busy && (amount ?: 0.0) > 0) {
                busy = true
                error = null
                scope.launch {
                    try {
                        val body = JSONObject().put("id", account.optInt("id")).put("amount", amount)
                        api.post(if (mode == "out") "/api/account/withdraw" else if (src == "main") "/api/account/transfer" else "/api/account/deposit", body)
                        Toast.makeText(ctx, if (mode == "out") "Выведено ${Fmt.usd(amount!!)}" else "Пополнено на ${Fmt.usd(amount!!)}", Toast.LENGTH_SHORT).show()
                        sheet.hide(); onDone(); onClose()
                    } catch (e: SignedOut) { onSignedOut() } catch (e: Exception) { error = e.message } finally { busy = false }
                }
            }
        }
    }
}
