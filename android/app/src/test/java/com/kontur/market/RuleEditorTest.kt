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
    @Test fun impactCarousel() = editor(RuleEditorStart(expanded = true, impactScrollDp = 128))
    @Test fun slider() = editor(variant(0, sliderDraft).copy(focusedSlider = "active_count"))
    @Test fun winRate() = editor(variant(2, winRateDraft))
    @Test fun winRateLower() = editor(variant(2, winRateDraft).atRule("min_wr", 37))
    @Test fun market() = editor(variant(3, marketDraft))
    @Test fun marketLower() = editor(variant(3, marketDraft).atRule("copy_slip_pct", 56))
    @Test fun legacy() = editor(variant(5, legacyDraft))
    @Test fun legacyLower() = editor(variant(5, legacyDraft).atRule("retention_mode", 279))
    @Test fun defaults() = editor(variant(5, legacyDraft).atRule("retention_mode", 263).copy(resetDefaults = true))
    @Test fun switchOff() = editor(variant(4, earlyOffDraft).atRule("probation_days", 138))
    @Test fun dropdown() = editor(variant(1, earlyOffDraft).copy(scrollDp = 84, openDropdown = "history_window"))

    // Use the first rule and offset measured against the browser form viewport, above the sticky categories.
    @Test fun capital1() = allIn(0, "active_count", 95)
    @Test fun capital2() = allIn(0, "max_portfolio_drawdown_pct", 77)
    @Test fun history1() = allIn(1, "history_window", 95)
    @Test fun history2() = allIn(1, "history_window", 202)
    @Test fun selection1() = allIn(2, "selection", 95)
    @Test fun selection2() = allIn(2, "max_top_share", 65)
    @Test fun execution1() = allIn(3, "copy_mode", 95)
    @Test fun execution2() = allIn(3, "min_payout", 113)
    @Test fun execution3() = allIn(3, "min_leader_trade", 21)
    @Test fun trial1() = allIn(4, "bench_size", 95)
    @Test fun trial2() = allIn(4, "probation_days", 104)
    @Test fun trial3() = allIn(4, "probation_min_bets", 108)
    @Test fun retention1() = allIn(5, "retention_mode", 95)
    @Test fun retention2() = allIn(5, "profit_activation_pct", 45)
    @Test fun retention3() = allIn(5, "reduction_pct", 171)
    @Test fun retention4() = allIn(5, "inactive_days", 14)
    @Test fun retention5() = allIn(5, "rotation_margin", 48)

    private val sliderDraft = mapOf("active_count" to "9")
    private val winRateDraft = sliderDraft + ("selection" to "winrate")
    private val marketDraft = winRateDraft + ("copy_mode" to "market")
    private val legacyDraft = marketDraft + ("retention_mode" to "legacy")
    private val earlyOffDraft = mapOf("allow_early" to "false")

    private fun variant(group: Int, edits: Map<String, String>) =
        RuleEditorStart(expanded = true, all = true, group = group, edits = edits)

    private fun RuleEditorStart.atRule(key: String?, offset: Int) = copy(firstRule = key, scrollDp = offset)

    private fun allIn(group: Int, key: String? = null, offset: Int = 0) =
        editor(variant(group, emptyMap()).atRule(key, offset))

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
