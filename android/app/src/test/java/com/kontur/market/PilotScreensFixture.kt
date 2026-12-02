package com.kontur.market

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

/** Loads the saved response before composing the production views. */
@Composable
internal fun StablePilotScreenFixture(page: String, api: Api, fixture: (String) -> String) {
    val state = remember(api, fixture) { JSONObject(fixture("ap_parity_state.json")) }
    if (page == "player") {
        val player = remember(api, fixture) { JSONObject(fixture("ap_parity_player.json")) }
        val decisions = remember(api, fixture) { JSONArray(fixture("ap_parity_decisions.json")) }
        PilotPlayerSheet(player, decisions, null, player.getString("wallet"), null, {}, {})
        return
    }

    val section = when (page) {
        "bets" -> "bets"
        "candidates" -> "team"
        "policy" -> "settings"
        else -> error("Unknown Autopilot snapshot: $page")
    }
    val now = remember(api, fixture) { JSONObject(fixture("ap_parity_summary.json")).getDouble("at") }
    val players = state.getJSONObject("players")
    val count = players.getJSONArray("active").length() + players.getJSONArray("bench").length()
    val enabled = state.optBoolean("enabled")
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(bottom = 57.dp)) {
            PilotHeader(state, null, false, {}, {}, {}, pause = {})
            PilotTabs(pilotTabs.indexOfFirst { it.first == section }, count) {}
            Box(Modifier.weight(1f)) {
                when (page) {
                    "bets" -> {
                        val rows = remember(api, fixture) {
                            JSONArray(fixture("ap_parity_bets.json")).list().filter { it.optString("status") == "open" }
                        }
                        PilotBetsBody(
                            rows = rows, error = null, settings = state.getJSONObject("settings"),
                            activity = false, status = "open", reason = null, expanded = emptyList(), quotes = emptyMap(),
                            onView = {}, onStatus = {}, onReason = {}, onExpand = {}, onQuote = {},
                            open = {}, openSettings = {}, now = now,
                        )
                    }
                    "candidates" -> {
                        val candidates = remember(api, fixture) { JSONObject(fixture("ap_parity_candidates.json")) }
                        StableCandidatesFixture(state, candidates)
                    }
                    "policy" -> {
                        val backtest = remember(api, fixture) { JSONObject(fixture("ap_parity_backtest.json")) }
                        PilotPolicyBody(state, backtest, null, {}, {}, {}) {
                            PilotBacktestBody(state, backtest, null, false, {}, now) {}
                        }
                    }
                }
            }
        }
        PilotToolbar(enabled, false, {}, {}, {}, {}, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
    }
}

@Composable
private fun StableCandidatesFixture(state: JSONObject, candidates: JSONObject) {
    val all = remember(candidates) { candidates.getJSONArray("rows").list() }
    val passed = remember(candidates, all) {
        JSONObject(candidates.toString()).put("rows", JSONArray(all.filter { it.optBoolean("passed") }))
    }
    LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = rowGap) {
        item("team-header") {
            val count = candidates.optDouble("total").takeIf(Double::isFinite)
                ?: state.optJSONObject("scout")?.optDouble("passed")?.takeIf(Double::isFinite)
            TeamPath(state, count, "candidates", null, { _, _ -> }, {}, true, {})
            Gap(4)
        }
        item("team-candidate-filters") { TeamCandidateFilters("", {}, true, {}, "", {}, true, {}) }
        item("team-candidate-table") {
            val skilled = state.getJSONObject("settings").optString("selection") == "skill"
            TeamCandidateTable(passed, skilled, "score", false, {}, {}, { _, _, _ -> })
        }
        item("team-near") { TeamNearMiss(all, { _, _, _ -> }, { _, _, _ -> }) }
        item("bottom") { Gap(20) }
    }
}
