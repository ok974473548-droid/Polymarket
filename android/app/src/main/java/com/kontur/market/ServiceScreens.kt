package com.kontur.market

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun ApiGuide(api: Api, signedOut: () -> Unit) {
    val ctx = LocalContext.current
    val groups = remember { JSONArray(ctx.assets.open("api-guide.json").bufferedReader().use { it.readText() }) }
    var example by rememberSaveable { mutableStateOf("") }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item { SectionTitle("Справочник API") }
        for (i in 0 until groups.length()) {
            val group = groups.getJSONArray(i)
            item { SectionTitle(group.getString(0)) }
            val routes = group.getJSONArray(1)
            items(routes.length()) { n ->
                val row = routes.getJSONArray(n)
                NbCard {
                    Text(row.getString(0) + " " + row.getString(1), color = Nb.brand3)
                    Text(row.getString(3)); if (row.getString(2).isNotBlank()) Text(row.getString(2), color = Nb.muted)
                    if (row.getString(0) == "GET" && row.optString(4).startsWith("/api/")) TextButton({ example = row.getString(4) }) { Text("Попробовать") }
                }
            }
        }
    }
    if (example.isNotEmpty()) {
        val response = rememberLoad(example, everySec = 3600, onSignedOut = signedOut) { when (val raw = api.get(example)) {
            is JSONObject -> raw.toString(2); is JSONArray -> raw.toString(2); else -> raw.toString()
        }.take(20000) }
        AlertDialog(onDismissRequest = { example = "" }, title = { Text(example) }, text = { SelectionContainer { Text(response.data ?: response.error ?: "Загрузка…", Modifier.verticalScroll(rememberScrollState())) } },
            confirmButton = { TextButton({ example = "" }) { Text("Закрыть") } })
    }
}

private data class AdminAction(val title: String, val explanation: String, val path: String, val body: JSONObject)

@Composable
internal fun AdminScreen(api: Api, signedOut: () -> Unit) {
    var action by remember { mutableStateOf<AdminAction?>(null) }
    var inviting by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var days by remember { mutableStateOf("7") }
    var link by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val users = rememberLoad(api.base, everySec = 120, onSignedOut = signedOut) { api.arr("/api/admin/users").list() }
    val invites = rememberLoad(api.base, everySec = 120, onSignedOut = signedOut) { api.arr("/api/admin/invites").list() }
    fun run(path: String, body: JSONObject) {
        if (busy) return
        busy = true
        scope.launch { try {
            val result = api.post(path, body)
            if (path == "/api/admin/invite") { link = api.base + "/join?invite=" + android.net.Uri.encode((result as JSONObject).getString("token")); inviting = false }
            error = null; users.refresh(); invites.refresh()
        } catch (_: SignedOut) { signedOut() } catch (e: Exception) { error = e.message } finally { busy = false } }
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item { SectionTitle("Приглашения"); TextButton({ inviting = true; note = ""; days = "7" }) { Text("Пригласить") } }
        if (invites.data == null) item { if (invites.error == null) Placeholder(90) else ErrorCard(invites.error!!, invites::refresh) }
        if (invites.data?.isEmpty() == true) item { Empty("Приглашений пока нет.") }
        items(invites.data.orEmpty()) { i -> NbCard {
            Text(i.optString("note").ifBlank { "Приглашение №" + i.getInt("id") })
            Text(when (i.optString("status")) { "open" -> "Ждёт"; "used" -> "Использовано"; "revoked" -> "Отозвано"; else -> "Истекло" }, color = Nb.muted)
            if (i.optString("status") == "open") TextButton({ action = AdminAction("Отозвать приглашение?", "Ссылка перестанет работать.", "invite/revoke", JSONObject().put("id", i.getInt("id"))) }) { Text("Отозвать") }
        } }
        item { SectionTitle("Все пользователи") }
        if (users.data == null) item { if (users.error == null) Placeholder(90) else ErrorCard(users.error!!, users::refresh) }
        items(users.data.orEmpty()) { u -> NbCard {
            val name = u.optString("username")
            Text(name); Figure("Всего на счетах", u.amount("equity"))
            if (u.optBoolean("is_admin")) Pill("Администратор")
            if (u.optBoolean("me")) Pill("Это вы")
            if (!u.optBoolean("is_admin") && !u.optBoolean("me")) {
                val block = !u.optBoolean("blocked")
                val label = if (block) "Заблокировать" else "Разблокировать"
                TextButton({ action = AdminAction("$label $name?", if (block) "Вход и копирование остановятся." else "Пользователь снова сможет войти.",
                    "user/block", JSONObject().put("id", u.getInt("id")).put("blocked", block)) }) { Text(label) }
                TextButton({ action = AdminAction("Удалить $name?", "Будут удалены аккаунт и все его данные. Восстановить их нельзя.",
                    "user/delete", JSONObject().put("id", u.getInt("id"))) }) { Text("Удалить", color = Nb.red) }
            }
        } }
        error?.let { item { Text(it, color = Nb.red) } }
    }
    if (inviting) AlertDialog(onDismissRequest = { inviting = false }, title = { Text("Пригласить") }, text = { Column {
        OutlinedTextField(note, { note = it }, label = { Text("Для кого") })
        SiteOptions(listOf("1" to "Сутки", "7" to "7 дней", "30" to "30 дней"), days) { days = it }
        error?.let { Text(it, color = Nb.red) }
    } }, confirmButton = { TextButton({ run("/api/admin/invite", JSONObject().put("note", note).put("days", days.toInt())) }, enabled = !busy) { Text("Создать ссылку") } },
        dismissButton = { TextButton({ inviting = false }) { Text("Отмена") } })
    if (link.isNotEmpty()) AlertDialog(onDismissRequest = { link = "" }, title = { Text("Одноразовая ссылка") }, text = { SelectionContainer { Text(link) } }, confirmButton = { TextButton({ link = "" }) { Text("Закрыть") } })
    action?.let { a -> AlertDialog(onDismissRequest = { action = null }, title = { Text(a.title) }, text = { Text(a.explanation) },
        confirmButton = { TextButton({ action = null; run("/api/admin/" + a.path, a.body) }, enabled = !busy) { Text("Подтвердить") } },
        dismissButton = { TextButton({ action = null }) { Text("Отмена") } }) }
}

@Composable
internal fun ServiceStatus(api: Api, signedOut: () -> Unit) {
    val health = rememberLoad("health", everySec = 60, onSignedOut = signedOut) { api.obj("/api/admin/health") }
    val rum = rememberLoad("rum", everySec = 120, onSignedOut = signedOut) { api.obj("/api/admin/rum") }
    SectionTitle("Состояние сервиса")
    NbCard {
        val h = health.data
        if (h == null) { if (health.error == null) Placeholder(90) else ErrorCard(health.error!!, health::refresh) }
        else {
            Figure("Версия", h.optString("version")); Figure("Поток сделок", if (h.optJSONObject("stream")?.optBoolean("connected") == true) "Подключён" else "Нет связи")
            h.optJSONArray("jobs").list().forEach { row -> Figure(row.optString("job"), if (row.isNull("failing")) "Запусков: " + row.optInt("runs") else row.optString("failing")) }
        }
    }
    SectionTitle("Скорость у людей")
    NbCard {
        val r = rum.data
        if (r == null) { if (rum.error == null) Placeholder(90) else ErrorCard(rum.error!!, rum::refresh) }
        else if (r.optJSONArray("overall").list().isEmpty()) Text("Замеров пока нет.")
        else for ((key, title) in listOf("overall" to "Все страницы", "before" to "Неделей раньше", "pages" to "По страницам")) {
            SectionTitle(title)
            r.optJSONArray(key).list().forEach { m ->
                val metric = mapOf("inp" to "Ответ на нажатие", "lcp" to "Первая страница", "nav" to "Переход", "cls" to "Сдвиг вёрстки", "loaf" to "Долгие кадры")[m.optString("metric")] ?: m.optString("metric")
                val device = if (m.optString("device") == "mobile") "телефон" else "компьютер"
                Figure(listOf(m.optString("page"), metric, device).filter(String::isNotBlank).joinToString(" · "), if (m.optBoolean("over")) "дольше 12 с" else m.optString("p75") + if (m.optString("metric") == "cls") "" else " мс")
            }
        }
    }
}
