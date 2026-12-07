package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AutopilotOverviewTest {
    // lists remember open/closed for the whole app run; each test starts from the defaults
    @Before fun freshLists() = ListMemory.open.clear()

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6.copy(
        screenWidth = 824, screenHeight = 1678, density = Density.XHIGH,
    ), theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 0.1)

    private fun fixture(name: String) = requireNotNull(javaClass.getResource("/fixtures/ap_parity_$name.json")).readText()
    private fun state() = JSONObject(fixture("state"))
    private fun summary() = JSONObject(fixture("summary"))
    private fun journalRows() = JSONArray(fixture("journal")).list()

    @Composable
    private fun Frame(body: @Composable () -> Unit) {
        CompositionLocalProvider(LocalStill provides true) {
            NebulaTheme { Box(Modifier.fillMaxSize().background(Nb.bg)) { body() } }
        }
    }

    @Composable
    private fun Overview(
        period: String = "all", first: Int = 0, fan: Boolean = false, flip: Boolean = false,
        summary: JSONObject? = summary(), state: JSONObject = state(), hint: String? = null, scroll: Int = 0,
        error: String? = null,
    ) {
        Column(Modifier.fillMaxSize()) {
            PilotHeader(state, summary, false, {}, {}, {})
            PilotTabs(0, state.getJSONObject("players").optJSONArray("active").list().size + state.getJSONObject("players").optJSONArray("bench").list().size) {}
            AutopilotBody(summary?.let { Pilot(it, state) }, error, false, {}, {}, includeHeader = false, initialPeriod = period,
                listState = rememberLazyListState(first, scroll), initialFan = fan, initialDayFlipped = flip, initialHint = hint)
        }
    }

    @Test fun overview() = paparazzi.snapshot { Frame { Overview() } }
    @Test fun overview7d() = paparazzi.snapshot { Frame { Overview("7d") } }
    @Test fun overview30d() = paparazzi.snapshot { Frame { Overview("30d") } }
    @Test fun overview1d() = paparazzi.snapshot { Frame { Overview("1d") } }
    @Test fun overviewHint() = paparazzi.snapshot { Frame { Overview(hint = "Итог") } }
    @Test fun overviewDrawdownHint() = paparazzi.snapshot { Frame { Overview(hint = "Спад", scroll = 140) } }
    @Test fun overviewLower() = paparazzi.snapshot { Frame { Overview(first = 2) } }
    @Test fun summaryError() = paparazzi.snapshot { Frame { Overview(summary = null, error = "Проверка: сервер временно недоступен") } }
    @Test fun overviewDayFlip() = paparazzi.snapshot { Frame { Overview(first = 1, flip = true) } }
    @Test fun overviewBetFan() = paparazzi.snapshot { Frame { Overview(first = 3, fan = true) } }
    @Test fun overviewResults() = paparazzi.snapshot { Frame { Overview(first = 4) } }
    @Test fun overviewEmpty() = EmptyOverview(0)
    @Test fun overviewEmptyLower() = EmptyOverview(2)

    private fun EmptyOverview(first: Int) = paparazzi.snapshot {
        Frame {
            val data = summary().apply {
                listOf("open", "attention", "curve", "daily", "day_bets").forEach { put(it, JSONArray()) }
            }
            val emptyState = state().put("players", JSONObject())
            Overview(first = first, summary = data, state = emptyState)
        }
    }

    @Test fun enableCountOpen() = countPicker()
    @Test fun enableCountSelected() = countPicker(count = 12)

    private fun countPicker(count: Int? = null) = paparazzi.snapshot {
        Frame {
            val initial = state().put("account", JSONObject.NULL)
            val accounts = JSONObject(requireNotNull(javaClass.getResource("/fixtures/accounts.json")).readText())
            PilotIntroBody(8) {}
            PilotEnableSheet(Api(paparazzi.context), initial, accounts.getJSONArray("accounts").getJSONObject(0),
                {}, {}, {}, initialCount = count, showCountOptions = count == null)
        }
    }

    @Test fun drumWrapsInShortestDirection() {
        org.junit.Assert.assertEquals(10, nextDrumPosition(9f, 0))
        org.junit.Assert.assertEquals(-1, nextDrumPosition(0f, 9))
        org.junit.Assert.assertEquals(7, nextDrumPosition(2f, 7))
        org.junit.Assert.assertEquals(11, nextDrumPosition(9.3f, 1))
    }

    @Test fun guest() = paparazzi.snapshot { Frame { AutopilotGuest(Api(paparazzi.context), {}, {}, {}) } }
    @Test fun login() = paparazzi.snapshot { Frame { AutopilotGuest(Api(paparazzi.context), {}, {}, {}, startLogin = true) } }

    @Test fun overviewCapsule() = paparazzi.snapshot {
        Frame {
            Column {
                AutopilotCapsule(summary(), "7d", state().getJSONObject("account"), true, null, {}, {})
                Overview(first = 4)
            }
        }
    }

    @Test fun loading() = paparazzi.snapshot { Frame { AutopilotBody(null, null, true, {}, {}) } }
    @Test fun error() = paparazzi.snapshot { Frame { AutopilotBody(null, "Проверка: сервер временно недоступен", false, {}, {}) } }
    @Test fun overviewBetSheet() = paparazzi.snapshot {
        Frame {
            Overview(first = 3, fan = true)
            val data = summary()
            val bet = data.getJSONArray("open").getJSONObject(0)
            val now = data.optLong("at")
            NbSheet(bet.optString("title"), {}, hideHeader = true, bodySpacing = 0.dp, containerColor = Nb.card, bodyPadding = PaddingValues(18.dp)) {
                PilotBetDetailsBody(bet, now, List(35) { index -> (now - (34 - index) * 5400) to (.235 + kotlin.math.cos(index / 5.0) * .03) }, {}, {})
            }
        }
    }

    @Composable
    private fun Journal(rows: List<JSONObject>?, filter: String = "", expanded: Boolean = false, error: String? = null) {
        val state = state()
        Column(Modifier.fillMaxSize()) {
            PilotHeader(state, null, false, {}, {}, {})
            PilotTabs(3, 12) {}
            val id = rows?.firstOrNull()?.optString("id")
            PilotJournalBody(rows, error, filter, {}, initialExpanded = listOfNotNull(id.takeIf { expanded }), now = summary().optLong("at")) {
                Loaded<JSONObject>().apply { data = JSONObject(fixture("player")) }
            }
        }
    }

    @Test fun journal() = paparazzi.snapshot { Frame { Journal(journalRows()) } }
    @Test fun journalExpanded() = paparazzi.snapshot { Frame { Journal(journalRows(), expanded = true) } }
    @Test fun journalTeam() = paparazzi.snapshot { Frame { Journal(journalRows(), "team") } }
    @Test fun journalRules() = paparazzi.snapshot { Frame { Journal(journalRows(), "rules") } }
    @Test fun journalRisk() = paparazzi.snapshot { Frame { Journal(journalRows(), "risk") } }
    @Test fun journalEmpty() = paparazzi.snapshot { Frame { Journal(emptyList()) } }
    @Test fun journalError() = paparazzi.snapshot { Frame { Journal(null, error = "Проверка: сервер временно недоступен") } }
    @Test fun journalLoading() = paparazzi.snapshot { Frame { Journal(null) } }
}
