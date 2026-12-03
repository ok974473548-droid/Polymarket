package com.kontur.market

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density as RenderDensity
import com.android.resources.ScreenOrientation
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private val ruleWindowEdits = mapOf("active_count" to "9", "copy_pct" to "11", "event_cap_pct" to "11",
    "trial_budget_pct" to "11", "history_min_events" to "16", "min_recent" to "3", "bench_size" to "5")

class RuleWindowGeometryTest {
    private val ui = SurfaceInteractionDriver()
    @get:Rule val paparazzi = ui.paparazzi

    @Test fun largeTextAndSevenChangesLeaveAllActionsAboveTheKeyboard() {
        val state = JSONObject(javaClass.getResource("/fixtures/ap_parity_state.json")!!.readText())
        var submitted: JSONObject? = null
        ui.interact({
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.35f)) {
                // The system has already removed the IME and navigation area from these bounds.
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.size(320.dp, 300.dp)) {
                        RulesBody(state, null, {}, false, null, {}, { submitted = it },
                            initial = RuleEditorStart(edits = ruleWindowEdits))
                    }
                }
            }
        }, { nodes ->
            val actions = listOf("По умолчанию", "Отмена", "Сохранить · 7")
            if (actions.any { nodes.bounds(it) == null }) return@interact false
            actions.forEach { label ->
                val bounds = requireNotNull(nodes.bounds(label))
                assertTrue("$label: $bounds", bounds.left >= 0f && bounds.right <= 320f &&
                    bounds.top >= 0f && bounds.bottom <= 300f && bounds.height in 48f..60f && bounds.width >= 48f)
            }
            val area = nodes.verticalScroll()?.second ?: return@interact false
            nodes.swipe(Offset(area.center.x, area.bottom - 12f), Offset(area.center.x, area.bottom - 68f))
            true
        }, { nodes ->
            val area = requireNotNull(nodes.verticalScroll()).second
            val label = "Поиск по настройкам"
            val field = nodes.fullyVisibleBounds(label)
            assertTrue("Поле: ${nodes.bounds(label)}, область списка: $area", field != null &&
                field.width >= 200f && field.top >= area.top - 1 && field.bottom <= area.bottom + 1)
            val action = requireNotNull(nodes.fullyVisibleBounds("Сохранить · 7"))
            assertTrue("Поле перекрывается кнопкой: $field, $action", field!!.bottom <= action.top)
            nodes.click("Сохранить · 7")
        })
        assertEquals(ruleWindowEdits.keys, submitted?.keys()?.asSequence()?.toSet())
    }
}

class RuleShortWindowSnapshotTest {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 320, screenHeight = 300, density = RenderDensity.MEDIUM,
            orientation = ScreenOrientation.LANDSCAPE),
        theme = "android:Theme.Material.NoActionBar",
    )

    @Test fun beforeEditing() = capture(emptyMap())
    @Test fun sevenChanges() = capture(ruleWindowEdits)

    private fun capture(edits: Map<String, String>) {
        val state = JSONObject(javaClass.getResource("/fixtures/ap_parity_state.json")!!.readText())
        paparazzi.snapshot {
            CompositionLocalProvider(LocalStill provides true, LocalDensity provides Density(1f, 1.35f)) {
                NebulaTheme {
                    RulesBody(state, null, {}, false, null, {}, {}, initial = RuleEditorStart(edits = edits))
                }
            }
        }
    }
}
