package com.kontur.market

import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONObject

@Composable
internal fun TicketSummary(
    ticket: TicketFor,
    outcome: Int,
    buy: Boolean,
    limit: Boolean,
    quantity: Double?,
    price: Double?,
    quote: JSONObject?,
    guest: Boolean,
) {
    val contract = ticket.contract
    val fallback =
        contract.optJSONArray("outcomes")?.optJSONObject(outcome)?.portfolioValue("price")
    val entered = quantity != null && quantity > 0
    val stake =
        if (entered)
            quote?.portfolioValue("cost")?.takeIf { it > 0 } ?: quantity.takeUnless { limit }
        else 10.0
    val win =
        quote?.portfolioValue("to_win")?.takeIf { entered && it > 0 }
            ?: if (stake != null && fallback != null && fallback > 0 && fallback < 1)
                stake / fallback
            else null
    if (buy && win != null && stake != null && stake > 0) {
        // Т2: the payout is the largest figure of the ticket, on a dark hero tile.
        val name = outcomeName(contract.optJSONArray("outcomes")?.optJSONObject(outcome))
        NbCard(Modifier.fillMaxWidth(), hero = true, contentPadding = PaddingValues(16.dp)) {
            Text("Если «$name» выиграет — получите", color = Nb.heroMuted, fontSize = 12.5.sp)
            Text(portfolioMoney(win), Modifier.peekMoneyFigure(portfolioMoney(win)), color = Nb.heroGreen, fontFamily = Display,
                fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text("×" + Fmt.shares(win / stake) + " · " + portfolioShares(win) + " акций", color = Nb.heroMuted, fontSize = 12.sp)
            // each amount is its own figure, so hidden money opens under the finger one by one
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("прибыль", color = Nb.heroMuted, fontSize = 12.sp)
                val profit = portfolioMoney(win - stake)
                Text(profit, Modifier.peekMoneyFigure(profit), color = Nb.heroText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                quote?.portfolioValue("fees")?.takeIf { entered && it > 0 }?.let {
                    val fee = portfolioMoney(it)
                    Text("· комиссия", color = Nb.heroMuted, fontSize = 12.sp)
                    Text(fee, Modifier.peekMoneyFigure(fee), color = Nb.heroText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (!entered)
            Text("Пример для $10 — введите свою сумму", color = Nb.muted, fontSize = 12.sp)
    }
    val spread =
        contract.portfolioValue("best_ask")?.let { ask ->
            contract.portfolioValue("best_bid")?.let { ask - it }
        }
    val liquidity = ticket.event.portfolioValue("liquidity")?.takeIf { it > 0 }
    if (spread != null || liquidity != null) {
        val parts =
            listOfNotNull(
                spread?.let {
                    if (it < .01) "Спред меньше 1¢" else "Спред ${(it * 100).roundToInt()}¢"
                },
                liquidity?.let { "в стакане ~" + eventCompact(it) },
            )
        val impact =
            when {
                spread == null -> ""
                spread <= .02 -> " — войти можно без заметного сдвига цены"
                else -> " — крупная сумма сдвинет цену"
            }
        Text(parts.joinToString(" · ") + impact, color = Nb.muted, fontSize = 12.sp)
    }
    val calibration = if (buy) ticketCalibration(ticket.event, fallback) else null
    if (calibration != null) {
        Canvas(Modifier.fillMaxWidth().height(16.dp)) {
            val y = size.height / 2
            drawLine(Brush.horizontalGradient(listOf(Nb.brand.copy(alpha = .12f), Nb.brand.copy(alpha = .3f))),
                Offset(3.dp.toPx(), y), Offset((size.width - 3.dp.toPx()).coerceAtLeast(0f), y),
                strokeWidth = 6.dp.toPx(), cap = StrokeCap.Round)
            fun marker(fraction: Double, color: Color, width: Float) {
                val x = size.width * fraction.toFloat().coerceIn(0f, 1f)
                drawLine(color, Offset(x, y - 4.5.dp.toPx()), Offset(x, y + 4.5.dp.toPx()),
                    strokeWidth = width.dp.toPx(), cap = StrokeCap.Round)
            }
            marker(calibration.midpoint, Nb.muted, 3f)
            marker(calibration.won, Nb.green.copy(alpha = .2f), 7f)
            marker(calibration.won, Nb.green, 3f)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(calibration.summary, Modifier.weight(1f), color = Nb.text2, fontSize = 12.sp)
            NbHint("ticket-calibration", calibration.explanation)
        }
    }
    if (quote != null && !guest) {
        if (buy) SummaryRow("Доступно", portfolioMoney(quote.portfolioValue("balance")))
        else SummaryRow("Ваши акции", portfolioShares(quote.portfolioValue("available_shares")))
        if (entered) {
            SummaryRow(
                "Ср. цена",
                portfolioPrice(quote.portfolioValue("avg") ?: price.takeIf { limit }),
            )
            val fee = quote.portfolioValue("fees")
            if ((limit || !buy) && fee != null && fee > 0)
                SummaryRow("Комиссия", portfolioMoney(fee))
            if (limit && buy) SummaryRow("Итого", portfolioMoney(quote.portfolioValue("cost")))
            quote
                .portfolioValue("resting")
                ?.takeIf { it > 0 }
                ?.let { SummaryRow("В стакан", portfolioShares(it) + " акц.") }
            if (!buy) SummaryRow("Вы получите", portfolioMoney(quote.portfolioValue("receive")))
            if (buy && !limit)
                quote
                    .portfolioValue("cost")
                    ?.takeIf { quantity!! - it > .01 }
                    ?.let {
                        Text(
                            "Ликвидности хватает на " + portfolioMoney(it),
                            modifier = Modifier.peekAmount(),
                            color = Nb.muted,
                            fontSize = 12.sp,
                        )
                    }
        }
    } else if (guest && entered) SummaryRow("Цена", portfolioPrice(fallback))
}

internal data class TicketCalibration(val midpoint: Double, val won: Double, val summary: String, val explanation: String)

internal fun ticketCalibration(event: JSONObject, price: Double?): TicketCalibration? {
    if (price == null || !price.isFinite()) return null
    val bins = event.optJSONObject("calibration")?.optJSONArray("bins").list()
    val bin = bins.firstOrNull {
        val hi = it.optDouble("hi")
        price >= it.optDouble("lo") - 1e-9 && price < hi + if (hi >= 1.0) 1e-9 else 0.0
    } ?: return null
    val lo = bin.getDouble("lo")
    val hi = bin.getDouble("hi")
    val won = bin.optDouble("won").takeIf(Double::isFinite) ?: return null
    val midpoint = (lo + hi) / 2
    val diff = marketJsRound((won - midpoint) * 100)
    val description = when {
        abs(diff) < 4 -> "цена честная"
        diff > 0 -> "сбываются чаще цены на ~$diff п. п."
        else -> "сбываются реже цены на ~${-diff} п. п."
    }
    val summary = "Исходы по ${marketJsRound(lo * 100)}–${marketJsRound(hi * 100)}¢ сбывались в ${marketJsRound(won * 100)}% случаев — $description"
    val count = browseInteger(bin.optInt("n"))
    val note = "По $count решённым ставкам игроков, которых изучает автопилот: доля выигравших среди купленных по такой цене. Ставки, проданные до итога, не учитываются. Это история, а не обещание."
    return TicketCalibration(midpoint, won, summary, note)
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Nb.text2, fontSize = 13.sp)
        Text(value, Modifier.peekMoneyFigure(value), color = Nb.text2, fontSize = 13.sp)
    }
}
