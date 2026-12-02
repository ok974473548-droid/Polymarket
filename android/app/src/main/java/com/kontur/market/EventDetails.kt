package com.kontur.market

import android.webkit.CookieManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal data class FeedMessage(val kind: String, val data: JSONObject)
internal fun liveFeed(api: Api, path: String) = callbackFlow {
    val connection = java.util.concurrent.atomic.AtomicReference<HttpURLConnection?>()
    val worker = launch(Dispatchers.IO) {
        while (isActive) {
            try {
                val c = URL(api.base + path).openConnection() as HttpURLConnection
                connection.set(c)
                c.connectTimeout = 10000; c.readTimeout = 35000
                c.setRequestProperty("Accept", "text/event-stream")
                CookieManager.getInstance().getCookie(api.base)?.let { c.setRequestProperty("Cookie", it) }
                c.inputStream.bufferedReader().use { input ->
                    var kind = ""
                    val data = StringBuilder()
                    while (isActive) {
                        val line = input.readLine() ?: break
                        when {
                            line.startsWith("event:") -> kind = line.substringAfter(':').trim()
                            line.startsWith("data:") -> data.appendLine(line.substringAfter(':').trimStart())
                            line.isEmpty() -> {
                                if (kind.isNotEmpty() && data.isNotEmpty()) runCatching { JSONObject(data.toString()) }.getOrNull()?.let { send(FeedMessage(kind, it)) }
                                kind = ""; data.clear()
                            }
                        }
                    }
                }
            } catch (e: CancellationException) { throw e } catch (_: java.io.IOException) { }
            finally { connection.getAndSet(null)?.disconnect() }
            delay(3000)
        }
    }
    awaitClose { worker.cancel(); connection.getAndSet(null)?.disconnect() }
}

@Composable
internal fun EventDetails(api: Api, event: JSONObject, signedOut: () -> Unit, open: (String) -> Unit) {
    val tabs = listOf("positions" to "Мои позиции", "holders" to "Держатели", "trades" to "Сделки", "news" to "Новости")
    var tab by rememberSaveable { mutableStateOf("positions") }
    val contracts = event.optJSONArray("contracts").list()
    var contract by rememberSaveable { mutableIntStateOf(0) }
    var outcome by rememberSaveable { mutableIntStateOf(0) }
    var side by rememberSaveable { mutableStateOf("") }
    val selected = contracts.getOrNull(contract)
    val outcomes = selected?.optJSONArray("outcomes").list()
    val token = outcomes.getOrNull(outcome)?.optString("token")
    val eventId = event.optString("id")
    var cursor by remember(tab, side, eventId) { mutableStateOf("") }
    var entries by remember(tab, side, eventId) { mutableStateOf(emptyList<JSONObject>()) }
    val data = rememberLoad(tab, selected?.optString("condition"), side, cursor, eventId, everySec = 60, onSignedOut = signedOut) {
        when (tab) {
            "positions" -> JSONObject().put("rows", JSONArray(api.arr("/api/account/positions?status=open").list().filter { it.optString("event_slug") == event.optString("slug") }))
            "holders" -> if (selected == null) JSONObject() else api.obj("/api/holders?condition=" + android.net.Uri.encode(selected.optString("condition")))
            "trades" -> api.obj("/api/event-trades?event_id=" + android.net.Uri.encode(eventId) + "&side=$side&cursor=" + android.net.Uri.encode(cursor)).optJSONObject("data") ?: JSONObject()
            else -> api.obj("/api/news?title=" + android.net.Uri.encode(event.optString("title"))).optJSONObject("data") ?: JSONObject()
        }
    }
    val uri = LocalUriHandler.current
    Column(verticalArrangement = rowGap) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(tabs) { (key, label) -> FilterChip(key == tab, { tab = key }, { Text(label) }) } }
        if (tab == "holders") {
            if (contracts.size > 1) LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { itemsIndexed(contracts) { i, c ->
                FilterChip(contract == i, { contract = i; outcome = 0 }, { Text(c.optString("label").ifBlank { c.optString("question") }, maxLines = 1) })
            } }
            SiteSegment(outcomes.map { when (val n = it.optString("name")) { "Yes" -> "Да"; "No" -> "Нет"; else -> n } }, outcome) { outcome = it }
        }
        if (tab == "trades") SiteOptions(listOf("" to "Все", "BUY" to "Покупки", "SELL" to "Продажи"), side) { side = it }
        val d = data.data
        if (d == null) { if (data.error == null) Placeholder(120) else ErrorCard(data.error!!, data::refresh) }
        else {
            val rows = when (tab) {
                "holders" -> {
                    val groups = d.optJSONArray("data").list()
                    (groups.find { it.optString("token") == token } ?: groups.find { g -> g.optJSONArray("rows").list().any { it.optInt("outcome_index", -1) == outcome } })?.optJSONArray("rows").list()
                }
                "trades" -> entries + d.optJSONArray("rows").list()
                "news" -> d.optJSONArray("items").list()
                else -> d.optJSONArray("rows").list()
            }
            if (rows.isEmpty()) Empty(when (tab) { "holders" -> "Держателей нет."; "news" -> "Новостей пока нет."; "trades" -> "Сделок пока нет."; else -> "По этому событию нет открытых позиций." })
            for (r in rows) {
                when (tab) {
                    "news" -> NbCard(onClick = r.optString("link").takeIf { it.startsWith("https://") }?.let { { uri.openUri(it) } }) {
                        Text(r.optString("title")); Text(r.optString("source"), color = Nb.muted)
                    }
                    "positions" -> PositionRow(r) { open("/portfolio") }
                    else -> {
                        val wallet = r.optString("wallet").ifBlank { r.optString("proxy_wallet") }
                        NbCard(onClick = wallet.takeIf(String::isNotBlank)?.let { { open("/traders/$it") } }) {
                            Text(Fmt.nameOf(r.optString("name"), wallet))
                            if (tab == "holders") {
                                Figure("Акции", r.amount("shares", Fmt::shares)); Figure("Стоимость", r.amount("value")); Figure("Итог", r.amount("pnl", Fmt::signedUsd))
                            } else Text(listOf(r.optString("outcome"), r.amount("price", Fmt::cents), r.amount("size", Fmt::shares) + " акц.").joinToString(" · "), color = Nb.text2)
                        }
                    }
                }
            }
            val next = if (d.isNull("next")) "" else d.optString("next")
            if (tab == "trades" && next.isNotBlank() && cursor != next) TextButton({ entries = rows; cursor = next }) { Text("Загрузить ещё") }
        }
    }
}
