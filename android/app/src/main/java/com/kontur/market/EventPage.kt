package com.kontur.market

import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONObject

internal fun eventOutcome(name: String) =
    when (name.lowercase(Locale.ROOT)) {
        "yes" -> "Да"
        "no" -> "Нет"
        else -> name
    }

internal fun eventContracts(e: JSONObject): List<JSONObject> {
    val contracts = e.optJSONArray("contracts").list()
    val binary = contracts.filter { it.optJSONArray("outcomes")?.length() == 2 }
    val live = binary.filterNot { it.optBoolean("closed") }
    val list = live.ifEmpty { if (e.optBoolean("closed")) binary else emptyList() }
    val main = e.optJSONObject("view")?.optJSONArray("main")
    val priority = (0 until (main?.length() ?: 0)).associate { main!!.getString(it) to it }
    return list
        .sortedWith(
            compareBy<JSONObject> { priority[it.optString("condition")] ?: Int.MAX_VALUE }
                .thenByDescending { yesPrice(it) }
        )
        .ifEmpty { contracts.filter { (it.optJSONArray("outcomes")?.length() ?: 0) > 0 }.take(1) }
}

internal fun eventTicket(e: JSONObject, condition: String?, outcome: Int): TicketFor? {
    val c =
        e.optJSONArray("contracts").list().find {
            it.optString("condition") == condition &&
                (it.optJSONArray("outcomes")?.length() ?: 0) > 0
        } ?: eventContracts(e).firstOrNull() ?: return null
    return TicketFor(e, c, if (outcome == 1 && c.getJSONArray("outcomes").length() > 1) 1 else 0)
}

internal fun eventPercent(value: Double?): String {
    if (value == null || !value.isFinite()) return "—"
    val percent = 100 * value
    return NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU"))
        .apply { maximumFractionDigits = if (percent > 0 && percent < 1) 1 else 0 }
        .format(percent) + "%"
}

internal fun eventDollars(v: Double): String =
    if (DisplayPrefs.masked) "••••"
    else "$" + NumberFormat.getIntegerInstance(Locale.forLanguageTag("ru-RU")).format(v)

internal fun eventCompact(value: Double): String {
    if (DisplayPrefs.masked) return "••••"
    val (scale, unit) =
        when {
            value >= 1e9 -> 1e9 to "B"
            value >= 1e6 -> 1e6 to "M"
            value >= 1e3 -> 1e3 to "K"
            else -> return eventDollars(value)
        }
    val number =
        NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU")).apply {
            maximumFractionDigits = 1
        }
    return "$" + number.format(value / scale) + unit
}

private fun eventDate(value: String, pattern: String) =
    runCatching {
            DateTimeFormatter.ofPattern(pattern, Locale.forLanguageTag("ru-RU"))
                .withZone(ZoneId.systemDefault())
                .format(Instant.parse(value))
        }
        .getOrDefault("")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EventHeader(
    e: JSONObject,
    watch: Watch?,
    allTags: Boolean,
    setTags: (Boolean) -> Unit,
    open: (String) -> Unit,
    titleModifier: Modifier = Modifier,
    shareThumbnail: Boolean = false,
) {
    val uri = LocalUriHandler.current
    // 3.22 (Palette): the cover's colour glows softly around it on the page
    val tint = rememberCoverTint(e.optString("image"))
    Row(Modifier.coverGlow(tint, 24.dp, 24.dp, 120.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val thumbnail = if (shareThumbnail) Modifier.marketHero(e.optString("slug")) else Modifier
        // 3.22 (Telephoto): the cover opens full screen
        ZoomablePicture(e.optString("image"), e.optString("title"), thumbnail) { RemoteImage(e.optString("image"), 48.dp, 12.dp, label = e.optString("title")) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tags = e.optJSONArray("tags").list()
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                tags.take(if (allTags) tags.size else 4).forEach { tag ->
                    EventChip(tag.optString("label")) {
                        open("/tags/" + Uri.encode(tag.optString("slug")))
                    }
                }
                if (tags.size > 4)
                    EventChip(if (allTags) "− Меньше" else "+${tags.size-4} ещё") {
                        setTags(!allTags)
                    }
            }
            Text(
                e.optString("title"),
                modifier = titleModifier,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = Nb.text,
                lineHeight = 25.sp,
            )
            Text(
                listOfNotNull(
                        eventDollars(e.optDouble("volume", 0.0)) + " объём",
                        eventDate(e.optString("end"), "d MMM yyyy").ifBlank { null },
                        e.portfolioValue("oi")?.let { eventCompact(it) + " открытый интерес" },
                    )
                    .joinToString("  ·  "),
                color = Nb.muted,
                fontSize = 12.sp,
            )
            if (e.optBoolean("closed")) Text("Закрыто", color = Nb.red)
            marketThinReason(e)?.let { reason ->
                val shape = RoundedCornerShape(11.dp)
                Row(Modifier.height(22.dp).clip(shape).background(PilotGold.copy(alpha = .1f))
                    .border(1.dp, PilotGold.copy(alpha = .28f), shape)
                    .siteDataTip("event-thin:" + e.optString("slug"), reason)
                    .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.size(6.dp).background(PilotGold.copy(alpha = .8f), shape))
                    Text("мало сделок", color = PilotGold, fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp)
                }
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        watch?.let {
            val shape = CircleShape
            MarketStar(it, modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                .background(Nb.cardTop, shape).border(1.dp, Nb.line, shape))
        }
        PilotButton("Polymarket", Modifier.weight(1f), glyph = "↗") {
            uri.openUri("https://polymarket.com/event/" + Uri.encode(e.optString("slug")))
        }
    }
}

@Composable
internal fun EventChip(label: String, selected: Boolean = false, dark: Boolean = false, toggle: Boolean = false, action: () -> Unit) {
    // Lab 11 «4б»: a well cell; the chosen one is raised white
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .then(when {
                selected -> Modifier.nbTile(shape, edge = 2.dp)
                dark -> Modifier.clip(shape).background(Color(0x14FFFFFF)).border(1.dp, Nb.heroLine, shape)
                else -> Modifier.nbWell(shape)
            })
            .then(if (toggle) Modifier.toggleable(selected, role = Role.Checkbox) { action() }
                else Modifier.clickable(role = Role.Button, onClick = action))
            .padding(horizontal = 11.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, fontSize = 12.sp, color = if (selected) Nb.text else if (dark) Nb.heroMuted else Nb.text2,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) }
}

internal fun remainingRulesLabel(lines: Int): String {
    val word = when {
        lines % 100 in 11..14 -> "строк"
        lines % 10 == 1 -> "строку"
        lines % 10 in 2..4 -> "строки"
        else -> "строк"
    }
    return "Показать ещё $lines $word"
}

@Composable
internal fun EventRules(e: JSONObject, expanded: Boolean, toggle: () -> Unit) {
    val rules = e.optString("rules")
    val source = e.optString("resolution").takeUnless { it == "null" }.orEmpty()
    val uri = LocalUriHandler.current
    val linked = source.startsWith("https://") || source.startsWith("http://")
    val short =
        rules.substringBefore("\n\n").trim().let {
            if (it.length > 600) it.take(600).substringBeforeLast(" ") + "…" else it
        }
    NbCard {
        Text("Как решится", color = Nb.text, fontWeight = FontWeight.Bold)
        Gap(10)
        if (source.isNotBlank())
            Text(
                "Источник: " + (if (linked) Uri.parse(source).host.orEmpty() else source),
                Modifier.clickable(enabled = linked) { uri.openUri(source) },
                color = Nb.text2,
                fontSize = 13.sp,
            )
        eventDate(e.optString("end"), "d MMMM 'в' HH:mm").takeIf(String::isNotEmpty)?.let {
            Text("Срок: $it", color = Nb.text2, fontSize = 13.sp)
        }
        Text(short, color = Nb.text2, fontSize = 13.sp)
        Gap(10)
        Text("Полные правила", color = Nb.muted, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
        // Measure the untruncated paragraph at its actual width so font scaling also updates the
        // count.
        val style =
            androidx.compose.material3.LocalTextStyle.current.copy(
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val count =
                measurer
                    .measure(
                        rules,
                        style = style,
                        constraints =
                            androidx.compose.ui.unit.Constraints(maxWidth = constraints.maxWidth),
                    )
                    .lineCount
            val duration = if (LocalStill.current) 0 else 380
            Column {
                Box(Modifier.animateContentSize(tween(duration, easing = CubicBezierEasing(.05f, .7f, .1f, 1f)))
                    .semantics { if (count > 3) stateDescription = if (expanded) "Показано полностью" else "Свёрнуто" }) {
                    Text(
                        rules,
                        color = Nb.text2,
                        style = style,
                        maxLines = if (expanded) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (count > 3) EventChip(if (expanded) "Свернуть" else remainingRulesLabel(count - 3), action = toggle)
            }
        }
    }
}

@Composable
internal fun EventTop(
    user: String,
    title: String?,
    figure: String?,
    home: () -> Unit,
    search: () -> Unit,
    notifications: () -> Unit,
    account: () -> Unit,
    toTop: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().background(Nb.bg).statusBarsPadding()) {
        PilotSiteTop(user, title != null, home, search, notifications, account)
        if (title != null)
            Box(Modifier.fillMaxWidth().padding(top = 5.dp, end = 52.dp)) {
                PortfolioCapsule(figure, label = title, toTop = toTop)
            }
    }
}
