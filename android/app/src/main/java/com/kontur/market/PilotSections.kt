package com.kontur.market

import androidx.compose.runtime.Composable
import org.json.JSONObject

internal val pilotTabs = listOf("overview" to "Обзор", "bets" to "Ставки", "team" to "Команда", "journal" to "Журнал", "settings" to "Правила")
internal fun JSONObject.amount(field: String, format: (Double) -> String = Fmt::usd) =
    optDouble(field).takeIf { it.isFinite() }?.let(format) ?: "—"

@Composable
internal fun PilotSections(
    api: Api, route: String, change: (String) -> Unit, open: (String) -> Unit, signedOut: () -> Unit,
    sessionAccount: JSONObject? = null, revision: Int = 0, onSnapshot: (JSONObject) -> Unit = {},
) {
    val q = android.net.Uri.parse(route)
    val current = q.getQueryParameter("tab")?.takeIf { key -> pilotTabs.any { it.first == key } } ?: "overview"
    fun go(tab: String) = change(if (tab == "overview") "/autopilot" else "/autopilot?tab=$tab")
    AutopilotScreen(api, signedOut, open, current, ::go, route, sessionAccount, revision, onSnapshot) { page, state, refresh, openMoney ->
        val pageUri = if (page == current) q else android.net.Uri.parse("/autopilot?tab=$page")
        when (page) {
            "bets" -> PilotBets(api, signedOut, pageUri, open, state.optJSONObject("settings") ?: JSONObject()) { open("/ap/rules") }
            "team" -> AutopilotTeam(api, pageUri, signedOut, open, state, refresh)
            "journal" -> PilotJournal(api, signedOut, pageUri, open, state)
            "settings" -> PilotPolicy(api, signedOut, open, state, refresh, openMoney)
        }
    }
}
