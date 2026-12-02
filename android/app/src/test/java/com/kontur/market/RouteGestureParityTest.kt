package com.kontur.market

import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RouteGestureParityTest {
    private val driver = SurfaceInteractionDriver()
    @get:Rule val paparazzi = driver.paparazzi

    @Test fun aHeldMarketOpensItsMenuAndReleasingOnTheCommandNavigatesOnce() = marketPress(cancel = false)
    @Test fun cancellationOnAHighlightedMarketCommandDoesNotNavigate() = marketPress(cancel = true)

    private fun marketPress(cancel: Boolean) {
        val opened = mutableListOf<String>()
        val market = JSONObject().put("title", "Рынок для проверки").put("slug", "gesture-market")
        var down = 0L
        var target = Offset.Zero
        driver.interact({
            MarketCardHost(null, true, {}) {
                Box(Modifier.padding(top = 80.dp)) { MarketCard(market, null, true, { opened += it }, {}, {}) }
            }
        },
            { nodes ->
                val title = nodes.bounds("Рынок для проверки") ?: return@interact false
                down = nodes.nowMillis
                nodes.finger(MotionEvent.ACTION_DOWN, title.center, down)
            },
            { nodes ->
                val option = nodes.bounds("Открыть рынок") ?: return@interact false
                assertEquals(emptyList<String>(), opened)
                target = option.center
                nodes.finger(MotionEvent.ACTION_MOVE, target, down)
            },
            { nodes ->
                nodes.finger(if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP, target, down)
                true
            },
            { nodes -> if (cancel) nodes.visible("Открыть рынок") else opened.size == 1 && !nodes.visible("Открыть рынок") },
        )
        assertEquals(if (cancel) emptyList() else listOf("/event/gesture-market"), opened)
    }

    @Test fun pullAtTopRefreshesTheNotificationReadWithoutNavigating() {
        var reads = 0
        val api = object : Api(paparazzi.context) {
            override suspend fun get(path: String): Any {
                assertEquals("/api/notifications", path)
                reads++
                return JSONObject().put("rows", JSONArray()).put("unread", 0)
            }
        }
        driver.interact({
            Box(Modifier.padding(top = 64.dp)) {
                SiteRouteRefresh("/notify") { NotificationsScreen(api, {}, {}) }
            }
        },
            { nodes ->
                val start = nodes.bounds("Пока нет уведомлений. Здесь появятся сработавшие копии сделок.")?.center ?: return@interact false
                nodes.swipe(start, start + Offset(0f, 40f), requireDown = true)
                true
            },
            { nodes ->
                assertEquals(1, reads)
                val start = nodes.bounds("Пока нет уведомлений. Здесь появятся сработавшие копии сделок.")?.center ?: return@interact false
                nodes.swipe(start, start + Offset(0f, 265f), cancel = true, requireDown = true)
                true
            },
            { nodes ->
                assertEquals(1, reads)
                val start = nodes.bounds("Пока нет уведомлений. Здесь появятся сработавшие копии сделок.")?.center ?: return@interact false
                nodes.swipe(start, start + Offset(0f, 265f), requireDown = true)
                true
            },
            { reads == 2 },
        )
        assertEquals(2, reads)
    }
}
