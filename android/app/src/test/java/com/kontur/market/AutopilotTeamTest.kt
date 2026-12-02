package com.kontur.market

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AutopilotTeamTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 824, screenHeight = 1678, density = Density.XHIGH),
        theme = "android:Theme.Material.NoActionBar",
        maxPercentDifference = 0.1,
    )

    private fun fixture(file: String) = javaClass.getResource("/fixtures/ap_parity_$file.json")!!.readText()
    private fun state(empty: Boolean = false) = JSONObject(fixture("state")).apply {
        if (empty) {
            put("players", JSONObject().put("active", JSONArray()).put("bench", JSONArray()).put("retired", JSONArray()).put("banned", JSONArray()))
            put("scout", JSONObject().put("profiled", 0).put("total", 0).put("passed", 0))
        }
    }
    private fun players(state: JSONObject, page: String) = state.getJSONObject("players").getJSONArray(page)
    private fun moment(state: JSONObject) = state.getJSONObject("players").getJSONArray("active")
        .optJSONObject(0)?.optJSONObject("analysis")?.optDouble("as_of") ?: 0.0

    @Composable
    private fun Frame(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalStill provides true) {
            NebulaTheme {
                Column(Modifier.fillMaxSize().background(Nb.bg)) { content() }
            }
        }
    }

    @Composable
    private fun Header(state: JSONObject, page: String) {
        TeamPath(state, 13.0, page, null, { _, _ -> }, {}, true, {})
    }

    @Composable
    private fun RosterOrBench(state: JSONObject, page: String) {
        Frame {
            PilotHeader(state, null, false, {}, {}, {})
            PilotTabs(2, players(state, "active").length() + players(state, "bench").length()) {}
            TeamRosterBench(state, page, { Header(state, page) }, emptyMap(), {}, {}, { _, _, _ -> }, { _, _, _ -> },
                now = moment(state))
        }
    }

    @Test fun roster() = paparazzi.snapshot { RosterOrBench(state(), "roster") }
    @Test fun bench() = paparazzi.snapshot { RosterOrBench(state(), "bench") }

    @Test fun rosterEmpty() = paparazzi.snapshot { RosterOrBench(state(empty = true), "roster") }
    @Test fun benchEmpty() = paparazzi.snapshot { RosterOrBench(state(empty = true), "bench") }

    @Test fun rosterRetired() = paparazzi.snapshot {
        val state = state()
        Frame {
            Column(Modifier.padding(14.dp)) {
                SectionTitle("Недавно выбыли")
                TeamRetired(players(state, "retired").list(), {}, { _, _, _ -> }, moment(state))
            }
        }
    }

    @Test fun benchBanned() = paparazzi.snapshot {
        val state = state()
        Frame {
            Column(Modifier.padding(14.dp)) {
                SectionTitle("Исключённые вручную")
                TeamBannedCard(players(state, "banned").getJSONObject(0)) { _, _, _ -> }
            }
        }
    }

    @Test fun benchLower() = paparazzi.snapshot {
        val state = state()
        Frame {
            Column(Modifier.padding(14.dp)) {
                TeamBenchCard(players(state, "bench").getJSONObject(0), state.getJSONObject("settings"),
                    {}, { _, _, _ -> }, { _, _, _ -> }, moment(state))
            }
        }
    }

    @Test fun rosterExpanded() = paparazzi.snapshot { RosterCard(expanded = true) }
    @Test fun rosterRiskExpanded() = paparazzi.snapshot { RosterCard(expanded = true, index = 1) }
    @Test fun rosterFlip() = paparazzi.snapshot { RosterCard(flipped = true) }
    @Test fun rosterSwipeLeft() = paparazzi.snapshot { RosterCard(reveal = SwipeReveal.Left) }
    @Test fun rosterSwipeRight() = paparazzi.snapshot { RosterCard(reveal = SwipeReveal.Right) }

    @Composable
    private fun RosterCard(expanded: Boolean = false, flipped: Boolean = false, reveal: SwipeReveal? = null, index: Int = 0) {
        val state = state()
        val decisions = Loaded<List<JSONObject>>().apply { data = JSONArray(fixture("journal")).list().take(1) }
        Frame {
            Column(Modifier.padding(14.dp)) {
                TeamActiveCard(players(state, "active").getJSONObject(index), state.getJSONObject("settings"), state,
                    decisions, {}, {}, { _, _, _ -> }, initiallyExpanded = expanded, initiallyFlipped = flipped, initialReveal = reveal, now = moment(state))
            }
        }
    }

    @Test fun candidates() = paparazzi.snapshot { Candidates(true) }
    @Test fun candidatesUnfiltered() = paparazzi.snapshot { Candidates(false) }
    @Test fun candidatesSearch() = paparazzi.snapshot { Candidates(false, query = "игрок отбора") }
    @Test fun candidatesSearchFocused() = paparazzi.snapshot { Candidates(false, query = "игрок отбора", focusedView = true) }
    @Test fun candidatesEmpty() = paparazzi.snapshot { Candidates(true, empty = true) }
    @Test fun candidatesLoading() = paparazzi.snapshot { Candidates(true, loading = true) }
    @Test fun candidatesError() = paparazzi.snapshot { Candidates(true, error = true) }
    @Test fun candidatesNear() = paparazzi.snapshot {
        Frame {
            Column(Modifier.padding(14.dp)) {
                TeamNearMiss(JSONObject(fixture("candidates")).getJSONArray("rows").list(), { _, _, _ -> }, { _, _, _ -> })
            }
        }
    }

    @Test fun candidateTooltip() = paparazzi.snapshot {
        val candidates = JSONObject(fixture("candidates")).getJSONArray("rows").list()
        val row = candidates.first { !it.optBoolean("passed") && it.isNull("state") }
        val failed = row.getJSONArray("failed")
        val hint = List(failed.length()) { failed.getString(it) }.joinToString(", ")
        Frame {
            Box(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                Column(Modifier.padding(top = 80.dp)) { TeamNearMiss(candidates, { _, _, _ -> }, { _, _, _ -> }) }
                TeamTipLabel(hint, Modifier.align(Alignment.TopEnd).padding(top = 123.dp, end = 18.dp))
            }
        }
    }

    @Test fun bannedTooltip() = paparazzi.snapshot {
        val player = players(state(), "banned").getJSONObject(0)
        Frame {
            Box(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                Column(Modifier.padding(top = 55.dp)) {
                    SectionTitle("Исключённые вручную")
                    TeamBannedCard(player) { _, _, _ -> }
                }
                TeamTipLabel("Автопилот снова сможет выбрать игрока сам", Modifier.align(Alignment.TopEnd).padding(top = 105.dp))
            }
        }
    }

    @Test fun benchDrag() = paparazzi.snapshot {
        val state = state()
        Frame {
            PilotHeader(state, null, false, {}, {}, {})
            PilotTabs(2, players(state, "active").length() + players(state, "bench").length()) {}
            TeamRosterBench(state, "bench", {
                TeamPath(state, 13.0, "bench", "roster", { _, _ -> }, {}, true, {})
            }, emptyMap(), {}, {}, { _, _, _ -> }, { _, _, _ -> }, now = moment(state))
        }
    }

    @Test fun benchPlayer() = paparazzi.snapshot {
        val state = state()
        val player = JSONObject(fixture("bench_player"))
        Frame {
            Box(Modifier.fillMaxSize()) {
                RosterOrBench(state, "bench")
                PilotPlayerSheet(player, JSONArray(fixture("decisions")), null, player.getString("wallet"), state, {}, {})
            }
        }
    }

    @Test fun addressPending() = paparazzi.snapshot { Candidates(true, address = address, pending = true) }
    @Test fun addressInvalid() {
        assertFalse(isTeamAddress("0x123"))
        assertTrue(isTeamAddress(address))
        paparazzi.snapshot { Candidates(true, address = "0x123", invalidAddress = true) }
    }

    @Test fun addressGuard() = runBlocking {
        val sent = CompletableDeferred<Unit>()
        val api = object : Api(paparazzi.context) {
            var count = 0
            override suspend fun post(path: String, body: JSONObject): JSONObject {
                count++
                assertEquals("/api/autopilot/action", path)
                assertEquals(address, body.getString("wallet"))
                assertEquals("bench", body.getString("action"))
                sent.await()
                return JSONObject().put("card", JSONObject().put("state", "bench"))
            }
        }
        val submission = TeamSubmission()
        var returnedState: String? = null
        val run = launch(start = CoroutineStart.UNDISPATCHED) {
            assertTrue(submission.send(api, address, "bench") {
                returnedState = it?.optJSONObject("card")?.getString("state")
            })
        }
        assertTrue(submission.sending)
        assertFalse(submission.send(api, address, "bench") { error("Duplicate request completed") })
        assertEquals(1, api.count)
        sent.complete(Unit)
        run.join()
        assertFalse(submission.sending)
        assertEquals("bench", returnedState)
    }

    private val address = "0x00000000000000000000000000000000000000c7"

    @Composable
    private fun Candidates(
        passed: Boolean, query: String = "", empty: Boolean = false, loading: Boolean = false, error: Boolean = false,
        address: String = "", pending: Boolean = false, invalidAddress: Boolean = false, focusedView: Boolean = false,
    ) {
        val state = state(empty)
        val candidates = JSONObject(fixture("candidates"))
        val near = candidates.getJSONArray("rows").list()
        if (empty) candidates.put("rows", JSONArray())
        else candidates.put("rows", JSONArray(candidates.getJSONArray("rows").list().filter {
            (!passed || it.optBoolean("passed")) &&
                (it.optString("name").contains(query, ignoreCase = true) || it.optString("wallet").contains(query, ignoreCase = true))
        }))
        Frame {
            if (!focusedView) {
                PilotHeader(state, null, false, {}, {}, {})
                PilotTabs(2, players(state, "active").length() + players(state, "bench").length()) {}
            }
            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = if (focusedView) 180.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!focusedView) Header(state, "candidates")
                TeamCandidateFilters(query, {}, passed, {}, address, {}, !pending, {},
                    addressError = invalidAddress, showSearchFocus = query.isNotEmpty())
                when {
                    loading -> Placeholder(170)
                    error -> TeamCandidateError("Проверка: сервер временно недоступен")
                    else -> TeamCandidateTable(candidates, true, "score", false, {}, {}, { _, _, _ -> })
                }
                if (focusedView) TeamNearMiss(near, { _, _, _ -> }, { _, _, _ -> })
            }
        }
    }

    @Test fun rosterPin() = paparazzi.snapshot { Confirm("pin") }
    @Test fun rosterReplace() = paparazzi.snapshot { Confirm("replace") }
    @Test fun rosterRestore() = paparazzi.snapshot { Confirm("restore") }
    @Test fun rosterBan() = paparazzi.snapshot { Confirm("ban") }
    @Test fun benchPromote() = paparazzi.snapshot { Confirm("promote") }
    @Test fun benchRemove() = paparazzi.snapshot { Confirm("remove") }

    @Composable
    private fun Confirm(action: String) {
        val c = teamActions.getValue(action)
        Frame {
            Box(Modifier.fillMaxSize()) {
                RosterOrBench(state(), if (action in setOf("promote", "remove")) "bench" else "roster")
                NbConfirmSheet(c.title, c.message, {}, c.button, c.danger, c.hold) {}
            }
        }
    }
}
