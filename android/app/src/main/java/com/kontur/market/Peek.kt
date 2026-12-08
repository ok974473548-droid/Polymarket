package com.kontur.market

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/*
 * 3.1 «Шторки вместо переходов» (Lab 12), since 3.4 on hold: holding a market or a trader in a list opens a sheet over the
 * section instead of a new page. Closing it (swipe down, ×, system back, tap on the dimmed list) leaves the
 * list exactly where it was. The full page stays one tap away («Открыть рынок», «Профиль»).
 * Only plain routes peek: a market with a chosen outcome or any other page still opens as before.
 */

/** The page-opening action without the peek: for buttons that say they open the full page («Открыть рынок», «Профиль»). */
internal val LocalOpenPage = staticCompositionLocalOf<((String) -> Unit)?> { null }

/** Shows a market or trader sheet over the section — what holding a card does. */
internal val LocalPeek = staticCompositionLocalOf<((String) -> Unit)?> { null }

private val peekWallet = Regex("^0x[0-9a-fA-F]{40}$")

internal sealed interface PeekTarget {
    data class Market(val slug: String) : PeekTarget
    data class Trader(val wallet: String) : PeekTarget
}

internal fun peekTarget(route: String): PeekTarget? {
    if ('?' in route || '#' in route) return null
    val parts = route.trim('/').split('/')
    if (parts.size != 2) return null
    val value = Uri.decode(parts[1]).takeIf { it.isNotBlank() } ?: return null
    return when (parts[0]) {
        "event" -> PeekTarget.Market(value)
        "traders" -> if (peekWallet.matches(value)) PeekTarget.Trader(value) else null
        else -> null
    }
}

/** Wraps [open]: peekable routes become a sheet, everything else navigates as before. */
@Composable
internal fun PeekHost(
    api: Api,
    open: (String) -> Unit,
    signedOut: () -> Unit,
    content: @Composable (go: (String) -> Unit) -> Unit,
) {
    var target by remember(api.base) { mutableStateOf<PeekTarget?>(null) }
    var ticket by remember(api.base) { mutableStateOf<TicketFor?>(null) }
    var copy by remember(api.base) { mutableStateOf<JSONObject?>(null) }
    val latestOpen by rememberUpdatedState(open)
    // 3.4: a tap opens the page at once; holding a market or a trader shows the sheet (LocalPeek)
    val go: (String) -> Unit = remember(api.base) { { route -> latestOpen(route) } }
    val peek: (String) -> Unit = remember(api.base) { { route -> peekTarget(route)?.let { target = it } ?: latestOpen(route) } }
    val quick: (TicketFor) -> Unit = remember(api.base) { { next -> ticket = next } }
    CompositionLocalProvider(LocalOpenPage provides { route: String -> latestOpen(route) }, LocalPeek provides peek,
        LocalQuickTicket provides quick) { content(go) }
    when (val t = target) {
        is PeekTarget.Market -> MarketPeek(api, t.slug, { target = null }, signedOut,
            open = { route -> target = null; latestOpen(route) },
            buy = { next -> target = null; ticket = next })
        is PeekTarget.Trader -> TraderPeek(api, t.wallet, { target = null }, signedOut,
            open = { route -> target = null; latestOpen(route) },
            copy = { row -> target = null; copy = row })
        null -> Unit
    }
    ticket?.let { TicketSheet(api, it, { ticket = null }, signedOut) }
    copy?.let { CopySheet(api, it, { copy = null }, signedOut) }
}

@Composable
private fun PeekHead(image: String?, title: String, sub: String, close: () -> Unit, avatar: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (avatar != null) avatar() else RemoteImage(image, 44.dp, 10.dp)
        Column(Modifier.weight(1f)) {
            Text(title, color = Nb.text, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) Text(sub, color = Nb.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("×", Modifier.semantics { contentDescription = "Закрыть" }.clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = close).padding(horizontal = 10.dp), color = Nb.muted, fontSize = 24.sp)
    }
}

@Composable
private fun PeekTiles(values: List<Triple<String, String, Double?>>) {
    values.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (label, value, sign) ->
                val shape = RoundedCornerShape(12.dp)
                Column(Modifier.weight(1f).clip(shape).background(Nb.cardTop).border(1.dp, Nb.line, shape)
                    .padding(vertical = 10.dp, horizontal = 12.dp)) {
                    Text(label, color = Nb.muted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(value, Modifier.peekAmount(), color = sign?.let(Nb::sign) ?: Nb.text, fontSize = 14.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

internal fun peekPrices(response: Any?): List<Pair<Long, Double>> {
    val rows = when (response) { is JSONArray -> response; is JSONObject -> response.optJSONArray("data"); else -> null }
    return buildList {
        if (rows != null) for (i in 0 until rows.length()) {
            val pair = rows.optJSONArray(i)
            val obj = rows.optJSONObject(i)
            val t = pair?.optLong(0) ?: obj?.optLong("t") ?: 0L
            val p = pair?.optDouble(1) ?: obj?.optDouble("p") ?: Double.NaN
            if (p.isFinite()) add(t to p)
        }
    }
}

@Composable
private fun PeekSpark(prices: List<Pair<Long, Double>>) {
    if (prices.size < 2) return
    val up = prices.last().second >= prices.first().second
    val lo = prices.minOf { it.second }
    val span = (prices.maxOf { it.second } - lo).takeIf { it > 0 } ?: 1.0
    val t0 = prices.first().first
    val range = (prices.last().first - t0).coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().height(80.dp)) {
        val line = Path()
        prices.forEachIndexed { i, (t, p) ->
            val x = ((t - t0).toDouble() / range).toFloat() * size.width
            val y = size.height - 4.dp.toPx() - ((p - lo) / span).toFloat() * (size.height - 8.dp.toPx())
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        drawPath(line, if (up) Nb.green else Nb.red, style = Stroke(2.dp.toPx()))
        drawLine(Nb.line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
    }
}

@Composable
internal fun MarketPeek(api: Api, slug: String, close: () -> Unit, signedOut: () -> Unit,
                        open: (String) -> Unit, buy: (TicketFor) -> Unit) {
    val event = rememberLoad(api.base, slug, everySec = 60, onSignedOut = signedOut) {
        api.obj("/api/event?slug=" + Uri.encode(slug)).optJSONObject("data") ?: JSONObject()
    }
    val e = event.data
    val contracts = e?.let(::eventContracts).orEmpty()
    val single = e != null && marketCardContracts(e).single
    val token = contracts.firstOrNull()?.optJSONArray("outcomes")?.optJSONObject(0)?.optString("token").orEmpty()
    val prices = rememberLoad(api.base, token, everySec = 600, onSignedOut = signedOut) {
        if (!single || token.isBlank()) emptyList() else peekPrices(api.get("/api/prices?token=${Uri.encode(token)}&window=1w"))
    }.data.orEmpty()
    MarketPeekSheet(slug, e, event.error, { event.refresh() }, prices, close, open, buy)
}

@Composable
internal fun MarketPeekSheet(slug: String, e: JSONObject?, error: String?, retry: () -> Unit, prices: List<Pair<Long, Double>>,
                             close: () -> Unit, open: (String) -> Unit, buy: (TicketFor) -> Unit) {
    val contracts = e?.let(::eventContracts).orEmpty()
    val single = e != null && marketCardContracts(e).single
    NbSheet(e?.optString("title").orEmpty().ifBlank { "Рынок" }, close, hideHeader = true, containerColor = Nb.card,
        bodySpacing = 10.dp, bodyPadding = PaddingValues(18.dp)) {
        if (e == null) {
            PeekHead(null, "Рынок", "", close)
            if (error != null) NbErrorRow(error, retry) else Placeholder(180)
            return@NbSheet
        }
        val volume = e.optDouble("volume").takeIf(Double::isFinite)?.let { eventCompact(it) + " объём" }.orEmpty()
        PeekHead(e.optString("image"), e.optString("title"), volume, close)
        if (single) {
            val c = contracts.firstOrNull()
            val yes = c?.let(::yesPrice) ?: Double.NaN
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(eventPercent(yes), color = Nb.text, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 32.sp)
                Text("шанс «Да»", Modifier.padding(bottom = 6.dp), color = Nb.muted, fontSize = 13.sp)
            }
            PeekSpark(prices)
            if (prices.size > 1) Text("за неделю", color = Nb.muted, fontSize = 11.sp)
            if (c != null && !e.optBoolean("closed")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val outs = c.optJSONArray("outcomes").list()
                outs.take(2).forEachIndexed { i, o ->
                    NbKey("${outcomeName(o)} ${peekCents(o.optDouble("price"))}", Modifier.weight(1f),
                        tone = if (i == 0) Nb.green else Nb.red) { eventTicket(e, c.optString("condition"), i)?.let(buy) }
                }
            }
        } else {
            if (!e.optBoolean("closed")) Text("Нажмите на исход — откроется покупка «Да».", color = Nb.muted, fontSize = 12.sp)
            contracts.take(5).forEach { c ->
                val shape = RoundedCornerShape(12.dp)
                Row(Modifier.fillMaxWidth().clip(shape).background(Nb.cardTop).border(1.dp, Nb.line, shape)
                    .clickable(enabled = !e.optBoolean("closed"), role = Role.Button, onClickLabel = "Купить «Да»") {
                        eventTicket(e, c.optString("condition"), 0)?.let(buy)
                    }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(marketContractName(e, c).ifBlank { c.optString("question") }, Modifier.weight(1f), color = Nb.text2,
                        fontSize = 13.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(eventPercent(yesPrice(c)), color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (contracts.size > 5) Text("и ещё ${contracts.size - 5} — на странице рынка", color = Nb.muted, fontSize = 12.sp)
        }
        BrandButton("Открыть рынок") { open(marketRoute(slug)) }
    }
}

private fun peekCents(p: Double) = if (p.isFinite()) "${(p * 100).roundToInt()}¢" else ""

@Composable
internal fun TraderPeek(api: Api, wallet: String, close: () -> Unit, signedOut: () -> Unit,
                        open: (String) -> Unit, copy: (JSONObject) -> Unit) {
    val brief = rememberLoad(api.base, wallet, everySec = 300, onSignedOut = signedOut) {
        api.obj("/api/trader/brief?wallet=${traderEncode(wallet)}")
    }
    TraderPeekSheet(wallet, brief.data, brief.error, { brief.refresh() }, close, open, copy)
}

@Composable
internal fun TraderPeekSheet(wallet: String, row: JSONObject?, error: String?, retry: () -> Unit,
                             close: () -> Unit, open: (String) -> Unit, copy: (JSONObject) -> Unit) {
    val name = row?.let(::ratingName)?.ifBlank { null } ?: Fmt.nameOf("", wallet)
    NbSheet(name, close, hideHeader = true, containerColor = Nb.card, bodySpacing = 10.dp, bodyPadding = PaddingValues(18.dp)) {
        PeekHead(null, name, row?.let { ratingText(it, "kind_label") }.orEmpty().ifBlank { "трейдер Polymarket" }, close) {
            RatingAvatar(row ?: JSONObject().put("wallet", wallet), 44.dp)
        }
        when {
            row == null && error != null -> NbErrorRow(error, retry)
            row == null -> Placeholder(150)
            !row.optBoolean("known") -> Text("Nebula ещё не собирала статистику этого трейдера. Она появится на странице профиля.",
                color = Nb.text2, fontSize = 13.5.sp)
            else -> {
                val pnl = traderValue(row, "pnl")
                NbCard(Modifier.fillMaxWidth(), hero = true, contentPadding = PaddingValues(14.dp)) {
                    Text("Заработал за всё время", color = Nb.heroMuted, fontSize = 12.sp)
                    Text(pnl?.let { ratingCompact(it, signed = true) } ?: "—", Modifier.peekAmount(),
                        color = when { pnl == null -> Nb.heroText; pnl >= 0 -> Nb.heroGreen; else -> Nb.heroRed },
                        fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 26.sp)
                }
                val settled = row.optInt("settled")
                val p15 = traderValue(row, "pnl_15d")
                PeekTiles(listOf(
                    Triple("За 15 дней", p15?.let { ratingCompact(it, signed = true) } ?: "—", p15),
                    Triple("Победы", if (settled > 0) "${(row.optDouble("wins", 0.0) * 100 / settled).roundToInt()}% из $settled" else "—", null),
                    Triple("Ставок в неделю", traderValue(row, "per_week")?.let { ratingNumber(it, if (it < 10) 1 else 0) } ?: "—", null),
                    Triple("Оценка Nebula", traderValue(row, "score")?.takeIf { it > 0 }?.let { "${it.roundToInt()}" } ?: "—", null),
                ))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NbSoftKey("Профиль", Modifier.weight(1f)) { open("/traders/" + traderEncode(wallet)) }
            NbKey("Копировать", Modifier.weight(1f)) {
                copy(JSONObject().put("wallet", wallet).put("stats", JSONObject().put("name", row?.optString("name").orEmpty())))
            }
        }
    }
}
