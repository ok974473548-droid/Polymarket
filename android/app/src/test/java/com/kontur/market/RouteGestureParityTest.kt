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

    private enum class Drop { Open, Cancel, Outside, Favorite }

    @Test fun aHeldMarketOpensItsMenuAndReleasingOnTheCommandNavigatesOnce() = marketPress(Drop.Open)
    @Test fun cancellationOnAHighlightedMarketCommandDoesNotNavigate() = marketPress(Drop.Cancel)

    @Test fun liftingOutsideTheHighlightedCommandKeepsTheMenuOpen() = marketPress(Drop.Outside)
    @Test fun liftingOverADifferentCommandRunsOnlyTheFinalCommand() = marketPress(Drop.Favorite)

    private fun marketPress(drop: Drop) {
        val opened = mutableListOf<String>()
        var loginRequests = 0
        val market = JSONObject().put("title", "Рынок для проверки").put("slug", "gesture-market")
        var down = 0L
        var target = Offset.Zero
        driver.interact({
            MarketCardHost(null, true, {}) {
                Box(Modifier.padding(top = 80.dp)) { MarketCard(market, null, true, { opened += it }, { loginRequests++ }, {}) }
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
                val release = when (drop) {
                    Drop.Outside -> Offset(target.x, 20f)
                    Drop.Favorite -> nodes.boundsWithText("В избранное")?.center ?: return@interact false
                    else -> target
                }
                nodes.finger(if (drop == Drop.Cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP, release, down)
                true
            },
            { nodes -> nodes.visible("Открыть рынок") == (drop == Drop.Cancel || drop == Drop.Outside) },
        )
        assertEquals(if (drop == Drop.Open) listOf("/event/gesture-market") else emptyList(), opened)
        assertEquals(if (drop == Drop.Favorite) 1 else 0, loginRequests)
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
