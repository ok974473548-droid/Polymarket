package com.kontur.market

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class HomeCardParityTest {
    private fun fixture(name: String) = requireNotNull(javaClass.getResource("/fixtures/$name.json")).readText()

    private fun outcome(name: String, price: Double, token: String) =
        JSONObject().put("name", name).put("price", price).put("token", token)

    private fun contract(id: String, price: Double, closed: Boolean = false) = JSONObject()
        .put("condition", id).put("label", id).put("closed", closed).put("change24h", .06)
        .put("outcomes", JSONArray(listOf(outcome("Yes", price, "$id-yes"), outcome("No", 1 - price, "$id-no"))))

    @Test
    fun featuredSingleOutcomeNavigatesWithOriginalConditionAndIndex() {
        val server = JSONObject().put("slug", "game 42").put("contracts", JSONArray(listOf(contract("a/b", .32))))
        val candidates = homeCandidates(server)
        assertEquals(listOf("Да", "Нет"), candidates.map { it.label })
        assertEquals(listOf(.06, -.06), candidates.map { it.change })
        assertEquals("/event/game%2042?contract=a%2Fb&outcome=1", candidates[1].route(server))
    }

    @Test
    fun featuredRanksCandidatesAndShowsClosedMultiMarketResults() {
        val server = JSONObject(fixture("event"))
        val leading = homeCandidates(server)
        assertEquals(4, leading.size)
        assertTrue(leading.zipWithNext().all { (first, second) ->
            (marketPrice(first.outcome) ?: 0.0) >= (marketPrice(second.outcome) ?: 0.0)
        })
        assertTrue(leading.all { it.index == 0 && it.route(server).contains("?contract=") })

        val finished = JSONObject().put("closed", true)
            .put("contracts", JSONArray(listOf(contract("small", .18, true), contract("large", .82, true))))
        assertEquals(listOf("large", "small"), homeCandidates(finished).map { it.label })
        assertTrue(homeCandidates(null).isEmpty())
    }

    @Test
    fun overviewKeepsEightCardsAndShowsFirstStepsProgressAndRuleLimit() {
        val cards = (0..19).map { JSONObject().put("id", it).put("slug", "market-$it") }
        assertEquals((0..7).toList(), homeTeaser(cards).map { it.getInt("id") })
        val newer = JSONObject().put("id", 7).put("slug", "market-7").put("title", "Обновилось")
        val updated = homeTeaser(listOf(newer) + cards.reversed().filterNot { it.optInt("id") == 7 }, homeTeaser(cards))
        assertEquals((0..7).toList(), updated.map { it.getInt("id") })
        assertEquals("Обновилось", updated.last().optString("title"))
        assertEquals(2, homeStepCount(JSONObject().put("watch", true).put("bet", true).put("copy", false)))
        assertEquals(0, homeStepCount(JSONObject()))
        assertEquals("Две строки", homeRules("Две строки\nДетали"))
        assertEquals("X".repeat(260) + "…", homeRules("X".repeat(400)))
        assertEquals("2 мин назад", ratingAge(500, 635))
    }

    @Test
    fun priceHistorySortsDropsUnavailableSamplesAndSnapsToActualTimestamp() {
        assertEquals(listOf(7L to .20, 15L to .75, 20L to .30), homePrices(
            listOf(20L to .30, 15L to .70, 8L to Double.NaN, 7L to .20, 15L to .75)))
        assertEquals(15L, homeChartCursor(listOf(7L, 15L, 20L), .5f))
        assertEquals(20L, homeChartCursor(listOf(7L, 15L, 20L), 1.7f))
        assertNull(homeChartCursor(emptyList(), .5f))
    }

    @Test
    fun cardSelectsFirstOpenBinaryAndOnlySingleCardHasBookToken() {
        val closed = contract("closed", .30, true)
        val first = contract("first", .12)
        val second = contract("second", .90)
        val multi = JSONObject().put("count", 3).put("contracts", JSONArray(listOf(closed, first, second)))
        val set = marketCardContracts(multi)
        assertFalse(set.single)
        assertSame(first, set.first)
        assertEquals(listOf(first, second), set.open)
        assertEquals("", set.bookToken)
        val single = marketCardContracts(JSONObject().put("count", 2).put("contracts", JSONArray(listOf(closed, first))))
        assertTrue(single.single)
        assertEquals("first-yes", single.bookToken)
        assertNull(marketCardContracts(JSONObject()).first)
    }

    @Test
    fun guestsAndMissingTokensNavigateInsteadOfOpeningInlineTicket() {
        assertTrue(marketOpensInline(false, "test-token"))
        assertFalse(marketOpensInline(true, "test-token"))
        assertFalse(marketOpensInline(false, ""))
        assertEquals("/event/market", marketRoute("market"))
    }

    @Test
    fun ticketKeepsAmountAcrossSidesAndLocksWhileRequestIsInFlight() {
        val start = CardTicket()
        assertFalse(start.canSubmit)
        val next = start.select(0).choose(50).select(1)
        assertEquals(1, next.side)
        assertEquals(50, next.amount)
        assertEquals(next, next.choose(25))
        assertEquals(start, next.select(1))
        assertTrue(next.canSubmit)

        val sent = next.copy(sending = true)
        assertFalse(sent.canSubmit)
        assertEquals(sent, sent.select(0))
        assertEquals(sent, sent.choose(100))
        assertFalse(sent.copy(sending = false, done = true).canSubmit)

        val payload = marketOrderPayload("condition", "no-token", next.amount)
        assertEquals(setOf("condition", "token", "amount", "side", "type"), payload.keys().asSequence().toSet())
        assertEquals("buy", payload.getString("side"))
        assertEquals("market", payload.getString("type"))
        assertEquals("no-token", payload.getString("token"))
        assertEquals(50, payload.getInt("amount"))
    }

    @Test
    fun centsPreviewAndBookUseQuotedPrices() {
        assertEquals("—", marketCents(null))
        assertEquals("<1¢", marketCents(.001))
        assertEquals("23¢", marketCents(.23456))
        assertEquals(200.0, marketPayout(.25, 50)!!.win, 1e-9)
        assertFalse(marketPayout(.90)!!.ok)
        assertNull(marketPayout(1.0))
        assertNull(marketPayout(0.0))

        val source = JSONObject(fixture("book"))
        val book = marketBook(source)
        assertEquals(minOf(3, source.getJSONArray("asks").length()), book.asks.size)
        assertEquals(minOf(3, source.getJSONArray("bids").length()), book.bids.size)
        assertEquals(book.asks.first().price - book.bids.first().price, book.spread!!, 1e-9)
        assertEquals((book.asks.first().price + book.bids.first().price) / 2, book.middle!!, 1e-9)
        assertNull(marketBook(JSONObject()).spread)
    }

    @Test
    fun marketFlashOnlyRunsOnMeaningfulQuoteChange() {
        assertNull(marketPriceFlash(null, .52))
        assertNull(marketPriceFlash(.52, .52))
        assertNull(marketPriceFlash(.500, .5048))
        assertNull(marketPriceFlash(.500, 0.0))
        assertEquals(true, marketPriceFlash(.50, .51))
        assertEquals(false, marketPriceFlash(.51, .50))
    }

    @Test
    fun deadlineShowsOnlyLastWeekAndSwitchesToLiveClockForTwoDays() {
        val until = "2030-06-12T06:00:00Z"
        val timestamp = Instant.parse(until).epochSecond
        assertNull(marketDeadline(until, timestamp - 604800))
        assertNull(marketDeadline(until, timestamp))
        assertNull(marketDeadline("invalid", timestamp))
        val singleDay = marketDeadline(until, timestamp - 90061)!!
        assertTrue(singleDay.live)
        assertEquals("1 дн", singleDay.initialText)
        assertEquals("итог через 1 д 01:01:01", marketUntil(singleDay.secondsLeft))
        assertEquals("1 мин", marketDeadline(until, timestamp - 1)!!.initialText)
        assertEquals("решается", marketUntil(0))
    }
}
