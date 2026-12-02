package com.kontur.market

import org.junit.Assert.*
import org.junit.Test

class SiteLabTest {
    @Test fun shortcutsUseExactKeysAndSingleWindow() {
        val keys = SiteShortcutKeys()
        assertNull(keys.accept('p', 20))
        assertNull(keys.accept('g', 100))
        assertEquals(SiteKeyAction.Open("/portfolio"), keys.accept('p', 999))
        assertNull(keys.accept('a', 1000))
        assertNull(keys.accept('g', 2000))
        assertNull(keys.accept('m', 2900))
        assertEquals(SiteKeyAction.Search, keys.accept('/', 4000))
        assertEquals(SiteKeyAction.Help, keys.accept('?', 4001))
        assertNull(keys.accept('g', 5000))
        keys.reset()
        assertNull(keys.accept('h', 5001))
    }

    @Test fun shortcutsReachEachSiteSection() {
        val keys = SiteShortcutKeys()
        val routes = mapOf('a' to "/autopilot", 't' to "/traders", 'm' to "/markets", 'h' to "/")
        routes.entries.forEachIndexed { index, (key, path) ->
            val now = index * 1000L
            keys.accept('g', now)
            assertEquals(SiteKeyAction.Open(path), keys.accept(key, now + 200))
        }
    }

    @Test fun contractSearchUsesTranslatedCaptionsAndCapsResultsInOrder() {
        val contracts = (0..49).map { "hidden-id-$it" to "Кандидат №$it" } + ("winner" to "Новый претендент")
        assertEquals(40, selectMatches(contracts, "КАНДИДАТ ").size)
        assertEquals(contracts[39], selectMatches(contracts, "").last())
        assertEquals(listOf(contracts.last()), selectMatches(contracts, "ПРЕТЕНДЕНТ"))
        assertEquals(emptyList<Pair<String, String>>(), selectMatches(contracts, "hidden-id"))
    }

    @Test fun repeatSpeedAndMultiplierChangeAfterEighthAndTwentiethTick() {
        assertEquals(RepeatStage(1, 170, false), repeatStage(8))
        assertEquals(RepeatStage(5, 110, false), repeatStage(9))
        assertEquals(RepeatStage(5, 110, true), repeatStage(20))
        assertEquals(RepeatStage(25, 70, false), repeatStage(21))
        assertEquals(RepeatStage(25, 70, true), repeatStage(25))
    }

    @Test fun toursKeepOrderAndIgnoreMissingTargets() {
        assertEquals(0, siteTourStep(SiteTour.Autopilot, 0, setOf("bridge", "switch")))
        assertEquals(2, siteTourStep(SiteTour.Autopilot, 1, setOf("bridge", "switch")))
        assertEquals(1, siteTourStep(SiteTour.Traders, 0, setOf("views")))
        assertNull(siteTourStep(SiteTour.Traders, 2, setOf("views")))
    }
}
