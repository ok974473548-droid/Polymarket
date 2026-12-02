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
    var busy by remember { mutableStateOf(false) }
    var exclude by remember { mutableStateOf<String?>(null) }
    fun send(wallet: String, action: String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                api.post("/api/autopilot/action", JSONObject().put("wallet", wallet).put("action", action))
                st.refresh()
            } catch (_: SignedOut) { onSignedOut() } catch (e: Exception) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
            finally { busy = false }
        }
    }
    exclude?.let { wallet -> androidx.compose.material3.AlertDialog({ exclude = null },
        title = { Text("Исключить игрока?") }, text = { Text(Fmt.nameOf(null, wallet)) },
        confirmButton = { TextButton({ exclude = null; send(wallet, "ban") }) { Text("Исключить") } },
        dismissButton = { TextButton({ exclude = null }) { Text("Отмена") } }) }
    TeamBody(st.data, st.error, st.busy, st::refresh, openTrader) { wallet, what ->
        if (!busy) { if (what == "ban") exclude = wallet else send(wallet, what) }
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
fun MoneySheet(api: Api, account: JSONObject, onClose: () -> Unit, onDone: () -> Unit, onSignedOut: () -> Unit, title: String = "Деньги автопилота", initialMode: String = "in") {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var mode by remember { mutableStateOf(initialMode) }
    var confirm by remember { mutableStateOf(false) }
    val main = account.optString("kind") == "main"
    var src by remember { mutableStateOf(if (main) "new" else "main") }
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val amount = text.replace(',', '.').toDoubleOrNull()
    fun send() {
        if (busy || amount == null || !amount.isFinite() || amount <= 0) return
                busy = true
                error = null
                scope.launch {
                    try {
                        val body = JSONObject().put("id", account.optInt("id")).put("amount", amount)
                        api.post(if (mode == "out") "/api/account/withdraw" else if (src == "main") "/api/account/transfer" else "/api/account/deposit", body)
                        Toast.makeText(ctx, if (mode == "out") "Выведено ${Fmt.usd(amount)}" else "Пополнено на ${Fmt.usd(amount)}", Toast.LENGTH_SHORT).show()
                        sheet.hide(); onDone(); onClose()
                    } catch (e: SignedOut) { onSignedOut() } catch (e: Exception) { error = e.message } finally { busy = false }
                }
    }
    if (confirm) androidx.compose.material3.AlertDialog({ confirm = false },
        title = { Text("Вывести " + Fmt.usd(amount ?: 0.0) + "?") },
        text = { Text("Счёт: " + account.optString("name")) },
        confirmButton = { TextButton({ confirm = false; send() }) { Text("Вывести") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Отмена") } })
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = Nb.card) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, color = Nb.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("Свободно ${Fmt.usd(account.optDouble("cash", 0.0))} · всего ${Fmt.usd(account.optDouble("total", 0.0))}", color = Nb.text2, fontSize = 13.5.sp)
            SiteOptions(listOf("in" to "Пополнить", "out" to "Вывести"), mode) { choice -> mode = choice; error = null }
            if (mode == "in" && !main) SiteOptions(listOf("main" to "С основного счёта", "new" to "Новые деньги"), src) { choice -> src = choice }
            OutlinedTextField(
                text, { s -> text = s.filter { it.isDigit() || it == ',' || it == '.' }.take(10) }, Modifier.fillMaxWidth(), label = { Text("Сумма, $") },
                singleLine = true, shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = { Text(if (mode == "out") "Вывести можно только свободные деньги, не вложенные в ставки" else "Пополнение не входит в торговый результат") },
            )
            error?.let { Text(it, color = Nb.red, fontSize = 13.5.sp) }
            if (mode == "out") HoldWithdraw(!busy && (amount ?: 0.0) > 0) { confirm = true }
            else BrandButton(if (busy) "Переводим…" else "Пополнить", Modifier.fillMaxWidth(), enabled = !busy && (amount ?: 0.0) > 0) { send() }
        }
    }
}
