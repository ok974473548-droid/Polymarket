package com.kontur.market

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EventChartTest {
    @Test fun resampleHoldsThePriceAndIsEmptyBeforeTheFirstPoint() {
        val values = chartResample(listOf(50L to .2, 100L to .6), 0, 100, steps = 5)
        assertTrue(values[0].isNaN() && values[1].isNaN())
        assertEquals(.2, values[2], 1e-9)
        assertEquals(.2, values[3], 1e-9)
        assertEquals(.6, values[4], 1e-9)
    }

    @Test fun smoothingKeepsTheLastValueExactAndRemovesTheSaw() {
        val saw = DoubleArray(20) { if (it % 2 == 0) .4 else .6 }.also { it[19] = .9 }
        val smooth = chartSmooth(saw)
        assertEquals(.9, smooth.last(), 1e-9)
        assertTrue((2..15).all { kotlin.math.abs(smooth[it] - .5) < .05 })
    }

    @Test fun sharesKeepRealPricesAndFillTheRestUpToOneHundred() {
        val lines = (0 until 6).map { k -> Line("o$k", Color.Red, listOf(0L to .02 * (k + 1), 100L to .03 * (k + 1))) }
        val frame = chartFrame(lines)!!
        val (top, bands) = chartShares(frame)
        assertEquals(listOf(5, 4, 3, 2), top)
        assertEquals(5, bands.size)
        assertEquals(.18, bands[0].last(), 1e-9)
        for (i in 0 until CHART_STEPS) assertEquals(1.0, bands.sumOf { it[i] }, 1e-9)
        assertEquals(5, frame.leader)
    }

    @Test fun sharesAboveOneHundredAreScaledDown() {
        val lines = listOf(.7, .5).mapIndexed { k, v -> Line("o$k", Color.Red, listOf(0L to v, 100L to v)) }
        val (_, bands) = chartShares(chartFrame(lines)!!)
        assertEquals(.7 / 1.2, bands[0].last(), 1e-9)
        assertEquals(0.0, bands.last().last(), 1e-9)
    }
}
