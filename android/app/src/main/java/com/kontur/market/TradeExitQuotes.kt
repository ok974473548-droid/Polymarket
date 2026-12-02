package com.kontur.market

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** Quotes belong to the open stake and its current share count, and outlive the individual expanded row. */
internal class TradeExitQuotes {
    private val values = mutableStateMapOf<String, SalePreview>()
    private val pending = mutableSetOf<String>()
    val previews: Map<String, SalePreview> get() = values

    suspend fun load(row: JSONObject, signedOut: () -> Unit, post: suspend (String, JSONObject) -> Any) {
        val shares = row.portfolioValue("shares")?.takeIf { it > 0 } ?: return
        if (row.optString("status") != "open") return
        val key = tradeExitKey(row)
        if (key in values || !pending.add(key)) return
        try {
            val quote = post("/api/quote", JSONObject()
                .put("side", "sell").put("type", "market")
                .put("condition", row.optString("condition_id")).put("token", row.optString("token_id"))
                .put("shares", shares)) as? JSONObject
            values[key] = if (quote == null) SalePreview(error = true) else
                SalePreview(quote.portfolioValue("shares") ?: 0.0, quote.portfolioValue("receive"))
        } catch (e: CancellationException) {
            throw e
        } catch (_: SignedOut) {
            signedOut()
        } catch (_: Exception) {
            values[key] = SalePreview(error = true)
        } finally {
            pending.remove(key)
        }
    }
}

internal fun tradeExitKey(row: JSONObject): String =
    "${row.optString("id")}:${row.optString("token_id")}:${row.portfolioValue("shares")}"

internal fun tradeExitNote(sale: SalePreview?, shares: Double, value: Double?): String = when {
    sale == null || sale.error || sale.shares == 0.0 -> ""
    sale.shares < shares - 1e-6 -> "покупателей хватает на ${portfolioShares(sale.shares)} акций"
    value != null && sale.receive != null -> "на ${portfolioMoney((value - sale.receive).coerceAtLeast(0.0))} меньше оценки"
    else -> ""
}
