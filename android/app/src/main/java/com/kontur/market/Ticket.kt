package com.kontur.market

import android.widget.Toast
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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

private fun outcomeName(o: JSONObject?) = when (o?.optString("name")) { "Yes" -> "Да"; "No" -> "Нет"; null -> ""; else -> o.optString("name") }

private fun num(s: String): Double? = s.replace(',', '.').replace(" ", "").toDoubleOrNull()

/**
 * 2.1: the native order ticket — a market order on the live book with the real fees, like the site's ticket.
 * Buy: a sum in dollars; sell: shares (25 % / 50 % / all of the position). Before the tap the server's own preview
 * (/api/quote) shows the average price, shares, fee and the payout; one tap sends /api/order (a second tap while
 * it is sending does nothing). A limit order stays on the site («Лимитная заявка на сайте»).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TicketSheet(api: Api, t: TicketFor, onClose: () -> Unit, onSignedOut: () -> Unit, openWeb: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val outs = t.contract.optJSONArray("outcomes").list()
    var outcome by remember { mutableStateOf(t.outcome.coerceIn(0, (outs.size - 1).coerceAtLeast(0))) }
    var side by remember { mutableStateOf("buy") }
    var text by remember { mutableStateOf("") }
    var quote by remember { mutableStateOf<JSONObject?>(null) }
    var quoteError by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    val token = outs.getOrNull(outcome)?.optString("token").orEmpty()
    val value = num(text)

    fun body(v: Double) = JSONObject().put("condition", t.contract.optString("condition")).put("token", token)
        .put("side", side).put("type", "market").apply { if (side == "buy") put("amount", v) else put("shares", v) }

    // the preview follows the typing (350 ms after the last key), and is kept fresh every 5 s while the sheet is open
    LaunchedEffect(token, side, text) {
        quote = null
        quoteError = null
        delay(350)
        while (true) {
            try {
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
        if (sending || v <= 0) return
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
            send = { send() }, limit = { openWeb("/event/" + t.event.optString("slug")) },
        )
    }
}

/** The ticket drawn from its state — also used by the screenshot tests. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TicketBody(
    t: TicketFor, outcome: Int, setOutcome: (Int) -> Unit, side: String, setSide: (String) -> Unit,
    text: String, setText: (String) -> Unit, quote: JSONObject?, quoteError: String?, sending: Boolean,
    send: () -> Unit, limit: () -> Unit,
) {
    val outs = t.contract.optJSONArray("outcomes").list()
    val value = num(text)
    val buy = side == "buy"
    val held = quote?.optDouble("available_shares", 0.0) ?: 0.0
    val balance = quote?.optDouble("balance", 0.0)
    val minSize = quote?.optDouble("min_size", 0.0) ?: 0.0
    val got = quote?.optDouble("shares", 0.0) ?: 0.0
    val problem = when {
        value == null || value <= 0 -> null
        quoteError != null -> quoteError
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
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("buy" to "Купить", "sell" to "Продать").forEachIndexed { i, (k, l) ->
                SegmentedButton(side == k, { setSide(k) }, SegmentedButtonDefaults.itemShape(i, 2), icon = {},
                    colors = SegmentedButtonDefaults.colors(activeContainerColor = Nb.brandSoft, activeContentColor = Nb.text)) { Text(l) }
            }
        }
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
        OutlinedTextField(
            text, { s -> setText(s.filter { it.isDigit() || it == ',' || it == '.' }.take(10)) }, Modifier.fillMaxWidth(),
            label = { Text(if (buy) "Сумма, $" else "Акций") }, singleLine = true, shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            supportingText = {
                Text(if (buy) balance?.let { "На счёте ${Fmt.usd(it)}" } ?: "" else "У вас ${Fmt.shares(held)} акций")
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chips = if (buy) listOf("+$5" to 5.0, "+$10" to 10.0, "+$25" to 25.0, "+$100" to 100.0)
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
        if (value != null && value > 0 && quote != null && got > 0) {
            NbCard {
                Row(Modifier.fillMaxWidth()) {
                    Figure("Средняя цена", Fmt.cents(quote.optDouble("avg", 0.0)), Modifier.weight(1f))
                    Figure(if (buy) "Акций" else "Продаёте", Fmt.shares(got), Modifier.weight(1f))
                    Figure("Комиссия", Fmt.usd(quote.optDouble("fees", 0.0)), Modifier.weight(1f))
                }
                Gap(8)
                if (buy) Figure("При выигрыше", Fmt.usd(quote.optDouble("to_win", 0.0)), color = Nb.green)
                else Figure("Получите", Fmt.usd(quote.optDouble("receive", 0.0)), color = Nb.text)
            }
        }
        problem?.let { Text(it, color = Nb.red, fontSize = 13.5.sp) }
        val ready = value != null && value > 0 && problem == null && quote != null && got > 0 && !sending
        BrandButton(
            when {
                sending -> "Отправляем…"
                buy -> "Купить" + (value?.takeIf { it > 0 }?.let { " на ${Fmt.usd(it)}" } ?: "")
                else -> "Продать" + (value?.takeIf { it > 0 }?.let { " ${Fmt.shares(it)} акц." } ?: "")
            },
            Modifier.fillMaxWidth(), enabled = ready, onClick = send,
        )
        TextButton(limit, Modifier.align(Alignment.CenterHorizontally)) { Text("Лимитная заявка — на сайте", color = Nb.muted, fontSize = 13.sp) }
    }
}
