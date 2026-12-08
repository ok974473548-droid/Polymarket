package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val searchTagLabels = mapOf(
    "whale" to "Кит", "sniper" to "Снайпер", "active" to "Активный", "rookie" to "Новичок",
    "hot" to "В ударе", "top10" to "Топ-10", "loser" to "Серия убытков", "big" to "Крупная сделка",
)

private val searchTagColors = mapOf(
    "whale" to (Color(0x297048E0) to Color(0xFF5F5676)),
    "sniper" to (Color(0x33B4377A) to Color(0xFFA11763)),
    "hot" to (Color(0x21CD961D) to Color(0xFFA17517)),
    "top10" to (Color(0x21CD961D) to Color(0xFFA17517)),
    "active" to (Color(0x211ECC72) to Nb.green),
    "loser" to (Color(0x211C1726) to Nb.red),
    "big" to (Color(0x2ECD791D) to Color(0xFFA15F17)),
    "rookie" to (Color(0x2E1DC2CD) to Color(0xFF1D949B)),
)

@Composable
internal fun SearchIdentityIcon(row: JSONObject, size: Dp = 30.dp) {
    when (row.optString("kind")) {
        "event" -> RemoteImage(row.optString("image"), size, 7.dp, label = row.optString("title"))
        "trader", "player" -> RatingAvatar(JSONObject().put("wallet", row.optString("key"))
            .put("image", row.optString("image")).put("profile_image", row.optString("image"))
            .put("name", row.optString("title")), size)
        else -> {
            val icon = when (row.optString("kind")) {
                "query", "order" -> Ic.Clock
                "position" -> Ic.Wallet
                "saved" -> Ic.Bell
                "command" -> when (row.optString("icon")) {
                    "home" -> Ic.Home
                    "users" -> Ic.People
                    "chart" -> Ic.Chart
                    "pilot" -> Ic.Helm
                    "wallet" -> Ic.Wallet
                    "copy" -> Ic.Swap
                    "search" -> Ic.Search
                    "bolt" -> Ic.Bolt
                    else -> Ic.Arrow
                }
                "copy" -> Ic.Swap
                "all" -> if (row.optString("icon") == "bolt") Ic.Bolt else Ic.Search
                else -> Ic.Search
            }
            Box(Modifier.size(size).clip(RoundedCornerShape(8.dp)).background(Nb.brandSoft), contentAlignment = Alignment.Center) {
                when {
                    row.optString("kind") == "tag" || row.optString("icon") == "tag" -> Text("◇", color = Nb.brand, fontSize = 17.sp)
                    row.optString("kind") == "watch" || row.optString("icon") == "star" -> Text("☆", color = Nb.brand, fontSize = 17.sp)
                    else -> Icon(icon, null, Modifier.size(15.dp), Nb.brand)
                }
            }
        }
    }
}

@Composable
internal fun SearchBadges(row: JSONObject) {
    if (row.optBoolean("watched")) Text("★", color = Nb.brand, fontSize = 12.sp)
    if (row.optBoolean("mine")) Text("моё", color = Nb.green, fontSize = 11.sp)
    if (row.optBoolean("external")) Text("Polymarket", color = Nb.muted, fontSize = 11.sp)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchTagChips(tags: List<String>, modifier: Modifier = Modifier.padding(top = 3.dp), detail: String? = null) {
    if (tags.isNotEmpty() || detail != null) FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (tag in tags) {
            val (fill, ink) = searchTagColors[tag] ?: (Color(0x191C1726) to Nb.text2)
            Text(searchTagLabels[tag] ?: tag, Modifier.clip(RoundedCornerShape(4.dp)).background(fill)
                .padding(horizontal = 6.dp, vertical = 1.dp), color = ink, fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
        detail?.let { BrowseChip(it) }
    }
}

@Composable
internal fun SearchIconButton(description: String, icon: ImageVector?, glyph: String = "", checked: Boolean = false, enabled: Boolean = true, click: () -> Unit) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))
        .background(if (checked) Nb.brandSoft else Color.Transparent).clickable(enabled = enabled, role = Role.Button, onClick = click)
        .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        if (icon != null) Icon(icon, null, Modifier.size(14.dp), if (checked) Nb.brand else Nb.muted)
        else Text(glyph, color = Nb.muted, fontSize = 18.sp)
    }
}

@Composable
internal fun SearchResultItem(
    row: JSONObject, guest: Boolean, login: () -> Unit,
    follow: (JSONObject) -> Unit, open: (String) -> Unit, benchBusy: (String) -> Boolean = { false }, bench: (JSONObject) -> Unit,
) {
    val width = LocalConfiguration.current.screenWidthDp
    val kind = row.optString("kind")
    val key = row.optString("key")
    val title = row.optString("title")
    val data = row.searchData()
    val action: () -> Unit = { follow(row) }
    val watch = if (kind in setOf("event", "trader", "tag") && key.isNotEmpty())
        marketWatch(kind, key, title, row.optString("image"), login) else null
    val subtitle = when (kind) {
        "event" -> data.optJSONArray("tag_labels").searchStrings().take(3).joinToString(" · ")
        "trader" -> searchShort(key) + if (data.optInt("rank") > 0) " · #${data.optInt("rank")}" else ""
        else -> searchItemMeta(row)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).eventLinkPreview(row.optString("url")).clickable(role = Role.Button, onClick = action),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchIdentityIcon(row, if (width > 760) 40.dp else 32.dp)
            Column(Modifier.weight(1f)) {
                SiteEllipsisText(title, color = Nb.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                if (subtitle.isNotEmpty()) SiteEllipsisText(subtitle, color = Nb.muted, fontSize = 11.sp, maxLines = 1)
                if (kind == "trader") SearchTagChips(data.optJSONArray("tags").searchStrings())
            }
        }
        if (kind == "event") {
            SearchMetric("", searchLead(data).ifEmpty { "—" })
            if (width > 760) SearchMetric("24 ч", browseFinite(data, "volume24h")?.let { browseCompact(it) } ?: "—")
            if (width > 1240) {
                SearchMetric("Объём", browseFinite(data, "volume")?.let { browseCompact(it) } ?: "—")
                SearchMetric("Окончание", data.optString("end").takeIf(String::isNotBlank)?.let(::searchDate) ?: "—")
            }
        }
        if (kind == "trader") {
            val pnl = browseFinite(data, "pnl")
            SearchMetric("Прибыль", pnl?.let { browseCompact(it, true) } ?: "—", if (pnl != null && pnl < 0) Nb.red else Nb.green)
            if (width > 760) {
                val wr = searchWinRate(data)
                SearchMetric(if (wr?.copied == true) "Винрейт копии" else "Винрейт", wr?.let { formatSearchPercent(it.value) } ?: "—")
            }
            if (width > 1240) {
                SearchMetric("Капитал", browseFinite(data, "networth")?.let { browseCompact(it) } ?: "—")
                SearchMetric("Стиль", searchStyles[data.optString("behaviour")] ?: data.optString("behaviour", "—"))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (width > 760) SearchBadges(row)
            if (kind == "trader" && key.isNotBlank()) {
                val copy = { open(sitePath("/copy-trading/new", mapOf("leader" to key))) }
                if (width > 760) PilotButton("Копировать", icon = Ic.Swap, onClick = copy)
                else SearchIconButton("Копировать $title", Ic.Swap, click = copy)
                SearchIconButton("На скамейку автопилота", Ic.Helm, enabled = !benchBusy(key)) {
                    if (guest) login() else bench(row)
                }
            }
            watch?.let { BrowseStar(it) }
        }
    }
}

@Composable
internal fun SearchMetric(label: String, value: String, color: Color = Nb.text) {
    Column(Modifier.widthIn(max = 100.dp), horizontalAlignment = Alignment.End) {
        if (label.isNotEmpty()) Text(label, color = Nb.muted, fontSize = 11.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(value, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun SearchTradeTable(rows: List<JSONObject>, open: (String) -> Unit) {
    val widths = listOf(116, 166, 88, 224, 94, 130, 108, 130).map { it.dp }
    val padding = if (SettingsDensity.enabled) 5.dp else 9.dp
    val headers = listOf("Время", "Трейдер", "Сторона", "Рынок", "Исход", "Сумма", "Цена", "Акции")
    val scale = remember(rows) { TradeTableScale.fromRows(rows) }
    val formatter = remember { SimpleDateFormat("d MMM yy, HH:mm", Locale.forLanguageTag("ru-RU")) }
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Nb.card).border(1.dp, Nb.line, shape)
        .horizontalScroll(rememberScrollState()).width(widths.fold(0.dp) { total, width -> total + width })) {
        Row(Modifier.fillMaxWidth().background(Nb.cardTop).padding(vertical = padding)) {
            headers.forEachIndexed { index, text -> TradeCell(widths[index]) { Text(text, color = Nb.muted, fontSize = 12.sp) } }
        }
        rows.forEach { row ->
            val size = row.portfolioValue("size") ?: 0.0
            val price = row.portfolioValue("price") ?: 0.0
            val value = size * price
            val wallet = row.optString("proxy_wallet")
            val slug = row.optString("event_slug")
            val name = row.optString("name").ifBlank { row.optString("pseudonym").ifBlank { searchShort(wallet) } }
            val buy = row.optString("side") == "BUY"
            Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
            Row(Modifier.padding(vertical = padding), verticalAlignment = Alignment.CenterVertically) {
                TradeCell(widths[0]) {
                    Text(row.optLong("timestamp").takeIf { it > 0 }?.let { formatter.format(Date(it * 1000)) } ?: "—",
                        color = Nb.muted, fontSize = 11.sp)
                }
                TradeCell(widths[1]) {
                    Column {
                        Row(Modifier.traderLinkPreview(wallet).clickable(enabled = wallet.isNotBlank()) { open("/traders/${encodeSitePart(wallet)}") },
                            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            SearchIdentityIcon(JSONObject().put("kind", "trader").put("key", wallet)
                                .put("image", row.optString("profile_image")).put("title", name), 22.dp)
                            SiteEllipsisText(name, color = Nb.text, fontSize = 12.sp, maxLines = 1)
                        }
                        SearchTagChips(row.optJSONArray("tags").searchStrings())
                    }
                }
                TradeCell(widths[2]) { Text(if (buy) "Покупка" else "Продажа", color = if (buy) Nb.green else Nb.red, fontSize = 12.sp) }
                TradeCell(widths[3]) {
                    val route = marketRoute(slug)
                    Row(Modifier.eventLinkPreview(route).clickable(enabled = slug.isNotBlank()) { open(route) },
                        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        RemoteImage(row.optString("icon"), 24.dp, 5.dp)
                        SiteEllipsisText(row.optString("title"), color = Nb.text, fontSize = 12.sp, maxLines = 2)
                    }
                }
                TradeCell(widths[4]) { Text(row.optString("outcome"), color = Nb.text, fontSize = 12.sp, maxLines = 2) }
                TradeCell(widths[5]) { TradeTableValue(if (value < 10) Fmt.usd(value) else Fmt.wholeMoney(value), value, scale.amount) }
                TradeCell(widths[6]) { TradeTableValue(Fmt.cents(price), price, scale.price) }
                TradeCell(widths[7]) { TradeTableValue(Fmt.shares(size), size, scale.shares) }
            }
        }
    }
}

@Composable
private fun TradeCell(width: Dp, content: @Composable () -> Unit) {
    Box(Modifier.width(width).padding(horizontal = 7.dp)) { content() }
}
