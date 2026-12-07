package com.kontur.market

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

internal enum class BellGroup(val label: String) { Copy("Копии"), Autopilot("Автопилот"), Search("Поиски") }
private val pilotWords = Regex("автопилот|состав|скамейк", RegexOption.IGNORE_CASE)
private val searchWords = Regex("поиск|нов(ые|ое) (рынк|совпад)", RegexOption.IGNORE_CASE)

internal fun bellGroup(row: JSONObject): BellGroup {
    val text = row.optString("title") + row.optString("body")
    return when {
        pilotWords.containsMatchIn(text) -> BellGroup.Autopilot
        searchWords.containsMatchIn(text) -> BellGroup.Search
        else -> BellGroup.Copy
    }
}

internal fun bellDigestCounts(digest: JSONObject): String = buildList {
    val copies = digest.optInt("copy")
    val decisions = digest.optInt("autopilot")
    val searches = digest.optInt("search")
    if (copies > 0) add("$copies ${pilotPlural(copies, "копия", "копии", "копий")}")
    if (decisions > 0) add("$decisions ${pilotPlural(decisions, "решение", "решения", "решений")} автопилота")
    if (searches > 0) add("$searches по поискам")
}.joinToString(" · ")

internal fun bellSince(timestamp: Long, now: Long = System.currentTimeMillis()): String {
    val locale = Locale("ru")
    val date = Date(timestamp * 1000)
    val day = SimpleDateFormat("yyyy-MM-dd", locale)
    val pattern = if (day.format(date) == day.format(Date(now))) "HH:mm" else "d MMM"
    return "с " + SimpleDateFormat(pattern, locale).format(date)
}

@Composable
internal fun NotificationsScreen(api: Api, onSignedOut: () -> Unit, open: (String) -> Unit, onRead: () -> Unit = {}) {
    val data = rememberLoad(api, everySec = 60, onSignedOut = onSignedOut) { api.obj("/api/notifications") }
    NotificationsBody(data, onSignedOut, open, onRead, markRead = { api.post("/api/notifications/read") },
        hide = { id -> api.post("/api/notifications/hide", JSONObject().put("id", id)) })
}

@Composable
internal fun NotificationsBody(
    data: Loaded<JSONObject>, onSignedOut: () -> Unit, open: (String) -> Unit, onRead: () -> Unit,
    markRead: suspend () -> Unit, hide: suspend (Long) -> Unit,
    nowMillis: Long = System.currentTimeMillis(),
) {
    var filter by rememberSaveable { mutableStateOf<BellGroup?>(null) }
    val expanded = remember { mutableStateMapOf<BellGroup, Boolean>() }
    val hidden = remember { mutableStateMapOf<Long, Boolean>() }
    val scope = rememberCoroutineScope()
    val undo = LocalUndo.current
    val payload = data.data
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(payload) {
        if (payload == null || payload.optInt("unread") == 0) return@LaunchedEffect
        try { markRead(); onRead() }
        catch (e: CancellationException) { throw e }
        catch (_: SignedOut) { onSignedOut() }
        catch (e: Exception) { error = e.message }
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 650.dp), contentPadding = PaddingValues(16.dp).withPanelInset(),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        if (payload == null) {
            item { if (data.error == null) Text("Загрузка…", color = Nb.muted) else ErrorCard(data.error.orEmpty()) { data.refresh() } }
            return@LazyColumn
        }
        error?.let { message -> item { ErrorCard(message) { error = null; data.refresh() } } }
        payload.optJSONObject("digest")?.let { digest -> item {
            NbCard {
                Text("Пока вас не было · ${bellSince(digest.optLong("since"), nowMillis)}", color = Nb.muted, fontSize = 13.sp)
                val result = digest.optDouble("result")
                if (result.isFinite() && abs(result) >= 0.01) {
                    Text(Fmt.signedUsd(result), Modifier.peekAmount(), color = Nb.sign(result), fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text("итог автопилота", color = Nb.text2, fontSize = 12.sp)
                }
                val counts = bellDigestCounts(digest)
                if (counts.isNotEmpty()) Text(counts, color = Nb.text2, fontSize = 13.sp)
            }
        } }
        val rows = payload.optJSONArray("rows").list().take(40).filterNot { it.optLong("id") in hidden }
        val groups = rows.groupBy(::bellGroup)
        val active = filter?.takeIf { it in groups }
        if (groups.size > 1) item {
            Row(Modifier.fadingHorizontalScroll(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (group in listOf(null) + BellGroup.entries.filter { it in groups }) {
                    PilotButton(group?.label ?: "Все", primary = group == active) { filter = group }
                }
            }
        }
        if (rows.isEmpty()) item { Text("Пока нет уведомлений. Здесь появятся сработавшие копии сделок.", color = Nb.muted) }
        for (group in BellGroup.entries) {
            if (active != null && active != group) continue
            val notes = groups[group] ?: continue
            item(key = group.name) {
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${group.label} · ${notes.size}", Modifier.weight(1f), color = Nb.text, fontWeight = FontWeight.Bold)
                    val fresh = notes.count { !it.optBoolean("read") && it.optInt("read") == 0 }
                    if (fresh > 0) Text("$fresh ${pilotPlural(fresh, "новое", "новых", "новых")}", color = Nb.brand3, fontSize = 12.sp)
                }
            }
            val noteItem: @Composable LazyItemScope.(JSONObject) -> Unit = { note ->
                val id = note.getLong("id")
                SwipeRow("Скрыть", {
                    // И2: hidden at once, sent to the server only when «Вернуть» lapses
                    if (hidden.put(id, true) == null) undo.offerOrCommit("Уведомление скрыто", { hidden.remove(id) }) {
                        (undo?.scope ?: scope).launch {
                            try { hide(id) }
                            catch (e: CancellationException) { throw e }
                            catch (_: SignedOut) { onSignedOut() }
                            catch (e: Exception) { hidden.remove(id); error = e.message }
                        }
                    }
                }, "", {}) {
                    NbCard(onClick = { open(note.optString("link").takeUnless { it.isBlank() || it == "null" } ?: "/copy-trading") }) {
                        val read = note.optBoolean("read") || note.optInt("read") != 0
                        Text(note.optString("title"), color = Nb.text,
                            fontWeight = if (read) FontWeight.Medium else FontWeight.Bold, fontSize = 14.sp)
                        Text(note.optString("body"), color = Nb.text2, fontSize = 13.sp)
                        val at = note.optDouble("at")
                        if (at.isFinite() && at > 0) Text(historyAgo(at, nowMillis / 1000.0), color = Nb.muted, fontSize = 12.sp)
                    }
                }
            }
            // Lab 13 «В7а»: each kind is a stack of three, the rest opened in place
            items(notes.take(3), key = { it.getLong("id") }, itemContent = noteItem)
            if (notes.size > 3) {
                val openGroup = expanded[group] == true
                if (openGroup) items(notes.drop(3), key = { it.getLong("id") }, itemContent = noteItem)
                item(key = group.name + "-more") {
                    NbListToggle(openGroup, if (openGroup) "Свернуть" else
                        "Ещё ${notes.size - 3} · ${group.label.lowercase()}") { expanded[group] = !openGroup }
                }
            }
        }
    }
}
