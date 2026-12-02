package com.kontur.market

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class SiteMarketPinTest {
    private fun saved(kind: String, key: String) = JSONObject().put("kind", kind).put("key", key)
    private fun quote(price: Double): JSONObject {
        fun contract(closed: Boolean, value: Double) = JSONObject().put("closed", closed)
            .put("outcomes", JSONArray().put(JSONObject().put("price", value)))
        return JSONObject().put("data", JSONObject().put("contracts",
            JSONArray().put(contract(true, .99)).put(contract(false, price))))
    }

    @Test fun selectsFirstThreeEventsAndUsesFirstOpenContractWithEncodedSlug() = runBlocking {
        val list = listOf(saved("tag", "ignored"), saved("event", "a b").put("label", "A"),
            saved("event", "empty"), saved("event", "failed"), saved("event", "fourth"))
        val calls = mutableListOf<String>()
        val result = SitePinCache().read(list, 0) { path ->
            calls += path
            when (path.substringAfter('=')) {
                "a%20b" -> quote(.004)
                "empty" -> JSONObject()
                else -> throw ApiError("unavailable")
            }
        }
        assertEquals(listOf("a%20b", "empty", "failed"), calls.map { it.substringAfter("/api/event?slug=") })
        assertEquals(listOf("A", "empty"), result.map { it.title })
        assertEquals(listOf("0¢", "—"), result.map { it.cents })
        assertEquals("/event/a%20b", marketRoute(result.first().slug))
    }

    @Test fun keepsPriceForOneMinuteAndComparesConsecutiveQuotes() = runBlocking {
        val cache = SitePinCache()
        val saved = listOf(saved("event", "example"))
        var price = .45
        var calls = 0
        suspend fun pins(t: Long) = cache.read(saved, t) { calls++; quote(price) }.single()
        assertEquals(0, pins(0).direction)
        assertEquals("45¢", pins(60_000).cents)
        assertEquals(1, calls)
        price = .505
        assertEquals("51¢", pins(60_001).cents)
        assertEquals(1, pins(60_002).direction)
        price = .20
        assertEquals(-1, pins(120_002).direction)
        cache.read(emptyList(), 120_003) { error("Removed market fetched") }
        assertEquals(0, pins(120_004).direction)
        assertEquals(4, calls)
    }
}
