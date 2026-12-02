package com.kontur.market

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BarSurfaceParityTest {
    private val driver = SurfaceInteractionDriver()
    @get:Rule val paparazzi = driver.paparazzi

    @Test fun portfolioToolbarDispatchesForEachAccountAndAutopilotToolbarDispatchesOnce() {
        val actions = mutableListOf<String>()
        val main = JSONObject().put("id", 1).put("kind", "main")
        val pilot = JSONObject().put("id", 3).put("kind", "autopilot")
        val copy = JSONObject().put("id", 4).put("kind", "copy")
        var account by mutableStateOf(main)
        driver.interact({
            Column(Modifier.padding(top = 60.dp)) {
                PortfolioFloatingActions(account, 3, { actions += it }, { actions += it })
                PilotToolbar(true, false, { actions += "toggle" }, { actions += "hold" }, { actions += "settings" }, { actions += "money" })
            }
        },
            { it.click("Пополнить") },
            { if (!it.click("Вывести")) false else { account = pilot; true } },
            { if (!it.click("Управление автопилотом")) false else { account = copy; true } },
            { it.click("Профиль копирования") },
            { val center = it.bounds("Пауза")?.center ?: return@interact false; it.swipe(center, center, requireDown = true); true },
            { val center = it.bounds("Настроить")?.center ?: return@interact false; it.swipe(center, center, requireDown = true); true },
            { val center = it.bounds("Деньги")?.center ?: return@interact false; it.swipe(center, center, requireDown = true); true },
        )
        assertEquals(listOf("in", "out", "/autopilot", "/copy-trading?profile=4", "toggle", "settings", "money"), actions)
    }

    @Test fun capsuleRequiresBothTheScrollThresholdAndTheActualHeadingToLeaveTheViewport() {
        val list = LazyListState()
        var titleInset by mutableFloatStateOf(15f)
        driver.interact({
            val bounds = remember { PageHeadingBounds() }
            Column(Modifier.padding(top = 50.dp)) {
                Text(if (pageCapsuleShown(list, bounds, 0)) "Капсула" else "Шапка")
                LazyColumn(bounds.viewport.height(480.dp), state = list) {
                    item { Box(Modifier.height(700.dp)) {
                        Box(Modifier.padding(top = titleInset.dp)) { Text("Портфель", bounds.title) }
                    } }
                    item { Box(Modifier.height(700.dp)) }
                }
            }
        },
            { if (!it.visible("Шапка")) false else { list.requestScrollToItem(0, 120); true } },
            { if (list.firstVisibleItemScrollOffset != 120) false else { assertTrue(it.visible("Шапка")); list.requestScrollToItem(0, 121); true } },
            { if (!it.visible("Капсула")) false else { titleInset = 250f; true } },
            { if (!it.visible("Шапка")) false else { list.requestScrollToItem(0, 300); true } },
            { if (!it.visible("Капсула")) false else { list.requestScrollToItem(0); true } },
            { it.visible("Шапка") },
        )
    }

    @Test fun wideBridgeReversesItsShrinkAndRestoresStatusAfterScrollingBack() {
        val state = JSONObject().put("enabled", true)
        val heights = mutableListOf<Float>()
        var scroll by mutableFloatStateOf(0f)
        driver.interact({
            Column(Modifier.padding(top = 60.dp)) {
                PilotHeader(state, null, false, {}, {}, {}, bridgeScrollDp = scroll)
            }
        },
            { val h = it.bounds("Автопилот")?.height ?: return@interact false; heights += h; scroll = 80f; true },
            { val h = it.bounds("Автопилот")?.height ?: return@interact false; if (h >= heights.last()) return@interact false; heights += h; scroll = 160f; true },
            { val h = it.bounds("Автопилот")?.height ?: return@interact false; if (h >= heights.last()) return@interact false; heights += h; scroll = 0f; true },
            { val h = it.bounds("Автопилот")?.height ?: return@interact false; if (h != heights.first()) return@interact false; heights += h; true },
        )
        assertTrue("Title heights at 0, 80, 160 and back: $heights",
            heights[0] > heights[1] && heights[1] > heights[2] && heights[0] == heights[3])
    }
}
