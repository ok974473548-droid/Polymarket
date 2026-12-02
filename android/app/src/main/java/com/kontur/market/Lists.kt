package com.kontur.market

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val GROUPS = listOf("mine" to "Моё", "events" to "События", "traders" to "Трейдеры", "tags" to "Теги")

/**
 * 2.4: native search — the site's smart search (/api/search: Russian words, typos, a keyboard in the wrong layout,
 * «до $» and dates in the phrase). Results by group; an event or a trader opens natively, a tag — the site's page.
 */
@Composable
fun SearchScreen(api: Api, onSignedOut: () -> Unit, open: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var q by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(text) { delay(250); q = text.trim() }
    val st = rememberLoad("search", q, everySec = 600, onSignedOut = onSignedOut) {
        if (q.isEmpty()) JSONObject() else api.obj("/api/search?q=" + URLEncoder.encode(q, "UTF-8")).optJSONObject("groups") ?: JSONObject()
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item {
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), placeholder = { Text("Событие, трейдер или тег — можно по-русски") },
                singleLine = true, shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        val g = st.data
        if (q.isEmpty()) { item { Empty("Например: «биткоин до 100 тыс», «выборы 2028», «трамп».") }; return@LazyColumn }
        if (g == null) { item { if (st.error != null) ErrorCard(st.error!!) { st.refresh() } else Placeholder(200) }; return@LazyColumn }
        var any = false
        GROUPS.forEach { (key, title) ->
            val rows = g.optJSONObject(key)?.optJSONArray("rows").list()
            if (rows.isEmpty()) return@forEach
            any = true
            item(key = "h$key") { SectionTitle(title, "${rows.size}") }
            items(rows, key = { key + it.optString("kind") + it.optString("key") }) { r -> ResultRow(r) { open(r.optString("url")) } }
        }
        if (!any) item { Empty("Ничего не нашли по «$q».") }
        item { Gap(24) }
    }
}

@Composable
private fun ResultRow(r: JSONObject, onClick: () -> Unit) {
    val d = r.optJSONObject("data") ?: JSONObject()
    NbCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemoteImage(r.optString("image"), 36.dp, if (r.optString("kind") == "trader") 18.dp else 10.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                val title = if (r.optString("kind") == "trader") Fmt.nameOf(r.optString("title"), r.optString("key")) else r.optString("title")
                Text(title, color = Nb.text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val sub = when (r.optString("kind")) {
                    "event" -> listOfNotNull(d.optJSONArray("top")?.optJSONObject(0)?.let { "${it.optString("name")} ${Fmt.chance(it.optDouble("price", 0.0))}" },
                        if (d.has("volume")) "объём ${Fmt.compact(d.optDouble("volume"))}" else null).joinToString(" · ")
                    "trader" -> if (d.has("pnl")) "прибыль ${Fmt.compact(d.optDouble("pnl"))}" else ""
                    "tag" -> "${d.optInt("count")} событий"
                    else -> ""
                }
                if (sub.isNotBlank()) Text(sub, color = Nb.muted, fontSize = 12.5.sp)
            }
        }
    }
}

/** Whether an event, a trader or a tag is in the watchlist, and a way to switch it (the site's /api/watchlist). */
class Watch(val on: Boolean, val toggle: () -> Unit)

@Composable
fun rememberWatch(api: Api, kind: String, key: String): Watch {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var on by remember(kind, key) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(kind, key) {
        on = runCatching { api.arr("/api/watchlist").list().any { it.optString("kind") == kind && it.optString("key").equals(key, true) } }.getOrNull()
    }
    return Watch(on == true) {
        val want = on != true
        scope.launch {
            try {
                api.post("/api/watchlist", JSONObject().put("kind", kind).put("key", key).put("on", want))
                on = want
                Toast.makeText(ctx, if (want) "Добавлено в избранное" else "Убрано из избранного", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
        }
    }
}

@Composable
fun WatchButton(w: Watch) {
    TextButton(w.toggle) { Text(if (w.on) "★ В избранном" else "☆ В избранное", color = if (w.on) Nb.brand3 else Nb.text2) }
}

/** 2.4: native watchlist — events, traders and tags; a tap opens it, «Убрать» takes it out. */
@Composable
fun WatchlistScreen(api: Api, onSignedOut: () -> Unit, open: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st = rememberLoad("watch", everySec = 120, onSignedOut = onSignedOut) { api.arr("/api/watchlist").list() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item { Eyebrow("Избранное"); Gap(6) }
        val rows = st.data
        if (rows == null) { item { if (st.error != null) ErrorCard(st.error!!) { st.refresh() } else Placeholder(200) }; return@LazyColumn }
        if (rows.isEmpty()) item { Empty("Пока пусто. Добавляйте события и трейдеров кнопкой «☆ В избранное» на их страницах.") }
        listOf("event" to "События", "trader" to "Трейдеры", "tag" to "Теги").forEach { (kind, title) ->
            val list = rows.filter { it.optString("kind") == kind }
            if (list.isEmpty()) return@forEach
            item(key = "h$kind") { SectionTitle(title, "${list.size}") }
            items(list, key = { kind + it.optString("key") }) { r ->
                val path = when (kind) { "event" -> "/event/"; "trader" -> "/traders/"; else -> "/tags/" } + r.optString("key")
                NbCard(onClick = { open(path) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RemoteImage(r.optString("image"), 34.dp, if (kind == "trader") 17.dp else 10.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(if (kind == "trader") Fmt.nameOf(r.optString("label"), r.optString("key")) else r.optString("label"), color = Nb.text, fontSize = 15.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        TextButton({
                            scope.launch {
                                try { api.post("/api/watchlist", JSONObject().put("kind", kind).put("key", r.optString("key")).put("on", false)); st.refresh() }
                                catch (e: Exception) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
                            }
                        }) { Text("Убрать", color = Nb.muted, fontSize = 13.sp) }
                    }
                }
            }
        }
        item { Gap(24) }
    }
}

/**
 * 2.4: notifications inside the app — copies, orders, autopilot changes, as the site's bell. Opening the screen marks
 * them read; a notification with a link opens it (natively where the app has the screen).
 */
@Composable
fun NotificationsScreen(api: Api, onSignedOut: () -> Unit, open: (String) -> Unit) {
    val st = rememberLoad("notify", everySec = 60, onSignedOut = onSignedOut) { api.obj("/api/notifications") }
    LaunchedEffect(st.data != null) { if (st.data != null) runCatching { api.post("/api/notifications/read") } }
    val fmt = SimpleDateFormat("d MMM, HH:mm", Locale("ru"))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item { Eyebrow("Уведомления"); Gap(6) }
        val d = st.data
        if (d == null) { item { if (st.error != null) ErrorCard(st.error!!) { st.refresh() } else Placeholder(200) }; return@LazyColumn }
        d.optJSONObject("digest")?.let { g ->
            item {
                NbCard {
                    Text("Пока вас не было", color = Nb.text, fontWeight = FontWeight.SemiBold)
                    Text(listOfNotNull("новых ${g.optInt("total")}", g.optInt("copy").takeIf { it > 0 }?.let { "копий $it" },
                        g.optInt("autopilot").takeIf { it > 0 }?.let { "от автопилота $it" }).joinToString(" · "), color = Nb.text2, fontSize = 13.5.sp)
                    val res = g.optDouble("result", Double.NaN)
                    if (!res.isNaN()) Text("Итог автопилота за это время: ${Fmt.signedUsd(res)}", color = Nb.sign(res), fontSize = 14.sp)
                }
            }
        }
        val rows = d.optJSONArray("rows").list()
        if (rows.isEmpty()) item { Empty("Уведомлений нет.") }
        items(rows, key = { "n" + it.optLong("id") }) { r ->
            val link = r.optString("link")
            NbCard(onClick = if (link.isNotBlank()) ({ open(link) }) else null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Fmt.cleanNames(r.optString("title")), color = Nb.text, fontSize = 15.sp, fontWeight = if (r.optInt("read") == 0) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f))
                    Text(fmt.format(Date((r.optDouble("at") * 1000).toLong())), color = Nb.muted, fontSize = 12.sp)
                }
                r.optString("body").takeIf { it.isNotBlank() }?.let { Gap(4); Text(Fmt.cleanNames(it), color = Nb.text2, fontSize = 13.5.sp) }
            }
        }
        item { Gap(24) }
    }
}
