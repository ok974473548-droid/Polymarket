package com.kontur.market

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

@Composable
internal fun ResultRow(r: JSONObject, onClick: () -> Unit) {
    val d = r.optJSONObject("data") ?: JSONObject()
    NbCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemoteImage(r.optString("image"), 36.dp, if (r.optString("kind") == "trader") 18.dp else 10.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                val title = if (r.optString("kind") == "trader") Fmt.nameOf(r.optString("title"), r.optString("key")) else r.optString("title")
                SiteEllipsisText(title, color = Nb.text, fontSize = 15.sp, maxLines = 2)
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
fun rememberWatch(api: Api, kind: String, key: String, label: String = "", image: String = ""): Watch {
    val ctx = LocalContext.current
    val board = LocalUndo.current
    val scope = rememberCoroutineScope()
    var on by remember(kind, key) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(kind, key) {
        on = runCatching { api.arr("/api/watchlist").list().any { it.optString("kind") == kind && it.optString("key").equals(key, true) } }.getOrNull()
    }
    // П5: the answer in the strip at the bottom, with «Вернуть» that switches it back
    fun send(want: Boolean, offerUndo: Boolean) {
        scope.launch {
            try {
                val result = api.post("/api/watchlist", JSONObject().put("kind", kind).put("key", key).put("on", want)
                    .put("label", label).put("image", image)) as? JSONObject
                on = result?.optBoolean("on", want) ?: want
                val text = if (want) "Добавлено в избранное" else "Убрано из избранного"
                if (offerUndo && board != null) board.offer(text, { send(!want, false) }) else board.tell(ctx, text)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { board.tell(ctx, e.message, true) }
        }
    }
    return Watch(on == true) { send(on != true, true) }
}

@Composable
fun WatchButton(w: Watch) {
    TextButton(w.toggle) { Text(if (w.on) "★ В избранном" else "☆ В избранное", color = if (w.on) Nb.brand3 else Nb.text2) }
}
