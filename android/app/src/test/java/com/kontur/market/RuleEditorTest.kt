package com.kontur.market

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.unit.dp
import com.android.resources.Density
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test

class RuleEditorTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 824, screenHeight = 1678, density = Density.XHIGH),
        theme = "android:Theme.Material.NoActionBar",
        maxPercentDifference = 0.1,
    )

    private fun fixture(name: String) = JSONObject(javaClass.getResource("/fixtures/ap_parity_$name.json")!!.readText())

    @Test fun half() = editor(RuleEditorStart())
    @Test fun expanded() = editor(RuleEditorStart(expanded = true))
    @Test fun capital() = allIn(0)
    @Test fun history() = allIn(1)
    @Test fun selection() = allIn(2)
    @Test fun execution() = allIn(3)
    @Test fun trial() = allIn(4)
    @Test fun retention() = allIn(5)
    @Test fun noMatch() = editor(RuleEditorStart(expanded = true, all = true, group = 5, filter = "невозможный запрос"))
    @Test fun invalid() = editor(invalidDraft())
    @Test fun discard() = editor(invalidDraft().copy(discard = true))

    private fun allIn(group: Int) = editor(RuleEditorStart(expanded = true, all = true, group = group))

    private fun invalidDraft() = RuleEditorStart(expanded = true, all = true, group = 1,
        edits = mapOf("history_min_events" to "4"), invalidField = "history_min_events")

    private fun editor(initial: RuleEditorStart) {
        val state = fixture("state")
        val summary = fixture("summary")
        paparazzi.snapshot {
            CompositionLocalProvider(LocalStill provides true) {
                NebulaTheme {
                    Box(Modifier.fillMaxSize().background(Nb.bg)) {
                        Box(Modifier.fillMaxSize().blur(7.dp)) {
                            AutopilotBody(Pilot(summary, state), null, false, {}, {})
                        }
                        RulesBody(state, null, {}, false, null, {}, {}, initial = initial)
                    }
                }
            }
        }
    }
}
