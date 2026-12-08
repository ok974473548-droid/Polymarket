package com.kontur.market

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * 3.20: разделы сайта 1.51 в приложении — «Как торгует» и связанные кошельки в профиле трейдера, аналитика события
 * (объём за сутки, поток денег, другие площадки), экраны «Аналитика», «Календарь», «Вилки», «Мои кошельки».
 * Чистые функции ниже проверяются в Block320Test; данные — те же маршруты, что у сайта.
 */

// ─────────────────────────────── чистые функции ───────────────────────────────

/** Адрес кошелька: 0x и 40 шестнадцатеричных знаков — поиск открывает профиль трейдера. */
internal fun isWalletAddress(text: String): Boolean = Regex("^0x[0-9a-fA-F]{40}$").matches(text.trim())

internal fun shortAddress(a: String): String = if (a.length > 16) a.take(8) + "…" + a.takeLast(6) else a

/** Сделки по часам UTC → по часам телефона (сдвиг в часах, может быть отрицательным). */
internal fun localHours(utc: List<Int>, offsetHours: Int): List<Int> =
    List(24) { h -> utc.getOrElse(((h - offsetHours) % 24 + 24) % 24) { 0 } }

internal fun holdText(days: Double?): String = when {
    days == null || days.isNaN() -> "—"
    days < 1.0 / 24 -> "меньше часа"
    days < 1 -> "${(days * 24).roundToInt()} ч"
    else -> "${days.roundToInt()} дн."
}

internal fun perDayText(v: Double?): String = when {
    v == null || v.isNaN() -> "—"
    v >= 10 -> v.roundToInt().toString()
    else -> Fmt.oneDecimal(v)
}

/** Уровень связи кошельков: подпись и тон метки. */
internal fun linkLevel(level: String): Pair<String, BadgeTone> = when (level) {
    "strong" -> "сильная связь" to BadgeTone.ERROR
    "medium" -> "возможная связь" to BadgeTone.WARNING
    else -> "совпадение?" to BadgeTone.NEUTRAL
}

/** Почему кошелёк считается связанным — одной строкой. */
internal fun linkWhy(r: JSONObject): String = listOfNotNull(
    r.optInt("markets").takeIf { it > 0 }?.let { "$it общих рынков" },
    r.optInt("same").takeIf { it > 0 }?.let { "$it сделок рядом по времени" },
    r.optInt("counter").takeIf { it > 0 }?.let { "$it раз — напротив его сделок" },
    "общий источник денег".takeIf { (r.optJSONArray("funder")?.length() ?: 0) > 0 },
).joinToString(" · ")

internal fun yesNo(outcome: String): String = when (outcome) {
    "Yes" -> "Да"; "No" -> "Нет"; "Up" -> "Вверх"; "Down" -> "Вниз"; else -> outcome
}

internal data class FlowLine(val label: String, val bought: Double, val sold: Double, val net: Double)

/** Поток денег события: подпись строки — исход вопроса (у нескольких вопросов — вопрос и «Да/Нет»). */
internal fun flowLines(flow: JSONObject?, event: JSONObject?): List<FlowLine> {
    val contracts = event?.optJSONArray("contracts").list()
    return flow?.optJSONArray("rows").list()
        .filter { it.optDouble("bought", 0.0) + it.optDouble("sold", 0.0) > 0 }
        .take(6)
        .map { r ->
            val side = yesNo(r.optString("outcome"))
            val label = if (contracts.size > 1) {
                val c = contracts.firstOrNull { it.optString("condition") == r.optString("condition") }
                val name = c?.optString("label")?.ifBlank { null } ?: r.optString("title").ifBlank { r.optString("outcome") }
                "$name · $side"
            } else side
            FlowLine(label, r.optDouble("bought", 0.0), r.optDouble("sold", 0.0), r.optDouble("net", 0.0))
        }
}

internal fun flowSpan(flow: JSONObject): String =
    if (flow.optBoolean("partial")) "за последние ${Fmt.oneDecimal(flow.optDouble("hours", 0.0))} ч (${flow.optInt("trades")} сделок)"
    else "за 24 часа"

internal fun pairVenue(x: JSONObject): String {
    val o = x.optJSONObject("other") ?: JSONObject()
    return when (o.optString("venue")) {
        "kalshi" -> "Kalshi"
        "bookmaker" -> o.optString("book").ifBlank { "Букмекер" }
        else -> o.optString("venue")
    }
}

/** Разница цен «Да» в пунктах: «+7 п.», «−3 п.». */
internal fun gapText(gap: Double): String {
    val points = abs((gap * 100).roundToInt())
    return (if (points == 0) "" else if (gap > 0) "+" else "−") + "$points п."
}

internal fun arbPctText(pct: Double): String = Fmt.oneDecimal(pct * 100) + "%"

/** Как собрать вилку: что купить где, цена пары, прибыль, срок и годовые. */
internal fun arbHow(x: JSONObject): String? {
    val a = x.optJSONObject("arb") ?: return null
    val yesHere = a.optString("side") == "yes_pm"
    val other = if (x.optJSONObject("other")?.optString("venue") == "kalshi") "Kalshi" else "у букмекера"
    val days = a.optDouble("days", Double.NaN)
    val annual = if (a.isNull("annual")) Double.NaN else a.optDouble("annual", Double.NaN)
    return buildString {
        append("Купить «${if (yesHere) "Да" else "Нет"}» на Polymarket и «${if (yesHere) "Нет" else "Да"}» $other: ")
        append("$" + String.format(java.util.Locale.US, "%.3f", a.optDouble("cost")) + " за пару, выплата $1 → +" + Fmt.cents(a.optDouble("profit")) + " с пары")
        if (!days.isNaN() && days > 0) append(" · деньги заняты " + if (days < 2) "до суток" else "≈${days.roundToInt()} дн.")
        if (!annual.isNaN()) append(" · ≈" + Fmt.oneDecimal(annual * 100) + "% годовых")
    }
}

internal fun arbMeta(a: JSONObject): String {
    val counts = a.optJSONObject("counts") ?: JSONObject()
    val head = if (a.optDouble("at", 0.0) > 0)
        "Обновлено ${Fmt.ago(a.optDouble("at").toLong())} · сравнили ${counts.optInt("polymarket")} рынков Polymarket с ${counts.optInt("kalshi")} Kalshi" +
            (if (counts.optInt("bookmaker") > 0) " и ${counts.optInt("bookmaker")} у букмекеров" else "") +
            " · пар ${a.optInt("total")}, вилок ${a.optInt("arbs")}"
    else "Сравнение ещё не готово"
    val notes = a.optJSONArray("notes")?.let { n -> (0 until n.length()).map { n.optString(it) } }.orEmpty()
    return head + (if (a.optBoolean("bookmakers")) "" else " · букмекеры — с ключом The Odds API на сервере") +
        notes.joinToString("") { " · $it" }
}

/** Цвет индекса страха и жадности: красный — страх, зелёный — жадность. */
internal fun fngTone(v: Int): Color = when {
    v < 25 -> Nb.red
    v < 45 -> Color(0xFFD9792B)
    v <= 55 -> Nb.gold
    v <= 75 -> Color(0xFF3E9B5F)
    else -> Nb.green
}

/** События календаря по дням телефона: «Сегодня», «Завтра», «12 декабря, пт». */
internal fun calendarGroups(rows: List<JSONObject>, zone: ZoneId = ZoneId.systemDefault(),
                            today: LocalDate = LocalDate.now(zone)): List<Pair<String, List<JSONObject>>> {
    val months = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")
    val week = listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс")
    return rows.sortedBy { it.optDouble("end") }
        .groupBy { Instant.ofEpochSecond(it.optDouble("end").toLong()).atZone(zone).toLocalDate() }
        .map { (day, list) ->
            val label = when (day) {
                today -> "Сегодня"
                today.plusDays(1) -> "Завтра"
                else -> "${day.dayOfMonth} ${months[day.monthValue - 1]}, ${week[day.dayOfWeek.value - 1]}"
            }
            label to list
        }
}

internal fun clockText(epoch: Double, zone: ZoneId = ZoneId.systemDefault()): String {
    val t = Instant.ofEpochSecond(epoch.toLong()).atZone(zone)
    return "%02d:%02d".format(t.hour, t.minute)
}

/** Внешние портфели: строки ответа /api/external. */
internal data class ExtWallet(val id: Int, val venue: String, val venueName: String, val address: String, val label: String,
                              val error: String?, val value: Double?, val cost: Double?, val pnl: Double?, val at: Double,
                              val rows: List<JSONObject>)

internal fun extWallets(data: JSONObject?): List<ExtWallet> = data?.optJSONArray("wallets").list().map { w ->
    fun num(k: String) = if (w.isNull(k)) null else w.optDouble(k).takeIf { it.isFinite() }
    ExtWallet(w.optInt("id"), w.optString("venue"), w.optString("venue_name"), w.optString("address"), w.optString("label"),
        w.optString("error").takeIf { !w.isNull("error") && it.isNotBlank() }, num("value"), num("cost"), num("pnl"),
        w.optDouble("at", 0.0), w.optJSONArray("rows").list())
}

private fun JSONObject.numOrNull(k: String): Double? = if (isNull(k)) null else optDouble(k).takeIf { it.isFinite() }

// ─────────────────────────────── общие кусочки ───────────────────────────────

@Composable
private fun InsightTitle(text: String, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), color = Nb.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        trailing?.invoke()
    }
}

@Composable
private fun KeyValue(key: String, value: String, valueColor: Color = Nb.text) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(key, Modifier.weight(1f), color = Nb.muted, fontSize = 13.5.sp)
        Text(value, color = valueColor, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ShareBar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.height(8.dp).clip(RoundedCornerShape(4.dp)).background(Nb.well)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).clip(RoundedCornerShape(4.dp)).background(color))
    }
}

@Composable
private fun ListRow(title: String, note: String?, image: String?, side: String?, sideNote: String?, sideColor: Color = Nb.muted,
                    badge: Pair<String, BadgeTone>? = null, round: Boolean = false, onClick: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (image != null) RemoteImage(image, 38.dp, if (round) 19.dp else 9.dp, label = title)
        Column(Modifier.weight(1f)) {
            Text(title, color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!note.isNullOrBlank()) Text(note, color = Nb.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (side != null || badge != null) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (side != null) Text(side, color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (sideNote != null) Text(sideNote, color = sideColor, fontSize = 12.sp, maxLines = 1)
            if (badge != null) NbBadge(badge.first, badge.second)
        }
    }
}

private val insightPad = PaddingValues(horizontal = 14.dp, vertical = 12.dp)

@Composable
private fun InsightScreen(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = insightPad.withPanelInset(),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

// ─────────────────────────────── профиль трейдера ───────────────────────────────

/** «Как торгует»: стиль, темы по деньгам, цена входа, размер ставки, темп, часы сделок. */
@Composable
internal fun TraderBehaviourCard(api: Api, wallet: String, signedOut: () -> Unit) {
    val d = rememberLoad("behaviour", wallet, everySec = 600, onSignedOut = signedOut) {
        api.obj("/api/trader/behaviour?wallet=" + Uri.encode(wallet)).optJSONObject("data") ?: JSONObject()
    }
    TraderBehaviourPanel(d.data, d.error, d::refresh)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TraderBehaviourPanel(r: JSONObject?, error: String?, retry: () -> Unit,
                                  offsetHours: Int = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 3_600_000) {
    NbCard {
        InsightTitle("Как торгует")
        Gap(8)
        when {
            r == null && error != null -> NbErrorRow(error, retry)
            r == null -> Placeholder(150)
            r.optInt("positions") == 0 -> Text("Мало данных: у кошелька нет позиций.", color = Nb.muted, fontSize = 13.sp)
            else -> {
                val style = r.optJSONArray("style").list()
                if (style.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        style.forEach { s ->
                            NbBadge(s.optString("label"), BadgeTone.BRAND,
                                Modifier.siteDataTip("style:" + s.optString("label"), s.optString("why")))
                        }
                    }
                    Gap(10)
                }
                val topics = r.optJSONArray("topics").list().filter { it.optDouble("share") >= 0.01 }
                if (topics.isNotEmpty()) {
                    Text("Темы по деньгам", color = Nb.muted, fontSize = 12.sp)
                    Gap(4)
                    topics.take(6).forEach { t ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(t.optString("label"), Modifier.width(104.dp), color = Nb.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            ShareBar(max(0.02f, t.optDouble("share").toFloat()), Nb.brand, Modifier.weight(1f))
                            Text("${(t.optDouble("share") * 100).roundToInt()}%", Modifier.width(38.dp), color = Nb.text, fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                        }
                    }
                    Gap(10)
                }
                r.optJSONObject("price")?.optJSONObject("mix")?.let { mix ->
                    val parts = listOf(mix.optDouble("longshot", 0.0), mix.optDouble("middle", 0.0), mix.optDouble("favourite", 0.0))
                    if (parts.sum() > 0) {
                        Text("Цена входа", color = Nb.muted, fontSize = 12.sp)
                        Gap(4)
                        Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))) {
                            listOf(Nb.brand2, Nb.brand, Nb.brand3).forEachIndexed { i, c ->
                                if (parts[i] > 0) Box(Modifier.weight(parts[i].toFloat()).fillMaxHeight().background(c))
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("дешевле 25¢ · ${(parts[0] * 100).roundToInt()}%", color = Nb.muted, fontSize = 11.sp)
                            Text("${(parts[1] * 100).roundToInt()}%", color = Nb.muted, fontSize = 11.sp)
                            Text("дороже 75¢ · ${(parts[2] * 100).roundToInt()}%", color = Nb.muted, fontSize = 11.sp)
                        }
                        Gap(8)
                    }
                }
                val bet = r.optJSONObject("bet") ?: JSONObject()
                val pace = r.optJSONObject("pace") ?: JSONObject()
                val open = r.optJSONObject("open") ?: JSONObject()
                KeyValue("Обычная ставка", bet.numOrNull("median")?.let(Fmt::usd) ?: "—")
                KeyValue("Крупные (верхние 10%)", bet.numOrNull("p90")?.let { "от " + Fmt.usd(it) } ?: "—")
                KeyValue("Средняя цена входа", r.optJSONObject("price")?.numOrNull("avg_entry")?.let(Fmt::cents) ?: "—")
                KeyValue("Сделок в день", perDayText(pace.numOrNull("per_day")))
                KeyValue("Держит ставку", holdText(r.numOrNull("hold_days")))
                KeyValue("Продажи до развязки", r.numOrNull("sell_share")?.let { "${(it * 100).roundToInt()}% сделок" } ?: "—")
                KeyValue("Открыто ставок", if (open.optInt("count") > 0) "${open.optInt("count")} на ${Fmt.usd(open.optDouble("value", 0.0))}" else "нет")
                KeyValue("Последняя сделка", pace.numOrNull("last")?.let { Fmt.ago(it.toLong()) } ?: "—")
                val utc = r.optJSONArray("hours")?.let { h -> (0 until h.length()).map { h.optInt(it) } }.orEmpty()
                if (utc.any { it > 0 }) {
                    val hours = localHours(utc, offsetHours)
                    val peak = max(1, hours.max())
                    Gap(8)
                    Text("Когда торгует (ваше время)", color = Nb.muted, fontSize = 12.sp)
                    Gap(4)
                    Row(Modifier.fillMaxWidth().height(48.dp).semantics { contentDescription = "Сделки по часам" },
                        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        hours.forEach { n ->
                            Box(Modifier.weight(1f).fillMaxHeight(max(0.04f, n / peak.toFloat())).clip(RoundedCornerShape(2.dp))
                                .background(if (n == 0) Nb.well else Nb.brand))
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("0:00", "6:00", "12:00", "18:00", "23:00").forEach { Text(it, color = Nb.muted, fontSize = 11.sp) }
                    }
                }
            }
        }
    }
}

/** Связанные кошельки: ищутся по кнопке (до 10 секунд), со степенью связи. */
@Composable
internal fun TraderLinksCard(api: Api, wallet: String, signedOut: () -> Unit, open: (String) -> Unit) {
    var data by remember(wallet) { mutableStateOf<JSONObject?>(null) }
    var busy by remember(wallet) { mutableStateOf(false) }
    var error by remember(wallet) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun find() {
        busy = true; error = null
        scope.launch {
            try { data = api.obj("/api/trader/links?wallet=" + Uri.encode(wallet)).optJSONObject("data") ?: JSONObject() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: SignedOut) { signedOut() }
            catch (e: Exception) { error = e.message ?: "Не удалось проверить связи" }
            finally { busy = false }
        }
    }
    TraderLinksPanel(data, busy, error, ::find, open)
}

@Composable
internal fun TraderLinksPanel(r: JSONObject?, busy: Boolean, error: String?, find: () -> Unit, open: (String) -> Unit) {
    NbCard {
        InsightTitle("Связанные кошельки")
        Gap(6)
        if (r == null) {
            Text("Кто ставит на те же рынки рядом по времени, торгует напротив или получает деньги из того же источника.",
                color = Nb.muted, fontSize = 13.sp, lineHeight = 18.sp)
            Gap(10)
            if (error != null) { NbErrorRow(error, find); Gap(6) }
            NbSoftKey(if (busy) "Ищем… это до 10 секунд" else "Найти связанные кошельки", Modifier.fillMaxWidth(), enabled = !busy, busy = busy, onClick = find)
            return@NbCard
        }
        val rows = r.optJSONArray("rows").list()
        if (rows.isEmpty()) Text("Связанных кошельков не нашли: на ${r.optInt("checked")} рынках никто не торговал вместе с ним больше одного раза.",
            color = Nb.muted, fontSize = 13.sp, lineHeight = 18.sp)
        rows.take(12).forEachIndexed { i, x ->
            if (i > 0) HorizontalDivider(color = Nb.tileLine)
            val titles = x.optJSONArray("titles")?.let { t -> (0 until minOf(2, t.length())).map { t.optString(it) } }.orEmpty()
            ListRow(Fmt.nameOf(x.optString("name"), x.optString("wallet")),
                listOf(linkWhy(x), titles.joinToString(" · ")).filter { it.isNotBlank() }.joinToString("\n"),
                x.optString("image"), null, null, badge = linkLevel(x.optString("level")), round = true) {
                open("/traders/" + x.optString("wallet"))
            }
        }
        Gap(6)
        Text("Проверено рынков: ${r.optInt("checked")}, сделок кошелька: ${r.optInt("trades")}. " +
            if (r.optBoolean("funding")) "Источники денег сверены по сети Polygon." else "Общий источник денег проверяется, если на сервере задан ключ Etherscan.",
            color = Nb.muted, fontSize = 11.5.sp, lineHeight = 15.sp)
        val funders = r.optJSONArray("funders").list()
        if (funders.isNotEmpty()) {
            Gap(8)
            Text("Откуда приходили деньги", color = Nb.muted, fontSize = 12.sp)
            funders.forEach { f ->
                ListRow(shortAddress(f.optString("address")), null, null, Fmt.usd(f.optDouble("usd", 0.0)), null) {
                    open("/traders/" + f.optString("address"))
                }
            }
        }
    }
}

// ─────────────────────────────── событие ───────────────────────────────

/** Аналитика события: объём за сутки, ликвидность, открытый интерес и куда шли деньги по исходам. */
@Composable
internal fun EventInsights(api: Api, e: JSONObject, signedOut: () -> Unit, open: (String) -> Unit) {
    val id = e.optString("id")
    val slug = e.optString("slug")
    val flow = rememberLoad("flow", id, everySec = 120, onSignedOut = signedOut) {
        if (id.isBlank()) null else api.obj("/api/event-flow?event_id=" + Uri.encode(id)).optJSONObject("data")
    }
    val pairs = rememberLoad("pairs", slug, everySec = 300, onSignedOut = signedOut) {
        if (slug.isBlank()) emptyList() else (api.get("/api/arbitrage?slug=" + Uri.encode(slug)) as? JSONObject)?.optJSONArray("rows").list()
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        EventAnalyticsPanel(e, flow.data, flow.error, flow.busy)
        val rows = pairs.data.orEmpty()
        if (rows.isNotEmpty()) EventVenuesPanel(rows)
    }
}

@Composable
internal fun EventAnalyticsPanel(e: JSONObject, flow: JSONObject?, error: String?, busy: Boolean) {
    NbCard {
        InsightTitle("Аналитика")
        Gap(8)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Figure("Объём за 24 ч", e.numOrNull("volume24h")?.let(Fmt::compact) ?: "—", Modifier.weight(1f))
            Figure("Ликвидность", e.numOrNull("liquidity")?.let(Fmt::compact) ?: "—", Modifier.weight(1f))
            Figure("Откр. интерес", e.numOrNull("oi")?.let(Fmt::compact) ?: "—", Modifier.weight(1f))
        }
        Gap(12)
        val lines = flowLines(flow, e)
        when {
            flow == null && (busy || error == null) -> Placeholder(100)
            flow == null -> Text("Поток денег сейчас недоступен", color = Nb.muted, fontSize = 13.sp)
            lines.isEmpty() -> Text("За сутки сделок не было", color = Nb.muted, fontSize = 13.sp)
            else -> {
                Text("Куда шли деньги " + flowSpan(flow), color = Nb.muted, fontSize = 12.sp,
                    modifier = Modifier.siteDataTip("flow-help", "Сделки по инициатору: «купили» — кто брал исход по цене продавца, «продали» — кто отдавал по цене покупателя. Чистый поток — разница."))
                Gap(6)
                val peak = lines.maxOf { max(it.bought, it.sold) }.coerceAtLeast(1.0)
                lines.forEach { l ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(l.label, Modifier.weight(1.1f), color = Nb.text, fontSize = 12.5.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            ShareBar((l.bought / peak).toFloat(), Nb.green)
                            ShareBar((l.sold / peak).toFloat(), Nb.red)
                        }
                        Text((if (l.net >= 0) "+" else "−") + Fmt.compact(abs(l.net)), Modifier.widthIn(min = 72.dp),
                            color = if (l.net >= 0) Nb.green else Nb.red, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Dot(Nb.green); Text("купили", color = Nb.muted, fontSize = 11.5.sp)
                    Dot(Nb.red); Text("продали", color = Nb.muted, fontSize = 11.5.sp)
                    Spacer(Modifier.weight(1f))
                    Text("всего " + Fmt.compact(flow.optDouble("total", 0.0)), color = Nb.muted, fontSize = 11.5.sp)
                }
            }
        }
    }
}

@Composable
private fun Dot(color: Color) = Box(Modifier.size(8.dp).clip(CircleShape).background(color))

@Composable
internal fun EventVenuesPanel(rows: List<JSONObject>) {
    NbCard {
        InsightTitle("На других площадках")
        Text("Тот же вопрос на Kalshi (и у букмекеров, если подключён ключ). Сопоставление по словам: сверьте правила обеих площадок.",
            color = Nb.muted, fontSize = 12.sp, lineHeight = 16.sp)
        Gap(4)
        rows.take(6).forEachIndexed { i, x ->
            if (i > 0) HorizontalDivider(color = Nb.tileLine)
            PairRow(x)
        }
    }
}

/** Пара вопросов: вопрос на другой площадке, цены «Да», совпадение, разница в пунктах и метка вилки. */
@Composable
internal fun PairRow(x: JSONObject) {
    val uri = LocalUriHandler.current
    val other = x.optJSONObject("other") ?: JSONObject()
    val pm = x.optJSONObject("pm") ?: JSONObject()
    val venue = pairVenue(x)
    val gap = x.optDouble("gap", 0.0)
    val url = other.optString("url")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .clickable(enabled = url.startsWith("https://"), onClickLabel = "Открыть на $venue") { uri.openUri(url) }
        .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(other.optString("title") + other.optString("label").takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                color = Nb.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text("$venue: «Да» ${Fmt.cents(other.optDouble("yes_ask", 0.0))} · здесь ${Fmt.cents(pm.optDouble("yes_ask", 0.0))} · совпадение ${(x.optDouble("match") * 100).roundToInt()}%",
                color = Nb.muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(gapText(gap), color = if (abs(gap) >= 0.05) (if (gap > 0) Nb.green else Nb.red) else Nb.text,
                fontSize = 14.sp, fontWeight = FontWeight.Bold)
            x.optJSONObject("arb")?.let { NbBadge("вилка +" + arbPctText(it.optDouble("pct")), BadgeTone.SUCCESS) }
        }
    }
}

// ─────────────────────────────── экраны ───────────────────────────────

/** Аналитика: индекс страха и жадности, входы в разделы, что решится за сутки, самые большие расхождения. */
@Composable
internal fun AnalyticsScreen(api: Api, signedOut: () -> Unit, open: (String) -> Unit) {
    val fng = rememberLoad("fng", everySec = 900, onSignedOut = signedOut) { api.obj("/api/fear-greed").optJSONObject("data") }
    val soon = rememberLoad("soon", everySec = 300, onSignedOut = signedOut) {
        api.obj("/api/calendar?days=1").optJSONObject("data")?.optJSONArray("rows").list()
            .sortedByDescending { it.optDouble("volume24h", 0.0) }.take(6)
    }
    val gaps = rememberLoad("gaps", everySec = 300, onSignedOut = signedOut) {
        (api.get("/api/arbitrage?only=gap&min_match=0.6") as? JSONObject) ?: JSONObject()
    }
    InsightScreen {
        item("fng") {
            when (val f = fng.data) {
                null -> if (fng.error != null) NbCard { Text("Индекс сейчас недоступен", color = Nb.muted, fontSize = 13.sp) } else Placeholder(230)
                else -> FearGreedCard(f)
            }
        }
        item("hub") {
            val arbs = gaps.data?.optInt("arbs") ?: 0
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HubTile(Ic.Clock, "Календарь", "Что решится в ближайшие дни", Modifier.weight(1f)) { open("/calendar") }
                    HubTile(Ic.Bolt, "Вилки", if (arbs > 0) "$arbs вилок сейчас" else "Polymarket против Kalshi", Modifier.weight(1f)) { open("/arbitrage") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HubTile(Ic.Bank, "Мои кошельки", "Позиции на Polymarket и Limitless", Modifier.weight(1f)) { open("/wallets") }
                    HubTile(Ic.Search, "Любой кошелёк", "Профиль и связи по адресу 0x…", Modifier.weight(1f)) { open("/search") }
                }
            }
        }
        item("soon") {
            if (soon.data != null || soon.error == null) NbCard {
                InsightTitle("Решится в ближайшие 24 часа") { NbSoftKey("Все", small = true) { open("/calendar?days=1") } }
                Gap(4)
                val rows = soon.data
                when {
                    rows == null -> Placeholder(180)
                    rows.isEmpty() -> Text("В ближайшие сутки ничего не решается", color = Nb.muted, fontSize = 13.sp)
                    else -> rows.forEachIndexed { i, x -> if (i > 0) HorizontalDivider(color = Nb.tileLine); CalendarRow(x, open) }
                }
            }
        }
        item("gaps") {
            if (gaps.data != null || gaps.error == null) NbCard {
                InsightTitle("Самые большие расхождения") { NbSoftKey("Все", small = true) { open("/arbitrage?only=gap") } }
                Gap(4)
                val a = gaps.data
                val rows = a?.optJSONArray("rows").list().sortedByDescending { abs(it.optDouble("gap", 0.0)) }.take(4)
                when {
                    a == null -> Placeholder(150)
                    rows.isEmpty() -> Text(a.optJSONArray("notes")?.optString(0)?.ifBlank { null } ?: "Заметных расхождений нет",
                        color = Nb.muted, fontSize = 13.sp)
                    else -> rows.forEachIndexed { i, x -> if (i > 0) HorizontalDivider(color = Nb.tileLine); PairRow(x) }
                }
            }
        }
    }
}

@Composable
private fun HubTile(icon: ImageVector, title: String, note: String, modifier: Modifier, onClick: () -> Unit) {
    NbCard(modifier.heightIn(min = 112.dp), onClick = onClick, contentPadding = PaddingValues(14.dp)) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Nb.brandSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(19.dp), tint = Nb.brandText)
        }
        Gap(8)
        Text(title, color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(note, color = Nb.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun FearGreedCard(f: JSONObject) {
    val value = f.optInt("value")
    val tone = fngTone(value)
    NbCard {
        InsightTitle("Страх и жадность")
        Gap(6)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Canvas(Modifier.size(132.dp, 76.dp).semantics { contentDescription = "Индекс $value из 100" }) {
                val stroke = 11.dp.toPx()
                val r = size.width / 2 - stroke
                val center = Offset(size.width / 2, size.height - 6.dp.toPx())
                drawArc(Brush.horizontalGradient(listOf(Nb.red, Nb.gold, Nb.green)), 180f, 180f, false,
                    Offset(center.x - r, center.y - r), Size(r * 2, r * 2), style = Stroke(stroke, cap = StrokeCap.Round))
                val angle = Math.toRadians(180.0 + value * 1.8)
                val tip = Offset(center.x + (r - stroke) * kotlin.math.cos(angle).toFloat(), center.y + (r - stroke) * kotlin.math.sin(angle).toFloat())
                drawLine(Nb.text, center, tip, 3.dp.toPx(), StrokeCap.Round)
                drawCircle(Nb.text, 5.dp.toPx(), center)
            }
            Column {
                Text(value.toString(), color = tone, fontSize = 40.sp, fontWeight = FontWeight.Bold, lineHeight = 42.sp)
                Text(f.optString("mood"), color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("крипторынок · из 100", color = Nb.muted, fontSize = 12.sp)
            }
        }
        Gap(10)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("day" to "Вчера", "week" to "Неделю назад", "month" to "Месяц назад").forEach { (k, label) ->
                val old = if (f.isNull(k) || !f.has(k)) null else f.optInt(k)
                val diff = old?.let { value - it }
                Column(Modifier.weight(1f)) {
                    Text(label, color = Nb.muted, fontSize = 12.sp, maxLines = 1)
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(old?.toString() ?: "—", color = Nb.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        if (diff != null) Text((if (diff >= 0) "+" else "−") + abs(diff), color = if (diff >= 0) Nb.green else Nb.red, fontSize = 12.sp)
                    }
                }
            }
        }
        val pts = f.optJSONArray("history").list().map { it.optDouble("value", 0.0) }
        if (pts.size > 2) {
            Gap(10)
            Canvas(Modifier.fillMaxWidth().height(44.dp).semantics { contentDescription = "Индекс за 30 дней" }) {
                val path = Path()
                pts.forEachIndexed { i, v ->
                    val x = i / (pts.size - 1f) * size.width
                    val y = size.height - (v / 100f).toFloat() * size.height
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, Nb.brand, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        Gap(6)
        Text(f.optString("about").ifBlank { "Настроение крипторынка по данным alternative.me." } + " Это настроение крипторынка, не Polymarket.",
            color = Nb.muted, fontSize = 11.5.sp, lineHeight = 15.sp)
    }
}

@Composable
internal fun CalendarRow(x: JSONObject, open: (String) -> Unit) {
    val top = x.optJSONArray("top").list().firstOrNull { !it.isNull("price") && it.has("price") }
    val note = (top?.let { "${it.optString("name")} ${Fmt.cents(it.optDouble("price"))} · " } ?: "") + Fmt.compact(x.optDouble("volume24h", 0.0)) + " за сутки"
    ListRow(x.optString("title"), note, x.optString("image"), Fmt.until(x.optDouble("end")), clockText(x.optDouble("end"))) {
        open(marketRoute(x.optString("slug")))
    }
}

private val calendarSpans = listOf("1" to "Сутки", "3" to "3 дня", "7" to "Неделя", "30" to "Месяц")

/** Календарь: открытые события, которые заканчиваются в ближайшие дни, по дням. */
@Composable
internal fun CalendarScreen(api: Api, route: String, replace: (String) -> Unit, signedOut: () -> Unit, open: (String) -> Unit) {
    var days by rememberSaveable(route) {
        mutableStateOf(Uri.parse(route).getQueryParameter("days")?.takeIf { d -> calendarSpans.any { it.first == d } } ?: "7")
    }
    val cal = rememberLoad("calendar", days, everySec = 300, onSignedOut = signedOut) {
        api.obj("/api/calendar?days=$days").optJSONObject("data")?.optJSONArray("rows").list()
    }
    val groups = remember(cal.data) { calendarGroups(cal.data.orEmpty()) }
    InsightScreen {
        item("head") {
            BrowseHeading("Календарь", "Что решится в ближайшие дни — по времени окончания.")
            Gap(10)
            SiteSegment(calendarSpans.map { it.second }, calendarSpans.indexOfFirst { it.first == days }) { i ->
                days = calendarSpans[i].first
                replace(siteWithQuery(route, "days" to days))
            }
        }
        when {
            cal.data == null -> item("wait") { if (cal.error != null) NbErrorRow(cal.error!!, cal::refresh) else Placeholder(320) }
            groups.isEmpty() -> item("none") { Empty("Ничего не решается", "В выбранный срок открытых событий с окончанием нет.") }
            else -> groups.forEach { (day, rows) ->
                item("d:$day") {
                    NbCard {
                        InsightTitle(day) { Text("${rows.size}", color = Nb.muted, fontSize = 13.sp) }
                        rows.forEachIndexed { i, x -> if (i > 0) HorizontalDivider(color = Nb.tileLine); CalendarRow(x, open) }
                    }
                }
            }
        }
    }
}

private val arbModes = listOf("arb" to "Вилки", "gap" to "Расхождения", "all" to "Все пары")

/** Вилки и расхождения с Kalshi и букмекерами — только сравнение, сделки здесь не совершаются. */
@Composable
internal fun ArbitrageScreen(api: Api, route: String, replace: (String) -> Unit, signedOut: () -> Unit, open: (String) -> Unit) {
    var mode by rememberSaveable(route) {
        mutableStateOf(Uri.parse(route).getQueryParameter("only")?.takeIf { m -> arbModes.any { it.first == m } } ?: "arb")
    }
    val a = rememberLoad("arbitrage", mode, everySec = 60, onSignedOut = signedOut) {
        (api.get("/api/arbitrage?only=" + if (mode == "all") "" else mode) as? JSONObject) ?: JSONObject()
    }
    val rows = a.data?.optJSONArray("rows").list()
    InsightScreen {
        item("head") {
            BrowseHeading("Вилки и расхождения")
            Gap(8)
            NbCard {
                Text("Ищем тот же вопрос на Kalshi и сравниваем цены. Вилка — когда «Да» на одной площадке и «Нет» на другой вместе дешевле $1 с комиссиями обеих: один из исходов заплатит $1.",
                    color = Nb.text, fontSize = 13.sp, lineHeight = 18.sp)
                Gap(6)
                Text("Пары подбираются по словам вопроса — правила площадок могут отличаться (даты, источник). Проверьте обе страницы, прежде чем верить вилке. Сделки здесь не совершаются.",
                    color = Nb.muted, fontSize = 12.sp, lineHeight = 16.sp)
            }
            Gap(10)
            SiteSegment(arbModes.map { it.second }, arbModes.indexOfFirst { it.first == mode }) { i ->
                mode = arbModes[i].first
                replace(siteWithQuery(route, "only" to mode))
            }
            a.data?.let { Gap(6); Text(arbMeta(it), color = Nb.muted, fontSize = 11.5.sp, lineHeight = 15.sp) }
        }
        when {
            a.data == null -> item("wait") { if (a.error != null) NbErrorRow(a.error!!, a::refresh) else Placeholder(320) }
            rows.isEmpty() -> item("none") {
                Empty(if (mode == "arb") "Вилок сейчас нет" else "Пар пока нет",
                    if (mode == "arb") "Это нормально: площадки быстро выравнивают цены. Посмотрите расхождения."
                    else a.data?.optJSONArray("notes")?.optString(0).orEmpty())
            }
            else -> items(rows, key = { (it.optJSONObject("pm")?.optString("condition") ?: "") + ":" + (it.optJSONObject("other")?.optString("id") ?: it.hashCode()) }) { x ->
                val pm = x.optJSONObject("pm") ?: JSONObject()
                NbCard {
                    Text("Polymarket: " + pm.optString("title") + pm.optString("label").takeIf { it.isNotBlank() && !pm.optString("title").contains(it) }?.let { " · $it" }.orEmpty(),
                        Modifier.clickable(enabled = pm.optString("slug").isNotBlank(), role = Role.Button) { open(marketRoute(pm.optString("slug"))) },
                        color = Nb.brandText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    PairRow(x)
                    arbHow(x)?.let { Text(it, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Nb.green.copy(alpha = .10f)).padding(10.dp),
                        color = Nb.text, fontSize = 12.sp, lineHeight = 16.sp) }
                }
            }
        }
    }
}

/** Мои кошельки: портфели на Polymarket и Limitless по публичному адресу — только чтение, ключи не нужны. */
@Composable
internal fun WalletsScreen(api: Api, signedOut: () -> Unit, open: (String) -> Unit) {
    val ctx = LocalContext.current
    val board = LocalUndo.current
    val scope = rememberCoroutineScope()
    val d = rememberLoad("external", everySec = 60, onSignedOut = signedOut) { api.obj("/api/external") }
    var hidden by remember { mutableStateOf(setOf<Int>()) }
    var venue by rememberSaveable { mutableStateOf("polymarket") }
    var address by rememberSaveable { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    val data = d.data
    val wallets = extWallets(data).filter { it.id !in hidden }
    fun add() {
        adding = true
        scope.launch {
            try {
                api.post("/api/external/add", JSONObject().put("venue", venue).put("address", address.trim()).put("label", label.trim()))
                address = ""; label = ""
                d.refresh()
                board.tell(ctx, "Кошелёк подключён")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: SignedOut) { signedOut() }
            catch (e: Exception) { board.tell(ctx, e.message ?: "Не удалось подключить", error = true) }
            finally { adding = false }
        }
    }
    fun remove(w: ExtWallet) {
        hidden = hidden + w.id
        board.offerOrCommit("Кошелёк отключён", { hidden = hidden - w.id }) {
            scope.launch {
                try { api.post("/api/external/remove", JSONObject().put("id", w.id)); d.refresh() }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: SignedOut) { signedOut() }
                catch (e: Exception) { hidden = hidden - w.id; board.tell(ctx, e.message ?: "Не удалось отключить", error = true) }
            }
        }
    }
    InsightScreen {
        item("head") { BrowseHeading("Мои кошельки", "Позиции на других площадках рядом с виртуальными счетами.") }
        when {
            data == null -> item("wait") { if (d.error != null) NbErrorRow(d.error!!, d::refresh) else Placeholder(240) }
            wallets.isEmpty() -> item("none") {
                Empty("Нет подключённых кошельков", "Добавьте адрес своего кошелька Polymarket или Limitless — позиции появятся здесь.")
            }
            else -> {
                item("total") {
                    val t = data.optJSONObject("total") ?: JSONObject()
                    NbCard {
                        Text("На всех площадках · ${wallets.size} кошел.", color = Nb.muted, fontSize = 12.sp)
                        Gap(6)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Figure("Стоимость", Fmt.usd(t.optDouble("value", 0.0)), Modifier.weight(1f))
                            Figure("Вложено", Fmt.usd(t.optDouble("cost", 0.0)), Modifier.weight(1f))
                            val pnl = t.optDouble("pnl", 0.0)
                            Figure("Итог", Fmt.signedUsd(pnl), Modifier.weight(1f), if (pnl >= 0) Nb.green else Nb.red)
                        }
                    }
                }
                items(wallets, key = { "w:${it.id}" }) { w -> ExtWalletCard(w, open) { remove(w) } }
            }
        }
        if (data != null) item("add") {
            NbCard {
                InsightTitle("Подключить кошелёк")
                Gap(8)
                val venues = data.optJSONArray("venues").list().map { it.optString("id") to it.optString("name") }
                    .ifEmpty { listOf("polymarket" to "Polymarket", "limitless" to "Limitless") }
                SiteSegment(venues.map { it.second }, venues.indexOfFirst { it.first == venue }.coerceAtLeast(0)) { venue = venues[it].first }
                Gap(8)
                val valid = isWalletAddress(address)
                OutlinedTextField(address, { address = it.trim() }, Modifier.fillMaxWidth(), singleLine = true, colors = nbFieldColors(),
                    label = { Text("Адрес кошелька 0x…") }, isError = address.isNotBlank() && !valid,
                    supportingText = if (address.isNotBlank() && !valid) ({ Text("Адрес — 0x и 40 знаков") }) else null,
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp))
                OutlinedTextField(label, { label = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true, colors = nbFieldColors(),
                    label = { Text("Название, необязательно") })
                Gap(10)
                NbKey(if (adding) "Читаем позиции…" else "Подключить", Modifier.fillMaxWidth(), enabled = valid && !adding, onClick = ::add)
                Gap(8)
                Text(data.optString("note"), color = Nb.muted, fontSize = 11.5.sp, lineHeight = 15.sp)
            }
        }
    }
}

@Composable
internal fun ExtWalletCard(w: ExtWallet, open: (String) -> Unit, remove: () -> Unit) {
    val uri = LocalUriHandler.current
    NbCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(w.label.ifBlank { w.venueName }, color = Nb.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(shortAddress(w.address), color = Nb.muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            }
            NbBadge(w.venueName, BadgeTone.BRAND)
            NbClose(remove, label = "Отключить кошелёк", size = 40.dp)
        }
        Gap(8)
        if (w.error != null && w.value == null) Text("Не удалось прочитать: ${w.error}", color = Nb.muted, fontSize = 13.sp)
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Figure("Стоимость", Fmt.usd(w.value ?: 0.0), Modifier.weight(1f))
            Figure("Вложено", Fmt.usd(w.cost ?: 0.0), Modifier.weight(1f))
            Figure("Итог", Fmt.signedUsd(w.pnl ?: 0.0), Modifier.weight(1f), if ((w.pnl ?: 0.0) >= 0) Nb.green else Nb.red)
        }
        if (w.rows.isEmpty() && w.value != null) { Gap(6); Text("Открытых позиций нет", color = Nb.muted, fontSize = 13.sp) }
        w.rows.take(20).forEach { p ->
            HorizontalDivider(color = Nb.tileLine)
            val pnl = p.optDouble("pnl", 0.0)
            val slug = p.optString("slug")
            val url = p.optString("url")
            ListRow(p.optString("title"),
                "«${yesNo(p.optString("outcome"))}» · ${Fmt.shares(p.optDouble("shares", 0.0))} акц. по ${p.numOrNull("avg")?.let(Fmt::cents) ?: "—"} → ${p.numOrNull("price")?.let(Fmt::cents) ?: "—"}" +
                    if (p.optBoolean("closed")) " · решён" else "",
                p.optString("image"), Fmt.usd(p.optDouble("value", 0.0)), Fmt.signedUsd(pnl), if (pnl >= 0) Nb.green else Nb.red,
                onClick = when {
                    slug.isNotBlank() -> ({ open(marketRoute(slug)) })
                    url.startsWith("https://") -> ({ uri.openUri(url) })
                    else -> null
                })
        }
        if (w.venue == "polymarket") {
            Gap(6)
            NbSoftKey("Профиль трейдера", Modifier.fillMaxWidth(), small = true) { open("/traders/" + w.address) }
        }
        if (w.at > 0) { Gap(4); Text("Обновлено " + Fmt.ago(w.at.toLong()), color = Nb.muted, fontSize = 11.5.sp) }
    }
}
