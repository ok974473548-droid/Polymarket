package com.kontur.market

import android.view.MotionEvent
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalSharedTransitionApi::class)
class MarketHeroParityTest {
    private val driver = SurfaceInteractionDriver()
    @get:Rule val paparazzi = driver.paparazzi

    @Test fun catalogueThumbnailMatchesDuringSlowEventLoadAndReturnsToTheSameCard() {
        val origin = "tab:MARKETS"
        var route by mutableStateOf(origin)
        var shared: SharedTransitionScope? = null
        var original: Rect? = null
        val name = "Карточка 3"
        val eventName = "Событие 3 с сервера"
        val target = "/event/fixture-3"
        val owner = object : OnBackPressedDispatcherOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
        }
        val api = HeroApi(eventName)
        driver.interact(
            {
                CompositionLocalProvider(LocalStill provides false, LocalOnBackPressedDispatcherOwner provides owner) {
                    BackHandler(route == target) { route = origin }
                    MarketPageTransition(route) { page ->
                        val scope = LocalMarketHero.current!!.shared
                        SideEffect { shared = scope }
                        if (page == origin) BrowseMarketsScreen(api, "/markets?view=list", {}, { route = it }, {})
                        else EventScreen(api, page, {}, { route = it })
                    }
                }
            },
            { api.marketsRead == 1 && it.visible("Рынки Polymarket") && it.scrollTo(7) },
            { nodes ->
                val bounds = nodes.bounds(name) ?: return@interact false
                if (!nodes.click(name, bottom = true)) false else {
                    original = bounds
                    assertEquals(target, route)
                    true
                }
            },
            {
                if (shared?.isTransitionActive != true || api.eventsRead == 0) false
                else {
                    assertFalse(api.eventReturned)
                    assertTrue(it.visible(name))
                    true
                }
            },
            {
                if (!api.eventReturned || !it.visible(eventName) || shared?.isTransitionActive == true) false
                else {
                    owner.onBackPressedDispatcher.onBackPressed()
                    assertEquals(origin, route)
                    true
                }
            },
            {
                if (api.marketsRead < 2 || it.bounds(name) == null) false
                else {
                    assertFalse(api.marketRefreshReturned)
                    true
                }
            },
            {
                if (!api.marketRefreshReturned || shared?.isTransitionActive != false || it.bounds(name) == null) false
                else {
                    assertEquals(original!!.top, it.bounds(name)!!.top, 2f)
                    true
                }
            },
        )
        assertEquals(1, api.eventsRead)
    }

    @Test fun cardTooltipUsesTheSharedPlacementAndDisappearsWhenTheMouseLeaves() {
        val event = JSONObject().put("slug", "tip-fixture").put("title", "Тонкий рынок")
            .put("volume24h", 100).put("liquidity", 5000)
        val tip = NbTooltipState()
        val explanation = marketThinReason(event)!!
        driver.interact(
            { NbTooltipHost(tip, Modifier.fillMaxSize()) { MarketCard(event, null, false, {}, {}, {}) } },
            {
                val anchor = it.bounds("мало сделок") ?: return@interact false
                it.hover(MotionEvent.ACTION_HOVER_ENTER, anchor.center)
                it.hover(MotionEvent.ACTION_HOVER_MOVE, anchor.center)
                true
            },
            {
                val anchor = tip.anchor ?: return@interact false
                assertEquals("market:tip-fixture:thin", tip.owner)
                assertEquals(explanation, tip.message)
                assertTrue(tip.webPlacement)
                val actual = it.boundsWithText(explanation) ?: return@interact false
                // Semantics reports the text rectangle, inset 10 dp from the displayed surface.
                assertEquals(siteTipY(anchor.top.toInt(), anchor.bottom.toInt(), actual.height.toInt() + 20, 839, 8, 64).toFloat(),
                    actual.top - 10, 1f)
                it.hover(MotionEvent.ACTION_HOVER_MOVE, Offset(2f, 2f))
                it.hover(MotionEvent.ACTION_HOVER_EXIT, Offset(-2f, -2f))
                true
            },
            { tip.owner == null && it.boundsWithText(explanation) == null },
        )
        assertNull(tip.owner)
    }

    private inner class HeroApi(private val eventName: String) : Api(paparazzi.context) {
        var marketsRead = 0
        var eventsRead = 0
        var eventReturned = false
        var marketRefreshReturned = false
        val cards = List(20) { i ->
            JSONObject().put("slug", "fixture-$i").put("title", "Карточка $i").put("closed", true)
        }

        override suspend fun get(path: String): Any = when (path.substringBefore('?')) {
            "/api/markets" -> {
                if (++marketsRead > 1) {
                    delay(520)
                    marketRefreshReturned = true
                }
                JSONObject().put("data", JSONArray(cards))
            }
            "/api/event" -> {
                assertEquals("/api/event?slug=fixture-3", path)
                eventsRead++
                delay(760)
                eventReturned = true
                JSONObject().put("data", JSONObject(cards[3].toString()).put("title", eventName))
            }
            else -> JSONArray()
        }
    }
}
