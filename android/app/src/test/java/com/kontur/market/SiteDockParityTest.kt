package com.kontur.market

import org.junit.Assert.*
import org.junit.Test

class SiteDockParityTest {
    @Test
    fun collapseRequiresMoreThan160DpAndAnEightDpChange() {
        val dock = SiteDockMotion()
        dock.scroll(160f, enabled = true)
        assertFalse(dock.compact)
        dock.scroll(4f, enabled = true)
        assertFalse(dock.compact)
        dock.scroll(4f, enabled = true)
        assertTrue(dock.compact)
        dock.scroll(-3f, enabled = true)
        assertTrue(dock.compact)
        dock.scroll(-5f, enabled = true)
        assertFalse(dock.compact)
    }

    @Test
    fun expansionKeepsScrollPositionAndNavigationResetsIt() {
        val dock = SiteDockMotion()
        dock.scroll(230f, enabled = true)
        assertTrue(dock.compact)
        dock.expand()
        assertFalse(dock.compact)
        dock.scroll(8f, enabled = true)
        assertTrue(dock.compact)
        dock.reset()
        dock.scroll(8f, enabled = true)
        assertFalse(dock.compact)
        dock.scroll(200f, enabled = false)
        assertFalse(dock.compact)
    }

    @Test
    fun detailRoutesSelectTheCorrespondingDockItemAndUtilityRoutesHaveNone() {
        assertEquals(Tab.MARKETS, siteDockSection("/event/fixture?outcome=1"))
        assertEquals(Tab.MARKETS, siteDockSection("/tags/politics?sort=new"))
        assertEquals(Tab.TRADERS, siteDockSection("/traders/0x123?tab=trades"))
        assertEquals(Tab.AUTOPILOT, siteDockSection("/autopilot?tab=team"))
        assertEquals(Tab.HOME, siteDockSection("/?show=traders"))
        assertNull(siteDockSection("/tags"))
        assertNull(siteDockSection("/search?q=tag"))
        assertNull(siteDockSection("/watchlist"))
    }
}
