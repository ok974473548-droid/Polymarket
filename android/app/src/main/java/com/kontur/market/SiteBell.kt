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

// 3.11 (П1): the server says the kind of every notification; the words of the text only sort the old ones without it
internal fun bellGroup(row: JSONObject): BellGroup {
    when (row.optString("kind")) {
        "copy" -> return BellGroup.Copy
        "autopilot" -> return BellGroup.Autopilot
        "search" -> return BellGroup.Search
    }
    val text = row.optString("title") + row.optString("body")
    return when {
        pilotWords.containsMatchIn(text) -> BellGroup.Autopilot
        searchWords.containsMatchIn(text) -> BellGroup.Search
        else -> BellGroup.Copy
    }
}

/** П9: where a notification without its own link leads — by its kind, not always to copying. */
internal fun bellTarget(row: JSONObject): String =
    row.optString("link").takeUnless { it.isBlank() || it == "null" } ?: when (bellGroup(row)) {
        BellGroup.Autopilot -> "/autopilot?tab=journal"
        BellGroup.Search -> "/search"
        BellGroup.Copy -> "/copy-trading"
    }

/** П11: the saved searches that have unread notifications — the server links each to `/search?saved=<id>`. */
internal fun bellSavedFresh(rows: List<JSONObject>): Set<String> = rows.filter {
    !(it.optBoolean("read") || it.optInt("read") != 0) && bellGroup(it) == BellGroup.Search
}.mapNotNull { Regex("[?&]saved=([^&#]+)").find(it.optString("link"))?.groupValues?.get(1) }.toSet()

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
internal fun NotificationsScreen(
    api: Api, onSignedOut: () -> Unit, open: (String) -> Unit, fullScreen: Boolean = false,
    feed: SiteLiveFeed? = LocalSiteLiveFeed.current, onRead: () -> Unit = {},
) {
    val data = rememberLoad(api, everySec = 60, onSignedOut = onSignedOut) { api.obj("/api/notifications") }
    // П7: a new notification shows in the open list at once, not on the next minute's read
    LaunchedEffect(feed) { feed?.events?.collect { if (it.kind == "notify") data.refresh() } }
    NotificationsBody(data, onSignedOut, open, onRead, markRead = { api.post("/api/notifications/read") },
        hide = { id -> api.post("/api/notifications/hide", JSONObject().put("id", id)) }, fullScreen = fullScreen)
}

@Composable
internal fun NotificationsBody(
    data: Loaded<JSONObject>, onSignedOut: () -> Unit, open: (String) -> Unit, onRead: () -> Unit,
    markRead: suspend () -> Unit, hide: suspend (Long) -> Unit,
    nowMillis: Long = System.currentTimeMillis(), fullScreen: Boolean = false,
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
    // П2: the height cap belongs to the bell's sheet; the full page takes the whole screen
    LazyColumn(if (fullScreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth().heightIn(max = 650.dp), contentPadding = PaddingValues(16.dp).withPanelInset(),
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
        // П3: every row the server gives (the last 50), not the first 40
        val all = payload.optJSONArray("rows").list()
        val rows = all.filterNot { it.optLong("id") in hidden }
        val groups = rows.groupBy(::bellGroup)
        val active = filter?.takeIf { it in groups }
        if (rows.isNotEmpty()) item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.weight(1f).fadingHorizontalScroll(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (groups.size > 1) for (group in listOf(null) + BellGroup.entries.filter { it in groups }) {
                        PilotButton(group?.label ?: "Все", primary = group == active) { filter = group }
                    }
                }
                // П8: clear the shown ones at once, with «Вернуть» before anything reaches the server
                val shownIds = rows.filter { active == null || bellGroup(it) == active }.map { it.getLong("id") }
                PilotButton(if (active == null) "Скрыть все" else "Скрыть эти") {
                    val fresh = shownIds.filter { hidden.put(it, true) == null }
                    if (fresh.isNotEmpty()) undo.offerOrCommit("Скрыто: ${fresh.size}", { fresh.forEach { hidden.remove(it) } }) {
                        (undo?.scope ?: scope).launch {
                            for (id in fresh) try { hide(id) }
                            catch (e: CancellationException) { throw e }
                            catch (_: SignedOut) { onSignedOut(); break }
                            catch (e: Exception) { hidden.remove(id); error = e.message }
                        }
                    }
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
                    NbCard(onClick = { open(bellTarget(note)) }) {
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
        if (all.size >= 50) item(key = "older") {
            Text("Показаны последние ${all.size}. Более старые уведомления хранятся на сервере, но в приложении пока не открываются.",
                color = Nb.muted, fontSize = 11.5.sp, lineHeight = 16.sp)
        }
    }
}
