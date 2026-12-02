package com.kontur.market

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RoundChartLogicTest {
    private val raw = javaClass.getResource("/fixtures/round.json")!!.readText()
    private val round get() = JSONObject(raw)
    @Test fun browserFixturePricesAndSelectedCandle() {
        val data = round
        val points = points(data.getJSONArray("points"))
        val from = points.first().first
        val to = data.getDouble("now").toLong() + 1
        val size = roundCandleSize(from, to)
        assertEquals(5, size)
        val bar = roundCandles(points, from, to, size).single { it.time == 1796211505L }
        val labels = listOf(bar.open, bar.high, bar.low, bar.close).map { roundMoney(it).replace(' ',' ') }
        assertEquals(listOf("$59 750,55","$59 750,95","$59 750,55","$59 750,95"), labels)
        assertEquals("$59 768,56",roundMoney(points.last().second).replace(' ',' '))
    }

    @Test fun bucketsPreserveGapsAndPreviousClose() {
        val prices = listOf(8L to 7.0, 10L to 2.0, 12L to 5.0, 25L to 1.0, 26L to 3.0, 40L to 99.0)
        assertEquals(listOf(RoundCandle(10,2.0,5.0,2.0,5.0),RoundCandle(25,5.0,5.0,1.0,3.0)),roundCandles(prices,10,30,5))
        assertEquals(30,roundCandleSize(0,900))
    }

    @Test fun interpolateKnownSamplesAndTail() {
        val pts = listOf(10L to 20.0,14L to 24.0)
        assertNull(roundValueAt(pts,9.9,true))
        assertEquals(21.0,roundValueAt(pts,11.0,false)!!,0.0)
        assertEquals(20.625,roundValueAt(pts,11.0,true)!!,0.0)
        assertEquals(24.0,roundValueAt(pts,18.0,true)!!,0.0)
        assertEquals("$0,12346",roundMoney(.123456))
        assertEquals("$2,3457",roundMoney(2.34567))
    }
}
