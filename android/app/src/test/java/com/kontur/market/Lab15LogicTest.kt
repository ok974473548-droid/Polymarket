package com.kontur.market

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** Lab 15: the arithmetic behind the new gestures — no Compose, real JSON shapes from the server. */
class Lab15LogicTest {
    @Test fun hapticsFallBackOnOldAndroid() {
        assertEquals(16, feelConstant(Feel.Confirm, 34))
        assertEquals(17, feelConstant(Feel.Reject, 30))
        assertEquals(26, feelConstant(Feel.Tick, 34))
        assertEquals(27, feelConstant(Feel.FrequentTick, 34))
        assertEquals(1, feelConstant(Feel.Confirm, 29))
        assertEquals(4, feelConstant(Feel.Tick, 33))
    }

    @Test fun scrubPicksThePointUnderTheFinger() {
        val series = listOf(1L to 10.0, 2L to 20.0, 3L to 30.0)
        assertEquals(1L to 10.0, moneyScrubPoint(series, 0f))
        assertEquals(2L to 20.0, moneyScrubPoint(series, .5f))
        assertEquals(3L to 30.0, moneyScrubPoint(series, 1.4f))
        assertNull(moneyScrubPoint(emptyList(), .5f))
        assertEquals(5_000L, moneyScrubMillis(5))
        assertEquals(200_000_000_000L, moneyScrubMillis(200_000_000_000L))
    }

    @Test fun capitalPartsNeverGoNegative() {
        val parts = portfolioCapitalParts(JSONObject().put("cash", 40.0).put("positions", 55.5).put("reserved", -1.0))
        assertEquals(listOf("Свободно" to 40.0, "В позициях" to 55.5, "В заявках" to 0.0), parts)
    }

    @Test fun topHoldersAreTheThreeLargestOfTheSide() {
        fun row(v: Double, side: Int) = JSONObject().put("value", v).put("outcome_index", side)
        val yes = JSONObject().put("rows", JSONArray(listOf(row(5.0, 0), row(50.0, 0), row(20.0, 0), row(1.0, 0))))
        val no = JSONObject().put("rows", JSONArray(listOf(row(99.0, 1))))
        assertEquals(listOf(50.0, 20.0, 5.0), homeTopHolders(listOf(yes, no), 0).map { it.optDouble("value") })
        assertEquals(listOf(99.0), homeTopHolders(listOf(yes, no), 1).map { it.optDouble("value") })
    }

    @Test fun betsOfADayAreSortedByTheirWeight() {
        val zone = ZoneOffset.UTC
        val day = LocalDate.of(2026, 12, 1).atStartOfDay(zone).toEpochSecond()
        val rows = listOf(
            JSONObject().put("closed", day + 3600.0).put("pnl", -2.0),
            JSONObject().put("closed", day + 7200.0).put("pnl", 9.0),
            JSONObject().put("closed", day - 10.0).put("pnl", 50.0),
        )
        assertEquals(listOf(9.0, -2.0), pilotBetsOfDay(rows, day + 100, zone).map { it.optDouble("pnl") })
    }

    @Test fun capsulePrefersAPausedAutopilotOverWaitingOrders() {
        val summary = JSONObject().put("autopilot_account_id", 7).put("accounts", JSONArray(listOf(
            JSONObject().put("id", 1).put("reserved", 25.0),
            JSONObject().put("id", 7).put("paused", true),
        )))
        assertEquals("/autopilot", dockNow(summary)?.route)
        summary.getJSONArray("accounts").getJSONObject(1).put("paused", false)
        val orders = dockNow(summary)
        assertEquals("/portfolio?id=1&tab=orders", orders?.route)
        assertTrue(orders!!.calm)
        summary.getJSONArray("accounts").getJSONObject(0).put("reserved", 0.0)
        assertNull(dockNow(summary))
    }

    @Test fun daySumBuzzesShortForWinsAndLongForLosses() {
        val zone = ZoneOffset.UTC
        val today = LocalDate.of(2026, 12, 7)
        val start = today.atStartOfDay(zone).toEpochSecond().toDouble()
        val rows = listOf(
            JSONObject().put("closed", start + 60).put("pnl", 4.0),
            JSONObject().put("closed", start + 120).put("pnl", 1.0),
            JSONObject().put("closed", start + 180).put("pnl", -3.0),
            JSONObject().put("closed", start - 60).put("pnl", 100.0),
        )
        val sum = daySum(rows, today, zone)
        assertEquals(2, sum.wins)
        assertEquals(1, sum.losses)
        assertEquals(2.0, sum.pnl, 1e-9)
        assertArrayEquals(longArrayOf(0, 35, 110, 35, 320, 260), daySumPattern(sum))
        assertArrayEquals(longArrayOf(0), daySumPattern(DaySum(0, 0, 0.0)))
        assertEquals("Сегодня закрытых ставок нет", daySumText(DaySum(0, 0, 0.0)))
    }

    @Test fun shadowProfitIsPerHundredDollarsCopied() {
        val s = teamShadow(JSONObject().put("decided", 3).put("open", 1).put("wins", 2).put("roi_all", .1))
        assertEquals(4, s.copies)
        assertEquals(40.0, s.per100!!, 1e-9)
        assertNull(teamShadow(JSONObject()).per100)
    }

    @Test fun pinchVerdictNeedsAClearGesture() {
        assertEquals(false, pinchFoldVerdict(.7f))
        assertEquals(true, pinchFoldVerdict(1.4f))
        assertNull(pinchFoldVerdict(1.1f))
        foldAll(listOf("t:a", "t:b"), true)
        assertEquals(true, ListMemory.open["t:a"])
        foldAll(listOf("t:a", "t:b"), false)
        assertEquals(false, ListMemory.open["t:b"])
    }

    @Test fun repeatRouteOpensTheTicketOnTheSameSide() {
        assertEquals("/event/a%20b?contract=0xc&outcome=1&ticket=1", marketRoute("a b", "0xc", 1, ticket = true))
        assertEquals("/event/a", marketRoute("a", null, 1, ticket = true))
    }
}
