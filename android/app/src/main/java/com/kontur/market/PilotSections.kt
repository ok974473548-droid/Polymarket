package com.kontur.market

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal val pilotTabs = listOf("overview" to "Обзор", "bets" to "Ставки", "team" to "Команда", "journal" to "Журнал", "settings" to "Правила")
private val copies = listOf("" to "Все", "filled" to "Скопировано", "waiting" to "Ждут цену", "skipped" to "Пропущено", "failed" to "Ошибка")
internal fun JSONObject.amount(field: String, format: (Double) -> String = Fmt::usd) =
    optDouble(field).takeIf { it.isFinite() }?.let(format) ?: "—"

@Composable
private fun OptionsRow(options: List<Pair<String, String>>, selected: String, set: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        items(options) { (id, title) -> FilterChip(id == selected, { set(id) }, { Text(title) }) }
    }
}

@Composable
internal fun PilotSections(api: Api, route: String, change: (String) -> Unit, open: (String) -> Unit, signedOut: () -> Unit) {
    val q = android.net.Uri.parse(route)
    val current = q.getQueryParameter("tab")?.takeIf { key -> pilotTabs.any { it.first == key } } ?: "overview"
    fun go(tab: String) = change("/autopilot?tab=" + tab)
    Column(Modifier.fillMaxSize()) {
        ScrollablePilotTabs(current, ::go)
        when (current) {
            "overview" -> AutopilotScreen(api, signedOut, open)
            "bets" -> PilotBets(api, signedOut, q, open)
            "team" -> {
                var candidates by rememberSaveable(route) { mutableStateOf(q.getQueryParameter("view") == "candidates") }
                SiteSegment(listOf("Игроки", "Кандидаты"), if (candidates) 1 else 0, Modifier.padding(horizontal = 12.dp)) { candidates = it == 1 }
                if (candidates) Candidates(api, signedOut, open)
                else TeamScreen(api, signedOut) { open("/ap/player/" + it) }
            }
            "journal" -> {
                var decisions by rememberSaveable(route) { mutableStateOf(q.getQueryParameter("view") == "decisions") }
                SiteSegment(listOf("Журнал", "Решения"), if (decisions) 1 else 0, Modifier.padding(horizontal = 12.dp)) { decisions = it == 1 }
                if (decisions) {
                    val log = rememberLoad("decisions", onSignedOut = signedOut) { api.arr("/api/autopilot/decisions?limit=100").list() }
                    val rows = log.data?.map { row -> JSONObject(row.toString()).put("text", row.optString("reason").ifBlank { row.optString("action") }) }
                    JournalBody(rows, log.error, log::refresh) { open("/ap/player/" + it) }
                } else JournalScreen(api, signedOut) { open("/ap/player/" + it) }
            }
            "settings" -> PilotPolicy(api, signedOut, open)
        }
    }
}

@Composable
private fun ScrollablePilotTabs(current: String, select: (String) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        items(pilotTabs) { (key, label) -> FilterChip(key == current, { select(key) }, { Text(label) }) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PilotBets(api: Api, signedOut: () -> Unit, uri: android.net.Uri, open: (String) -> Unit) {
    var activity by rememberSaveable(uri.toString()) { mutableStateOf(uri.getQueryParameter("view") in setOf("copies", "activity")) }
    var status by rememberSaveable(uri.toString(), activity) { mutableStateOf(uri.getQueryParameter("status") ?: if (activity) "" else "open") }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    val wallet = uri.getQueryParameter("wallet").orEmpty()
    val st = rememberLoad(activity, status, wallet, onSignedOut = signedOut) {
        val query = "?status=" + (if (status == "all") "" else status) + "&wallet=" + android.net.Uri.encode(wallet)
        val result = api.arr((if (activity) "/api/autopilot/events" else "/api/autopilot/bets") + query).list()
        if (activity && status == "waiting") result.filter { it.optString("status") == "waiting" } else result
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item { SiteSegment(listOf("Ставки", "Копии сделок"), if (activity) 1 else 0) {
            activity = it == 1; status = if (activity) "" else "open" } }
        item { OptionsRow(if (activity) copies else listOf("open" to "Открытые", "closed" to "Закрытые", "all" to "Все"), status) { status = it } }
        val rows = st.data
        if (rows == null) item { if (st.error != null) ErrorCard(st.error!!, st::refresh) else Placeholder(160) }
        else if (rows.isEmpty()) item { Empty(if (activity) "Копий сделок пока нет." else "Ставок пока нет.") }
        else items(rows) { b ->
            if (activity) NbCard(onClick = { detail = b }) {
                Text(b.optString("title"), color = Nb.text)
                Text(copies.find { it.first == b.optString("status") }?.second.orEmpty(), color = Nb.brand3)
                if (b.optString("reason").isNotBlank()) Text(Fmt.cleanNames(b.optString("reason")), color = Nb.muted)
            } else BetRow(b) { detail = b }
        }
    }
    detail?.let { b -> ModalBottomSheet({ detail = null }, containerColor = Nb.bg2) {
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
            item { SectionTitle(b.optString("title")); Text(b.optString("outcome"), color = Nb.text2) }
            if (activity) {
                val checks = b.optJSONArray("checks") ?: runCatching { JSONArray(b.optString("checks")) }.getOrNull()
                if (checks != null && checks.length() > 0) item {
                    SectionTitle(if (b.optString("status") in setOf("filled","waiting")) "Почему скопировано" else "Какие правила проверены")
                    for (i in 0 until checks.length()) checks.optJSONArray(i)?.let { c ->
                        Text((if (c.optBoolean(2)) "✓ " else "× ") + c.optString(0) + " · " + c.optString(1), color = if (c.optBoolean(2)) Nb.text2 else Nb.red)
                    }
                }
                item { Figure("Сумма копии", b.amount("amount")); Text(Fmt.cleanNames(b.optString("reason")), color = Nb.muted) }
            } else item {
                Figure("Вложено", b.amount("cost")); Figure("Итог", b.amount("result", Fmt::signedUsd))
                if (b.optString("status") == "open") { Figure("Сейчас", b.amount("value")); Figure("При выигрыше", b.amount("shares")) }
            }
            item { TextButton({ detail = null; open("/event/" + b.optString("event_slug")) }, enabled = b.optString("event_slug").isNotBlank()) { Text("Открыть рынок") } }
        }
    } }
}

@Composable
private fun Candidates(api: Api, signedOut: () -> Unit, open: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var passed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(text) { delay(250); query = text.trim() }
    val load = rememberLoad(query, passed, onSignedOut = signedOut) {
        api.obj("/api/autopilot/candidates?q=" + android.net.Uri.encode(query) + "&passed=" + if (passed) "1" else "0")
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Найти игрока") }, singleLine = true)
            FilterChip(passed, { passed = !passed }, { Text("Прошли отбор") }) }
        val data = load.data
        if (data == null) item { if (load.error != null) ErrorCard(load.error!!, load::refresh) else Placeholder(180) }
        else {
            val rows = data.optJSONArray("rows").list()
            if (rows.isEmpty()) item { Empty("Игроков по этим условиям нет.") }
            items(rows) { r -> NbCard(onClick = { open("/ap/player/" + r.optString("wallet")) }) {
                Text(Fmt.nameOf(r.optString("name"), r.optString("wallet")))
                Text(listOf(r.optString("kind_label"), "Балл " + r.optInt("score"),
                    if (r.optBoolean("passed")) "Проходит" else r.optJSONArray("failed")?.let { a -> (0 until a.length()).joinToString(", ") { a.optString(it) } }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "), color = Nb.muted)
            } }
        }
    }
}

@Composable
internal fun PilotPlayer(api: Api, wallet: String, signedOut: () -> Unit, open: (String) -> Unit) {
    val st = rememberLoad(wallet, onSignedOut = signedOut) { api.obj("/api/autopilot/player?wallet=" + android.net.Uri.encode(wallet)) }
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        val d = st.data
        if (d == null) { item { if (st.error != null) ErrorCard(st.error!!, st::refresh) else Placeholder(200) }; return@LazyColumn }
        item {
            SectionTitle(Fmt.nameOf(d.optString("name"), wallet))
            Text(d.optString("kind_label"), color = Nb.muted)
            d.optJSONObject("analysis")?.let { Text(it.optString("reason"), color = Nb.text2) }
            TextButton({ open("/traders/$wallet") }) { Text("Профиль трейдера") }
            if (!d.optBoolean("in_roster")) BrandButton("На скамейку", enabled = !sending) {
                if (!sending) { sending = true; scope.launch {
                    try { api.post("/api/autopilot/action", JSONObject().put("wallet", wallet).put("action", "bench")); failure = null; st.refresh() }
                    catch (_: SignedOut) { signedOut() } catch (e: Exception) { failure = e.message } finally { sending = false }
                } }
            }
            failure?.let { Text(it, color = Nb.red) }
        }
        for ((key, title) in listOf("recent_bets" to "Последние ставки игрока", "copies" to "Ваши копии")) {
            val rows = d.optJSONArray(key).list()
            item { SectionTitle(title) }
            if (rows.isEmpty()) item { Empty("Пока нет ставок.") }
            items(rows) { b -> NbCard(onClick = b.optString("event_slug").takeIf(String::isNotBlank)?.let { { open("/event/$it") } }) {
                Text(b.optString("title")); Text(b.optString("outcome"), color = Nb.muted)
            } }
        }
    }
}

@Composable
private fun PilotPolicy(api: Api, signedOut: () -> Unit, open: (String) -> Unit) {
    val st = rememberLoad("policy", onSignedOut = signedOut) { api.obj("/api/autopilot") }
    val test = rememberLoad("backtest", everySec = 60, onSignedOut = signedOut) { api.obj("/api/autopilot/backtest") }
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    fun run(path: String, success: String) {
        if (pending) return
        pending = true
        scope.launch {
            try { api.post(path); message = success; st.refresh(); test.refresh() }
            catch (_: SignedOut) { signedOut() } catch (e: Exception) { message = e.message.orEmpty() }
            finally { pending = false }
        }
    }
    if (reset) AlertDialog({ reset = false }, title = { Text("Сбросить защиту?") },
        confirmButton = { TextButton({ reset = false; run("/api/autopilot/risk/reset", "Защита пересчитана") }) { Text("Сбросить") } },
        dismissButton = { TextButton({ reset = false }) { Text("Отмена") } })
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item { SectionTitle("Правила"); BrandButton("Настроить", Modifier.fillMaxWidth()) { open("/ap/rules") } }
        item {
            val risk = st.data?.optJSONObject("risk")
            if (risk == null) { if (st.error != null) ErrorCard(st.error!!, st::refresh) else Placeholder(120) }
            else NbCard {
                SectionTitle("Контроль риска")
                Text(if (risk.optBoolean("buy_paused")) "Новые покупки остановлены" else if (risk.optDouble("updated", 0.0) > 0) "Контроль риска включён" else "Ожидается первая оценка риска")
                if (risk.optString("reason").isNotBlank()) Text(Fmt.cleanNames(risk.optString("reason")), color = Nb.muted)
                if (risk.optBoolean("drawdown_latched")) TextButton({ reset = true }, enabled = !pending) { Text("Сбросить защиту") }
                TextButton({ run("/api/autopilot/review", "Пересмотр состава запрошен") }, enabled = !pending) { Text("Пересмотреть состав сейчас") }
            }
        }
        item { NbCard {
            val r = test.data?.optJSONObject("result")
            SectionTitle("Проверка на истории · ${r?.optInt("days", 60) ?: 60} дней")
            if (test.error != null) ErrorCard(test.error!!, test::refresh)
            else if (test.data == null) Placeholder(100)
            else if (r == null) Empty("Проверка ещё не считалась.")
            else {
                for ((key, label) in listOf("roster" to "Состав по правилам", "baseline" to "Все кандидаты без отбора")) {
                    SectionTitle(label)
                    r.optJSONObject(key)?.let { x -> Figure("Решённых ставок", x.optInt("bets").toString())
                        Figure("Выиграно", x.amount("wr", Fmt::pctPlain)); Figure("Доходность на ставку", x.amount("roi", Fmt::signedPct)) }
                }
                val notes = r.optJSONArray("limitations")
                if (notes != null) for (i in 0 until notes.length()) Text(notes.optString(i), color = Nb.muted, fontSize = 12.sp)
            }
            TextButton({ run("/api/autopilot/backtest", "Проверка на истории запущена") }, enabled = !pending) { Text("Пересчитать") }
        } }
        if (message.isNotEmpty()) item { Text(message, color = Nb.text2) }
    }
}
