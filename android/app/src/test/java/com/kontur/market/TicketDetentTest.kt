package com.kontur.market

import org.junit.Assert.assertEquals
import org.junit.Test

class TicketDetentTest {
    @Test fun slowDragSettlesOnTheNearestVisibleHeight() {
        fun release(position: Float) = ticketSheetRelease(position, 0f, 48f, 304f, 640f, 800f, 800f)
        assertEquals(SheetDetent.Expanded, release(100f))
        assertEquals(SheetDetent.Half, release(350f))
        assertEquals(SheetDetent.Peek, release(629f))
        assertEquals(SheetDetent.Closed, release(786f))
    }

    @Test fun quickFlickTakesPriorityOverTheNearestHeight() {
        fun flick(speed: Float) = ticketSheetRelease(620f, speed, 48f, 304f, 640f, 800f, 800f)
        assertEquals(SheetDetent.Expanded, flick(-900f))
        assertEquals(SheetDetent.Closed, flick(950f))
    }
}
