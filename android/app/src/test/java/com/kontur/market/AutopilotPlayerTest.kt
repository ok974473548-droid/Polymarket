package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test

class AutopilotPlayerTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 824, screenHeight = 1678,
        density = Density.XHIGH), theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 0.1)

    private fun fixture(name: String) = javaClass.getResource("/fixtures/$name")!!.readText()
    private fun player() = JSONObject(fixture("ap_parity_player.json"))
    private fun decisions() = JSONArray(fixture("ap_parity_decisions.json"))

    @Composable
    private fun Player(
        expanded: Boolean,
        offsetDp: Int = 0,
        player: JSONObject? = player(),
        decisions: JSONArray? = decisions(),
        error: String? = null,
        riskReset: Boolean = false,
    ) {
        val state = JSONObject(fixture("ap_parity_state.json"))
        val offset = if (offsetDp == Int.MAX_VALUE) offsetDp else with(LocalDensity.current) { offsetDp.dp.roundToPx() }
        CompositionLocalProvider(LocalStill provides true) {
            NebulaTheme {
                Box(Modifier.fillMaxSize().background(Nb.bg)) {
                    Column {
                        PilotHeader(state, null, false, {}, {}, {})
                        TeamRosterBench(state, "roster", {
                            TeamPath(state, 13.0, "roster", null, { _, _ -> }, {}, true, {})
                        }, emptyMap(), {}, {}, { _, _, _ -> }, { _, _, _ -> },
                            now = player?.optDouble("profiled", 0.0)?.plus(300) ?: 0.0)
                    }
                    PilotPlayerSheet(player, decisions, error, player?.optString("wallet").orEmpty(), state,
                        {}, {}, startExpanded = expanded, scroll = rememberScrollState(offset))
                    if (riskReset) PilotRiskReset(Api(paparazzi.context), player?.optString("wallet"), {}, {}, {})
                }
            }
        }
    }

    @Test fun half() = paparazzi.snapshot { Player(expanded = false) }
    @Test fun full() = paparazzi.snapshot { Player(expanded = true) }
    @Test fun analysis() = paparazzi.snapshot { Player(expanded = true, offsetDp = 969) }
    @Test fun history() = paparazzi.snapshot { Player(expanded = true, offsetDp = Int.MAX_VALUE) }
    @Test fun loading() = paparazzi.snapshot { Player(expanded = false, player = null, decisions = null) }
    @Test fun error() = paparazzi.snapshot {
        Player(expanded = false, player = null, decisions = null, error = "Проверка: сервер временно недоступен")
    }
    @Test fun collectingHistory() = paparazzi.snapshot {
        Player(expanded = false, player = player().apply { remove("metrics") }, decisions = null)
    }
    @Test fun riskReset() = paparazzi.snapshot {
        Player(expanded = true, offsetDp = 630, riskReset = true, player = player().apply {
            getJSONObject("card").getJSONObject("risk").put("pause_latched", true).put("state", "paused").put("multiplier", 0)
        })
    }
}
