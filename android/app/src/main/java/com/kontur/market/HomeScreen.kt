package com.kontur.market

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject
import kotlin.math.abs

private val topics = listOf("Обзор", "Политика", "Экономика", "Крипто", "Спорт", "Технологии", "Все темы")
private class FirstStep(val key: String, val title: String, val detail: String, val path: String)
private val steps = listOf(
    FirstStep("bet", "Сделать первую ставку", "Откройте рынок и купите исход — деньги виртуальные", "/markets"),
    FirstStep("watch", "Добавить в избранное", "Звёздочка на рынке или у трейдера", "/traders"),
    FirstStep("copy", "Скопировать игрока", "Его новые сделки повторятся на вашем счёте", "/traders"),
    FirstStep("autopilot", "Включить автопилот", "Сам подберёт игроков и будет копировать их", "/autopilot")
)

@Composable
internal fun HomeScreen(
    api: Api, signedOut: () -> Unit, open: (String) -> Unit, traders: Boolean, selectTraders: (Boolean) -> Unit,
    guest: Boolean = false, onLogin: () -> Unit = {}, onSessionChanged: () -> Unit = {},
) {
    val prefs = LocalContext.current.getSharedPreferences("kontur", 0)
    val hideKey = "hidden-first-steps:" + api.base
    var hidden by remember(hideKey) { mutableStateOf(prefs.getBoolean(hideKey, false)) }
    var featuredRows by rememberMarketSource("home-featured-list", api.base) { mutableStateOf<List<JSONObject>?>(null) }
    val overview = rememberMarketLoad("home-volume", api.base, everySec = 60, onSignedOut = signedOut) {
        api.obj("/api/home").also { fresh ->
            if (featuredRows == null) featuredRows = fresh.optJSONObject("featured")?.optJSONArray("data").list()
        }
    }
    val first = rememberMarketLoad("home-first-steps", api.base, guest, hidden, everySec = 60, onSignedOut = signedOut) {
        if (guest || hidden) JSONObject() else api.obj("/api/first-steps")
    }
    val popular = rememberMarketLoad("home-popular", api.base, everySec = 120, onSignedOut = signedOut) { api.arr("/api/hot").list() }
    var marketRows by rememberMarketSource("home-market-order", api.base to traders) { mutableStateOf(emptyList<JSONObject>()) }
    val catalog = rememberMarketLoad("home-market-list", api.base, traders, everySec = 60, onSignedOut = signedOut) {
        if (traders) api.obj("/api/traders?size=10").optJSONArray("rows").list()
        else {
            val incoming = api.obj("/api/markets?order=oi&tag=&offset=0").optJSONArray("data").list()
            homeTeaser(incoming, marketRows).also { marketRows = it }
        }
    }
    val events = featuredRows.orEmpty()
    var slide by rememberSaveable { mutableIntStateOf(0) }
    val index = if (events.isEmpty()) 0 else Math.floorMod(slide, events.size)
    val slug = events.getOrNull(index)?.optString("slug").orEmpty()
    val feature = rememberMarketLoad("home-featured-event", api.base, slug, everySec = 60, onSignedOut = signedOut) {
        if (slug.isEmpty()) JSONObject() else api.obj("/api/event?slug=" + marketEncode(slug)).getJSONObject("data")
    }
    val candidates = homeCandidates(feature.data)
    val lines = rememberLoad(slug, candidates.map { it.outcome.optString("token") }, everySec = 120, onSignedOut = signedOut) {
        coroutineScope {
            candidates.map { candidate -> async {
                val token = candidate.outcome.optString("token")
                val values = try {
                    points(api.obj("/api/prices?token=" + marketEncode(token) + "&window=1m").optJSONArray("data"))
                } catch (error: CancellationException) { throw error }
                catch (_: Exception) { emptyList() }
                homePrices(values)
            } }.awaitAll()
        }
    }
    MarketCardHost(api, guest, signedOut) {
        HomeBody(overview, feature, lines.data, popular.data.orEmpty(), first.data?.takeUnless { hidden || guest },
            hideSteps = { hidden = true; prefs.edit().putBoolean(hideKey, true).apply() }, count = events.size,
            index = index, move = { slide += it }, traders = traders, selectTraders = selectTraders, catalog = catalog,
            api = api, guest = guest, open = open, login = onLogin, signedOut = signedOut,
            onChanged = { first.refresh(); onSessionChanged() })
    }
}

internal class Candidate(val label: String, val contract: JSONObject, val outcome: JSONObject, val index: Int,
    val image: String?, val volume: Double?, val change: Double?) {
    fun route(event: JSONObject) = marketRoute(event.optString("slug"), contract.optString("condition"), index)
}

internal fun homeCandidates(e: JSONObject?): List<Candidate> {
    val all = e?.optJSONArray("contracts").list()
    val binary = all.filter { it.optJSONArray("outcomes")?.length() == 2 }
    val open = binary.filter { !it.optBoolean("closed") }
    val list = open.ifEmpty { if (e?.optBoolean("closed") == true) binary else emptyList() }
    if (list.size > 1) return list.sortedByDescending(::yesPrice).take(4).map {
        Candidate(it.optString("label").ifBlank { it.optString("question") }, it, it.getJSONArray("outcomes").getJSONObject(0), 0,
            it.optString("image"), it.optDouble("volume").takeIf(Double::isFinite), it.optDouble("change24h").takeIf(Double::isFinite))
    }
    val first = open.firstOrNull() ?: all.firstOrNull() ?: return emptyList()
    val change = first.optDouble("change24h").takeIf(Double::isFinite)
    return first.optJSONArray("outcomes").list().take(4).mapIndexed { i, o ->
        Candidate(eventOutcome(o.optString("name")), first, o, i, e?.optString("image"), null,
            if (i == 0) change else change?.unaryMinus())
    }
}

internal fun homeTeaser(rows: List<JSONObject>, previous: List<JSONObject> = emptyList()): List<JSONObject> {
    val incoming = rows.take(8)
    if (previous.isEmpty()) return incoming
    val bySlug = incoming.associateBy { it.optString("slug") }
    return previous.map { bySlug[it.optString("slug")] ?: it }
}
internal fun homePrices(rows: List<Pair<Long, Double>>) = rows.filter { it.second.isFinite() }.associate { it }.toList().sortedBy { it.first }

internal fun homeRules(text: String): String = text.lineSequence().firstOrNull().orEmpty().take(260)
    .let { if (it.isNotEmpty() && text.length > 260) "$it…" else it }

internal fun homeStepCount(first: JSONObject) = steps.count { first.optBoolean(it.key) }

private val homeChartColors = listOf(Color(0xFF34CA5B), Color(0xFF157AFF), Color(0xFFE6CE1E), Color(0xFFF69124))

@Composable
internal fun HomeBody(
    overview: Loaded<JSONObject>, feature: Loaded<JSONObject>, history: List<List<Pair<Long, Double>>>?, hot: List<JSONObject>,
    first: JSONObject?, hideSteps: () -> Unit, count: Int, index: Int, move: (Int) -> Unit,
    traders: Boolean, selectTraders: (Boolean) -> Unit, catalog: Loaded<List<JSONObject>>, api: Api?, guest: Boolean,
    open: (String) -> Unit, login: () -> Unit, signedOut: () -> Unit, onChanged: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp).withPanelInset(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(key = "home-hot") { HomeHot(hot, open, api) }
        item(key = "home-intro") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Eyebrow("Nebula / Polymarket")
                Text("Обзор рынков прогнозов", color = Nb.text, fontSize = 27.sp, lineHeight = 31.sp,
                    letterSpacing = (-.6).sp, fontWeight = FontWeight.Bold)
                Text("Исследуйте рынки, цены исходов и сделки игроков. Ручные ставки и копирование работают с виртуальными средствами.",
                    color = Nb.text2, fontSize = 14.sp, lineHeight = 21.sp, letterSpacing = 0.sp)
                NbSheetButton("Все рынки", Modifier.fillMaxWidth(), primary = false) { open("/markets") }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(topics) { label ->
                        val selected = label == "Обзор"
                        Text(label, Modifier.clip(CircleShape).background(if (selected) Nb.brandSoft else Nb.bg2)
                            .border(1.dp, if (selected) Nb.brand.copy(alpha = .48f) else Nb.line, CircleShape)
                            .clickable(role = Role.Tab) {
                                when (label) {
                                    "Обзор" -> selectTraders(false)
                                    "Все темы" -> open("/tags")
                                    else -> open("/search?q=" + marketEncode(label.lowercase()))
                                }
                            }.padding(horizontal = 12.dp, vertical = 8.dp),
                            color = if (selected) Nb.text else Nb.text2, fontSize = 13.sp, letterSpacing = 0.sp)
                    }
                }
            }
        }
        item(key = "home-feature") {
            val event = feature.data
            when {
                overview.data == null && overview.error != null -> ErrorCard(overview.error!!, overview::refresh)
                overview.data == null -> Placeholder(310)
                count == 0 -> NbCard { Text("Нет данных о событиях.", color = Nb.muted, fontSize = 14.sp) }
                event == null && feature.error != null -> ErrorCard(feature.error!!, feature::refresh)
                event == null -> Placeholder(310)
                else -> HomeFeatured(event, homeCandidates(event), index, count, move, history, open)
            }
        }
        if (first != null && homeStepCount(first) < steps.size) item(key = "home-first-steps") { HomeFirstSteps(first, hideSteps, open) }
        item(key = "home-kpi") {
            val data = overview.data
            if (data == null) Placeholder(90) else HomeKpi(data.optJSONObject("volume")?.optJSONObject("data"))
        }
        item(key = "home-discover") {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Исследовать рынки", color = Nb.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
                    Text("Открыть каталог →", Modifier.clickable { open("/markets") }.padding(vertical = 6.dp), color = Nb.text2,
                        fontSize = 12.sp, letterSpacing = 0.sp)
                }
                SiteSegment(listOf("Рынки", "Трейдеры"), if (traders) 1 else 0) { selectTraders(it == 1) }
            }
        }
        val rows = catalog.data
        when {
            rows == null -> item(key = "home-list-state") {
                val failure = catalog.error
                if (failure == null) Placeholder(145)
                else if (traders) HomeTraderError(failure)
                else ErrorCard(failure, catalog::refresh)
            }
            rows.isEmpty() -> item(key = "home-list-empty") {
                Text(if (traders) "По этим условиям трейдеров нет." else "Активных рынков в этой категории нет.",
                    Modifier.padding(10.dp), color = Nb.muted, fontSize = 14.sp)
            }
            traders -> {
                val largest = rows.maxOf { abs(it.optDouble("pnl", 0.0)) }.coerceAtLeast(1.0)
                itemsIndexed(rows, key = { i, row -> "home-trader:" + row.optString("wallet", i.toString()) }) { i, row ->
                    Column(Modifier.padding(vertical = if (SettingsDensity.enabled) 0.dp else 2.dp)) {
                        TraderRow(row, i + 1, "pnl", topProfit = largest) { open("/traders/" + marketEncode(row.optString("wallet"))) }
                    }
                }
                item(key = "home-trader-foot") {
                    Text("Прибыль и объём — за всё время, по рейтингу Polymarket; ROI и победы — по ставкам, решённым за всё время.",
                        color = Nb.muted, fontSize = 12.sp)
                }
            }
            else -> itemsIndexed(rows, key = { i, row -> "home-market:" + row.optString("slug", i.toString()) }) { _, event ->
                MarketCard(event, api, guest, open, login, signedOut, onChanged)
            }
        }
        if (traders) item(key = "home-ranking") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                NbSheetButton("Весь рейтинг", primary = false) { open("/traders") }
            }
        }
    }
}

@Composable
internal fun SiteHotStrip(api: Api, open: (String) -> Unit) {
    val ranking = rememberLoad(api, everySec = 120, onSignedOut = {}) { api.arr("/api/hot").list() }
    HomeHot(ranking.data.orEmpty(), open, api)
}

@Composable
private fun HomeHot(hot: List<JSONObject>, open: (String) -> Unit, api: Api?) {
    val pins = rememberSiteMarketPins(api)
    LazyRow(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(pins, key = { "pin:" + it.slug }) { SitePinChip(it, open) }
        item { Text("Популярные трейдеры ›", Modifier.clickable { open("/traders") }.padding(vertical = 6.dp),
            color = Nb.text2, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold) }
        if (hot.isEmpty()) item { Text("Рейтинг загружается…", color = Nb.muted, fontSize = 12.sp) }
        itemsIndexed(hot) { i, t ->
            val wallet = t.optString("wallet")
            Row(Modifier.traderLinkPreview(wallet).clickable { open("/traders/" + marketEncode(wallet)) }.padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("#${t.optInt("hot_rank", i + 1)}", color = Nb.muted, fontSize = 11.sp)
                RemoteImage(t.optString("image"), 18.dp, 9.dp)
                Text(Fmt.nameOf(t.optString("name"), wallet), color = Nb.text, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                val pct = t.optDouble("pct_15d")
                if (pct.isFinite()) HomeDelta(pct, 1)
                else Text(t.optDouble("pnl").takeIf(Double::isFinite)?.let(::eventCompact) ?: "—", color = Nb.green, fontSize = 12.sp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeFeatured(
    event: JSONObject, candidates: List<Candidate>, index: Int, count: Int, move: (Int) -> Unit,
    history: List<List<Pair<Long, Double>>>?, open: (String) -> Unit,
) {
    val slug = event.optString("slug")
    val image = event.optString("image")
    NbCard {
        Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IconButton({ move(-1) }, Modifier.size(36.dp)) { Icon(Ic.Back, "Предыдущее событие", Modifier.size(15.dp), Nb.text2) }
            Text("${index + 1} из $count", color = Nb.muted, fontSize = 12.sp, letterSpacing = 0.sp)
            IconButton({ move(1) }, Modifier.size(36.dp)) { Icon(Ic.Next, "Следующее событие", Modifier.size(15.dp), Nb.text2) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            RemoteImage(image, 48.dp, 10.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                val tags = event.optJSONArray("tags").list().take(3)
                if (tags.isNotEmpty()) OneRowChips(tags.size, { i ->
                    val tag = tags[i]
                    Text(tag.optString("label"), Modifier.clip(CircleShape).background(Nb.brandSoft)
                        .clickable { open("/tags/" + marketEncode(tag.optString("slug"))) }.padding(horizontal = 8.dp, vertical = 4.dp),
                        color = Nb.text2, fontSize = 11.sp, letterSpacing = 0.sp, maxLines = 1, softWrap = false)
                }) { hidden ->
                    Text("+$hidden", Modifier.clip(CircleShape).background(Nb.bg2).padding(horizontal = 8.dp, vertical = 4.dp),
                        color = Nb.muted, fontSize = 11.sp, letterSpacing = 0.sp, maxLines = 1, softWrap = false)
                }
                val route = marketRoute(slug)
                Text(event.optString("title"), Modifier.eventLinkPreview(route).clickable { open(route) }, color = Nb.text,
                    fontSize = 19.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.4).sp)
                Text((event.optDouble("volume").takeIf(Double::isFinite)?.let(::eventDollars) ?: "—") + " объём",
                    Modifier.peekAmount(), color = Nb.muted, fontSize = 11.sp, letterSpacing = 0.sp)
            }
        }
        Gap(17)
        candidates.forEachIndexed { i, candidate ->
            val route = candidate.route(event)
            Row(Modifier.fillMaxWidth().eventLinkPreview(route).clickable(role = Role.Button) { open(route) }.padding(vertical = 9.dp, horizontal = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!candidate.image.isNullOrBlank() && candidate.image != image) RemoteImage(candidate.image, 36.dp, 8.dp)
                else Box(Modifier.size(9.dp).clip(CircleShape).background(homeChartColors[i]))
                Column(Modifier.weight(1f)) {
                    SiteEllipsisText(candidate.label, color = Nb.text, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, letterSpacing = 0.sp)
                    candidate.volume?.let { Text(eventDollars(it) + " объём", Modifier.peekAmount(), color = Nb.muted, fontSize = 11.5.sp) }
                }
                candidate.change?.let { HomeDelta(it * 100, 0) }
                Text(eventPercent(marketPrice(candidate.outcome)), color = Nb.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
        }
        homeRules(event.optString("rules")).takeIf(String::isNotEmpty)?.let { rule ->
            Gap(14)
            val shape = RoundedCornerShape(12.dp)
            Column(Modifier.fillMaxWidth().clip(shape).background(Color(0x091C1726)).border(1.dp, Nb.line, shape).padding(11.dp)) {
                Text("Разрешение:", color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                Text(rule, color = Nb.text2, fontSize = 12.5.sp, lineHeight = 18.sp, letterSpacing = 0.sp)
            }
        }
        Gap(13)
        Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
        Gap(13)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            candidates.forEachIndexed { i, candidate ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(homeChartColors[i]))
                    Text(candidate.label, color = Nb.muted, fontSize = 11.5.sp, letterSpacing = 0.sp)
                    Text(eventPercent(marketPrice(candidate.outcome)), color = Nb.text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Gap(6)
        HomeFeatureChart(candidates.map { it.label }, homeChartColors, history)
    }
}

@Composable
private fun HomeFirstSteps(first: JSONObject, hide: () -> Unit, open: (String) -> Unit) {
    val done = homeStepCount(first)
    NbCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Первые шаги", Modifier.weight(1f), color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("$done из ${steps.size}", color = Nb.muted, fontSize = 12.sp)
            Box(Modifier.size(44.dp, 34.dp).clickable(role = Role.Button, onClick = hide)
                .semantics { contentDescription = "Скрыть первые шаги" }, contentAlignment = Alignment.Center) {
                Text("×", color = Nb.muted, fontSize = 20.sp)
            }
        }
        val ratio = done.toFloat() / steps.size
        Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Nb.line)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(done.toFloat(), 0f..steps.size.toFloat(), steps.size - 1) }) {
            if (ratio > 0) Box(Modifier.fillMaxWidth(ratio).fillMaxHeight().background(Nb.grad))
        }
        Gap(7)
        steps.forEach { step ->
            val complete = first.optBoolean(step.key)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { open(step.path) }
                .padding(horizontal = 8.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(21.dp).clip(CircleShape).background(if (complete) Nb.green else Nb.bg)
                    .border(1.dp, if (complete) Nb.green else Nb.line, CircleShape), contentAlignment = Alignment.Center) {
                    if (complete) Icon(Ic.Check, "сделано", Modifier.size(13.dp), Nb.bg)
                }
                Column(Modifier.weight(1f)) {
                    Text(step.title, color = if (complete) Nb.muted else Nb.text, fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold, textDecoration = if (complete) TextDecoration.LineThrough else null)
                    Text(step.detail, color = Nb.muted, fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
                }
                if (!complete) Icon(Ic.Next, null, Modifier.size(14.dp), Nb.muted)
            }
        }
    }
}

@Composable
private fun HomeKpi(data: JSONObject?) {
    val total = data?.optDouble("total24h")?.takeIf(Double::isFinite)
    val prior = data?.optDouble("previous24h")?.takeIf { it.isFinite() && it != 0.0 }
    val samples = points(data?.optJSONArray("chart")).map { it.second }.filter(Double::isFinite)
    NbCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.Trend, null, Modifier.size(16.dp), Nb.brand)
                    Text(total?.let(::eventDollars) ?: "—", Modifier.peekAmount(), color = Nb.text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Объём Polymarket за 24 ч", color = Nb.muted, fontSize = 12.sp)
                    if (total != null && prior != null) HomeDelta((total / prior - 1) * 100, 1)
                }
            }
            if (samples.size >= 2) Canvas(Modifier.size(100.dp, 36.dp)) {
                val min = samples.min()
                val span = (samples.max() - min).takeUnless { it == 0.0 } ?: 1.0
                val pad = 3.dp.toPx()
                val path = Path()
                samples.forEachIndexed { i, value ->
                    val x = size.width * i / (samples.size - 1)
                    val y = size.height - pad - ((value - min) / span).toFloat() * (size.height - pad * 2)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, if (samples.last() >= samples.first()) Nb.green else Nb.red,
                    style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
private fun HomeDelta(value: Double, digits: Int) {
    val format = java.text.NumberFormat.getNumberInstance(java.util.Locale.forLanguageTag("ru-RU"))
        .apply { maximumFractionDigits = digits }
    val text = (if (value >= 0) "▲ " else "▼ ") + format.format(abs(value)) + "%"
    Text(text, color = if (value >= 0) Nb.green else Nb.red, fontSize = 12.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun HomeTraderError(message: String) {
    NbCard {
        Text("Не удалось загрузить данные", color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(message, color = Nb.text2, fontSize = 13.sp)
    }
}


/**
 * 2.6.3: chips in a single row, like the site: as many as fit, then «+N» for the rest (they wrapped into three rows
 * on a narrow screen and pushed the title down).
 */
@Composable
internal fun OneRowChips(count: Int, chip: @Composable (Int) -> Unit, more: @Composable (Int) -> Unit) {
    androidx.compose.ui.layout.Layout(content = {
        repeat(count) { chip(it) }
        (1..count).forEach { more(it) }
    }) { measurables, constraints ->
        val gap = 5.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val chips = measurables.take(count).map { it.measure(loose) }
        val mores = measurables.drop(count).map { it.measure(loose) }
        fun width(n: Int, hidden: Int): Int = chips.take(n).sumOf { it.width } + gap * (n - 1).coerceAtLeast(0) +
            if (hidden > 0) gap * (if (n > 0) 1 else 0) + mores[hidden - 1].width else 0
        var shown = count
        while (shown > 0 && width(shown, count - shown) > constraints.maxWidth) shown--
        val hidden = count - shown
        val placed = chips.take(shown) + listOfNotNull(mores.getOrNull(hidden - 1))
        val height = placed.maxOfOrNull { it.height } ?: 0
        layout(width(shown, hidden).coerceAtMost(constraints.maxWidth), height) {
            var x = 0
            placed.forEach { it.placeRelative(x, (height - it.height) / 2); x += it.width + gap }
        }
    }
}
