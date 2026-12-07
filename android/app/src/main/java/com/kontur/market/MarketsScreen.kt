package com.kontur.market

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

private val ORDERS = listOf("oi" to "В игре", "volume" to "Объём", "new" to "Новые", "liquidity" to "Ликвидность")

internal fun JSONArray?.list(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** The price of «Yes» of a contract (the first outcome). */
internal fun yesPrice(c: JSONObject): Double = c.optJSONArray("outcomes")?.optJSONObject(0)?.optDouble("price", 0.0) ?: 0.0

/**
 * 2.1: native «Рынки» — the site's catalog (/api/markets, 20 at a time, more as you scroll), sorted like the site.
 * A card shows the leading outcomes; a tap opens the native event page, a «Да»/«Нет» opens the ticket at once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketsScreen(api: Api, onSignedOut: () -> Unit, openEvent: (String) -> Unit, buy: (JSONObject, JSONObject, Int) -> Unit, openSearch: () -> Unit = {}, tag: String? = null, title: String = "Рынки") {
    var order by rememberSaveable { mutableStateOf("oi") }
    val rows = remember(order) { mutableStateListOf<JSONObject>() }
    var error by remember(order) { mutableStateOf<String?>(null) }
    var busy by remember(order) { mutableStateOf(false) }
    var end by remember(order) { mutableStateOf(false) }
    var nonce by remember { mutableStateOf(0) }
    val list = rememberLazyListState()

    suspend fun more(reset: Boolean) {
        if (busy || (end && !reset)) return
        busy = true
        try {
            val res = api.obj("/api/markets?order=$order&offset=${if (reset) 0 else rows.size}" + (tag?.let { "&tag=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: ""))
            val got = res.optJSONArray("data").list()
            if (reset) rows.clear()
            val have = rows.map { it.optString("id") }.toSet()
            rows.addAll(got.filter { it.optString("id") !in have })
            end = got.size < 20
            error = null
        } catch (e: SignedOut) {
            onSignedOut()
        } catch (e: Exception) {
            error = e.message
        } finally {
            busy = false
        }
    }
    LaunchedEffect(order, nonce) { more(reset = true) }
    val nearEnd by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 >= list.layoutInfo.totalItemsCount - 4 } }
    LaunchedEffect(nearEnd, rows.size) { if (nearEnd && rows.isNotEmpty()) more(reset = false) }

    MarketsBody(rows, order, { order = it }, error, busy, { nonce++ }, list, openEvent, buy, openSearch, title, showSearch = tag == null)
}

/** The catalog drawn from data — also used by the screenshot tests. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MarketsBody(
    rows: List<JSONObject>, order: String, setOrder: (String) -> Unit, error: String?, busy: Boolean, refresh: () -> Unit,
    list: androidx.compose.foundation.lazy.LazyListState, openEvent: (String) -> Unit, buy: (JSONObject, JSONObject, Int) -> Unit,
    openSearch: () -> Unit = {}, title: String = "Рынки", showSearch: Boolean = true,
) {
    SitePullBox(isRefreshing = busy && rows.isNotEmpty(), onRefresh = refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
            item { Eyebrow(title); Gap(6) }
            if (showSearch) item {
                androidx.compose.material3.Surface(onClick = openSearch, shape = RoundedCornerShape(14.dp), color = Nb.bg2,
                    border = androidx.compose.foundation.BorderStroke(1.dp, Nb.line), modifier = Modifier.fillMaxWidth()) {
                    Text("Поиск событий, трейдеров и тегов", color = Nb.muted, fontSize = 15.sp, modifier = Modifier.padding(16.dp))
                }
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ORDERS) { (key, label) ->
                        FilterChip(
                            selected = order == key, onClick = { setOrder(key) }, label = { Text(label) },
                            shape = RoundedCornerShape(999.dp),
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Nb.brandSoft, selectedLabelColor = Nb.text, labelColor = Nb.text2),
                        )
                    }
                }
            }
            if (rows.isEmpty()) {
                item { if (error != null) ErrorCard(error, refresh) else Placeholder(150) }
                if (error == null) items(3) { Placeholder(150) }
                return@LazyColumn
            }
            items(rows, key = { "e" + it.optString("id") }) { e -> EventCard(e, { openEvent(e.optString("slug")) }, buy) }
            if (error != null) item { ErrorCard(error, refresh) }
            item { Gap(24) }
        }
    }
}

@Composable
internal fun EventCard(e: JSONObject, onClick: () -> Unit, buy: (JSONObject, JSONObject, Int) -> Unit) {
    val contracts = e.optJSONArray("contracts").list().filter { !it.optBoolean("closed") }
    NbCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemoteImage(e.optString("image"), 44.dp)
            Spacer(Modifier.width(12.dp))
            SiteEllipsisText(e.optString("title"), color = Nb.text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, modifier = Modifier.weight(1f))
            if (e.optBoolean("live")) { Spacer(Modifier.width(8.dp)); Pill("идёт", Nb.red) }
        }
        Gap(10)
        if (contracts.size == 1) {
            val c = contracts[0]
            val p = yesPrice(c)
            Text("Шанс ${Fmt.chance(p)}", color = Nb.text2, fontSize = 13.sp)
            Gap(8)
            YesNo(c, { i -> buy(e, c, i) })
        } else {
            var more by rememberListOpen("market:outcomes:" + e.optString("slug"))
            contracts.sortedByDescending { yesPrice(it) }.take(if (more) 12 else 3).forEach { c ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    SiteEllipsisText(c.optString("label").ifBlank { c.optString("question") }, color = Nb.text2, fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
                    Text(Fmt.chance(yesPrice(c)), color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(10.dp))
                    SmallBuy("Да", Nb.green) { buy(e, c, 0) }
                    Spacer(Modifier.width(6.dp))
                    SmallBuy("Нет", Nb.red) { buy(e, c, 1) }
                }
            }
            if (contracts.size > 3) NbListToggle(more, if (more) "Свернуть" else
                "Ещё ${contracts.size - 3} ${pilotPlural(contracts.size - 3, "исход", "исхода", "исходов")}") { more = !more }
        }
        Gap(8)
        Text("Объём ${Fmt.compact(e.optDouble("volume", 0.0))}", color = Nb.muted, fontSize = 12.sp)
    }
}

/** «Да 17 ¢» and «Нет 83 ¢» side by side — the outcome's price on the button, as on Polymarket. */
@Composable
internal fun YesNo(c: JSONObject, buy: (Int) -> Unit) {
    val outs = c.optJSONArray("outcomes").list()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        outs.take(2).forEachIndexed { i, o ->
            val name = when (o.optString("name")) { "Yes" -> "Да"; "No" -> "Нет"; else -> o.optString("name") }
            OutcomeButton("$name ${Fmt.cents(o.optDouble("price", 0.0))}", if (i == 0) Nb.green else Nb.red, Modifier.weight(1f)) { buy(i) }
        }
    }
}

@Composable
internal fun OutcomeButton(text: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    androidx.compose.material3.Button(
        onClick, modifier.padding(0.dp), shape = RoundedCornerShape(12.dp),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = color.copy(alpha = .14f), contentColor = color),
    ) { Text(text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
}

@Composable
private fun SmallBuy(text: String, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    androidx.compose.material3.Surface(onClick = onClick, shape = RoundedCornerShape(8.dp), color = color.copy(alpha = .14f)) {
        Text(text, color = color, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
    }
}

