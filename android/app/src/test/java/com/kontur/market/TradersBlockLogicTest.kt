package com.kontur.market

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** 3.10, блок «Трейдеры»: the view «В форме», the figure each view stands on, the Nebula grade in words. */
class TradersBlockLogicTest {
    private val row = JSONObject("""{"wallet":"0xabc","pnl":250000,"pnl_15d":1234.5,"pct_15d":3.25,"roi":0.184,"score":72.4,
        "networth":5400,"stats_at":1}""")

    @Test fun inFormLinkFromTheProfileKeepsItsSort() {
        val query = TraderQuery.fromRoute("/traders?sort=pnl_15d")
        assertEquals("pnl_15d", query.sort)
        assertTrue(VIEWS.any { it.first == "pnl_15d" })
        assertTrue(query.endpoint().contains("sort=pnl_15d"))
    }

    @Test fun eachViewShowsItsOwnFigure() {
        assertEquals("+$1 234,50", ratingFigure(row, "pnl_15d").text.replace('\u00A0', ' ').replace('\u202F', ' '))
        assertEquals("за 15 дней · +3,3%", ratingFigure(row, "pnl_15d").caption)
        assertEquals("+18%", ratingFigure(row, "roi").text)
        assertEquals("72/100", ratingFigure(row, "score").text)
        assertFalse(ratingFigure(row, "score").signed)
        assertEquals("$5,4K", ratingFigure(row, "networth").text)
        assertEquals("+$250K", ratingFigure(row, "pnl").text)
        // other sorts keep the profit on the right
        assertEquals("+$250K", ratingFigure(row, "pwin").text)
        assertEquals("итог за всё время +$250K", ratingSubline(row, "roi"))
    }

    @Test fun missingFiguresAreDashesNotZeros() {
        val bare = JSONObject("""{"wallet":"0xabc","pnl":10,"stats_at":null}""")
        assertEquals("—", ratingFigure(bare, "pnl_15d").text)
        assertNull(ratingFigure(bare, "pnl_15d").value)
        assertEquals("считается", ratingFigure(bare, "roi").text)
        assertEquals("—", ratingFigure(bare, "score").text)
        assertNull(ratingGrade(bare))
    }

    @Test fun barsScaleToTheShownView() {
        val small = JSONObject("""{"wallet":"0x1","roi":0.05,"stats_at":1}""")
        val big = JSONObject("""{"wallet":"0x2","roi":0.2,"stats_at":1}""")
        val top = ratingTop(listOf(small, big), "roi")
        assertEquals(0.2, top, 1e-9)
        assertEquals(.25f, ratingPnlFraction(0.05, top), 1e-6f)
        assertEquals(1.0, ratingTop(emptyList(), "roi"), 0.0)
    }

    @Test fun gradeUsesTheVerdictThresholds() {
        assertEquals("Nebula 72 · сильный", ratingGrade(row))
        assertEquals("Nebula 45 · средний", ratingGrade(JSONObject("""{"score":45}""")))
        assertEquals("Nebula 12 · слабый", ratingGrade(JSONObject("""{"score":12}""")))
    }
}
