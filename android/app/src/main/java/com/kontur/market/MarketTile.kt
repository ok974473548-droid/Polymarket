package com.kontur.market

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

internal fun JSONArray?.list(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** The price of «Yes» of a contract (the first outcome). */
internal fun yesPrice(c: JSONObject): Double = c.optJSONArray("outcomes")?.optJSONObject(0)?.optDouble("price", 0.0) ?: 0.0

@Composable
internal fun OutcomeButton(text: String, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    androidx.compose.material3.Button(
        onClick, modifier.padding(0.dp), shape = RoundedCornerShape(12.dp),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = color.copy(alpha = .14f), contentColor = color),
    ) { Text(text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** 3.14 (Р11): «Да»/«Нет» on a tile opens the ticket over the list instead of the event page. */
internal val LocalQuickTicket = staticCompositionLocalOf<((TicketFor) -> Unit)?> { null }

/** 3.14 (Р6): when a market ends, said the short way; the last day counts down. */
internal data class TileDeadline(val text: String, val ticking: Boolean, val soon: Boolean)

private val ruMonths = listOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")

internal fun tileDeadline(end: String, now: Long, zone: ZoneId = ZoneId.systemDefault()): TileDeadline? {
    val at = marketEndSec(end) ?: return null
    val left = at - now
    return when {
        left <= 0 -> TileDeadline("ждёт итога", false, false)
        left < 86_400 -> TileDeadline("осталось " + String.format(Locale.ROOT, "%d:%02d:%02d", left / 3600, left / 60 % 60, left % 60), true, true)
        left < 172_800 -> TileDeadline("через ${(left / 3600.0).roundToLong()} ч", false, true)
        left < 604_800 -> TileDeadline("через ${left / 86_400} дн", false, false)
        else -> {
            val date = Instant.ofEpochSecond(at).atZone(zone)
            val year = if (date.year != Instant.ofEpochSecond(now).atZone(zone).year) " ${date.year}" else ""
            TileDeadline("до ${date.dayOfMonth} ${ruMonths[date.monthValue - 1]}$year", false, false)
        }
    }
}

/** 3.14 (Р2): an event with several questions shows its leaders by name, not one unnamed price. */
internal data class TileLeader(val name: String, val price: Double?, val contract: JSONObject)

internal data class TileOutcomes(val single: Boolean, val leaders: List<TileLeader>, val more: Int)

internal fun tileOutcomes(event: JSONObject, limit: Int = 2): TileOutcomes {
    val set = marketCardContracts(event)
    if (set.single) return TileOutcomes(true, listOfNotNull(set.first?.let { TileLeader("", yesPrice(it), it) }), 0)
    val leaders = set.open.sortedByDescending(::yesPrice).take(limit).map { TileLeader(marketContractName(event, it), yesPrice(it), it) }
    val total = maxOf(event.optInt("count", set.open.size), set.open.size)
    return TileOutcomes(false, leaders, (total - leaders.size).coerceAtLeast(0))
}

/** 3.14 (Р8): the warning a tile shows for a thin market, in a few words. */
internal fun tileThinLabel(event: JSONObject): String? = marketThinReason(event)?.let {
    if (event.optDouble("volume24h") < 500) "мало сделок" else "тонкий стакан"
}

/**
 * 3.14: the market tile of «Рынки» — larger than before: the picture and the full title, the star, when it ends,
 * «идёт сейчас» for a match, a thin-market warning, the chance with a bar (or the leaders by name), the price
 * flashing when it moves, «Да»/«Нет» that open the ticket right over the list, and the volume below.
 */
@Composable
internal fun MarketTile(event: JSONObject, open: (String) -> Unit, modifier: Modifier = Modifier, login: () -> Unit = {}) {
    val slug = event.optString("slug")
    val title = event.optString("title")
    val image = event.optString("image")
    val outcomes = remember(event) { tileOutcomes(event) }
    val peek = LocalPeek.current
    val hero = LocalMarketHero.current?.journey
    val quick = LocalQuickTicket.current
    val board = LocalUndo.current
    val context = LocalContext.current
    val still = LocalStill.current
    val star = marketWatch("event", slug, title, image, login)
    fun buy(contract: JSONObject, side: Int) {
        val token = contract.optJSONArray("outcomes")?.optJSONObject(side)?.optString("token").orEmpty()
        if (quick != null && token.isNotBlank()) quick(TicketFor(event, contract, side))
        else open(marketRoute(slug, contract.optString("condition"), side))
    }
    NbCard(modifier, onClick = {
        hero?.prepare(MarketHeroPreview(slug, title, image))
        open(marketRoute(slug))
    }, contentPadding = PaddingValues(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        onLongClick = peek?.let { { it(marketRoute(slug)) } }, longClickLabel = "Коротко о рынке") {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.padding(top = 2.dp).marketHero(slug)) { RemoteImage(image, 44.dp, 11.dp) }
            Text(title, Modifier.weight(1f).padding(top = 2.dp).heightIn(min = 42.dp), color = Nb.text, fontSize = 15.5.sp, lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            BrowseStar(star)
        }
        Column(Modifier.padding(end = 8.dp)) {
            TileBadges(event, still) { reason -> board.tell(context, reason) }
            Gap(10)
            if (outcomes.single) outcomes.leaders.firstOrNull()?.let { leader ->
                TileChance(slug, leader.contract)
                Gap(10)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NbKey("Да " + marketCents(leader.price), Modifier.weight(1f), tone = Nb.green) { buy(leader.contract, 0) }
                    NbKey("Нет " + marketCents(leader.price?.let { 1 - it }), Modifier.weight(1f), tone = Nb.red) { buy(leader.contract, 1) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    outcomes.leaders.forEach { leader -> TileLeaderRow(slug, leader) { buy(leader.contract, 0) } }
                    if (outcomes.more > 0) Text("ещё ${outcomes.more} в событии →", Modifier.padding(top = 2.dp), color = Nb.muted, fontSize = 12.5.sp)
                }
            }
            Gap(10)
            Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
            Gap(8)
            val volume = event.optDouble("volume").takeIf(Double::isFinite)?.let(::eventCompact)?.plus(" объём")
            val day = event.optDouble("volume24h").takeIf { it.isFinite() && it > 0 }?.let { eventCompact(it) + " за сутки" }
            Text(listOfNotNull(volume, day).joinToString("  ·  ").ifEmpty { "—" }, Modifier.peekAmount(), color = Nb.muted, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TileBadges(event: JSONObject, still: Boolean, explain: (String) -> Unit) {
    var now by remember { mutableLongStateOf(Instant.now().epochSecond) }
    val deadline = tileDeadline(event.optString("end"), now)
    if (deadline?.ticking == true && !still) LaunchedEffect(event.optString("slug")) {
        while (true) { delay(1000); now = Instant.now().epochSecond }
    }
    val live = event.optBoolean("live")
    val thin = tileThinLabel(event)
    if (!live && deadline == null && thin == null) return
    Gap(6)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (live) TileBadge("● Идёт сейчас", Nb.red)
        deadline?.let { TileBadge(it.text, if (it.soon) PilotGold else Nb.text2) }
        thin?.let { label -> TileBadge(label, PilotGold) { marketThinReason(event)?.let(explain) } }
    }
}

@Composable
private fun TileBadge(text: String, color: Color, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(50)
    Text(text, Modifier.clip(shape).background(color.copy(alpha = .12f))
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .padding(horizontal = 9.dp, vertical = 3.dp), color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

/** 3.14 (Р9): a price that moved since the last refresh flashes green or red for a moment. */
@Composable
private fun rememberPriceFlash(key: String, price: Double?): Color {
    var last by remember(key) { mutableStateOf(price) }
    var flash by remember(key) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(key, price) {
        val up = marketPriceFlash(last, price)
        last = price
        if (up != null) { flash = up; delay(900); flash = null }
    }
    val tone by animateColorAsState(when (flash) { true -> Nb.green.copy(alpha = .18f); false -> Nb.red.copy(alpha = .18f); null -> Color.Transparent },
        tween(if (flash == null) 600 else 150), label = "flash")
    return tone
}

@Composable
private fun TileChance(slug: String, contract: JSONObject) {
    val price = yesPrice(contract).takeIf { contract.optJSONArray("outcomes") != null }
    val change = contract.optDouble("change24h").takeIf { it.isFinite() && abs(it) >= .005 }
    val flash = rememberPriceFlash(slug + contract.optString("condition"), price)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(eventPercent(price), Modifier.clip(RoundedCornerShape(8.dp)).background(flash).padding(horizontal = 2.dp),
            color = Nb.text, fontFamily = Display, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text("шанс", color = Nb.muted, fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        change?.let { TileDelta(it * 100) }
    }
    Gap(6)
    val share = (price ?: 0.0).toFloat().coerceIn(0f, 1f)
    Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Nb.red.copy(alpha = .22f))) {
        if (share > 0f) Box(Modifier.fillMaxWidth(share).fillMaxHeight().clip(CircleShape).background(Nb.green))
    }
}

@Composable
private fun TileLeaderRow(slug: String, leader: TileLeader, buy: () -> Unit) {
    val flash = rememberPriceFlash(slug + leader.contract.optString("condition"), leader.price)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(leader.name, Modifier.weight(1f), color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(eventPercent(leader.price), Modifier.clip(RoundedCornerShape(6.dp)).background(flash).padding(horizontal = 3.dp),
            color = Nb.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        NbKey("Да " + marketCents(leader.price), Modifier.widthIn(min = 76.dp), tone = Nb.green, small = true, onClick = buy)
    }
}

@Composable
private fun TileDelta(value: Double) {
    val format = java.text.NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU")).apply { maximumFractionDigits = 0 }
    Text((if (value >= 0) "▲ " else "▼ ") + format.format(abs(value)) + " п. п. за сутки", color = if (value >= 0) Nb.green else Nb.red,
        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}
