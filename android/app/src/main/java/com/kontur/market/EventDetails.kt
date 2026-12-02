package com.kontur.market

import android.net.Uri
import android.webkit.CookieManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import org.json.JSONObject

internal data class FeedMessage(val kind: String, val data: JSONObject)

internal fun liveFeed(api: Api, path: String) = callbackFlow {
    val connection = java.util.concurrent.atomic.AtomicReference<HttpURLConnection?>()
    val worker =
        launch(Dispatchers.IO) {
            while (isActive) {
                try {
                    val c = URL(api.base + path).openConnection() as HttpURLConnection
                    connection.set(c)
                    c.connectTimeout = 10000
                    c.readTimeout = 35000
                    c.setRequestProperty("Accept", "text/event-stream")
                    CookieManager.getInstance().getCookie(api.base)?.let {
                        c.setRequestProperty("Cookie", it)
                    }
                    c.inputStream.bufferedReader().use { input ->
                        var kind = ""
                        val data = StringBuilder()
                        while (isActive) {
                            val line = input.readLine() ?: break
                            when {
                                line.startsWith("event:") -> kind = line.substringAfter(':').trim()
                                line.startsWith("data:") ->
                                    data.appendLine(line.substringAfter(':').trimStart())
                                line.isEmpty() -> {
                                    if (kind.isNotEmpty() && data.isNotEmpty())
                                        runCatching { JSONObject(data.toString()) }
                                            .getOrNull()
                                            ?.let { send(FeedMessage(kind, it)) }
                                    kind = ""
                                    data.clear()
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: java.io.IOException) {} finally {
                    connection.getAndSet(null)?.disconnect()
                }
                delay(3000)
            }
        }
    awaitClose {
        worker.cancel()
        connection.getAndSet(null)?.disconnect()
    }
}

@Composable
internal fun EventHolders(
    api: Api,
    e: JSONObject,
    initial: String?,
    initialSide: Int,
    signedOut: () -> Unit,
    open: (String) -> Unit,
) {
    val options =
        e.optJSONArray("contracts").list().filter { it.optJSONArray("outcomes")?.length() == 2 }
    if (options.isEmpty()) {
        Text("Нет рынков.", color = Nb.muted)
        return
    }
    val default = eventTicket(e, initial, 0)?.contract?.optString("condition")
    var condition by rememberSaveable(e.optString("slug"), initial) { mutableStateOf(default) }
    var side by rememberSaveable(condition, initialSide) { mutableIntStateOf(initialSide) }
    val c = options.firstOrNull { it.optString("condition") == condition } ?: options.first()
    val id = c.optString("condition")
    val data =
        rememberLoad(id, onSignedOut = signedOut) {
            api.obj("/api/holders?condition=" + Uri.encode(id)).optJSONArray("data").list()
        }
    HolderPanel(
        options,
        c,
        side,
        {
            condition = it
            side = 0
        },
        { side = it },
        data.data,
        data.error,
        open,
    )
}

@Composable
internal fun HolderPanel(
    contracts: List<JSONObject>,
    c: JSONObject,
    side: Int,
    chooseContract: (String) -> Unit,
    chooseSide: (Int) -> Unit,
    groups: List<JSONObject>?,
    error: String?,
    open: (String) -> Unit,
) {
    val outs = c.optJSONArray("outcomes").list()
    val token = outs.getOrNull(side)?.optString("token")
    val group =
        groups?.find { it.optString("token") == token }
            ?: groups?.find { g ->
                g.optJSONArray("rows").list().any { it.optInt("outcome_index", -1) == side }
            }
    val rows = group?.optJSONArray("rows").list()
    NbCard {
        if (contracts.size > 1) {
            Text("Исход", color = Nb.muted, fontSize = 12.sp)
            NbSelect(
                contracts.map {
                    it.optString("condition") to
                        it.optString("label").ifBlank { it.optString("question") }
                },
                c.optString("condition"),
                chooseContract,
                label = "Исход",
            )
            Gap(8)
        }
        SiteSegment(
            outs.map {
                eventOutcome(it.optString("name")) +
                    " · " +
                    portfolioPrice(it.portfolioValue("price"))
            },
            side,
            onSelect = chooseSide,
        )
        Gap(12)
        when {
            error != null && groups == null -> PilotLoadError(error)
            groups == null -> TableSkeleton()
            rows.isEmpty() -> Text("Держателей нет.", color = Nb.muted)
            else ->
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    val widths = listOf(30, 109, 70, 83, 88, 120)
                    EventTableRow(
                        listOf("#", "ТРЕЙДЕР", "АКЦИИ", "СР. ЦЕНА", "СТОИМОСТЬ", "PNL"),
                        widths,
                    )
                    rows.forEachIndexed { i, r ->
                        val wallet = r.optString("wallet")
                        EventTableRow(
                            listOf(
                                (i + 1).toString(),
                                Fmt.nameOf(r.optString("name"), wallet),
                                r.amount("shares", Fmt::shares),
                                portfolioPrice(r.portfolioValue("avg")),
                                r.amount("value", ::eventDollars),
                                r.amount("pnl", Fmt::signedUsd) +
                                    (r.portfolioValue("pnl_pct")?.let {
                                        " (%.1f%%)".format(java.util.Locale.US, it)
                                    } ?: ""),
                            ),
                            widths,
                            if (wallet.isBlank()) null
                            else ({ open("/traders/" + Uri.encode(wallet)) }),
                        )
                    }
                }
        }
    }
}

@Composable
private fun EventTableRow(values: List<String>, widths: List<Int>, click: (() -> Unit)? = null) {
    Row(if (click == null) Modifier else Modifier.clickable(onClick = click)) {
        values.forEachIndexed { index, value ->
            Text(
                value,
                Modifier.width(widths[index].dp).padding(horizontal = 3.dp, vertical = 8.dp),
                color = Nb.text2,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
internal fun EventTrades(
    api: Api,
    e: JSONObject,
    route: Uri,
    signedOut: () -> Unit,
    open: (String) -> Unit,
) {
    val id = e.optString("id")
    var buy by
        rememberSaveable(route.toString()) { mutableStateOf(route.getQueryParameter("buy") != "0") }
    var sell by
        rememberSaveable(route.toString()) {
            mutableStateOf(route.getQueryParameter("sell") != "0")
        }
    var tags by
        rememberSaveable(route.toString()) {
            mutableStateOf(route.getQueryParameter("tags") != "0")
        }
    var big by
        rememberSaveable(route.toString()) { mutableStateOf(route.getQueryParameter("big") == "1") }
    val side =
        when {
            buy && !sell -> "BUY"
            sell && !buy -> "SELL"
            else -> ""
        }
    var cursor by remember(id, side) { mutableStateOf("") }
    var previous by remember(id, side) { mutableStateOf(emptyList<JSONObject>()) }
    val data =
        rememberLoad(id, side, cursor, buy || sell, onSignedOut = signedOut) {
            if (!buy && !sell) JSONObject()
            else
                api.obj(
                        "/api/event-trades?event_id=" +
                            Uri.encode(id) +
                            "&side=$side&cursor=" +
                            Uri.encode(cursor)
                    )
                    .optJSONObject("data") ?: JSONObject()
        }
    val page = data.data
    val rows =
        if (page != null || previous.isNotEmpty()) previous + page?.optJSONArray("rows").list()
        else null
    val next = page?.optString("next").orEmpty().takeUnless { it == "null" }.orEmpty()
    TradesPanel(
        rows,
        data.error,
        buy,
        sell,
        tags,
        big,
        {
            buy = it
            if (!it && !sell) sell = true
        },
        {
            sell = it
            if (!it && !buy) buy = true
        },
        { tags = it },
        { big = it },
        open,
        more =
            if (next.isBlank() || cursor == next) null
            else
                ({
                    previous = rows.orEmpty()
                    cursor = next
                }),
    )
}

@Composable
internal fun TradesPanel(
    rows: List<JSONObject>?,
    error: String?,
    buy: Boolean,
    sell: Boolean,
    tags: Boolean,
    big: Boolean,
    setBuy: (Boolean) -> Unit,
    setSell: (Boolean) -> Unit,
    setTags: (Boolean) -> Unit,
    setBig: (Boolean) -> Unit,
    open: (String) -> Unit,
    more: (() -> Unit)?,
) {
    var group by remember(buy, sell, big) { mutableStateOf("") }
    val base =
        rows.orEmpty().filter {
            !big || it.optDouble("size", 0.0) * it.optDouble("price", 0.0) >= 1000
        }
    val groups = base.groupBy { eventOutcome(it.optString("outcome", "—")) }
    val filtered = groups[group] ?: base
    NbCard {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            EventChip((if (buy) "☑ " else "☐ ") + "Покупки", buy) { setBuy(!buy) }
            EventChip((if (sell) "☑ " else "☐ ") + "Продажи", sell) { setSell(!sell) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CandidateToggle(tags, setTags, label = "Показать метки")
            CandidateToggle(big, setBig, label = "Только от $1 000")
        }
        Text(
            "Сделки тейкеров по всем рынкам события, новые сверху. Метка «Крупная сделка» — от $10 000.",
            color = Nb.muted,
            fontSize = 12.sp,
        )
        if (groups.size > 1)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val sums =
                    groups.mapValues { (_, items) ->
                        items.sumOf { it.optDouble("size", 0.0) * it.optDouble("price", 0.0) }
                    }
                (listOf("") + sums.keys.sortedByDescending { sums[it] }).forEach { name ->
                    EventChip(
                        (name.ifEmpty { "Все" }) +
                            " " +
                            (groups[name]?.size ?: base.size) +
                            " · " +
                            eventDollars(sums[name] ?: sums.values.sum()),
                        group == name,
                    ) {
                        group = name
                    }
                }
            }
        when {
            !buy && !sell -> Text("Выберите хотя бы одну сторону сделки.", color = Nb.muted)
            rows == null && error == null -> TableSkeleton()
            filtered.isEmpty() && error == null ->
                Text(
                    if (big) "Крупных сделок среди загруженных нет — нажмите «Загрузить ещё»."
                    else "Сделок нет.",
                    color = Nb.muted,
                )
            filtered.isNotEmpty() ->
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    val widths = listOf(98, 92, 77, 150, 65, 70, 65, 70)
                    EventTableRow(
                        listOf(
                            "ВРЕМЯ",
                            "ТРЕЙДЕР",
                            "СТОРОНА",
                            "РЫНОК",
                            "ИСХОД",
                            "СУММА",
                            "ЦЕНА",
                            "АКЦИИ",
                        ),
                        widths,
                    )
                    filtered.forEach { r ->
                        val wallet = r.optString("proxy_wallet").ifBlank { r.optString("wallet") }
                        val tagText =
                            if (tags)
                                r.optJSONArray("tags")?.let { a ->
                                    (0 until a.length())
                                        .map { i ->
                                            a.optJSONObject(i)?.optString("label") ?: a.optString(i)
                                        }
                                        .joinToString(" · ")
                                }
                            else null
                        val size = r.optDouble("size", 0.0)
                        val price = r.optDouble("price", 0.0)
                        Row {
                            val texts =
                                listOf(
                                    pilotDate(r.optLong("timestamp"), "dd.MM.yyyy, HH:mm:ss"),
                                    listOfNotNull(
                                            Fmt.nameOf(r.optString("name"), wallet),
                                            tagText?.takeIf { it.isNotBlank() },
                                        )
                                        .joinToString("\n"),
                                    if (r.optString("side") == "BUY") "Покупка" else "Продажа",
                                    r.optString("title"),
                                    r.optString("outcome"),
                                    if (size * price < 10) Fmt.usd(size * price)
                                    else eventDollars(size * price),
                                    portfolioPrice(price),
                                    Fmt.shares(size),
                                )
                            texts.forEachIndexed { i, v ->
                                val link =
                                    when (i) {
                                        1 ->
                                            wallet
                                                .takeIf { it.isNotBlank() }
                                                ?.let { "/traders/" + Uri.encode(it) }
                                        3 ->
                                            r.optString("event_slug")
                                                .takeIf { it.isNotBlank() }
                                                ?.let { "/event/" + Uri.encode(it) }
                                        else -> null
                                    }
                                Text(
                                    v,
                                    Modifier.width(widths[i].dp)
                                        .clickable(enabled = link != null) { link?.let(open) }
                                        .padding(4.dp),
                                    color = Nb.text2,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
        }
        if (error != null) PilotLoadError(error)
        more?.let { PilotButton("Загрузить ещё", onClick = it) }
    }
}

@Composable
internal fun EventNews(api: Api, e: JSONObject, signedOut: () -> Unit) {
    val title = e.optString("title")
    val d =
        rememberLoad(title, onSignedOut = signedOut) {
            api.obj("/api/news?title=" + Uri.encode(title))
                .optJSONObject("data")
                ?.optJSONArray("items")
                .list()
        }
    EventNewsPanel(d.data, d.error)
}

@Composable
internal fun EventNewsPanel(
    rows: List<JSONObject>?,
    error: String?,
    now: Long = System.currentTimeMillis() / 1000,
) {
    val uri = LocalUriHandler.current
    NbCard {
        Text("Новости", fontWeight = FontWeight.Bold, color = Nb.text)
        if (rows == null) {
            if (error != null) Text("Новости недоступны: " + error, color = Nb.muted)
            else Placeholder(80)
        } else if (rows.isEmpty()) Text("Свежих новостей по событию не найдено.", color = Nb.muted)
        else {
            val week =
                rows.filter {
                    val at = it.optLong("at")
                    at > 0 && now - at in 0 until 7L * 86400
                }
            if (week.size > 1) {
                BoxWithConstraints(Modifier.fillMaxWidth().height(38.dp)) {
                    Box(
                        Modifier.fillMaxWidth()
                            .padding(top = 11.dp)
                            .height(1.dp)
                            .background(Nb.line)
                    )
                    week.forEach { r ->
                        val fraction = 1f - (now - r.getLong("at")) / (7f * 86400)
                        val target = r.optString("link")
                        Box(
                            Modifier.offset(x = (maxWidth - 16.dp) * fraction)
                                .size(18.dp)
                                .siteDataTip("event-news:$target", r.optString("title") + " · " +
                                    historyAgo(r.getLong("at").toDouble(), now.toDouble()), tap = false)
                                .clickable(onClickLabel = r.optString("title")) {
                                    if (
                                        target.startsWith("https://") ||
                                            target.startsWith("http://")
                                    )
                                        uri.openUri(target)
                                },
                            contentAlignment = androidx.compose.ui.Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(7.dp)
                                    .background(
                                        Nb.brand3,
                                        androidx.compose.foundation.shape.CircleShape,
                                    )
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 21.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("7 дней назад", color = Nb.muted, fontSize = 10.sp)
                        Text("сейчас", color = Nb.muted, fontSize = 10.sp)
                    }
                }
            }
            rows.take(12).forEach { r ->
                val link = r.optString("link")
                Column(
                    Modifier.fillMaxWidth()
                        .clickable(
                            enabled = link.startsWith("https://") || link.startsWith("http://")
                        ) {
                            uri.openUri(link)
                        }
                        .padding(vertical = 6.dp)
                ) {
                    r.optLong("at")
                        .takeIf { it > 0 }
                        ?.let {
                            Text(
                                historyAgo(it.toDouble(), now.toDouble()),
                                color = Nb.muted,
                                fontSize = 11.sp,
                            )
                        }
                    Text(r.optString("title"), fontWeight = FontWeight.SemiBold, color = Nb.text)
                    Text(
                        r.optString("source") +
                            " · " +
                            (if (r.optString("provider") == "bing") "Bing" else "Google"),
                        color = Nb.muted,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}
