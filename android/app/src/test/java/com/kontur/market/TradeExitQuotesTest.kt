package com.kontur.market

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TradeExitQuotesTest {
    private fun row(shares: Double = 20.0, status: String = "open") =
        JSONObject().put("id", 7).put("status", status).put("token_id", "token-fixture")
            .put("condition_id", "condition-fixture").put("shares", shares)

    @Test
    fun openingAnExpandedStakeSharesOneRequestAndReloadsWhenTheStakeSizeChanges() = runBlocking {
        val quotes = TradeExitQuotes()
        val requested = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val requests = mutableListOf<Pair<String, JSONObject>>()
        val fixture: suspend (String, JSONObject) -> Any = { path, body ->
            requests += path to body
            requested.complete(Unit)
            finish.await()
            JSONObject().put("shares", 12).put("receive", 9)
        }
        val original = row()
        val pending = launch { quotes.load(original, { error("Unexpected sign-out") }, fixture) }
        requested.await()
        assertTrue(quotes.previews.isEmpty())
        quotes.load(original, { error("Unexpected sign-out") }, fixture)
        assertEquals(1, requests.size)
        finish.complete(Unit)
        pending.join()
        quotes.load(original, { error("Unexpected sign-out") }, fixture)
        quotes.load(row(status = "closed"), { error("Unexpected sign-out") }, fixture)
        quotes.load(row(shares = 0.0), { error("Unexpected sign-out") }, fixture)
        assertEquals(1, requests.size)
        assertEquals("/api/quote", requests[0].first)
        val sent = requests[0].second
        assertEquals("sell", sent.getString("side"))
        assertEquals("market", sent.getString("type"))
        assertEquals("token-fixture", sent.getString("token"))
        assertEquals("condition-fixture", sent.getString("condition"))
        assertEquals(20.0, sent.getDouble("shares"), 0.0)
        assertFalse(sent.has("account"))
        assertEquals(SalePreview(12.0, 9.0), quotes.previews[tradeExitKey(original)])
        quotes.load(row(shares = 12.0), { error("Unexpected sign-out") }, fixture)
        assertEquals(2, requests.size)
        assertEquals(12.0, requests.last().second.getDouble("shares"), 0.0)
    }

    @Test
    fun quoteHandlesNoBuyersPartialFillFullFillAndUnavailableBook() = runBlocking {
        val quotes = TradeExitQuotes()
        val stake = row()
        val quote = tradeExitKey(stake)
        quotes.load(stake, { error("Unexpected sign-out") }) { _, _ ->
            JSONObject("""{"shares":0,"receive":0}""")
        }
        assertEquals(SalePreview(0.0, 0.0), quotes.previews[quote])
        assertEquals("", tradeExitNote(quotes.previews[quote], 20.0, 15.0))
        assertEquals("покупателей хватает на 12 акций", tradeExitNote(SalePreview(12.0, 9.0), 20.0, 15.0))
        assertEquals("на $2,00 меньше оценки", tradeExitNote(SalePreview(20.0, 13.0), 20.0, 15.0))
        val failing = row(25.0)
        quotes.load(failing, { error("Unexpected sign-out") }) { _, _ -> throw ApiError("Нет стакана") }
        assertEquals(SalePreview(error = true), quotes.previews[tradeExitKey(failing)])
        assertEquals("", tradeExitNote(quotes.previews[tradeExitKey(failing)], 25.0, 15.0))
    }
}
