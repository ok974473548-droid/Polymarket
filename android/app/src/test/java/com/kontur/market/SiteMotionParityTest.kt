package com.kontur.market

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteMotionParityTest {
    @Test fun glideStretchesLeadingEdgeThenClosesTheTailInEachDirection() {
        val left = GlideBounds(8f, 44f)
        val right = GlideBounds(76f, 57f)
        assertEquals(left, glideBounds(left, right, 0f))
        assertEquals(right, glideBounds(left, right, 1f))
        assertEquals(GlideBounds(8f, 125f), glideBounds(left, right, .42f))
        assertEquals(GlideBounds(8f, 125f), glideBounds(right, left, .42f))
        assertEquals(8f, glideBounds(left, right, .20f).left, .001f)
        assertEquals(133f, glideBounds(left, right, .69f).right, .001f)
        assertTrue(glideBounds(right, left, .20f).left < right.left)
        assertEquals(52f, glideBounds(right, left, 1.1f).right, .001f)
    }

    @Test fun profileSwipeFollowsFingerAndCommitsOnlyPastDistanceOrVelocity() {
        val left = siteTabDrag(0, 4, -110f, 400f)
        assertEquals(.5f, left.indicator, .001f)
        assertEquals(-99f, left.translation, .001f)
        assertEquals(.835f, left.opacity, .001f)
        val edge = siteTabDrag(0, 4, 160f, 400f)
        assertEquals(0f, edge.indicator, .001f)
        assertEquals(36f, edge.translation, .001f)
        assertNull(siteTabDragTarget(0, 4, 160f, 400f, 40))
        assertNull(siteTabDragTarget(0, 4, -40f, 400f, 20))
        assertNull(siteTabDragTarget(0, 4, -80f, 400f, 400))
        assertEquals(1, siteTabDragTarget(0, 4, -80f, 400f, 40))
        assertEquals(2, siteTabDragTarget(3, 4, 120f, 400f, 800))
    }

    @Test fun digitsUseTheShortTurnAndPreserveTheForwardTie() {
        assertEquals(10, nextDrumPosition(9f, 0))
        assertEquals(-1, nextDrumPosition(0f, 9))
        assertEquals(7, nextDrumPosition(2f, 7))
        assertEquals(11, nextDrumPosition(9.3f, 1))
        assertEquals(10, nextDrumPosition(5f, 0))
    }

    @Test fun stationaryDigitsSkipTweenButRollInAndPriceChangesStillMove() {
        assertNull(drumAnimationTarget(4f, 4))
        assertNull(drumAnimationTarget(-1f, 9))
        assertEquals(-1f, drumAnimationTarget(0f, 9))
        assertEquals(10f, drumAnimationTarget(9f, 0))
        assertEquals(10f, drumAnimationTarget(9.8f, 0))
    }

    @Test fun tooltipUsesTopWhenClearAndPlacesItBelowTheHeaderOtherwise() {
        assertEquals(142, siteTipY(190, 212, 40, 840, 8, 64))
        assertEquals(108, siteTipY(80, 100, 40, 840, 8, 64))
        assertEquals(0, siteTipY(80, 100, 900, 840, 8, 64))
    }

    @Test fun clampReportsRussianLineFormsAtEveryBoundary() {
        assertEquals("Показать ещё 1 строку", remainingRulesLabel(1))
        assertEquals("Показать ещё 4 строки", remainingRulesLabel(4))
        assertEquals("Показать ещё 11 строк", remainingRulesLabel(11))
        assertEquals("Показать ещё 22 строки", remainingRulesLabel(22))
        assertEquals("Показать ещё 105 строк", remainingRulesLabel(105))
    }

    @Test fun copyPulseExcludesNonActionsAndUsesServerText() {
        assertNull(siteCopyMessage(JSONObject("""{"status":"skipped","side":"buy"}""")))
        assertNull(siteCopyMessage(JSONObject("""{"status":"failed"}""")))
        assertNull(siteCopyMessage(JSONObject()))
        assertEquals("Копия: Orion · Да · $10,25 · Рынок", siteCopyMessage(JSONObject("""{"status":"copied","side":"buy","who":"Orion","outcome":"YES","amount":10.25,"title":"Рынок"}""")))
        assertEquals("Продажа · Нет", siteCopyMessage(JSONObject("""{"status":"placed","side":"sell","outcome":"No","amount":0,"title":null}""")))
    }

    @Test fun skyMoodMatchesDailyResultThresholds() {
        assertEquals(SiteMood.Calm, siteMood(null))
        assertEquals(SiteMood.Calm, siteMood(Double.NaN))
        assertEquals(SiteMood.Calm, siteMood(.005))
        assertEquals(SiteMood.Calm, siteMood(-.005))
        assertEquals(SiteMood.Up, siteMood(.006))
        assertEquals(SiteMood.Down, siteMood(-.006))
    }
}
