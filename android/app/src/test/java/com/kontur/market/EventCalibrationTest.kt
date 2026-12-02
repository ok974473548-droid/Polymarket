package com.kontur.market

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EventCalibrationTest {
    private fun bin(lo: Double, hi: Double, won: Double, count: Int) =
        JSONObject().put("lo", lo).put("hi", hi).put("won", won).put("n", count)

    private fun market(vararg bins: JSONObject) =
        JSONObject().put("calibration", JSONObject().put("bins", JSONArray(bins.toList())))

    @Test fun hintUsesObservedRatePriceRangeAndGroupedBetCount() {
        val data = market(bin(0.0, 1.0, .46, 12345))
        val line = requireNotNull(ticketCalibration(data, 1.0))
        assertEquals(.50, line.midpoint, 0.0)
        assertEquals(.46, line.won, 0.0)
        assertEquals("Исходы по 0–100¢ сбывались в 46% случаев — сбываются реже цены на ~4 п. п.", line.summary)
        assertTrue(line.explanation.replace('\u202f', ' ').replace('\u00a0', ' ').startsWith("По 12 345 решённым ставкам"))
    }

    @Test fun sharedBoundaryUsesHigherBucketAndMissingRatesStayHidden() {
        val data = market(bin(.10, .20, .15, 10), bin(.20, .30, .35, 30))
        assertTrue(requireNotNull(ticketCalibration(data, .20)).summary.contains("чаще цены на ~10 п. п."))
        assertTrue(requireNotNull(ticketCalibration(data, .15)).summary.endsWith("цена честная"))
        assertNull(ticketCalibration(data, .9))
        assertNull(ticketCalibration(data, null))
        assertNull(ticketCalibration(market(JSONObject().put("lo", 0).put("hi", 1)), .5))
    }
}
