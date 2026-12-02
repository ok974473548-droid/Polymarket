package com.kontur.market

import android.widget.Toast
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val searchTagLabels = mapOf(
    "whale" to "Кит", "sniper" to "Снайпер", "active" to "Активный", "rookie" to "Новичок",
    "hot" to "В ударе", "top10" to "Топ-10", "loser" to "Серия убытков", "big" to "Крупная сделка",
)

@Composable
internal fun searchMutation(api: Api, signedOut: () -> Unit): (String, JSONObject, (() -> Unit)?) -> Unit {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val actions = remember { mutableSetOf<String>() }
    val currentSignedOut by rememberUpdatedState(signedOut)
    return { path, body, done ->
        val key = path + body.toString()
        if (actions.add(key)) scope.launch {
            try {
                api.post(path, body)
                done?.invoke()
            } catch (error: CancellationException) {
                throw error
            } catch (_: SignedOut) {
                currentSignedOut()
            } catch (error: Exception) {
                Toast.makeText(context, error.message ?: "Не удалось выполнить действие", Toast.LENGTH_SHORT).show()
            } finally {
                actions.remove(key)
            }
        }
    }
}

@Composable
internal fun SearchIdentityIcon(row: JSONObject, size: Dp = 30.dp) {
    when (row.optString("kind")) {
        "event" -> RemoteImage(row.optString("image"), size, 7.dp)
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
    if (row.optBoolean("mine")) Text("моё", color = Nb.green, fontSize = 10.sp)
    if (row.optBoolean("external")) Text("Polymarket", color = Nb.muted, fontSize = 10.sp)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchTagChips(tags: List<String>) {
    if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (tag in tags) Text(searchTagLabels[tag] ?: tag, Modifier.clip(RoundedCornerShape(5.dp))
            .background(Nb.brandSoft).padding(horizontal = 4.dp, vertical = 1.dp), color = Nb.text2, fontSize = 10.sp)
    }
}

@Composable
internal fun SearchIconButton(description: String, icon: ImageVector?, glyph: String = "", checked: Boolean = false, click: () -> Unit) {
    Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp))
        .background(if (checked) Nb.brandSoft else Color.Transparent).clickable(role = Role.Button, onClick = click)
        .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        if (icon != null) Icon(icon, null, Modifier.size(14.dp), if (checked) Nb.brand else Nb.muted)
        else Text(glyph, color = Nb.muted, fontSize = 18.sp)
    }
}

@Composable
internal fun SearchResultItem(
    row: JSONObject, guest: Boolean, login: () -> Unit,
    follow: (JSONObject) -> Unit, open: (String) -> Unit, bench: (JSONObject) -> Unit,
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
        Row(Modifier.weight(1f).clickable(role = Role.Button, onClick = action),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchIdentityIcon(row, if (width > 760) 40.dp else 32.dp)
            Column(Modifier.weight(1f)) {
                Text(title, color = Nb.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotEmpty()) Text(subtitle, color = Nb.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                SearchIconButton("На скамейку автопилота", Ic.Helm) { if (guest) login() else bench(row) }
            }
            watch?.let { BrowseStar(it) }
        }
    }
}

@Composable
internal fun SearchMetric(label: String, value: String, color: Color = Nb.text) {
    Column(Modifier.widthIn(max = 100.dp), horizontalAlignment = Alignment.End) {
        if (label.isNotEmpty()) Text(label, color = Nb.muted, fontSize = 10.sp, maxLines = 1)
        Text(value, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun SearchTradeTable(rows: List<JSONObject>, open: (String) -> Unit) {
    val widths = listOf(116, 166, 88, 224, 94, 90, 80, 90).map { it.dp }
    val padding = if (SettingsDensity.enabled) 5.dp else 9.dp
    val headers = listOf("Время", "Трейдер", "Сторона", "Рынок", "Исход", "Сумма", "Цена", "Акции")
    val maxValue = rows.maxOf { it.optDouble("size", 0.0) * it.optDouble("price", 0.0) }.coerceAtLeast(1.0)
    val maxShares = rows.maxOf { it.optDouble("size", 0.0) }.coerceAtLeast(1.0)
    val formatter = remember { SimpleDateFormat("d MMM yy, HH:mm", Locale.forLanguageTag("ru-RU")) }
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Nb.card).border(1.dp, Nb.line, shape)
        .horizontalScroll(rememberScrollState()).width(widths.fold(0.dp) { total, width -> total + width })) {
        Row(Modifier.fillMaxWidth().background(Nb.cardTop).padding(vertical = padding)) {
            headers.forEachIndexed { index, text -> TradeCell(widths[index]) { Text(text, color = Nb.muted, fontSize = 12.sp) } }
        }
        rows.forEach { row ->
            val size = row.optDouble("size", 0.0)
            val price = row.optDouble("price", 0.0)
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
                        Row(Modifier.clickable(enabled = wallet.isNotBlank()) { open("/traders/${encodeSitePart(wallet)}") },
                            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            SearchIdentityIcon(JSONObject().put("kind", "trader").put("key", wallet)
                                .put("image", row.optString("profile_image")).put("title", name), 22.dp)
                            Text(name, color = Nb.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        Text(row.optString("title"), color = Nb.text, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                TradeCell(widths[4]) { Text(row.optString("outcome"), color = Nb.text, fontSize = 12.sp, maxLines = 2) }
                TradeCell(widths[5]) { TradeValue(if (value < 10) Fmt.usd(value) else Fmt.wholeMoney(value), value / maxValue) }
                TradeCell(widths[6]) { TradeValue(Fmt.cents(price), price) }
                TradeCell(widths[7]) { TradeValue(Fmt.shares(size), size / maxShares) }
            }
        }
    }
}

@Composable
private fun TradeCell(width: Dp, content: @Composable () -> Unit) {
    Box(Modifier.width(width).padding(horizontal = 7.dp)) { content() }
}

@Composable
private fun TradeValue(label: String, portion: Double) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = Nb.text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1)
        Box(Modifier.width(42.dp).height(3.dp).background(Nb.line)) {
            Box(Modifier.fillMaxWidth(portion.takeIf(Double::isFinite)?.coerceIn(0.0, 1.0)?.toFloat() ?: 0f)
                .fillMaxHeight().background(Nb.brand))
        }
    }
}
