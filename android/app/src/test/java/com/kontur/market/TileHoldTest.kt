package com.kontur.market

import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 3.4: a tap on a market tile opens the market, holding it shows the short sheet instead. */
class TileHoldTest {
    private val driver = SurfaceInteractionDriver()
    @get:Rule val paparazzi = driver.paparazzi

    private val event = JSONObject().put("slug", "hold-fixture").put("title", "Удержание рынка").put("volume", 1000)
        .put("contracts", JSONArray().put(JSONObject().put("condition", "c1").put("outcomes", JSONArray()
            .put(JSONObject().put("name", "Yes").put("price", .3)).put(JSONObject().put("name", "No").put("price", .7)))))

    @Test fun tapOpensTheMarketAndHoldShowsTheSheet() {
        val opened = mutableListOf<String>()
        val peeked = mutableListOf<String>()
        var at = Offset.Unspecified
        var down = 0L
        driver.interact({
            CompositionLocalProvider(LocalPeek provides { peeked += it }) {
                Box(Modifier.padding(12.dp)) { HomeMarketTile(event, { opened += it }, modifier = Modifier.width(220.dp)) }
            }
        }, { nodes ->
            val title = nodes.boundsWithText("Удержание рынка") ?: return@interact false
            at = title.center
            down = nodes.nowMillis
            nodes.finger(MotionEvent.ACTION_DOWN, at, down) && nodes.finger(MotionEvent.ACTION_UP, at, down)
        }, { nodes ->
            if (opened.isEmpty()) return@interact false
            assertEquals(listOf("/event/hold-fixture"), opened)
            assertTrue(peeked.isEmpty())
            down = nodes.nowMillis
            nodes.finger(MotionEvent.ACTION_DOWN, at, down)
        }, { nodes ->
            if (nodes.nowMillis - down < 700) false else nodes.finger(MotionEvent.ACTION_UP, at, down)
        })
        assertEquals(listOf("/event/hold-fixture"), peeked)
        assertEquals(1, opened.size)
    }
}
