package com.kontur.market

import org.json.JSONObject

internal suspend fun enablePilotWithBudget(
    count: Int,
    budget: Double,
    post: suspend (String, JSONObject) -> Any,
) {
    post("/api/autopilot/settings", JSONObject().put("active_count", count))
    post("/api/autopilot/enable", JSONObject().put("on", true).put("budget", budget))
}

internal suspend fun movePilotMoney(
    account: Int,
    amount: Double,
    withdraw: Boolean,
    newMoney: Boolean,
    post: suspend (String, JSONObject) -> Any,
) {
    val route = when {
        withdraw -> "/api/account/withdraw"
        newMoney -> "/api/account/deposit"
        else -> "/api/account/transfer"
    }
    post(route, JSONObject().put("id", account).put("amount", amount))
}

internal suspend fun postPilotPlayerAction(
    wallet: String,
    action: String,
    post: suspend (String, JSONObject) -> Any,
): JSONObject? =
    post("/api/autopilot/action", JSONObject().put("wallet", wallet).put("action", action)) as? JSONObject

internal suspend fun postPilotReview(post: suspend (String, JSONObject) -> Any): JSONObject? =
    post("/api/autopilot/review", JSONObject()) as? JSONObject

internal suspend fun postPilotRiskReset(wallet: String?, post: suspend (String, JSONObject) -> Any): JSONObject? =
    post("/api/autopilot/risk/reset", JSONObject().apply { wallet?.let { put("wallet", it) } }) as? JSONObject
