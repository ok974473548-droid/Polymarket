package com.kontur.market

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

private val topics = listOf("Обзор", "Политика", "Экономика", "Крипто", "Спорт", "Технологии", "Все темы")
private class FirstStep(val key: String, val title: String, val detail: String, val path: String)
private val steps = listOf(
    FirstStep("bet", "Сделать первую ставку", "Откройте рынок и купите исход — деньги виртуальные", "/markets"),
    FirstStep("watch", "Добавить в избранное", "Звёздочка на рынке или у трейдера", "/traders"),
    FirstStep("copy", "Скопировать игрока", "Его новые сделки повторятся на вашем счёте", "/traders"),
    FirstStep("autopilot", "Включить автопилот", "Сам подберёт игроков и будет копировать их", "/autopilot")
)

@Composable
internal fun HomeScreen(api: Api, signedOut: () -> Unit, open: (String) -> Unit, buy: (JSONObject, JSONObject, Int) -> Unit,
    traders: Boolean, selectTraders: (Boolean) -> Unit) {
    val prefs = LocalContext.current.getSharedPreferences("kontur", 0)
    val hideKey = "hidden-first-steps:" + api.base
    var hidden by remember(hideKey) { mutableStateOf(prefs.getBoolean(hideKey, false)) }
    val overview = rememberLoad(api.base, everySec = 60, onSignedOut = signedOut) { api.obj("/api/home") }
    val first = rememberLoad(hidden, everySec = 60, onSignedOut = signedOut) { if (hidden) JSONObject() else api.obj("/api/first-steps") }
    val popular = rememberLoad(api.base, everySec = 120, onSignedOut = signedOut) { api.arr("/api/hot").list() }
    val catalog = rememberLoad(traders, everySec = 60, onSignedOut = signedOut) {
        if (traders) api.obj("/api/traders?size=10").optJSONArray("rows").list()
        else api.obj("/api/markets?order=oi&offset=0").optJSONArray("data").list().take(8)
    }
    val events = overview.data?.optJSONObject("featured")?.optJSONArray("data").list()
    var slide by rememberSaveable { mutableIntStateOf(0) }
    val index = if (events.isEmpty()) 0 else Math.floorMod(slide, events.size)
    val slug = events.getOrNull(index)?.optString("slug").orEmpty()
    val feature = rememberLoad(slug, everySec = 60, onSignedOut = signedOut) {
        if (slug.isEmpty()) JSONObject() else api.obj("/api/event?slug=" + android.net.Uri.encode(slug)).getJSONObject("data")
    }
    val candidates = homeCandidates(feature.data)
    val lines = rememberLoad(slug, candidates.map { it.outcome.optString("token") }, everySec = 120, onSignedOut = signedOut) {
        coroutineScope {
            candidates.mapIndexed { i, candidate -> async {
                val token = candidate.outcome.optString("token")
                val history = api.obj("/api/prices?token=" + android.net.Uri.encode(token) + "&window=1m").optJSONArray("data")
                Line(candidate.label, listOf(Nb.brand, Nb.brand2, Nb.brand3, Nb.green)[i], points(history))
            } }.awaitAll()
        }
    }
    HomeBody(overview.data, overview.error, overview::refresh, popular.data.orEmpty(), if (hidden) null else first.data,
        hideSteps = { hidden = true; prefs.edit().putBoolean(hideKey, true).apply() }, feature = feature.data,
        featureError = feature.error, retryFeature = feature::refresh, count = events.size, index = index, move = { slide = index + it },
        lines = lines, traders = traders, selectTraders = selectTraders, rows = catalog.data, catalogError = catalog.error,
        retryCatalog = catalog::refresh, open = open, buy = buy)
}

private class Candidate(val label: String, val contract: JSONObject, val outcome: JSONObject, val index: Int)

private fun homeCandidates(e: JSONObject?): List<Candidate> {
    val all = e?.optJSONArray("contracts").list()
    val binary = all.filter { it.optJSONArray("outcomes")?.length() == 2 }
    val open = binary.filter { !it.optBoolean("closed") }
    val list = open.ifEmpty { if (e?.optBoolean("closed") == true) binary else emptyList() }
    if (list.size > 1) return list.sortedByDescending(::yesPrice).take(4).map {
        Candidate(it.optString("label").ifBlank { it.optString("question") }, it, it.getJSONArray("outcomes").getJSONObject(0), 0)
    }
    val first = list.firstOrNull() ?: all.firstOrNull() ?: return emptyList()
    return first.optJSONArray("outcomes").list().take(4).mapIndexed { i, o ->
        val label = when (val name = o.optString("name")) { "Yes" -> "Да"; "No" -> "Нет"; else -> name }
        Candidate(label, first, o, i)
    }
}

@Composable
internal fun HomeBody(overview: JSONObject?, overviewError: String?, retryOverview: () -> Unit, popular: List<JSONObject>,
    first: JSONObject?, hideSteps: () -> Unit, feature: JSONObject?, featureError: String?, retryFeature: () -> Unit,
    count: Int, index: Int, move: (Int) -> Unit, lines: Loaded<List<Line>>, traders: Boolean, selectTraders: (Boolean) -> Unit,
    rows: List<JSONObject>?, catalogError: String?, retryCatalog: () -> Unit, open: (String) -> Unit,
    buy: (JSONObject, JSONObject, Int) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = rowGap) {
        item {
            LazyRow(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { TextButton({ open("/traders") }) { Text("Популярные трейдеры") } }
                items(popular) { t ->
                    TextButton({ open("/traders/" + t.optString("wallet")) }) {
                        RemoteImage(t.optString("image"), 20.dp, 10.dp)
                        Spacer(Modifier.width(5.dp))
                        Text(Fmt.nameOf(t.optString("name"), t.optString("wallet")), color = Nb.text)
                        Spacer(Modifier.width(4.dp))
                        val pct = t.optDouble("pct_15d")
                        if (pct.isFinite()) Text(Fmt.signedPct(pct / 100), color = Nb.sign(pct))
                        else if (!t.isNull("pnl")) Text(Fmt.compact(t.optDouble("pnl")), color = Nb.green)
                    }
                }
            }
        }
        item {
            Eyebrow("Nebula / Polymarket")
            Text("Обзор рынков прогнозов", color = Nb.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Исследуйте рынки, цены исходов и сделки игроков. Ручные ставки и копирование работают с виртуальными средствами.", color = Nb.text2)
            TextButton({ open("/markets") }) { Text("Все рынки") }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(topics) { label ->
                    FilterChip(label == "Обзор", {
                        when (label) { "Обзор" -> Unit; "Все темы" -> open("/tags")
                            else -> open("/search?q=" + android.net.Uri.encode(label.lowercase())) }
                    }, { Text(label) })
                }
            }
        }
        item {
            when {
                overview == null && overviewError != null -> ErrorCard(overviewError, retryOverview)
                overview == null -> Placeholder(300)
                count == 0 -> Empty("Нет данных о событиях.")
                featureError != null && feature == null -> ErrorCard(featureError, retryFeature)
                feature == null -> Placeholder(300)
                else -> NbCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RemoteImage(feature.optString("image"), 48.dp)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(feature.optString("title"), Modifier.clickable { open("/event/" + feature.optString("slug")) },
                                color = Nb.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            if (!feature.isNull("volume")) Text(Fmt.compact(feature.optDouble("volume")) + " объём", color = Nb.muted)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ move(-1) }, enabled = count > 1) { Icon(Ic.Back, "Предыдущее событие") }
                        Text("${index + 1} из $count", color = Nb.muted)
                        IconButton({ move(1) }, enabled = count > 1) { Icon(Ic.Next, "Следующее событие") }
                    }
                    for (c in homeCandidates(feature)) {
                        Row(Modifier.fillMaxWidth().clickable { if (!c.contract.optBoolean("closed")) buy(feature, c.contract, c.index)
                            else open("/event/" + feature.optString("slug")) }.padding(vertical = 9.dp)) {
                            Text(c.label, Modifier.weight(1f), color = Nb.text)
                            Text(c.outcome.optDouble("price").takeIf { it.isFinite() }?.let(Fmt::chance) ?: "—", color = Nb.brand3)
                        }
                    }
                    feature.optString("rules").lineSequence().firstOrNull()?.takeIf { it.isNotBlank() }?.let {
                        Text("Разрешение", color = Nb.text2, fontWeight = FontWeight.SemiBold)
                        Text(it.take(260), color = Nb.muted, fontSize = 13.sp)
                    }
                    when {
                        lines.data != null -> Chart(lines.data.orEmpty())
                        lines.error != null -> ErrorCard(lines.error!!, lines::refresh)
                        else -> Placeholder(180)
                    }
                }
            }
        }
        if (first != null && steps.any { !first.optBoolean(it.key) }) item {
            NbCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Первые шаги", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Text("${steps.count { first.optBoolean(it.key) }} из ${steps.size}", color = Nb.muted)
                    TextButton(hideSteps) { Text("Скрыть") }
                }
                for (step in steps) Column(Modifier.fillMaxWidth().clickable { open(step.path) }.padding(vertical = 5.dp)) {
                    Text((if (first.optBoolean(step.key)) "✓ " else "") + step.title, color = Nb.text)
                    Text(step.detail, color = Nb.muted, fontSize = 12.sp)
                }
            }
        }
        item {
            val v = overview?.optJSONObject("volume")?.optJSONObject("data")
            NbCard {
                Text("Объём Polymarket за 24 ч", color = Nb.muted)
                val total = v?.optDouble("total24h") ?: Double.NaN
                Text(if (total.isFinite()) Fmt.compact(total) else "—", color = Nb.text, fontWeight = FontWeight.Bold)
                val prior = v?.optDouble("previous24h") ?: Double.NaN
                if (prior > 0 && total.isFinite()) Text(Fmt.signedPct(total / prior - 1), color = Nb.sign(total - prior))
            }
            SectionTitle("Исследовать рынки")
            TextButton({ open("/markets") }) { Text("Открыть каталог →") }
            SiteSegment(listOf("Рынки", "Трейдеры"), if (traders) 1 else 0) { selectTraders(it == 1) }
        }
        when {
            rows == null -> item { if (catalogError == null) Placeholder(150) else ErrorCard(catalogError, retryCatalog) }
            rows.isEmpty() -> item { Empty(if (traders) "Пока нет трейдеров." else "Активных рынков в этой категории нет.") }
            traders -> itemsIndexed(rows) { i, t -> TraderRow(t, i + 1, "pnl") { open("/traders/" + t.optString("wallet")) } }
            else -> items(rows) { e -> EventCard(e, { open("/event/" + e.optString("slug")) }, buy) }
        }
        if (traders) item { TextButton({ open("/traders") }) { Text("Весь рейтинг") } }
    }
}
