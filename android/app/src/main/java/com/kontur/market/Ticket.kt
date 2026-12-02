package com.kontur.market

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** What the ticket is about: an event, one of its contracts and the outcome picked (0 — «Да», 1 — «Нет»). */
class TicketFor(val event: JSONObject, val contract: JSONObject, val outcome: Int)

private val expiries = listOf("" to "Без срока", "3600" to "1 час", "21600" to "6 часов", "86400" to "24 часа", "604800" to "7 дней", "eod" to "До конца дня")

internal fun expiresAt(value: String, now: java.time.ZonedDateTime): Long? = when (value) {
    "eod" -> now.withHour(23).withMinute(59).withSecond(59).withNano(0).toEpochSecond()
    else -> value.toLongOrNull()?.let { now.toEpochSecond() + it }
}

private fun outcomeName(o: JSONObject?) = when (o?.optString("name")) { "Yes" -> "Да"; "No" -> "Нет"; "Up" -> "Вверх"; "Down" -> "Вниз"; null -> ""; else -> o.optString("name") }

private fun num(s: String): Double? = s.replace(',', '.').replace(" ", "").toDoubleOrNull()

/**
 * 2.1: the native order ticket — a market order on the live book with the real fees, like the site's ticket.
 * Buy: a sum in dollars; sell: shares (25 % / 50 % / all of the position). Before the tap the server's own preview
 * (/api/quote) shows the average price, shares, fee and the payout; one tap sends /api/order (a second tap while
 * it is sending does nothing).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TicketSheet(api: Api, t: TicketFor, onClose: () -> Unit, onSignedOut: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val outs = t.contract.optJSONArray("outcomes").list()
    var outcome by remember { mutableStateOf(t.outcome.coerceIn(0, (outs.size - 1).coerceAtLeast(0))) }
    var side by remember { mutableStateOf("buy") }
    var text by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("market") }
    var expiry by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    var priceText by remember { mutableStateOf("") }
    var book by remember { mutableStateOf<JSONObject?>(null) }
    var quote by remember { mutableStateOf<JSONObject?>(null) }
    var quoteError by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    val token = outs.getOrNull(outcome)?.optString("token").orEmpty()
    val value = num(text)

    val limitPrice = num(priceText)?.div(100)
    fun body(v: Double) = JSONObject().put("condition", t.contract.optString("condition")).put("token", token).put("side", side).put("type", type).apply {
        if (type == "limit") { put("shares", v); put("price", limitPrice ?: 0.0); expiresAt(expiry, java.time.ZonedDateTime.now())?.let { put("expires", it) } }   // 2.4: a limit order waits for its price
        else if (side == "buy") put("amount", v) else put("shares", v)
    }

    // the book of the chosen outcome, fresh every 4 s (the site's ticket shows the same 15 levels)
    LaunchedEffect(token) {
        book = null
        while (true) {
            book = runCatching { api.obj("/api/book?token=$token") }.getOrNull() ?: book
            delay(4000)
        }
    }

    // the preview follows the typing (350 ms after the last key), and is kept fresh every 5 s while the sheet is open
    LaunchedEffect(token, side, text, type, priceText, expiry) {
        quote = null
        quoteError = null
        delay(350)
        while (true) {
            try {
                if (type == "limit" && (limitPrice == null || limitPrice <= 0 || limitPrice >= 1)) { quote = null; delay(5000); continue }
                quote = api.post("/api/quote", body(value?.takeIf { it > 0 } ?: 0.0)) as? JSONObject
                quoteError = null
            } catch (e: SignedOut) {
                onSignedOut(); return@LaunchedEffect
            } catch (e: Exception) {
                quoteError = e.message
            }
            delay(5000)
        }
    }

    fun send() {
        val v = value ?: return
        if (sending || done || v <= 0 || quote == null || quoteError != null) return
        sending = true
        scope.launch {
            try {
                val o = api.post("/api/order", body(v)) as? JSONObject ?: JSONObject()
                val filled = o.optDouble("filled", 0.0)
                val msg = when (o.optString("status")) {
                    "filled" -> "Исполнено: ${Fmt.shares(filled)} акц. по ${Fmt.cents(o.optDouble("avg", 0.0))}"
                    "open" -> "Заявка размещена"
                    else -> "Заявка: " + o.optString("status")
                }
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                done = true
                delay(1000)
                sheet.hide()
                onClose()
            } catch (e: SignedOut) {
                onSignedOut()
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show()
            } finally {
                sending = false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = Nb.card) {
        TicketBody(
            t, outcome, { outcome = it }, side, { side = it; text = "" }, text, { text = it }, quote, quoteError, sending,
            send = { send() }, expiry = expiry, setExpiry = { expiry = it }, done = done,
            type = type, setType = { k ->
                type = k; text = ""
                if (k == "limit" && priceText.isBlank()) priceText = Fmt.cents(outs.getOrNull(outcome)?.optDouble("price", 0.0) ?: 0.0).removeSuffix("\u00A0¢")
            },
            priceText = priceText, setPrice = { priceText = it }, book = book,
        )
    }
}

/** The ticket drawn from its state — also used by the screenshot tests. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TicketBody(
    t: TicketFor, outcome: Int, setOutcome: (Int) -> Unit, side: String, setSide: (String) -> Unit,
    text: String, setText: (String) -> Unit, quote: JSONObject?, quoteError: String?, sending: Boolean,
    send: () -> Unit,
    type: String = "market", setType: (String) -> Unit = {}, priceText: String = "", setPrice: (String) -> Unit = {}, book: JSONObject? = null,
    expiry: String = "", setExpiry: (String) -> Unit = {}, done: Boolean = false,
) {
    val isLimit = type == "limit"
    val lp = num(priceText)?.div(100)
    val outs = t.contract.optJSONArray("outcomes").list()
    val value = num(text)
    val buy = side == "buy"
    val held = quote?.optDouble("available_shares", 0.0) ?: 0.0
    val balance = quote?.optDouble("balance", 0.0)
    val minSize = quote?.optDouble("min_size", 0.0) ?: 0.0
    val got = quote?.optDouble("shares", 0.0) ?: 0.0
    val problem = when {
        isLimit && priceText.isNotBlank() && (lp == null || lp <= 0 || lp >= 1) -> "Цена — от 0,1 до 99,9 ¢"
        value == null || value <= 0 -> null
        quoteError != null -> quoteError
        isLimit && buy && balance != null && (quote?.optDouble("cost", 0.0) ?: 0.0) > balance + 1e-9 -> "На счёте ${Fmt.usd(balance)} — меньше суммы заявки"
        isLimit && !buy && value > held + 1e-9 -> "У вас ${Fmt.shares(held)} акций этого исхода"
        isLimit && quote != null && value < minSize -> "Polymarket принимает от ${Fmt.shares(minSize)} акций"
        isLimit -> null
        buy && balance != null && value > balance + 1e-9 -> "На счёте ${Fmt.usd(balance)} — меньше суммы"
        !buy && value > held + 1e-9 -> "У вас ${Fmt.shares(held)} акций этого исхода"
        quote != null && got + 1e-9 < value.let { if (buy) 0.0 else it } -> "В стакане не хватает покупателей на весь объём"
        quote != null && got > 0 && got < minSize -> "Polymarket принимает от ${Fmt.shares(minSize)} акций"
        else -> null
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemoteImage(t.contract.optString("image").ifBlank { t.event.optString("image") }, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.event.optString("title"), color = Nb.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.contract.optString("label").ifBlank { t.contract.optString("question") }, color = Nb.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        SiteOptions(listOf("buy" to "Купить", "sell" to "Продать"), side) { choice -> setSide(choice) }
        SiteOptions(listOf("market" to "По рынку", "limit" to "Лимитная"), type) { choice -> setType(choice) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            outs.take(2).forEachIndexed { i, o ->
                val color = if (i == 0) Nb.green else Nb.red
                val on = outcome == i
                androidx.compose.material3.Surface(
                    onClick = { setOutcome(i) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                    color = if (on) color.copy(alpha = .22f) else Nb.bg2,
                    border = androidx.compose.foundation.BorderStroke(1.dp, if (on) color else Nb.line),
                ) {
                    Text("${outcomeName(o)} ${Fmt.cents(o.optDouble("price", 0.0))}", color = if (on) color else Nb.text2,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 12.dp).fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
        if (isLimit) {
            var chooseExpiry by remember { mutableStateOf(false) }
            Box {
                TextButton({ chooseExpiry = true }) { Text("Срок действия · " + expiries.first { it.first == expiry }.second) }
                androidx.compose.material3.DropdownMenu(chooseExpiry, { chooseExpiry = false }) {
                    expiries.forEach { (key, label) -> androidx.compose.material3.DropdownMenuItem({ Text(label) },
                        { chooseExpiry = false; setExpiry(key) }) }
                }
            }
            OutlinedTextField(
                priceText, { s -> setPrice(s.filter { it.isDigit() || it == ',' || it == '.' }.take(5)) }, Modifier.fillMaxWidth(),
                label = { Text("Цена, ¢ за акцию") }, singleLine = true, shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = { Text(if (buy) "Купится, только если найдётся продавец по этой цене или дешевле" else "Продастся по этой цене или дороже") },
            )
            book?.let { BookView(it, buy) { p -> setPrice(Fmt.cents(p).removeSuffix("\u00A0¢")) } }
        }
        OutlinedTextField(
            text, { s -> setText(s.filter { it.isDigit() || it == ',' || it == '.' }.take(10)) }, Modifier.fillMaxWidth(),
            label = { Text(if (buy && !isLimit) "Сумма, $" else "Акций") }, singleLine = true, shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            supportingText = {
                Text(if (buy) balance?.let { "На счёте ${Fmt.usd(it)}" } ?: "" else "У вас ${Fmt.shares(held)} акций")
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chips = if (buy && isLimit) listOf("+10" to 10.0, "+50" to 50.0, "+100" to 100.0, "+500" to 500.0)
            else if (buy) listOf("+$5" to 5.0, "+$10" to 10.0, "+$25" to 25.0, "+$100" to 100.0)
            else listOf("25 %" to .25, "50 %" to .5, "Все" to 1.0)
            chips.forEach { (label, k) ->
                AssistChip(
                    onClick = {
                        if (buy) setText(Fmt.shares((value ?: 0.0) + k).replace(" ", ""))
                        else setText(Fmt.shares(if (k == 1.0) held else Math.floor(held * k * 100) / 100).replace(" ", ""))
                    },
                    label = { Text(label) }, shape = RoundedCornerShape(999.dp),
                    colors = AssistChipDefaults.assistChipColors(labelColor = Nb.text2),
                )
            }
        }
        if (buy) {
            val price = outs.getOrNull(outcome)?.optDouble("price")
            val bin = t.event.optJSONObject("calibration")?.optJSONArray("bins").list().find { b ->
                price != null && price >= b.optDouble("lo") - 1e-9 && price < b.optDouble("hi") + if (b.optDouble("hi") >= 1) 1e-9 else 0.0
            }
            if (bin != null) Text("Исходы по ${Math.round(bin.getDouble("lo") * 100)}–${Math.round(bin.getDouble("hi") * 100)} ¢ сбывались в ${Math.round(bin.getDouble("won") * 100)}% случаев · ${bin.optInt("n")} решённых ставок", color = Nb.text2, fontSize = 12.sp)
        }
        if (isLimit && value != null && value > 0 && quote != null) {
            NbCard {
                val rest = quote.optDouble("resting", 0.0)
                Text(if (got > 0) "Сразу исполнится ${Fmt.shares(got)} акц., остальное (${Fmt.shares(rest)}) встанет заявкой" else "Встанет заявкой и будет ждать цену",
                    color = Nb.text2, fontSize = 13.5.sp)
                Gap(8)
                Row(Modifier.fillMaxWidth()) {
                    if (buy) {
                        Figure("Резерв на счёте", Fmt.usd(quote.optDouble("cost", 0.0)), Modifier.weight(1f))
                        Figure("При выигрыше", Fmt.usd(quote.optDouble("to_win", 0.0)), Modifier.weight(1f), Nb.green)
                    } else Figure("Получите", Fmt.usd(quote.optDouble("receive", 0.0)), Modifier.weight(1f))
                }
            }
        }
        if (!isLimit && value != null && value > 0 && quote != null && got > 0) {
            NbCard {
                Row(Modifier.fillMaxWidth()) {
                    Figure("Ср. цена", Fmt.usd(quote.optDouble("avg", 0.0)), Modifier.weight(1f))
                    Figure(if (buy) "Акций" else "Продаёте", Fmt.shares(Math.round(got).toDouble()), Modifier.weight(1f))
                    Figure("Комиссия", Fmt.usd(quote.optDouble("fees", 0.0)), Modifier.weight(1f))
                }
                Gap(8)
                if (buy) {
                    val payout = quote.optDouble("to_win", 0.0)
                    Figure("При выигрыше", Fmt.usd(payout), color = Nb.green)
                    if (value > 0 && payout > 0) Text("×" + Fmt.shares(payout / value), color = Nb.muted)
                }
                else Figure("Получите", Fmt.usd(quote.optDouble("receive", 0.0)), color = Nb.text)
            }
        }
        problem?.let { Text(it, color = Nb.red, fontSize = 13.5.sp) }
        val ready = value != null && value > 0 && problem == null && quote != null && (got > 0 || isLimit) && !sending
        BrandButton(
            when {
                done -> "Готово"
                sending -> "Отправляем…"
                isLimit -> (if (buy) "Поставить заявку на покупку" else "Поставить заявку на продажу")
                buy -> "Купить" + (value?.takeIf { it > 0 }?.let { " на ${Fmt.usd(it)}" } ?: "")
                else -> "Продать" + (value?.takeIf { it > 0 }?.let { " ${Fmt.shares(it)} акц." } ?: "")
            },
            Modifier.fillMaxWidth(), enabled = ready, onClick = send,
        )

    }
}

/** The book of the outcome: 5 sellers above, 5 buyers below, with the spread between; a tap on a level takes its price. */
@Composable
private fun BookView(b: JSONObject, buy: Boolean, pick: (Double) -> Unit) {
    fun levels(k: String) = b.optJSONArray(k).let { a -> (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONArray(it) }.map { it.optDouble(0) to it.optDouble(1) } }
    val asks = levels("asks").take(15).reversed()
    val bids = levels("bids").take(15)
    val maxVolume = (asks + bids).maxOfOrNull { it.second }?.coerceAtLeast(.000001) ?: 1.0
    NbCard {
        Row { Text("Цена", color = Nb.muted, fontSize = 11.5.sp, modifier = Modifier.weight(1f)); Text("Акций", color = Nb.muted, fontSize = 11.5.sp) }
        asks.forEach { (p, q) -> BookRow(p, q, (q / maxVolume).toFloat(), Nb.red) { pick(p) } }
        val spread = if (asks.isNotEmpty() && bids.isNotEmpty()) asks.last().first - bids.first().first else null
        Text(spread?.let { "разница ${Fmt.cents(it)}" } ?: "", color = Nb.muted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 2.dp))
        bids.forEach { (p, q) -> BookRow(p, q, (q / maxVolume).toFloat(), Nb.green) { pick(p) } }
        Text(if (buy) "Нажмите на уровень — цена подставится" else "Нажмите на уровень, чтобы продать по этой цене", color = Nb.muted, fontSize = 11.sp)
    }
}

@Composable
private fun BookRow(p: Double, q: Double, fraction: Float, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Spacer(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(color.copy(alpha = .13f)))
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            Text(Fmt.cents(p), color = color, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(Fmt.shares(q), color = Nb.text2, fontSize = 13.5.sp)
    }
    }
}
