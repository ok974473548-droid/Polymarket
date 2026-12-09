package com.kontur.market

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

/** One of the person's rows (a position or an order) with the account it lives on. */
internal class MineRow(val account: JSONObject, val row: JSONObject) {
    val accountId get() = account.optInt("id")
}

/**
 * 3.7 (С5–С7, С9): what the person has in this event, from all of their accounts — open positions, waiting limit
 * orders, filled trades (the marks on the chart) and positions the event already paid out.
 */
internal class EventMine(
    val accounts: List<JSONObject>,
    val positions: List<MineRow>,
    val orders: List<MineRow>,
    val fills: List<MineRow>,
    val settled: List<MineRow>,
    val autopilotId: Int? = null,
) {
    val empty get() = positions.isEmpty() && orders.isEmpty() && settled.isEmpty()

    /** Shares of [token] on each account that holds it. */
    fun held(token: String): List<MineRow> = positions.filter { it.row.optString("token") == token }

    companion object {
        val NONE = EventMine(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    }
}

/** The raw lists of one account, as the server returns them. */
internal class MineAccount(
    val account: JSONObject,
    val positions: JSONArray?,
    val orders: JSONArray?,
    val history: JSONArray?,
    val closed: JSONArray?,
)

/** Keeps only this event's rows; the main account first, newest trades last (the chart draws in time order). */
internal fun eventMine(slug: String, accounts: List<MineAccount>, autopilotId: Int? = null): EventMine {
    fun pick(a: MineAccount, rows: JSONArray?) =
        rows.list().filter { it.optString("event_slug") == slug }.map { MineRow(a.account, it) }
    val ordered = accounts.sortedBy { if (it.account.optString("kind") == "main") 0 else 1 }
    return EventMine(
        ordered.map { it.account },
        ordered.flatMap { pick(it, it.positions) }.filter { it.row.optDouble("shares", 0.0) > 1e-6 },
        ordered.flatMap { pick(it, it.orders) },
        ordered.flatMap { pick(it, it.history) }.filter { it.row.optDouble("filled", 0.0) > 1e-9 && it.row.has("created") }
            .sortedBy { it.row.optDouble("created") },
        ordered.flatMap { pick(it, it.closed) },
        autopilotId,
    )
}

/** One read of the summary, then each account's lists in parallel. Closed positions only once the event is settled. */
internal suspend fun loadEventMine(api: Api, slug: String, settled: Boolean): EventMine = coroutineScope {
    val summary = api.obj("/api/accounts/summary")
    val accounts = summary.optJSONArray("accounts").list()
    val lists = accounts.map { a ->
        async {
            val id = a.optInt("id")
            val positions = async { api.get("/api/account/positions?id=$id") as? JSONArray }
            val orders = async { api.get("/api/account/orders?id=$id") as? JSONArray }
            val history = async { api.get("/api/account/orders?id=$id&status=done") as? JSONArray }
            val closed = if (settled) async { api.get("/api/account/positions?id=$id&status=closed") as? JSONArray } else null
            MineAccount(a, positions.await(), orders.await(), history.await(), closed?.await())
        }
    }.awaitAll()
    eventMine(slug, lists, summary.optInt("autopilot_account_id").takeIf { it > 0 })
}

/** The account's name as people know it: «Основной», «Автопилот», or the copy's own name. */
internal fun mineAccountName(account: JSONObject, autopilotId: Int? = null): String = when {
    account.optString("kind") == "main" -> "Основной счёт"
    autopilotId != null && account.optInt("id") == autopilotId -> "Автопилот"
    else -> account.optString("name").ifBlank { "Счёт ${account.optInt("id")}" }
}

/** The outcome index of a row inside [contract] by its token, or by its name when the token is missing. */
internal fun mineOutcome(contract: JSONObject?, row: JSONObject): Int {
    val outs = contract?.optJSONArray("outcomes").list()
    val byToken = outs.indexOfFirst { it.optString("token") == row.optString("token") }
    if (byToken >= 0) return byToken
    return if (row.optString("outcome").equals("No", true)) 1 else 0
}

/** С7: who won — the outcomes priced at 1 once the market is closed. */
internal fun eventWinners(e: JSONObject): List<String> {
    val all = eventAllContracts(e)
    return all.filter { it.optBoolean("closed") }.mapNotNull { c ->
    val outs = c.optJSONArray("outcomes").list()
    val won = outs.indexOfFirst { (it.portfolioValue("price") ?: 0.0) >= .99 }
    if (won < 0) null
    else {
        val name = eventOutcome(outs[won].optString("name"))
        val label = c.optString("label")
        if (all.size > 1 && label.isNotBlank()) (if (won == 0) label else "$label — $name") else name
    }
    }
}

/** Every two-sided contract of the event, settled ones included — rows of the person can sit on any of them. */
internal fun eventAllContracts(e: JSONObject): List<JSONObject> =
    e.optJSONArray("contracts").list().filter { it.optJSONArray("outcomes")?.length() == 2 }

/** С9: a filled trade as a mark on the chart — on the line of its contract, at the «Да» price it was made at. */
internal class ChartMark(val line: String, val at: Long, val chance: Double, val buy: Boolean, val text: String)

internal fun chartMarks(e: JSONObject, lines: List<JSONObject>, fills: List<MineRow>): List<ChartMark> = fills.mapNotNull { m ->
    val o = m.row
    val avg = o.portfolioValue("avg") ?: return@mapNotNull null
    val condition = o.optString("condition")
    val line = lines.firstOrNull { it.optString("condition") == condition } ?: return@mapNotNull null
    val contract = eventAllContracts(e).firstOrNull { it.optString("condition") == condition }
    val index = mineOutcome(contract, o)
    // the line shows the chance of its own outcome; a trade of the other side sits at 1 − its price
    val chance = if (index == line.optInt("index")) avg else 1 - avg
    val buy = o.optString("side") == "buy"
    val name = eventOutcome(contract?.optJSONArray("outcomes")?.optJSONObject(index)?.optString("name") ?: o.optString("outcome"))
    ChartMark(line.optString("name"), o.optDouble("created").toLong(), chance, buy,
        (if (buy) "Вы купили " else "Вы продали ") + "${Fmt.shares(o.optDouble("filled"))} акц. «$name» по ${portfolioPrice(avg)}")
}

/** С5 / С6 / С7: the person's own block on the event page. */
@Composable
internal fun EventMineCard(
    e: JSONObject,
    mine: EventMine,
    sell: (MineRow) -> Unit,
    more: (MineRow) -> Unit,
    cancel: (MineRow) -> Unit,
) {
    val autopilotId = mine.autopilotId
    val contracts = eventAllContracts(e)
    val many = mine.accounts.size > 1 && (mine.positions + mine.orders + mine.settled).map { it.accountId }.distinct().size > 1
    NbCard {
        if (mine.positions.isNotEmpty()) {
            val value = mine.positions.sumOf { it.row.portfolioValue("value") ?: 0.0 }
            val cost = mine.positions.sumOf { it.row.optDouble("cost", 0.0) }
            Row(verticalAlignment = Alignment.Bottom) {
                Text("Ваша позиция", Modifier.weight(1f), color = Nb.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(Fmt.usd(value), color = Nb.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            Text("вложено ${Fmt.usd(cost)} · ${Fmt.signedUsd(value - cost)}", Modifier.align(Alignment.End),
                color = if (value - cost >= 0) Nb.green else Nb.red, fontSize = 12.5.sp)
            mine.positions.forEach { p ->
                Gap(10)
                MinePositionRow(p, contracts, many, autopilotId, { sell(p) }, { more(p) }, e.optBoolean("closed"))
            }
        }
        if (mine.orders.isNotEmpty()) {
            if (mine.positions.isNotEmpty()) Gap(14)
            Text("Ждут исполнения", color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("Лимитные заявки. Свайп влево — отменить", color = Nb.muted, fontSize = 12.sp)
            mine.orders.forEach { o ->
                Gap(6)
                MineOrderRow(o, contracts, many, autopilotId) { cancel(o) }
            }
        }
        if (mine.settled.isNotEmpty()) {
            if (mine.positions.isNotEmpty() || mine.orders.isNotEmpty()) Gap(14)
            val paid = mine.settled.sumOf { it.row.optDouble("payout", 0.0) }
            val cost = mine.settled.sumOf { it.row.optDouble("cost", 0.0) }
            // 3.22: the event paid more than was put in — confetti, once per event
            if (paid - cost >= .01) CelebrateOnce("win|" + e.optString("slug"))
            Text("Выплачено вам", color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Fmt.usd(paid), Modifier.weight(1f), color = Nb.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("вложено ${Fmt.usd(cost)} · ${Fmt.signedUsd(paid - cost)}", color = if (paid >= cost) Nb.green else Nb.red,
                    fontSize = 12.5.sp)
            }
        }
    }
}

@Composable
private fun MinePositionRow(
    p: MineRow, contracts: List<JSONObject>, many: Boolean, autopilotId: Int?, sell: () -> Unit, more: () -> Unit, closed: Boolean,
) {
    val r = p.row
    val contract = contracts.firstOrNull { it.optString("condition") == r.optString("condition") }
    val index = mineOutcome(contract, r)
    val outcome = eventOutcome(contract?.optJSONArray("outcomes")?.optJSONObject(index)?.optString("name") ?: r.optString("outcome"))
    val label = contract?.optString("label").orEmpty().takeIf { contracts.size > 1 && it.isNotBlank() }
    val value = r.portfolioValue("value")
    val pnl = r.portfolioValue("pnl")
    Column(Modifier.fillMaxWidth().nbWell(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((label?.let { "$it · " } ?: "") + outcome, Modifier.weight(1f), color = Nb.text, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            value?.let { Text(Fmt.usd(it), color = Nb.text, fontWeight = FontWeight.SemiBold) }
        }
        Text("${Fmt.shares(r.optDouble("shares"))} акц. по ${portfolioPrice(r.portfolioValue("avg"))} · сейчас ${portfolioPrice(r.portfolioValue("price"))}" +
            (pnl?.let { " · " + Fmt.signedUsd(it) } ?: ""), color = Nb.muted, fontSize = 12.5.sp)
        Text("При выигрыше: ${Fmt.usd(r.optDouble("to_win", r.optDouble("shares")))}" +
            (if (many) " · " + mineAccountName(p.account, autopilotId) else ""), color = Nb.text2, fontSize = 12.5.sp)
        if (!closed && contract?.optBoolean("closed") != true) {
            Gap(8)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NbKey("Продать", Modifier.weight(1f), tone = Nb.card, ink = Nb.red, small = true, onClick = sell)
                NbKey("Докупить", Modifier.weight(1f), tone = Nb.card, ink = Nb.brandText, small = true, onClick = more)
            }
        }
    }
}

@Composable
private fun MineOrderRow(o: MineRow, contracts: List<JSONObject>, many: Boolean, autopilotId: Int?, cancel: () -> Unit) {
    val r = o.row
    val contract = contracts.firstOrNull { it.optString("condition") == r.optString("condition") }
    val index = mineOutcome(contract, r)
    val outcome = eventOutcome(contract?.optJSONArray("outcomes")?.optJSONObject(index)?.optString("name") ?: r.optString("outcome"))
    val label = contract?.optString("label").orEmpty().takeIf { contracts.size > 1 && it.isNotBlank() }
    val buy = r.optString("side") == "buy"
    var gone by remember(r.optInt("id")) { mutableStateOf(false) }
    if (gone) return
    val undo = androidx.compose.runtime.rememberUpdatedState(LocalUndo.current)
    SwipeRow("Отменить", {
        gone = true
        undo.value.offerOrCommit("Заявка отменена", { gone = false }, cancel)
    }, "Отменить", {
        gone = true
        undo.value.offerOrCommit("Заявка отменена", { gone = false }, cancel)
    }) {
        Row(Modifier.fillMaxWidth().nbWell(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text((if (buy) "Купить " else "Продать ") + (label?.let { "$it · " } ?: "") + outcome, color = Nb.text,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val left = r.optDouble("shares", 0.0) - r.optDouble("filled", 0.0)
                Text("${Fmt.shares(left)} акц. по ${portfolioPrice(r.portfolioValue("price"))}" +
                    (if (r.optDouble("filled", 0.0) > 0) " · исполнено ${Fmt.shares(r.optDouble("filled"))}" else "") +
                    (if (many) " · " + mineAccountName(o.account, autopilotId) else ""), color = Nb.muted, fontSize = 12.5.sp)
            }
            Text(if (buy) "↑" else "↓", color = if (buy) Nb.green else Nb.red, fontSize = 16.sp)
        }
    }
}

/** С7: the settled event — who won and when, on the dark tile above everything else. */
@Composable
internal fun EventResultCard(e: JSONObject) {
    val winners = eventWinners(e)
    NbCard(hero = true) {
        Text("Событие завершено", color = Nb.heroMuted, fontSize = 12.5.sp)
        Text(if (winners.isEmpty()) "Итог ещё уточняется" else "Итог: " + winners.take(3).joinToString(", ") +
            (if (winners.size > 3) " и ещё ${winners.size - 3}" else ""),
            color = Nb.heroText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        eventEndDate(e)?.let { Text(it, color = Nb.heroMuted, fontSize = 12.5.sp) }
    }
}

internal fun eventEndDate(e: JSONObject): String? {
    val raw = e.optString("closed_time").ifBlank { e.optString("end") }.takeIf { it.isNotBlank() && it != "null" } ?: return null
    return try {
        val day = java.time.OffsetDateTime.parse(raw.replace(" ", "T").let { if (it.length == 10) it + "T00:00:00Z" else it })
            .atZoneSameInstant(java.time.ZoneId.systemDefault())
        java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale("ru")).format(day)
    } catch (_: Exception) {
        null
    }
}

/** С8: the path above the title — the markets and the event's first tag, which opens its catalogue. */
internal fun eventCrumb(e: JSONObject?): Pair<String, String>? {
    val tag = e?.optJSONArray("tags").list().firstOrNull { val s = it.optString("slug"); s.isNotBlank() && s != "all" } ?: return null
    return tag.optString("label").ifBlank { tag.optString("slug") } to "/tags/" + android.net.Uri.encode(tag.optString("slug"))
}
