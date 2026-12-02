package com.kontur.market

import androidx.compose.ui.geometry.Offset
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class SwipeRowInteractionTest {
    private val driver = SurfaceInteractionDriver()
    @get:Rule val paparazzi = driver.paparazzi

    @Test fun flippingPlayerClosesExposedPinActionAndReenablesSwipingOnReturn() {
        val player = JSONObject().put("wallet", "0x123456789").put("name", "Игрок")
        val front = "Игрок: нажмите, чтобы увидеть путь игрока"
        val back = "Путь: Игрок"
        val requests = mutableListOf<String>()
        fun revealPin(nodes: SurfaceInteractionDriver.EventNodes): Boolean {
            val card = nodes.bounds(front) ?: return false
            val start = Offset(card.left + 24f, card.center.y)
            nodes.swipe(start, start + Offset(102f, 0f), requireDown = true)
            return true
        }
        driver.interact({
            TeamActiveCard(player, JSONObject(), JSONObject(), null, {}, {}, { _, action, _ -> requests += action })
        },
            ::revealPin,
            { nodes -> nodes.countActions("Закрепление") == 1 && nodes.click(front) },
            { nodes ->
                if (!nodes.visible(back)) return@interact false
                assertFalse("Pin is still actionable on the back of the player card", nodes.click("Закрепление"))
                nodes.click(back)
            },
            { nodes -> nodes.visible(front) && !nodes.visible("Закрепление") },
            ::revealPin,
            { nodes -> nodes.click("Закрепление") },
            { requests.size == 1 },
        )
        assertEquals(listOf("pin"), requests)
    }
}
