package com.kontur.market

import androidx.compose.runtime.staticCompositionLocalOf
import org.json.JSONObject

/** А2: «Продать» on an autopilot bet — the portfolio's sale sheet, on the autopilot's account. Null outside its page. */
internal val LocalPilotSell = staticCompositionLocalOf<((JSONObject) -> Unit)?> { null }

/** A bet of the autopilot as the row the sale sheet reads; null when there is nothing left to sell. */
internal fun pilotSaleRow(bet: JSONObject): JSONObject? {
    val token = bet.optString("token_id").ifBlank { bet.optString("token") }
    val condition = bet.optString("condition_id").ifBlank { bet.optString("condition") }
    val shares = bet.optDouble("shares").takeIf { it.isFinite() && it > 0 } ?: return null
    if (token.isBlank() || condition.isBlank() || (bet.has("status") && bet.optString("status") != "open")) return null
    return JSONObject().put("token", token).put("condition", condition).put("shares", shares)
        .put("title", bet.optString("title")).put("outcome", bet.optString("outcome"))
        .put("event_slug", bet.optString("event_slug")).put("image", bet.optString("image"))
}

/** А3: the open bet behind «игрок вышел» — the same player in the same event. */
internal fun pilotLeaderOutBet(attention: JSONObject, open: List<JSONObject>): JSONObject? = open.firstOrNull { bet ->
    bet.optBoolean("leader_out") && bet.optString("wallet").equals(attention.optString("wallet"), true) &&
        bet.optString("event_slug") == attention.optString("event_slug")
} ?: open.firstOrNull { it.optString("wallet").equals(attention.optString("wallet"), true) && it.optString("title") == attention.optString("title") }
