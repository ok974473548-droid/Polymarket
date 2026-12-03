package com.kontur.market

import android.view.MotionEvent
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MarketOutcomeTouchTest {
    private val driver = SurfaceInteractionDriver()
    @get:Rule val paparazzi = driver.paparazzi
    private val back = object : OnBackPressedDispatcherOwner {
        override val onBackPressedDispatcher = OnBackPressedDispatcher()
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    @Test fun extremeAndBalancedOutcomesHaveSeparateTargetsInLtr() = verifyTargets(LayoutDirection.Ltr)

    @Test fun extremeAndBalancedOutcomesHaveSeparateTargetsInRtl() = verifyTargets(LayoutDirection.Rtl)

    @Test fun twoTargetsFitWhenTheRowIsExactlyNinetySixDp() {
        driver.interact({ Card(LayoutDirection.Ltr, 156, 99) {} }, { nodes ->
            val yes = nodes.bounds("Да") ?: return@interact false
            val no = nodes.bounds("Нет") ?: return@interact false
            assertEquals(48f, yes.width, 0f)
            assertEquals(48f, no.width, 0f)
            assertEquals(yes.right, no.left, 0f)
            true
        })
    }

    @Test
    fun eachSideOfAMultiContractMarketOpensItsOwnOutcome() {
        val event = fixture(50)
        val contracts = event.getJSONArray("contracts")
        contracts.put(JSONObject(contracts.getJSONObject(0).toString()).put("condition", "second"))
        val opened = mutableListOf<String>()
        driver.interact({
            CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides back) {
                MarketCardHost(null, guest = true, {}) {
                    Box(Modifier.width(320.dp)) { MarketCard(event, null, true, opened::add, {}, {}) }
                }
            }
        }, { nodes ->
            val yes = nodes.bounds("Да") ?: return@interact false
            val no = nodes.bounds("Нет") ?: return@interact false
            assertTrue(yes.width >= 48 && yes.height >= 48)
            assertTrue(no.width >= 48 && no.height >= 48)
            assertTrue(yes.right <= no.left)
            nodes.tap(towardOtherSide(no, yes))
        }, { nodes -> nodes.click("Да", bottom = true) })
        assertEquals(listOf(outcomeRoute(1), "/event/fixture?contract=second&outcome=0"), opened)
    }

    @Test
    fun selectRowsKeepSeparateTouchTargets() {
        var selected by mutableStateOf("one")
        val options = listOf("one" to "Первый", "two" to "Второй", "three" to "Третий")
        driver.interact({
            NbSelect(options, selected, { selected = it }, label = "Сортировка", preferBelow = true)
        }, { nodes ->
            val trigger = nodes.bounds("Сортировка, Первый") ?: return@interact false
            assertTrue(trigger.height >= 48)
            nodes.click("Сортировка, Первый")
        }, { nodes ->
            val second = nodes.bounds("Второй") ?: return@interact false
            val third = nodes.bounds("Третий") ?: return@interact false
            assertTrue(second.height >= 48 && third.height >= 48)
            assertTrue(second.bottom <= third.top)
            nodes.click("Третий")
        }, { nodes -> nodes.visible("Сортировка, Третий") })
        assertEquals("three", selected)
    }

    @Test
    fun holdingAnOutcomeKeepsItsClickSeparateFromTheCardMenu() {
        val opened = mutableListOf<String>()
        var touch = Offset.Unspecified
        var down = 0L
        driver.interact({ Card(LayoutDirection.Ltr, 320, 99, opened::add) }, { nodes ->
            val yes = nodes.bounds("Да") ?: return@interact false
            val no = nodes.bounds("Нет") ?: return@interact false
            touch = towardOtherSide(no, yes)
            down = nodes.nowMillis
            nodes.finger(MotionEvent.ACTION_DOWN, touch, down)
        }, { nodes ->
            if (nodes.nowMillis - down < 550) false else {
                assertFalse(nodes.visible("Открыть рынок"))
                assertTrue(opened.isEmpty())
                nodes.finger(MotionEvent.ACTION_UP, touch, down)
            }
        }, { nodes ->
            assertEquals(listOf(outcomeRoute(1)), opened)
            val head = nodes.boundsWithText(title(99)) ?: return@interact false
            touch = head.center
            down = nodes.nowMillis
            nodes.finger(MotionEvent.ACTION_DOWN, touch, down)
        }, { nodes ->
            if (!nodes.visible("Открыть рынок")) false else {
                assertEquals(listOf(outcomeRoute(1)), opened)
                nodes.finger(MotionEvent.ACTION_UP, touch, down)
            }
        })
        assertEquals(listOf(outcomeRoute(1)), opened)
    }

    private fun verifyTargets(direction: LayoutDirection) {
        val cases = listOf(99, 50, 1)
        var probability by mutableStateOf(cases.first())
        val opened = mutableListOf<String>()
        val measured = mutableListOf<Pair<Rect, Rect>>()
        val steps = cases.flatMapIndexed { index, odds ->
            val selected = if (odds == 1) 0 else 1
            listOf<(SurfaceInteractionDriver.EventNodes) -> Boolean>(
                tap@ { nodes ->
                    if (!nodes.visible(title(odds))) return@tap false
                    val yes = nodes.bounds("Да") ?: return@tap false
                    val no = nodes.bounds("Нет") ?: return@tap false
                    val (side, other) = if (selected == 0) yes to no else no to yes
                    measured += yes to no
                    assertTrue(nodes.tap(towardOtherSide(side, other)))
                    true
                },
                { nodes ->
                    val (yes, no) = measured.last()
                    nodes.tap(if (selected == 0) no.center else yes.center)
                },
                {
                    cases.getOrNull(index + 1)?.let { probability = it }
                    true
                },
            )
        }
        driver.interact({ Card(direction, 320, probability, opened::add) }, *steps.toTypedArray())
        val dimensions = cases.zip(measured).joinToString(" | ") { (odds, pair) ->
            val (yes, no) = pair
            "$odds¢: Да ${yes.width}×${yes.height}, Нет ${no.width}×${no.height}"
        }
        assertEquals("$direction $dimensions", listOf(1, 0, 1, 0, 0, 1).map(::outcomeRoute), opened)
        val expectedWidths = listOf(209f to 48f, 128f to 129f, 48f to 209f)
        for ((expected, pair) in expectedWidths.zip(measured)) {
            val (yes, no) = pair
            assertEquals(dimensions, expected, yes.width to no.width)
            assertTrue(dimensions, yes.height >= 48 && no.height >= 48)
            assertTrue(dimensions, if (direction == LayoutDirection.Ltr) yes.right <= no.left else no.right <= yes.left)
        }
    }

    @Composable
    private fun Card(direction: LayoutDirection, width: Int, yes: Int, open: (String) -> Unit) {
        CompositionLocalProvider(LocalLayoutDirection provides direction, LocalOnBackPressedDispatcherOwner provides back) {
            MarketCardHost(null, guest = true, {}) {
                Box(Modifier.width(width.dp).padding(horizontal = 14.dp)) {
                    key(yes) { MarketCard(fixture(yes), null, true, open, {}, {}) }
                }
            }
        }
    }

    private fun SurfaceInteractionDriver.EventNodes.tap(at: Offset): Boolean {
        val delivered = finger(MotionEvent.ACTION_DOWN, at, nowMillis)
        finger(MotionEvent.ACTION_UP, at, nowMillis)
        return delivered
    }

    private fun towardOtherSide(target: Rect, other: Rect) = target.center +
        Offset(if (other.center.x > target.center.x) 23.5f else -23.5f, 0f)

    private fun outcomeRoute(index: Int) = "/event/fixture?contract=conditional&outcome=$index"

    private fun title(yes: Int) = "Проверка рынка $yes"

    private fun fixture(yes: Int): JSONObject {
        val outcomes = JSONArray()
            .put(JSONObject().put("name", "Yes").put("price", yes / 100.0).put("token", "yes-token"))
            .put(JSONObject().put("name", "No").put("price", (100 - yes) / 100.0).put("token", "no-token"))
        val contract = JSONObject().put("condition", "conditional").put("outcomes", outcomes)
        return JSONObject().put("slug", "fixture").put("title", title(yes)).put("contracts", JSONArray().put(contract))
    }
}
