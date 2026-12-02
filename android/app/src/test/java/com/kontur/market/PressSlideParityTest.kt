package com.kontur.market

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PressSlideParityTest {
    private val profile = Rect(12f, 520f, 400f, 568f)
    private val favorite = Rect(12f, 568f, 400f, 616f)
    private val copy = Rect(12f, 616f, 400f, 664f)

    @Test fun releasingChoosesTheLastHighlightedCommandExactlyOnce() {
        val clicks = mutableListOf<String>()
        val menu = NbPressSlideState()
        menu.register("profile", profile) { clicks += "profile" }
        menu.register("favorite", favorite) { clicks += "favorite" }
        menu.register("copy", copy) { clicks += "copy" }
        menu.begin()
        assertTrue(menu.move(Offset(34f, 540f)))
        assertEquals("profile", menu.highlighted)
        assertFalse(menu.move(Offset(78f, 550f)))
        assertTrue(menu.move(Offset(200f, 590f)))
        assertTrue(menu.move(Offset(200f, 639f)))
        assertEquals("copy", menu.highlighted)
        assertTrue(clicks.isEmpty())
        menu.release()?.invoke()
        assertEquals(listOf("copy"), clicks)
        assertNull(menu.highlighted)
        assertNull(menu.release())
    }

    @Test fun releaseWithoutMovementOutsideAndCancelNeverActivateAMenuItem() {
        val menu = NbPressSlideState()
        menu.register("profile", profile) { error("Release must never execute this command") }
        menu.begin()
        assertNull(menu.release())
        menu.begin()
        assertTrue(menu.move(Offset(80f, 546f)))
        assertFalse(menu.move(Offset(80f, 510f)))
        assertNull(menu.release())
        menu.begin()
        assertTrue(menu.move(Offset(80f, 546f)))
        menu.cancel()
        assertNull(menu.release())
        assertFalse(menu.move(Offset(80f, 546f)))
    }

    @Test fun disposedCommandCannotRunButLatestCallbackForTheSameItemCan() {
        val menu = NbPressSlideState()
        val clicks = mutableListOf<String>()
        menu.register("star", favorite) { clicks += "stale" }
        menu.begin()
        menu.move(Offset(30f, 578f))
        menu.register("star", favorite) { clicks += "latest" }
        menu.release()?.invoke()
        assertEquals(listOf("latest"), clicks)
        menu.begin()
        menu.move(Offset(30f, 590f))
        menu.forget("star")
        assertNull(menu.release())
    }
}
