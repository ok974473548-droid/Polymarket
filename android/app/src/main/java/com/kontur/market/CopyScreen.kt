package com.kontur.market

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/** A copy profile and whom it copies. */
internal class CopyProfile(val account: JSONObject, val trades: List<JSONObject>)

/** Copy profiles and their followed traders. */
@Composable
fun CopyScreen(api: Api, onSignedOut: () -> Unit, openTrader: (String) -> Unit, openProfile: (String) -> Unit) {
    val ctx = LocalContext.current
    val noticeBoard = LocalUndo.current
    val scope = rememberCoroutineScope()
    val st = rememberLoad("copy", everySec = 60, onSignedOut = onSignedOut) {
        val accs = api.arr("/api/copy/profiles").list()
        coroutineScope { accs.map { a -> async { CopyProfile(a, api.arr("/api/copy/trades?account=${a.optInt("id")}").list()) } }.awaitAll() }
    }
    var stopping by remember { mutableStateOf<JSONObject?>(null) }
    fun act(path: String, body: JSONObject, done: String) = scope.launch {
        try {
            api.post(path, body); noticeBoard.tell(ctx, done); st.refresh()
        } catch (e: SignedOut) { onSignedOut() } catch (e: Exception) { noticeBoard.tell(ctx, e.message, error = true) }
    }
    stopping?.let { c ->
        AlertDialog(
            onDismissRequest = { stopping = null },
            title = { Text("Перестать копировать?") },
            text = { Text("Новые сделки ${Fmt.nameOf(c.optString("leader_name"), c.optString("leader"))} повторяться не будут. Уже купленные позиции останутся в профиле.") },
            confirmButton = { TextButton({ stopping = null; act("/api/copy/trade/delete", JSONObject().put("id", c.optInt("id")), "Копирование остановлено") }) { Text("Перестать", color = Nb.red) } },
            dismissButton = { TextButton({ stopping = null }) { Text("Отмена") } },
        )
    }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var creating by remember { mutableStateOf(false) }
    if (creating) ProfileName(api, null, { creating = false }, { st.refresh() }, onSignedOut)
    editing?.let { c -> CopySheet(api, JSONObject().put("wallet", c.getString("leader")).put("stats", JSONObject().put("name", c.optString("leader_name", c.optString("nickname")))), { editing = null; st.refresh() }, onSignedOut, c) }
    CopyBody(st.data, st.error, st.busy, { st.refresh() }, openTrader, openProfile,
        pause = { c, on -> act("/api/copy/trade/pause", JSONObject().put("id", c.optInt("id")).put("paused", on), if (on) "Копирование на паузе" else "Копирование продолжено") },
        stop = { stopping = it }, create = { creating = true }, edit = { editing = it })
}

/** The copy profiles drawn from data — also used by the screenshot tests. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CopyBody(
    data: List<CopyProfile>?, error: String?, busy: Boolean, refresh: () -> Unit, openTrader: (String) -> Unit, openProfile: (String) -> Unit,
    pause: (JSONObject, Boolean) -> Unit, stop: (JSONObject) -> Unit, create: () -> Unit = {}, edit: (JSONObject) -> Unit = {},
) {
    SitePullBox(isRefreshing = busy && data != null, onRefresh = refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
            item { SectionTitle("Копирование"); Gap(8); NbSoftKey("Создать профиль", small = true, onClick = create) }
            if (data == null) {
                item { if (error != null) ErrorCard(error, refresh) else Placeholder(140) }
                return@LazyColumn
            }
            if (data.isEmpty()) item { Empty("Профилей копирования пока нет. Откройте трейдера в разделе «Трейдеры» и нажмите «Копировать сделки».") }
            data.forEach { p ->
                val a = p.account
                item(key = "a" + a.optInt("id")) {
                    val pr = a.optDouble("profit", 0.0)
                    NbCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(a.optString("name"), color = Nb.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            if (a.optBoolean("paused")) NbBadge("пауза", BadgeTone.WARNING)
                        }
                        Gap(8)
                        Row(Modifier.fillMaxWidth()) {
                            Figure("Итого", Fmt.usd(a.optDouble("total", 0.0)), Modifier.weight(1f))
                            Figure("Свободно", Fmt.usd(a.optDouble("cash", 0.0)), Modifier.weight(1f))
                            Figure("Прибыль", Fmt.signedUsd(pr), Modifier.weight(1f), Nb.sign(pr))
                        }
                        Gap(10); NbSoftKey("Управление профилем", small = true) { openProfile("/copy-trading?profile=" + a.optInt("id")) }
                    }
                }
                if (p.trades.isEmpty()) item(key = "e" + a.optInt("id")) { Empty("Этот профиль пока никого не копирует.") }
                items(p.trades, key = { "c" + it.optInt("id") }) { c -> CopyRow(c, { openTrader(c.optString("leader")) }, pause, stop, edit) }
            }
            item { Gap(24) }
        }
    }
}

@Composable
private fun CopyRow(c: JSONObject, open: () -> Unit, pause: (JSONObject, Boolean) -> Unit, stop: (JSONObject) -> Unit, edit: (JSONObject) -> Unit) {
    val paused = c.optBoolean("paused")
    NbCard(onClick = open) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemoteImage(c.optString("leader_image"), 38.dp, 19.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(Fmt.nameOf(c.optString("leader_name").ifBlank { c.optString("nickname") }, c.optString("leader")), color = Nb.text, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    (if (c.optString("sizing") == "fixed") "${Fmt.usd(c.optDouble("amount", 0.0))} на сделку" else "${Fmt.shares(c.optDouble("percent", 0.0))} % от сделки") +
                        " · скопировано ${c.optInt("filled", 0)}",
                    color = Nb.muted, fontSize = 12.5.sp,
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Switch(!paused, { on -> pause(c, !on) }, colors = SwitchDefaults.colors(checkedTrackColor = Nb.brand))
                Text(if (paused) "пауза" else "копирует", color = Nb.muted, fontSize = 11.sp)
            }
        }
        c.optString("last_error").takeIf { it.isNotBlank() }?.let { Gap(6); Text(it, color = Nb.brand2, fontSize = 12.5.sp) }
        Gap(10)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NbSoftKey("Изменить условия", small = true) { edit(c) }
            NbSoftKey("Перестать копировать", small = true, ink = Nb.red) { stop(c) }
        }
    }
}
