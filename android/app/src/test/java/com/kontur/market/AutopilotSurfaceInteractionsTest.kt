package com.kontur.market

import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AutopilotSurfaceInteractionsTest {
    private val driver = SurfaceInteractionDriver()
    @get:Rule val paparazzi = driver.paparazzi

    @Test fun draggingTheTabStripRevealsRulesWithoutSelectingUntilTap() {
        var selected by mutableStateOf(0)
        val visits = mutableListOf<Int>()
        var waitForRelease = 0L
        driver.interact(
            {
                Box(Modifier.fillMaxSize().padding(top = 85.dp)) {
                    PilotTabs(selected, 12) { selected = it; visits += it }
                }
            },
            { nodes ->
                assertTrue(nodes.selected("Обзор"))
                assertNull(nodes.bounds("Правила"))
                val from = nodes.bounds("Ставки")?.center ?: return@interact false
                nodes.swipe(Offset(380f, from.y), Offset(34f, from.y), requireDown = true)
                waitForRelease = nodes.now + 850
                true
            },
            { nodes ->
                if (nodes.now < waitForRelease) return@interact false
                val rules = nodes.bounds("Правила") ?: return@interact false
                if (rules.width < 35f) return@interact false
                assertTrue(visits.isEmpty())
                nodes.swipe(rules.center, rules.center, requireDown = true)
                true
            },
            { nodes -> nodes.selected("Правила") && visits == listOf(4) },
        )
    }

    @Test fun copyDelayHistogramShowsItsBucketOnHoverAndTouch() {
        val state = NbTooltipState()
        val bucket = "1–2: 2"
        val rows = listOf(.2, 1.1, 1.5, 4.0).mapIndexed { index, delay ->
            JSONObject().put("id", index).put("status", "filled").put("title", "Событие ${index + 1}")
                .put("leader_ts", 1796210000).put("at", 1796210000 + delay)
        }
        driver.interact(
            {
                NbTooltipHost(state, Modifier.fillMaxSize().padding(top = 85.dp)) {
                    PilotBetsBody(rows, null, JSONObject(), true, "", null, emptyList(), emptyMap(),
                        {}, {}, {}, {}, {}, {}, {}, now = 1796210050.0)
                }
            },
            { nodes ->
                val target = nodes.bounds(bucket)?.center ?: return@interact false
                assertNull(state.owner)
                nodes.hover(MotionEvent.ACTION_HOVER_ENTER, target)
                nodes.hover(MotionEvent.ACTION_HOVER_MOVE, target)
                true
            },
            { _ ->
                assertNull("The tooltip should wait before appearing", state.owner)
                true
            },
            { nodes ->
                if (state.owner != "copy-delay:1" || state.message != bucket) return@interact false
                val tabs = nodes.bounds("Копии сделок")?.center ?: return@interact false
                nodes.hover(MotionEvent.ACTION_HOVER_MOVE, tabs)
                nodes.hover(MotionEvent.ACTION_HOVER_EXIT, tabs)
                true
            },
            { nodes ->
                if (state.owner != null) return@interact false
                val target = nodes.bounds(bucket)?.center ?: return@interact false
                nodes.swipe(target, target, requireDown = true)
                true
            },
            { state.owner == "copy-delay:1" && state.message == bucket && state.deadline > 0L },
        )
    }
}
