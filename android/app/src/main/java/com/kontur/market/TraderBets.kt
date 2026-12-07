package com.kontur.market

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.*
import org.json.JSONObject

internal data class TraderBet(
    val shares: Double,
    val stake: Double,
    val value: Double,
    val result: Double,
    val payout: Double,
    val fate: String,
)

internal fun traderBet(r: JSONObject, open: Boolean): TraderBet {
    val shares = r.optDouble(if (open) "current_size" else "total_size", 0.0)
    val entry = r.optDouble("avg_price", 0.0)
    val stake = if (open) r.portfolioValue("total_cost_usdc") ?: entry * shares else entry * shares
    val price = r.portfolioValue("current_price")
    if (open) {
        val value = r.optDouble("current_value", 0.0)
        val fate =
            when {
                price != null && price >= .995 -> "won"
                price != null && price <= .005 -> "lost"
                else -> "live"
            }
        return TraderBet(
            shares,
            stake,
            value,
            value - stake,
            if (fate == "lost") 0.0 else shares,
            fate,
        )
    }
    val pnl = r.portfolioValue("total_pnl") ?: r.optDouble("realized_pnl", 0.0)
    val fate =
        when {
            price != null && price >= .99 -> "won"
            price != null && price <= .01 -> "lost"
            else -> "sold"
        }
    return TraderBet(shares, stake, maxOf(0.0, stake + pnl), pnl, 0.0, fate)
}

@Composable
internal fun TraderSearch(value: String, set: (String) -> Unit, placeholder: String) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.fillMaxWidth()
            .background(Nb.bg2, shape)
            .border(1.dp, Nb.line, shape)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        if (value.isEmpty()) Text(placeholder, color = Nb.muted, fontSize = 14.sp)
        BasicTextField(
            value,
            set,
            Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = TextStyle(color = Nb.text, fontSize = 14.sp),
            cursorBrush = SolidColor(Nb.brand),
        )
    }
}

@Composable
internal fun TraderBetControls(
    status: String,
    setStatus: (String) -> Unit,
    filter: String,
    setFilter: (String) -> Unit,
    sort: String,
    setSort: (String) -> Unit,
) {
    SiteOptions(listOf("OPEN" to "Открытые", "CLOSED" to "Закрытые"), status, select = setStatus)
    Gap(6)
    TraderSearch(filter, setFilter, "Найти рынок")
    Gap(4)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Сначала", color = Nb.muted, fontSize = 12.sp)
        Spacer(Modifier.width(8.dp))
        NbSelect(
            listOf(
                "CURRENT_VALUE" to if (status == "OPEN") "дорогие сейчас" else "крупные",
                "TOTAL_PNL" to "прибыльные",
                "TIMESTAMP" to "новые",
            ),
            sort,
            setSort,
            label = "Сначала",
        )
    }
}

@Composable
internal fun TraderEmpty(title: String, body: String) {
    NbCard {
        SectionTitle(title)
        Text(body, color = Nb.muted, fontSize = 13.sp)
    }
}

@Composable
private fun TraderCell(
    label: String,
    value: String,
    detail: String = "",
    tone: androidx.compose.ui.graphics.Color = Nb.text,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    tap: (() -> Unit)? = null,
    how: (() -> HowCounted?)? = null,
) {
    Column(modifier.then(if (how != null) Modifier.howCounted(tap, how) else Modifier).padding(4.dp), horizontalAlignment = if (big) Alignment.CenterHorizontally else Alignment.Start) {
        Text(label, color = Nb.muted, fontSize = 11.sp, lineHeight = 14.sp)
        Text(
            value,
            color = tone,
            fontFamily = if (big) Display else null,
            fontSize = if (big) 16.sp else 15.sp,
            maxLines = 1,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.sp,
        )
        if (detail.isNotEmpty())
            Text(detail, color = Nb.muted, fontSize = 10.sp, lineHeight = 13.sp)
    }
}

internal fun traderTimes(x: Double) = "×" + traderNumber(x, if (x >= 10) 0 else 1)

@Composable
internal fun TraderBetSummary(rows: List<JSONObject>, open: Boolean, more: Boolean) {
    if (rows.isEmpty()) return
    val figs = rows.map { traderBet(it, open) }
    val stake = figs.sumOf { it.stake }
    val value = figs.sumOf { it.value }
    val result = figs.sumOf { it.result }
    val payout = figs.sumOf { it.payout }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NbCard(Modifier.weight(1f)) {
                TraderCell(
                    "Поставлено",
                    traderMoney(stake),
                    "${rows.size}${if(more)"+" else ""} ${if(open)"открытых" else "закрытых"}",
                )
            }
            NbCard(Modifier.weight(1f)) {
                TraderCell(
                    if (open) "Стоит сейчас" else "Получено",
                    traderMoney(value),
                    if (open) traderMoney(value - stake, true) + " к поставленному"
                    else "${figs.count{it.fate=="won"}} из ${figs.size} сыграли",
                )
            }
        }
        NbCard {
            TraderCell(
                if (open) "При выигрыше" else "Итог",
                if (open) traderMoney(payout) else traderMoney(result, true),
                if (open)
                    "если сыграют все нерешённые исходы" +
                        (if (stake > 0 && payout > 0) " · " + traderTimes(payout / stake) else "")
                else if (stake > 0) Fmt.signedPct(result / stake) + " к поставленному" else "",
                if (open) Nb.text else Nb.sign(result),
            )
        }
    }
}

internal data class TraderPriceBin(val index: Int, val count: Int) {
    val band get() = "${index * 10}–${index * 10 + 10}¢"
    val detail get() = "$band: $count"
}

internal fun traderEntryBins(rows: List<JSONObject>): List<TraderPriceBin> {
    val bins = IntArray(10)
    rows.forEach { r ->
        val price = r.portfolioValue("avg_price")?.takeIf { it >= 0 } ?: return@forEach
        bins[(price * 10).toInt().coerceAtMost(9)]++
    }
    return bins.mapIndexed(::TraderPriceBin)
}

@Composable
internal fun TraderEntryHistogram(rows: List<JSONObject>) {
    val bins = traderEntryBins(rows)
    val count = bins.sumOf { it.count }
    if (count < 5) return
    val label =
        when {
            bins.drop(7).sumOf { it.count } > .55 * count -> "чаще берёт фаворитов 70–99¢"
            bins.take(3).sumOf { it.count } > .45 * count -> "часто ставит на аутсайдеров до 30¢"
            else -> "входит по разным ценам"
        }
    val maximum = bins.maxOf { it.count }
    NbCard {
        Text("Цена входа · $label", color = Nb.muted, fontSize = 12.sp)
        Row(
            Modifier.fillMaxWidth().height(56.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            bins.forEach { bin ->
                val height = (56.dp * (bin.count.toFloat() / maximum)).coerceAtLeast(2.dp)
                Box(Modifier.weight(1f).height(height)
                    .siteDataTip("trader-entry-${bin.index}", bin.detail)
                    .semantics { contentDescription = bin.band }
                    .background(if (bin.index >= 7) PilotGold else Nb.brand.copy(alpha = .55f),
                        RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
            }
        }
        Row {
            Text("0¢", Modifier.weight(1f), color = Nb.muted, fontSize = 11.sp)
            Text("50¢", Modifier.weight(1f), color = Nb.muted, fontSize = 11.sp)
            Text("$1", color = Nb.muted, fontSize = 11.sp)
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun TraderBetRow(r: JSONObject, open: Boolean, event: (String) -> Unit) {
    val f = traderBet(r, open)
    val price = r.portfolioValue("current_price")
    val entry = r.portfolioValue("avg_price")
    val slug = r.optString("event_slug").takeIf(String::isNotBlank)
    val fate = when (f.fate) { "won" -> "Сыграла"; "lost" -> "Не сыграла"; else -> "Продана" }
    // Lab 11 «14б»: a small ticket — the bet on the left, a tear line, the payout (or the result) on the right
    val peek = LocalPeek.current
    val condition = r.optString("condition_id").takeIf(String::isNotBlank)
    val side = r.optInt("outcome_index", 0)
    // Ж11: swipe right repeats the bet — the ticket opens on the same side; a hold peeks at the market.
    val repeat = { slug?.let { event(marketRoute(it, condition, side, ticket = true)) }; Unit }
    SwipeRow("На рынок", { slug?.let(event) }, if (open && slug != null && condition != null) "Повторить" else "", repeat,
        enabled = slug != null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 3.dp).eventLinkPreview(slug?.let { marketRoute(it) })
        .nbTile(RoundedCornerShape(18.dp))
        .combinedClickable(onLongClickLabel = "Коротко о рынке",
            onLongClick = { slug?.let { s -> (peek ?: event)(marketRoute(s)) } }) { slug?.let(event) }
        .height(IntrinsicSize.Min)) {
        Column(Modifier.weight(1f).padding(if (SettingsDensity.enabled) 9.dp else 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RemoteImage(r.optString("icon"), 40.dp, 9.dp)
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(r.optString("title"), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        eventOutcome(r.optString("outcome")) +
                            "   " +
                            Fmt.shares(f.shares) +
                            " акций · вход " +
                            (entry?.let(Fmt::cents) ?: "—") +
                            (if (open) " · сейчас " + (price?.let(Fmt::cents) ?: "—")
                            else
                                r.portfolioValue("last_event_at")?.let {
                                    " · закрыта " + historyAgo(it, System.currentTimeMillis() / 1000.0)
                                } ?: ""),
                        fontSize = 11.sp,
                        color = Nb.muted,
                    )
                    if (open && price != null && entry != null)
                        Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                            val y = size.height / 2
                            drawLine(
                                Nb.line,
                                androidx.compose.ui.geometry.Offset(0f, y),
                                androidx.compose.ui.geometry.Offset(size.width, y),
                                3.dp.toPx(),
                            )
                            drawLine(
                                if (price >= entry) Nb.green else Nb.red,
                                androidx.compose.ui.geometry.Offset(0f, y),
                                androidx.compose.ui.geometry.Offset(
                                    size.width * price.coerceIn(0.0, 1.0).toFloat(),
                                    y,
                                ),
                                3.dp.toPx(),
                            )
                            val x = size.width * entry.coerceIn(0.0, 1.0).toFloat()
                            drawLine(
                                Nb.text,
                                androidx.compose.ui.geometry.Offset(x, 0f),
                                androidx.compose.ui.geometry.Offset(x, size.height),
                            )
                        }
                }
            }

            Gap(6)
            Row {

                val tap = { slug?.let(event); Unit }
                // Н8: hold a figure to see it counted with this bet's own numbers
                TraderCell("Поставлено", traderMoney(f.stake), modifier = Modifier.weight(1f), tap = tap) {
                    HowCounted("Поставлено", traderMoney(f.stake),
                        Fmt.shares(f.shares) + " акций × вход " + (entry?.let(Fmt::cents) ?: "—") + " = " + traderMoney(f.stake))
                }
                TraderCell(
                    if (open) "Стоит сейчас" else "Получено",
                    traderMoney(f.value),
                    if (open) traderMoney(f.result, true) else fate,
                    modifier = Modifier.weight(1f), tap = tap,
                ) {
                    if (open) HowCounted("Стоит сейчас", traderMoney(f.value),
                        Fmt.shares(f.shares) + " акций × цена сейчас " + (price?.let(Fmt::cents) ?: "—") + " = " + traderMoney(f.value),
                        listOf("Поставлено" to traderMoney(f.stake), "Разница" to traderMoney(f.result, true)))
                    else HowCounted("Получено", traderMoney(f.value), "Поставлено " + traderMoney(f.stake) + " + итог " +
                        traderMoney(f.result, true) + " = " + traderMoney(f.value))
                }
            }
        }
        TicketPerforation()
        Column(Modifier.width(108.dp).fillMaxHeight().padding(horizontal = 6.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.Center) {
            TraderCell(
                if (!open) "Итог" else if (f.fate == "won") "Выплата" else "При выигрыше",
                if (!open) traderMoney(f.result, true)
                else if (f.fate == "lost") "—" else traderMoney(f.payout),
                if (!open && f.stake > 0) Fmt.signedPct(f.result / f.stake) + " к ставке"
                else if (open && f.fate != "live") fate
                else if (open && f.stake > 0 && f.payout > 0)
                    traderTimes(f.payout / f.stake) + " к ставке"
                else "",
                if (open) Nb.green else Nb.sign(f.result),
                Modifier.fillMaxWidth(), big = true,
            )
        }
    }
    }
}

@Composable
internal fun TraderTradeRow(r: JSONObject, position: JSONObject?, event: (String) -> Unit) {
    val buy = r.optString("side") == "BUY"
    val shares = r.optDouble("size", 0.0)
    val v = shares * r.optDouble("price", 0.0)
    val marked = position?.portfolioValue("current_price")?.times(shares)
    val slug = r.optString("event_slug").takeIf(String::isNotBlank)
    NbCard(Modifier.eventLinkPreview(slug?.let { marketRoute(it) }), onClick = { slug?.let(event) },
        contentPadding = if (SettingsDensity.enabled) PaddingValues(horizontal = 12.dp, vertical = 7.dp) else PaddingValues(16.dp)) {
        Text(pilotDate(r.optLong("timestamp"), "HH:mm"), color = Nb.muted, fontSize = 11.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemoteImage(r.optString("icon"), 32.dp, 8.dp)
            Spacer(Modifier.width(8.dp))
            Column {
                Text(r.optString("title"), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(
                    (if (buy) "Купил" else "Продал") +
                        "   " +
                        eventOutcome(r.optString("outcome")) +
                        "   " +
                        Fmt.shares(shares) +
                        " акций по " +
                        Fmt.cents(r.optDouble("price", 0.0)),
                    fontSize = 12.sp,
                    color = if (buy) Nb.green else Nb.red,
                )
            }
        }
        Row {
            TraderCell(
                if (buy) "Поставлено" else "Получено при продаже",
                traderMoney(v),
                modifier = Modifier.weight(1f),
            )
            if (buy) {
                TraderCell(
                    "Стоит сейчас",
                    marked?.let { traderMoney(it) } ?: "—",
                    marked?.let { traderMoney(it - v, true) } ?: "",
                    modifier = Modifier.weight(1f),
                )
                TraderCell(
                    "При выигрыше",
                    traderMoney(shares),
                    if (v > 0) traderTimes(shares / v) + " к ставке" else "",
                    Nb.green,
                    Modifier.weight(1f),
                )
            }
        }
    }
}
