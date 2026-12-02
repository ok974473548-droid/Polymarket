package com.kontur.market

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun ProfileName(api: Api, account: JSONObject?, close: () -> Unit, done: () -> Unit, signedOut: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(account?.optString("name").orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text(if (account == null) "Создать профиль" else "Название профиля") },
        text = { Column { OutlinedTextField(name, { name = it.take(40) }, singleLine = true, label = { Text("Название") }); error?.let { Text(it, color = Nb.red) } } },
        confirmButton = { TextButton({
            busy = true
            scope.launch {
                try {
                    val body = JSONObject().put("name", name.trim())
                    if (account == null) api.post("/api/copy/profile", body)
                    else api.post("/api/copy/profile/rename", body.put("id", account.getInt("id")))
                    done(); close()
                } catch (_: SignedOut) { signedOut() } catch (e: Exception) { error = e.message } finally { busy = false }
            }
        }, enabled = !busy && name.isNotBlank()) { Text("Сохранить") } },
        dismissButton = { TextButton(close, enabled = !busy) { Text("Отмена") } })
}

@Composable
internal fun CopyProfileScreen(api: Api, id: Int, signedOut: () -> Unit, open: (String) -> Unit) {
    var tab by rememberSaveable(id) { mutableStateOf("traders") }
    var status by rememberSaveable(id) { mutableStateOf("") }
    var dialog by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val profiles = rememberLoad(id, onSignedOut = signedOut) { api.arr("/api/copy/profiles").list() }
    val account = profiles.data?.find { it.optInt("id") == id }
    val rows = rememberLoad(id, tab, status, onSignedOut = signedOut) {
        when (tab) {
            "positions" -> api.arr("/api/account/positions?id=$id&status=open").list()
            "activity" -> api.arr("/api/copy/events?account=$id&status=$status").list()
            else -> api.arr("/api/copy/trades?account=$id").list()
        }
    }
    fun act(path: String, body: JSONObject, done: () -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch { try { api.post(path, body); done() } catch (_: SignedOut) { signedOut() } catch (e: Exception) { error = e.message } finally { busy = false } }
    }
    if (account == null) {
        if (profiles.error != null) ErrorCard(profiles.error!!, profiles::refresh) else if (profiles.data == null) Placeholder(140) else Empty("Профиль не найден.")
        return
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item { SectionTitle(account.optString("name")); NbCard {
            Figure("Итого", account.amount("total")); Figure("Свободно", account.amount("cash"))
            Row { TextButton({ dialog = "in" }) { Text("Пополнить") }; TextButton({ dialog = "out" }) { Text("Вывести") } }
        } }
        item { SiteOptions(listOf("traders" to "Трейдеры", "positions" to "Позиции", "activity" to "Журнал", "settings" to "Настройки"), tab) { tab = it } }
        if (tab == "settings") item { NbCard {
            TextButton({ dialog = "name" }) { Text("Переименовать") }
            val paused = account.optBoolean("paused")
            TextButton({ act("/api/copy/profile/pause", JSONObject().put("id", id).put("paused", !paused), profiles::refresh) }, enabled = !busy) { Text(if (paused) "Продолжить копирование" else "Поставить на паузу") }
            TextButton({ dialog = "delete" }, enabled = !busy) { Text("Удалить профиль", color = Nb.red) }
        } } else {
            if (tab == "activity") item { SiteOptions(listOf("" to "Все", "filled" to "Исполнено", "skipped" to "Пропущено", "failed" to "Ошибка"), status) { status = it } }
            val data = rows.data
            if (data == null) item { if (rows.error != null) ErrorCard(rows.error!!, rows::refresh) else Placeholder(110) }
            else if (data.isEmpty()) item { Empty(if (tab == "positions") "Открытых позиций нет." else if (tab == "activity") "Событий пока нет." else "Профиль пока никого не копирует.") }
            else items(data) { r -> when (tab) {
                "positions" -> PositionRow(r) { open("/portfolio?acc=$id") }
                "activity" -> NbCard { Text(r.optString("title")); Text(r.optString("reason").ifBlank { r.optString("outcome") }, color = Nb.text2) }
                else -> NbCard(onClick = { open("/traders/" + r.optString("leader")) }) {
                    SectionTitle(Fmt.nameOf(r.optString("leader_name"), r.optString("leader")))
                    TextButton({ editing = r }) { Text("Изменить условия") }
                }
            } }
        }
        error?.let { item { Text(it, color = Nb.red) } }
    }
    when (dialog) {
        "in", "out" -> MoneySheet(api, account, { dialog = "" }, profiles::refresh, signedOut, "Деньги профиля", dialog)
        "name" -> ProfileName(api, account, { dialog = "" }, profiles::refresh, signedOut)
        "delete" -> AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("Удалить профиль?") }, text = { Text("Копирование прекратится. Свободные средства вернутся на основной счёт.") },
            confirmButton = { TextButton({ dialog = ""; act("/api/copy/profile/delete", JSONObject().put("id", id)) { open("/copy") } }) { Text("Удалить", color = Nb.red) } },
            dismissButton = { TextButton({ dialog = "" }) { Text("Отмена") } })
    }
    editing?.let { c -> CopySheet(api, JSONObject().put("wallet", c.getString("leader")).put("stats", JSONObject().put("name", c.optString("leader_name"))), { editing = null; rows.refresh() }, signedOut, c) }
}

@Composable
internal fun CopyLink(api: Api, uri: android.net.Uri, signedOut: () -> Unit, close: () -> Unit) {
    val id = uri.getQueryParameter("edit")?.toIntOrNull()
    val state = rememberLoad(uri.toString(), onSignedOut = signedOut) {
        val copy = id?.let { api.obj("/api/copy/trade?id=$it") }
        val wallet = copy?.optString("leader") ?: uri.getQueryParameter("leader")
        require(wallet != null && Regex("0x[0-9a-fA-F]{40}").matches(wallet)) { "Выберите трейдера в рейтинге." }
        api.obj("/api/trader?wallet=$wallet") to copy
    }
    val result = state.data
    if (result == null) { if (state.error != null) ErrorCard(state.error!!, state::refresh) else Placeholder(110) }
    else CopySheet(api, result.first, close, signedOut, result.second)
}
