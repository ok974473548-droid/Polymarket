package com.kontur.market

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TradersParityTest {
    @Test fun deepLinksAndLegacyTabsShareTheSameRequestBuilder() {
        val whales = TraderQuery.fromRoute("/traders?tab=whales&period=week&category=crypto&dir=asc&page=3&size=50&tag=whale&win_min=35")
        assertEquals("networth", whales.sort)
        assertEquals("/api/traders?sort=networth&period=week&category=crypto&dir=asc&page=3&size=50&tag=whale&win_min=35", whales.endpoint())
        assertEquals(whales, TraderQuery.fromRoute(whales.route()))
        val sports = TraderQuery.fromRoute("/traders?tab=sports&category=politics&sort=roi&period=invalid&size=0&page=-2&search=one%2Btwo+three")
        assertEquals("sports", sports.category)
        assertEquals("roi", sports.sort)
        assertEquals("all", sports.period)
        assertEquals(25, sports.size)
        assertEquals(1, sports.page)
        assertEquals("one+two three", sports.search)
        assertTrue(sports.endpoint().endsWith("&search=one%2Btwo+three"))
        assertEquals(TraderQuery(), TraderQuery.fromRoute("/traders?category=mistyped&sort=bogus&from=%XX"))
    }

    @Test fun activeChipsRemoveOnlyTheirOwnBoundsAndResetPage() {
        val query = TraderQuery.fromRoute("/traders?search=Orion&page=5&sort=pwin&tag=sniper&active=1&pnl_min=-25.01&pnl_max=100&win_max=70")
        val chips = query.filterChips()
        assertEquals(listOf("Метка: Снайпер", "Есть открытые ставки", "Результат: от -25.01 до 100", "Доля выигрышей: до 70", "Поиск: Orion"), chips.map { it.label })
        assertEquals("win_min", chips[3].edit)
        val removed = query.removeFilter(chips[2].keys)
        assertEquals(setOf("tag", "active", "win_max"), removed.filters.keys)
        assertEquals("Orion", removed.search)
        assertEquals(1, removed.page)
        assertEquals(TraderQuery(sort = "pwin"), query.removeFilter(chips.flatMap { it.keys }.toSet()))
        assertEquals("asc", query.sorted("pwin").direction)
        assertEquals("desc", query.sorted("pwin").sorted("pwin").direction)
        assertEquals("desc", query.sorted("volume").direction)
    }

    @Test fun filterFormUsesServerRangesAndCountsFivePercentBinCenters() {
        val draft = mapOf("tag" to "hot", "active" to "1", "pnl_min" to " -22,50 ", "networth_max" to "5000", "positions_min" to "NaN", "search" to "omit")
        assertEquals(mapOf("tag" to "hot", "active" to "1", "pnl_min" to "-22.50", "networth_max" to "5000", "win_min" to "15", "win_max" to "40"),
            traderFilterValues(draft, boundedTraderWins(40, 15)))
        assertEquals(emptyMap<String, String>(), traderFilterValues(emptyMap(), boundedTraderWins(-1, 101)))
        val bins = (1..20).toList()
        assertEquals(30, traderWinCount(bins, 15..40))
        assertFalse(traderWinBinInRange(2, 15..40))
        assertTrue(traderWinBinInRange(3, 15..40))
        assertEquals(listOf("трейдер", "трейдера", "трейдеров", "трейдеров", "трейдер", "трейдера"), listOf(1, 4, 5, 11, 21, 102).map(::traderCountName))
        val data = TraderBoard(JSONObject("""{"ranges":{"pnl":[-2.01,23.2]},"hist":{"win":[1,6]},"tags":{"hot":"В ударе"},"size":10,"total":43,"ready":21}"""), TraderQuery())
        assertEquals("от -3", data.placeholder("pnl", true))
        assertEquals("до 24", data.placeholder("pnl", false))
        assertEquals("от", data.placeholder("positions", true))
        assertEquals(listOf(1, 6), data.hist)
        assertEquals(listOf("hot" to "В ударе"), data.tags)
        assertEquals(21, data.complete)
        assertEquals(5, ratingPageCount(data.total, data.size))
        assertEquals(listOf(1, null, 4, 5, 6, null, 10), traderPageLinks(5, 10))
        assertEquals(listOf(1, 2, null, 10), traderPageLinks(1, 10))
    }

    @Test fun supersededSearchCannotPublishEvenWhenItsResponseOutlivesCancellation() = runBlocking {
        val gate = TraderRequestGate()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<JSONObject>()
        var oldWasPublished = false
        val older = launch {
            val ticket = gate.next()
            loadTraderBoard(TraderQuery(search = "slow")) { url ->
                assertTrue(url.endsWith("&search=slow"))
                entered.complete(Unit)
                withContext(NonCancellable) { release.await() }
            }
            oldWasPublished = gate.isCurrent(ticket)
        }
        entered.await()
        gate.invalidate()
        older.cancel()
        val ticket = gate.next()
        val fresh = loadTraderBoard(TraderQuery(search = "fast")) { path ->
            assertTrue(path.endsWith("&search=fast"))
            JSONObject("""{"rows":[{"wallet":"0xbeef","name":"Fast trader","pnl":12.34}],"total":1,"ready":1}""")
        }
        assertTrue(gate.isCurrent(ticket))
        assertEquals("Fast trader", ratingName(fresh.rows.single()))
        release.complete(JSONObject("""{"rows":[{"name":"Old trader"}]}"""))
        older.cancelAndJoin()
        assertFalse(oldWasPublished)
    }

    @Test fun pulseCallsThreeIndependentBoardsAndCapsOnlyPositiveRows() = runBlocking {
        val starts = mutableListOf<String>()
        val ready = CompletableDeferred<Unit>()
        val pulse = fetchTraderPulse("esports") { endpoint ->
            starts += endpoint
            if (starts.size == 3) ready.complete(Unit)
            ready.await()
            if (endpoint.contains("sort=score")) throw ApiError("mock score endpoint unavailable")
            val rows = JSONArray()
            for (i in -1..10) rows.put(JSONObject().put("wallet", "id$i").put("pnl", i).put("networth", i))
            JSONObject().put("rows", rows)
        }
        assertEquals(setOf(
            "/api/traders?sort=pnl&size=10&category=esports&period=week",
            "/api/traders?sort=score&size=10&category=esports&period=all",
            "/api/traders?sort=networth&size=10&category=esports&period=all",
        ), starts.toSet())
        assertEquals((1..8).map { "id$it" }, pulse.week.map { it.optString("wallet") })
        assertEquals(emptyList<JSONObject>(), pulse.ranked)
        assertEquals((1..3).map { "id$it" }, pulse.whales.map { it.optString("wallet") })
    }

    @Test fun profileWinsAndLossesUseTheLargerHalfAndExposeTheExactExplanation() {
        assertEquals(1f to .5f, traderWonLostShares(.5, -.25))
        assertEquals(0f to 1f, traderWonLostShares(-1.0, -2.0))
        assertEquals(0f to 0f, traderWonLostShares(0.0, 0.0))
        assertEquals("Выиграно +2K · проиграно −700", traderWonLostTip(2000.0, -700.0))
    }

    @Test fun entryPriceBinsUseTheirActualCounterAndIncludeTheUpperBoundInTheLastBand() {
        val rows = listOf(.0, .22, .60, .70, .72, .75, .76, .80, 1.0, -.01, null)
            .map { price -> JSONObject().put("avg_price", price ?: JSONObject.NULL) }
        val bins = traderEntryBins(rows)
        assertEquals(10, bins.size)
        assertEquals(9, bins.sumOf { it.count })
        assertEquals("0–10¢: 1", bins.first().detail)
        assertEquals("70–80¢: 4", bins[7].detail)
        assertEquals("80–90¢: 1", bins[8].detail)
        assertEquals("90–100¢: 1", bins.last().detail)
    }

    @Test fun rowFormatsServerFiguresAndDistinguishesMissingFromZero() {
        val row = JSONObject("""{"wallet":"0x123456789000000000000000000000000000beef","name":null,"kind_label":null,"stats_at":null,"networth":120000,"pnl":-452.235,"roi":null,"tags":["top10","whale"]}""")
        assertEquals("0x1234…beef", ratingName(row))
        assertEquals(listOf("whale"), ratingTags(row))
        assertEquals("", ratingSubline(row, "pnl"))
        assertEquals("итог за всё время -$452", ratingSubline(row, "networth"))
        assertEquals("$120K", ratingFigure(row, "networth").text)
        assertEquals("−$452,24", ratingFull(traderValue(row, "pnl")!!))
        assertNull(traderValue(row, "roi"))
        assertEquals("—", ratingRoi(traderValue(row, "roi")))
        assertEquals("0%", ratingRoi(0.0))
        assertEquals("+4,3%", ratingRoi(.043))
        assertEquals(.02f, ratingPnlFraction(.01, 100.0), .001f)
        assertEquals(.25f, ratingPnlFraction(-25.0, 100.0), .001f)
        assertEquals("2 мин назад", ratingAge(0, 125))
    }
}
