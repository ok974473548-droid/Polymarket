package com.kontur.market

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarketPressSlideTest {
    @Test fun releasingOnEachMarketCommandRunsOnlyItsOwnCallback() {
        val actions = mutableListOf<String>()
        val items = marketCardPressActions(
            Watch(true) { actions += "star" },
            open = { actions += marketRoute("central bank") },
            share = { actions += "share" },
        )
        assertEquals(listOf("open", "star", "share"), items.map { it.key })
        assertEquals(listOf("Открыть рынок", "Убрать из избранного", "Поделиться"), items.map { it.label })
        val gesture = NbPressSlideState()
        items.forEachIndexed { index, item ->
            gesture.register(item.key, Rect(0f, index * 48f, 300f, (index + 1) * 48f), item.run)
        }

        gesture.begin()
        assertNull(gesture.release())
        assertEquals(emptyList<String>(), actions)
        for (index in items.indices) {
            gesture.begin()
            gesture.move(Offset(150f, ((index + 1) % items.size) * 48f + 24f))
            gesture.move(Offset(150f, index * 48f + 24f))
            assertEquals(index, actions.size)
            gesture.release()?.invoke()
            assertNull(gesture.release())
        }
        assertEquals(listOf("/event/central%20bank", "star", "share"), actions)
    }

    @Test fun favoriteUsesTheSameLoginCallbackAsTheGuestStar() {
        var loginRequests = 0
        val items = marketCardPressActions(Watch(false) { loginRequests++ },
            open = { error("Unexpected market navigation") }, share = { error("Unexpected sharing") })
        val favorite = items.single { it.key == "star" }
        assertEquals("В избранное", favorite.label)
        favorite.run()
        assertEquals(1, loginRequests)
    }
}
