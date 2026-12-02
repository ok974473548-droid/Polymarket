package com.kontur.market

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class TradeMiniBarParityTest {
    @Test fun sharesUseTheVisibleRowsButPriceAlwaysUsesOneDollar() {
        val small = JSONObject("""{"price":0.25,"size":200}""")
        val big = JSONObject("""{"price":0.5,"size":1000}""")
        val scale = TradeTableScale.fromRows(listOf(small, big))
        assertEquals(500.0, scale.amount, 0.0)
        assertEquals(1000.0, scale.shares, 0.0)
        assertEquals(.1f, tradeBarShare(50.0, scale.amount), .0001f)
        assertEquals(.25f, tradeBarShare(.25, scale.price), .0001f)
        assertEquals(.2f, tradeBarShare(200.0, scale.shares), .0001f)
        val filtered = TradeTableScale.fromRows(listOf(small))
        assertEquals(1f, tradeBarShare(50.0, filtered.amount), .0001f)
        assertEquals(1f, tradeBarShare(200.0, filtered.shares), .0001f)
        assertEquals(.25f, tradeBarShare(.25, filtered.price), .0001f)
    }

    @Test fun reusableMiniBarHasTheWebsiteFloorAndCeiling() {
        assertEquals(.02f, tradeBarShare(0.0, 500.0), .0001f)
        assertEquals(.02f, tradeBarShare(-50.0, 500.0), .0001f)
        assertEquals(1f, tradeBarShare(1000.0, 500.0), .0001f)
        assertEquals(0f, tradeBarShare(50.0, 0.0), .0001f)
        assertEquals(TradeTableScale(1.0, 1.0), TradeTableScale.fromRows(emptyList()))
    }
}
