package com.kontur.market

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
        Row(Modifier.fillMaxWidth().background(Nb.bg2, RoundedCornerShape(14.dp)).padding(10.dp)) {
            listOf(
                    "Акций" to portfolioShares(win),
                    "Комиссия" to portfolioMoney(quote?.portfolioValue("fees").takeIf { entered }),
                    "При выигрыше" to portfolioMoney(win),
                )
                .forEachIndexed { i, (label, amount) ->
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(label, color = Nb.muted, fontSize = 11.sp)
                        Text(
                            amount,
                            color = if (i == 2) Nb.green else Nb.text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (i == 2)
                            Text("×" + Fmt.shares(win / stake), color = Nb.green, fontSize = 11.sp)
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
    if (buy && fallback != null) {
        val bin =
            ticket.event.optJSONObject("calibration")?.optJSONArray("bins").list().find {
                fallback >= it.optDouble("lo") - 1e-9 &&
                    fallback < it.optDouble("hi") + if (it.optDouble("hi") >= 1) 1e-9 else 0.0
            }
        if (bin != null) {
            val lo = bin.getDouble("lo")
            val hi = bin.getDouble("hi")
            val won = bin.getDouble("won")
            val diff = ((won - (lo + hi) / 2) * 100).roundToInt()
            val say =
                when {
                    abs(diff) < 4 -> "цена честная"
                    diff > 0 -> "сбываются чаще цены на ~$diff п. п."
                    else -> "сбываются реже цены на ~${-diff} п. п."
                }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Исходы по ${(lo*100).roundToInt()}–${(hi*100).roundToInt()}¢ сбывались в ${(won*100).roundToInt()}% случаев — $say",
                    Modifier.weight(1f),
                    color = Nb.text2,
                    fontSize = 12.sp,
                )
                NbHint(
                    "ticket-calibration",
                    "По ${bin.optInt("n")} решённым ставкам игроков, которых изучает автопилот: доля выигравших среди купленных по такой цене. Ставки, проданные до итога, не учитываются. Это история, а не обещание.",
                )
            }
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
                            color = Nb.muted,
                            fontSize = 12.sp,
                        )
                    }
        }
    } else if (guest && entered) SummaryRow("Цена", portfolioPrice(fallback))
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Nb.text2, fontSize = 13.sp)
        Text(value, color = Nb.text2, fontSize = 13.sp)
    }
}
