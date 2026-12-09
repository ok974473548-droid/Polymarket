package com.kontur.market

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import org.json.JSONArray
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

/** 3.12 (Г8): the topic chips open Polymarket's own tag pages, not a word search. */
internal val homeTopics = listOf("Политика" to "politics", "Экономика" to "economy", "Крипто" to "crypto",
    "Спорт" to "sports", "Технологии" to "tech", "Все темы" to "")

internal fun homeTopicRoute(label: String, slug: String): String =
    if (slug.isEmpty()) "/tags" else "/tags/$slug?l=" + java.net.URLEncoder.encode(label, "UTF-8")

/** 3.12 (Г3): what needs attention on the home page — the autopilot's pause first, then players who left. */
internal class HomeAlert(val key: String, val text: String, val action: String, val route: String)

internal fun homeAlerts(accounts: JSONObject?, pilot: JSONObject?): List<HomeAlert> {
    val alerts = mutableListOf<HomeAlert>()
    val pilotId = accounts?.optInt("autopilot_account_id", 0) ?: 0
    if (pilotId != 0 && accounts?.optJSONArray("accounts").list().any { it.optInt("id") == pilotId && it.optBoolean("paused") })
        alerts += HomeAlert("pause", "Автопилот на паузе — новые копии не покупаются", "Открыть", "/autopilot")
    pilot?.optJSONArray("attention").list().filter { it.optString("kind") == "leader_out" }.forEach { row ->
        alerts += HomeAlert("out:" + row.optString("wallet") + row.optString("event_slug"),
            Fmt.nameOf(row.optString("player"), row.optString("wallet")) + " вышел из «" + row.optString("title") + "»",
            "Смотреть", marketRoute(row.optString("event_slug")))
    }
    return alerts
}

/** 3.12 (Г11): today's change with its share of the money at the start of the day. */
internal fun homeDayText(total: Double, today: Double): String {
    val start = total - today
    val pct = if (start > 0.005) today / start * 100 else null
    val format = java.text.NumberFormat.getNumberInstance(java.util.Locale.forLanguageTag("ru-RU")).apply { maximumFractionDigits = 1 }
    return (if (today >= 0) "▲ " else "▼ ") + Fmt.usd(abs(today)) +
        (pct?.let { " · " + format.format(abs(it)) + "%" } ?: "") + " сегодня"
}

/** 3.12 (Г2): the autopilot's own reply — null while it loads, [HOME_NO_PILOT] when the person has no autopilot. */
internal const val HOME_NO_PILOT = "no_pilot"

/** 3.12 (Г5): which live events change the money on the home page. */
internal fun homeLiveRefresh(kind: String): Boolean = kind in setOf("account", "copy", "fill", "autopilot")

/** 3.12 (Г1): the index of the traders' shelf, for a /?show=traders link. */
internal fun homeTradersIndex(guest: Boolean, alerts: Boolean, steps: Boolean, watched: Boolean): Int =
    4 + (if (guest) 0 else 1) + (if (alerts) 1 else 0) + (if (steps) 1 else 0) + (if (watched) 1 else 0)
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
    guest: Boolean = false, onLogin: () -> Unit = {}, onSessionChanged: () -> Unit = {}, scrollToTopSignal: Int = 0,
) {
    val board = LocalUndo.current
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
    // 3.12 (Г1): the shelf always holds markets; a /?show=traders link scrolls to the traders' shelf instead
    var marketRows by rememberMarketSource("home-market-order", api.base) { mutableStateOf(emptyList<JSONObject>()) }
    // 3.16: the top of the catalog from the shared store (on the phone's disk too); the shelf keeps its order
    val catalog = rememberRepo(api, { it.marketsTop }, everySec = 60, onSignedOut = signedOut) { homeTeaser(it, marketRows) }
    LaunchedEffect(catalog.data) { catalog.data?.let { marketRows = it } }
    // 3.12 (Г10): starred markets as a shelf
    val watchCache = remember(api) { mutableMapOf<Pair<String, String>, JSONObject>() }
    val watched = rememberMarketLoad("home-watched", api.base, guest, everySec = 120, onSignedOut = signedOut) {
        if (guest) emptyList() else {
            val keys = (api.get("/api/watchlist") as? JSONArray).list().filter { it.optString("kind") == "event" }
                .map { it.optString("key") }.take(6)
            val details = watchDetails("event", keys, watchCache, api::get)
            keys.mapNotNull { details[it] }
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
    // Next (Г1): the money first — all accounts in one snapshot, and the autopilot's week and «needs attention»
    // 3.16: the same stores as the portfolio, the header and the autopilot — one read, one copy, kept on the phone
    val accounts = rememberRepo(api, { it.accounts }, everySec = 60, onSignedOut = signedOut, enabled = !guest) { it.raw }
    val pilot = rememberRepo(api, { it.autopilotSummary }, everySec = 120, onSignedOut = signedOut, enabled = !guest) { it }
    // 3.12 (Г5): money, the tiles and «needs attention» follow the live channel instead of waiting a minute
    val feed = LocalSiteLiveFeed.current
    LaunchedEffect(feed, guest) {
        if (feed == null || guest) return@LaunchedEffect
        var last = 0L
        feed.events.collect { event ->
            val now = android.os.SystemClock.elapsedRealtime()
            if (homeLiveRefresh(event.kind) && now - last > 2000) {
                last = now
                accounts.refresh(); pilot.refresh()
            }
        }
    }
    val list = rememberLazyListState()
    val still = calmMotion
    // 3.12 (Г6): «Главная» pressed again in the dock goes back to the top
    var handledTop by rememberSaveable { mutableIntStateOf(scrollToTopSignal) }
    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal == handledTop) return@LaunchedEffect
        handledTop = scrollToTopSignal
        if (still) list.scrollToItem(0) else list.animateScrollToItem(0)
    }
    val refreshAll = {
        overview.refresh(); feature.refresh(); popular.refresh(); catalog.refresh(); watched.refresh()
        accounts.refresh(); pilot.refresh(); first.refresh(); lines.refresh()
    }
    val refreshing = overview.busy || accounts.busy || catalog.busy || popular.busy
    MarketCardHost(api, guest, signedOut) {
        SitePullBox(refreshing, refreshAll) {
            HomeBody(overview, feature, lines.data, popular.data.orEmpty(), first.data?.takeUnless { hidden || guest },
                hideSteps = {
                    // 3.12 (Г9): hidden at once, remembered when «Вернуть» lapses
                    hidden = true
                    board.offerOrCommit("Первые шаги скрыты", { hidden = false }) { prefs.edit().putBoolean(hideKey, true).apply() }
                }, count = events.size,
                index = index, move = { slide += it }, traders = traders, selectTraders = selectTraders, catalog = catalog,
                api = api, guest = guest, open = open, login = onLogin, signedOut = signedOut,
                onChanged = { first.refresh(); onSessionChanged() }, accounts = accounts.data, pilot = pilot.data,
                list = list, watched = watched.data.orEmpty())
        }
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
    accounts: JSONObject? = null, pilot: JSONObject? = null, list: LazyListState = rememberLazyListState(),
    watched: List<JSONObject> = emptyList(),
) {
    val alerts = homeAlerts(accounts, pilot)
    val showSteps = first != null && homeStepCount(first) < steps.size
    // 3.12 (Г1): /?show=traders scrolls once to the traders' shelf, then the flag is cleared
    LaunchedEffect(traders, hot.isNotEmpty()) {
        if (!traders || hot.isEmpty()) return@LaunchedEffect
        list.animateScrollToItem(homeTradersIndex(guest, alerts.isNotEmpty(), showSteps, watched.isNotEmpty()))
        selectTraders(false)
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(14.dp).withPanelInset(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "home-title") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Главная", color = Nb.text, fontFamily = Display, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.5).sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(homeTopics) { (label, slug) -> HomeChip(label) { open(homeTopicRoute(label, slug)) } }
                }
            }
        }
        if (overview.data != null && overview.error != null) item(key = "home-stale") { StaleNote(overview) }
        item(key = "home-money") { HomeMoney(accounts, guest, open, login) }
        if (!guest) item(key = "home-tiles") { HomeTiles(accounts, pilot, open) }
        if (alerts.isNotEmpty()) item(key = "home-attention") { HomeAttention(alerts, open) }
        if (showSteps && first != null) item(key = "home-first-steps") { HomeFirstSteps(first, hideSteps, open) }
        item(key = "home-feature") {
            val event = feature.data
            when {
                overview.data == null && overview.error != null -> ErrorCard(overview.error!!, overview::refresh)
                overview.data == null -> Placeholder(380)
                count == 0 -> NbCard { Text("Нет данных о событиях.", color = Nb.muted, fontSize = 14.sp) }
                event == null && feature.error != null -> ErrorCard(feature.error!!, feature::refresh)
                event == null -> Placeholder(380)
                else -> HomeFeatured(event, homeCandidates(event), index, count, move, history, open, api)
            }
        }
        if (watched.isNotEmpty()) item(key = "home-watched") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HomeShelfTitle("Избранное", "все →") { open("/watchlist?tab=markets") }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 6.dp)) {
                    items(watched, key = { "watch:" + it.optString("slug") }) { event -> HomeMarketTile(event, open) }
                }
            }
        }
        item(key = "home-more-markets") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HomeShelfTitle("Ещё рынки", "все →") { open("/markets") }
                val rows = catalog.data
                when {
                    rows == null && catalog.error != null -> ErrorCard(catalog.error!!, catalog::refresh)
                    rows == null -> Placeholder(170)
                    rows.isEmpty() -> Text("Активных рынков сейчас нет.", color = Nb.muted, fontSize = 14.sp)
                    else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 6.dp)) {
                        items(rows, key = { "shelf:" + it.optString("slug") }) { event -> HomeMarketTile(event, open) }
                    }
                }
            }
        }
        if (hot.isNotEmpty()) item(key = "home-best") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HomeShelfTitle("Лучшие трейдеры", "рейтинг →") { open("/traders") }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 6.dp)) {
                    itemsIndexed(hot, key = { i, t -> "best:" + t.optString("wallet", i.toString()) }) { i, t -> HomeTraderTile(t, i, open) }
                }
            }
        }
        item(key = "home-kpi") {
            val data = overview.data
            if (data == null) Placeholder(90) else HomeKpi(data.optJSONObject("volume")?.optJSONObject("data"))
        }
    }
}

@Composable
private fun HomeChip(label: String, action: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Text(label, Modifier.nbTile(shape, edge = 2.dp).clickable(role = Role.Button, onClick = action).padding(horizontal = 13.dp, vertical = 9.dp),
        color = Nb.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
}

@Composable
private fun HomeShelfTitle(title: String, link: String, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Nb.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
        Text(link, Modifier.clickable(role = Role.Button, onClick = action).padding(vertical = 8.dp, horizontal = 4.dp),
            color = Nb.brandText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Г1: the sum of all accounts on a dark hero tile, today's change, and each account as a small chip. */
@Composable
private fun HomeMoney(accounts: JSONObject?, guest: Boolean, open: (String) -> Unit, login: () -> Unit) {
    NbCard(hero = true, contentPadding = PaddingValues(16.dp)) {
        if (guest) {
            Text("Виртуальные деньги", color = Nb.heroMuted, fontSize = 13.sp)
            Text("Торгуйте без риска", color = Nb.heroText, fontFamily = Display, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Gap(4)
            Text("Ставки, копирование игроков и автопилот — по живым ценам Polymarket.", color = Nb.heroMuted, fontSize = 13.sp, lineHeight = 18.sp)
            Gap(12)
            NbKey("Войти", Modifier.fillMaxWidth(), onClick = login)
            return@NbCard
        }
        val rows = accounts?.let(::siteAccountRows)
        val list = accounts?.optJSONArray("accounts").list()
        val total = rows?.sumOf { it.total }
        val today = list.sumOf { it.optDouble("day_change", 0.0).takeIf(Double::isFinite) ?: 0.0 }
        Text("Всего на счетах", color = Nb.heroMuted, fontSize = 13.sp)
        // 3.13: the day's pill sits under the sum, so the sum is never cut to «$979,…»
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(total?.let(Fmt::usd) ?: "—", Modifier.peekAmount()
                .clickable(role = Role.Button, onClickLabel = "Открыть портфель") { open("/portfolio") }, color = Nb.heroText, fontFamily = Display,
                fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.8).sp, maxLines = 1, softWrap = false,
                overflow = TextOverflow.Ellipsis)
            if (total != null) HomeHeroPill(homeDayText(total, today), today >= -0.004)
        }
        if (!rows.isNullOrEmpty()) {
            Gap(12)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(rows) { row ->
                    val shape = RoundedCornerShape(12.dp)
                    Column(Modifier.clip(shape).background(Color(0x14FFFFFF)).border(1.dp, Color(0x1FFFFFFF), shape)
                        .clickable(role = Role.Button) { open(row.path) }.padding(horizontal = 11.dp, vertical = 7.dp)) {
                        Text(row.label, color = Nb.heroMuted, fontSize = 11.5.sp, maxLines = 1)
                        Text(Fmt.usd(row.total), Modifier.peekAmount(), color = Nb.heroText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeroPill(text: String, up: Boolean) {
    val color = if (up) Nb.heroGreen else Nb.heroRed
    Text(text, Modifier.clip(CircleShape).background(color.copy(alpha = .16f)).padding(horizontal = 9.dp, vertical = 3.dp).peekAmount(),
        color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
}

/** Г1: two tiles — the autopilot's week and the money in play. */
@Composable
private fun HomeTiles(accounts: JSONObject?, pilot: JSONObject?, open: (String) -> Unit) {
    val list = accounts?.optJSONArray("accounts").list()
    val inPlay = list.sumOf { it.optDouble("positions", 0.0) }
    val unrealized = list.sumOf { it.optDouble("unrealized", 0.0) }
    val week = pilot?.optJSONObject("periods")?.optJSONObject("7d")?.optDouble("total")?.takeIf(Double::isFinite)
    val none = pilot?.optBoolean(HOME_NO_PILOT) == true
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NbCard(Modifier.weight(1f).fillMaxHeight(), onClick = { open("/autopilot") }, contentPadding = PaddingValues(13.dp)) {
            Text("Автопилот", color = Nb.muted, fontSize = 12.5.sp)
            Text(if (none) "выключен" else week?.let(Fmt::signedUsd) ?: "—", Modifier.peekAmount(),
                color = if (week == null) Nb.text else Nb.sign(week), fontFamily = Display,
                fontSize = if (none) 16.sp else 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            Text(when { none -> "подберёт игроков сам"; pilot == null -> " "; else -> "за неделю" }, color = Nb.muted, fontSize = 12.sp)
        }
        NbCard(Modifier.weight(1f).fillMaxHeight(), onClick = { open("/portfolio") }, contentPadding = PaddingValues(13.dp)) {
            Text("В ставках", color = Nb.muted, fontSize = 12.5.sp)
            Text(if (accounts == null) "—" else Fmt.usd(inPlay), Modifier.peekAmount(), color = Nb.text, fontFamily = Display,
                fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            Text(if (accounts == null) " " else Fmt.signedUsd(unrealized) + " к цене входа", Modifier.peekAmount(),
                color = if (accounts == null) Nb.muted else Nb.sign(unrealized), fontSize = 12.sp, maxLines = 1)
        }
    }
}

/** Г1 / 3.12 (Г3): «needs attention» — the autopilot stopped buying, or a player left a market our copy still holds. */
@Composable
private fun HomeAttention(rows: List<HomeAlert>, open: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().nbWell(RoundedCornerShape(16.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Требует внимания", color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        rows.forEach { row ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(row.text, Modifier.weight(1f), color = Nb.text2, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                NbKey(row.action, tone = Nb.card, ink = Nb.text, small = true) { open(row.route) }
            }
        }
    }
}

/** Г2 / Р3: one market in a shelf — question, chance, Yes / No keys; the first of a shelf is wider. */
@Composable
internal fun HomeMarketTile(event: JSONObject, open: (String) -> Unit, wide: Boolean = false, modifier: Modifier? = null) {
    val slug = event.optString("slug")
    // 3.14 (Р2): for an event with several questions, the leader — named — rather than the first question's price
    val outcomes = remember(event) { tileOutcomes(event, 1) }
    val leader = outcomes.leaders.firstOrNull()
    val contract = leader?.contract
    val price = leader?.price
    val quick = LocalQuickTicket.current
    fun buy(side: Int) {
        val c = contract ?: return open(marketRoute(slug))
        val token = c.optJSONArray("outcomes")?.optJSONObject(side)?.optString("token").orEmpty()
        if (quick != null && token.isNotBlank()) quick(TicketFor(event, c, side)) else open(marketRoute(slug, c.optString("condition"), side))
    }
    val change = contract?.optDouble("change24h")?.takeIf { it.isFinite() && kotlin.math.abs(it) >= .005 }
    val peek = LocalPeek.current
    val hero = LocalMarketHero.current?.journey
    NbCard(modifier ?: Modifier.width(if (wide) 236.dp else 188.dp), onClick = {
        // the event page starts from this tile's title and picture while it loads (shared thumbnail)
        hero?.prepare(MarketHeroPreview(slug, event.optString("title"), event.optString("image")))
        open(marketRoute(slug))
    }, contentPadding = PaddingValues(12.dp),
        onLongClick = peek?.let { { it(marketRoute(slug)) } }, longClickLabel = "Коротко о рынке") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.marketHero(slug)) { RemoteImage(event.optString("image"), 28.dp, 8.dp, label = event.optString("title")) }
            Text(event.optDouble("volume").takeIf(Double::isFinite)?.let(::eventCompact)?.plus(" объём") ?: "", color = Nb.muted, fontSize = 11.5.sp, maxLines = 1)
        }
        Gap(8)
        Text(event.optString("title"), Modifier.heightIn(min = 38.dp), color = Nb.text, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Gap(6)
        if (!outcomes.single && leader != null) Text(leader.name, color = Nb.text2, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(eventPercent(price), color = Nb.text, fontFamily = Display, fontSize = if (wide) 28.sp else 22.sp, fontWeight = FontWeight.Bold)
            change?.let { HomeDelta(it * 100, 0) }
        }
        Gap(8)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NbKey("Да " + marketCents(price), Modifier.weight(1f), tone = Nb.green, small = true) { buy(0) }
            NbKey("Нет " + marketCents(price?.let { 1 - it }), Modifier.weight(1f), tone = Nb.red, small = true) { buy(1) }
        }
    }
}

/** Г2: a trader of the hot list as a small passport. */
@Composable
private fun HomeTraderTile(t: JSONObject, i: Int, open: (String) -> Unit) {
    val wallet = t.optString("wallet")
    NbCard(Modifier.width(140.dp).traderLinkPreview(wallet), onClick = { open("/traders/" + marketEncode(wallet)) }, contentPadding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RemoteImage(t.optString("image"), 34.dp, 11.dp)
            val rank = t.optInt("hot_rank", i + 1)
            if (rank in 1..3) RankBadge(rank, 24.dp, medalColors[rank - 1])
            else Text("#$rank", color = Nb.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Gap(8)
        Text(Fmt.nameOf(t.optString("name"), wallet), color = Nb.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        val pct = t.optDouble("pct_15d")
        if (pct.isFinite()) HomeDelta(pct, 1)
        else Text(t.optDouble("pnl").takeIf(Double::isFinite)?.let(::eventCompact) ?: "—", color = Nb.green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text("за 15 дней", color = Nb.muted, fontSize = 11.sp)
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
    history: List<List<Pair<Long, Double>>>?, open: (String) -> Unit, api: Api? = null,
) {
    val slug = event.optString("slug")
    val image = event.optString("image")
    // Ж1: a tap on the card turns it over to why it is here; a hold opens the short sheet, like the shelf tiles
    var flipped by rememberSaveable(slug) { mutableStateOf(false) }
    val peek = LocalPeek.current
    val swipe = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.toPx() }
    val feel = rememberFeel()
    // 3.22 (Palette): the label and a soft light behind the picture take the cover's colour
    val tint = rememberCoverTint(image)
    val tintSpec = if (calmMotion) snap<Color>() else tween<Color>(420)
    val pillGround by animateColorAsState(tint?.soft ?: Nb.brandSoft, tintSpec, label = "pill ground")
    val pillInk by animateColorAsState(tint?.ink ?: Nb.brandText, tintSpec, label = "pill ink")
    // 3.12 (Г7): a swipe across the card changes the event; the chart's own drag (its cursor) is not a swipe
    Box(Modifier.pointerInput(count) {
        if (count < 2) return@pointerInput
        var travel = 0f
        detectHorizontalDragGestures(onDragStart = { travel = 0f }, onDragEnd = {
            if (abs(travel) > swipe) { feel(Feel.Tick); move(if (travel < 0) 1 else -1) }
        }) { change, dx -> change.consume(); travel += dx }
    }) {
    FlipCard(flipped, { flipped = it }, front = { toggle ->
    NbCard(contentPadding = PaddingValues(14.dp), onClick = toggle,
        onLongClick = peek?.let { { it(marketRoute(slug)) } }, longClickLabel = "Коротко о рынке") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            val tag = event.optJSONArray("tags").list().firstOrNull()?.optString("label")
            Text("Рынок дня" + (tag?.takeIf(String::isNotBlank)?.let { " · $it" } ?: ""),
                Modifier.weight(1f, fill = false).clip(CircleShape).background(pillGround).padding(horizontal = 10.dp, vertical = 4.dp),
                color = pillInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton({ move(-1) }, Modifier.size(36.dp)) { Icon(Ic.Back, "Предыдущее событие", Modifier.size(15.dp), Nb.text2) }
            Text("${index + 1} из $count", color = Nb.muted, fontSize = 12.sp, letterSpacing = 0.sp)
            IconButton({ move(1) }, Modifier.size(36.dp)) { Icon(Ic.Next, "Следующее событие", Modifier.size(15.dp), Nb.text2) }
        }
        Gap(6)
        Row(Modifier.coverGlow(tint, 22.dp, 22.dp, 96.dp, strength = .26f), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            RemoteImage(image, 44.dp, 12.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val route = marketRoute(slug)
                Text(event.optString("title"), Modifier.eventLinkPreview(route).clickable { open(route) }, color = Nb.text,
                    fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.3).sp)
                Text((event.optDouble("volume").takeIf(Double::isFinite)?.let(::eventDollars) ?: "—") + " объём",
                    Modifier.peekAmount(), color = Nb.muted, fontSize = 11.5.sp, letterSpacing = 0.sp)
            }
        }
        val top = candidates.firstOrNull()
        if (top != null) {
            Gap(12)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(eventPercent(marketPrice(top.outcome)), color = Nb.text, fontFamily = Display, fontSize = 38.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
                Column(Modifier.weight(1f).padding(bottom = 5.dp)) {
                    SiteEllipsisText(top.label, color = Nb.text2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, letterSpacing = 0.sp)
                    top.change?.let { HomeDelta(it * 100, 0) }
                }
            }
        }
        Gap(6)
        HomeFeatureChart(candidates.map { it.label }, homeChartColors, history)
        if (top != null) {
            Gap(10)
            val condition = top.contract.optString("condition")
            val yes = top.contract.let(::yesPrice)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NbKey("Да " + marketCents(yes), Modifier.weight(1f), tone = Nb.green) { open(marketRoute(slug, condition, 0)) }
                NbKey("Нет " + marketCents(1 - yes), Modifier.weight(1f), tone = Nb.red) { open(marketRoute(slug, condition, 1)) }
            }
        }
        if (candidates.size > 1) {
            Gap(12)
            candidates.forEachIndexed { i, candidate ->
                val route = candidate.route(event)
                Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
                Row(Modifier.fillMaxWidth().eventLinkPreview(route).clickable(role = Role.Button) { open(route) }.padding(vertical = 9.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(homeChartColors[i]))
                    SiteEllipsisText(candidate.label, Modifier.weight(1f), color = Nb.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, letterSpacing = 0.sp)
                    candidate.change?.let { HomeDelta(it * 100, 0) }
                    Text(eventPercent(marketPrice(candidate.outcome)), color = Nb.text, fontFamily = Display, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    }, back = { toggle -> HomeFeaturedBack(api, event, candidates.firstOrNull(), index, count, toggle, open) })
    }
}

@Composable
private fun HomeFirstSteps(first: JSONObject, hide: () -> Unit, open: (String) -> Unit) {
    val done = homeStepCount(first)
    NbCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Первые шаги", Modifier.weight(1f), color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("$done из ${steps.size}", color = Nb.muted, fontSize = 12.sp)
            NbClose(hide, label = "Скрыть первые шаги", size = 44.dp, glyph = 20.dp)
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
