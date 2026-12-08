package com.kontur.market

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BrowseParityTest {
    @Test
    fun catalogueRouteKeepsSupportedSortAndCategory() {
        val state = BrowseMarketRoute.from("/markets?category=crypto&sort=liquidity")
        assertEquals("Крипто · Топ рынков по ликвидности", state.sectionTitle)
        assertEquals("/api/markets?order=liquidity&tag=crypto&offset=40", state.endpoint(40))
        assertEquals("/api/markets?order=new&tag=&offset=0", BrowseMarketRoute.from("/markets?sort=new&category=missing").endpoint(0))
        assertEquals("/api/markets?order=oi&tag=bitcoin&offset=20", BrowseMarketRoute.from("/tags/bitcoin?sort=liquidity").endpoint(20))
        assertEquals("/markets?sort=new&category=sports", siteWithQuery("/markets?sort=new", "category" to "sports"))
    }

    @Test
    fun phraseSelectionsMatchWebInTheirOriginalOrder() {
        val controls = mapOf("end" to "до завтра", "vol" to "объём от $10k", "price" to "цена от 90¢", "cat" to "спорт")
        val phrase = screenerPhrase(controls)
        assertEquals("спорт цена от 90¢ объём от $10k до завтра", phrase)
        assertEquals(phrase, siteQuery(sitePath("/search", mapOf("q" to phrase)))["q"])
        assertEquals("спорт объём от $10k до завтра", screenerPhrase(controls - "price"))
        assertEquals("рынки", screenerPhrase(emptyMap()))
    }

    @Test
    fun catalogueRefreshPreservesPreviouslyLoadedPagesAndTheirOrder() {
        val sample = JSONArray(javaClass.getResource("/fixtures/markets.json")!!.readText()).list()
        val first = (0 until 20).map { index -> JSONObject(sample[index % sample.size].toString()).put("slug", "fixture-$index") }
        val tail = JSONObject().put("slug", "fixture-last")
        val loaded = BrowseCatalog().append(browseMarketPage(JSONObject().put("data", JSONArray(first)))).append(listOf(tail))
        assertEquals(40, loaded.nextOffset)
        assertFalse(loaded.hasMore)
        assertEquals(21, loaded.cards.size)
        val revised = JSONObject(first[1].toString()).put("title", "Обновлённый заголовок")
        val result = loaded.refresh(listOf(revised, JSONObject().put("slug", "new")))
        // 3.14 (Р3): loaded pages keep their order; a market new to the first page now shows up at the top
        assertEquals(listOf("new") + loaded.cards.map(::browseCardKey), result.cards.map(::browseCardKey))
        assertEquals("Обновлённый заголовок", result.cards[2].getString("title"))
        assertEquals(40, result.nextOffset)
    }

    @Test
    fun watchlistDetailRequestsAreBoundedOrderedAndRetainPreviousData() = runBlocking {
        val users = (0..6).map { "fixture-$it" }
        val cache = mutableMapOf<Pair<String, String>, JSONObject>()
        var active = 0
        var peak = 0
        val enriched = watchDetails("trader", users, cache) { path ->
            active++
            peak = maxOf(peak, active)
            delay(5)
            active--
            val key = siteQuery(path).getValue("wallet")
            assertTrue(path.startsWith("/api/trader?"))
            JSONObject().put("networth", 1024).put("key", key)
        }
        assertEquals(4, peak)
        assertEquals(users, enriched.keys.toList())
        assertEquals(enriched, watchDetails("trader", users, cache) { throw ApiError("Фикстура недоступна") })
        assertEquals("event", browseWatchTab("/watchlist?tab=markets").kind)
        assertEquals("/api/event?slug=test-market", watchDetailEndpoint("event", "test-market"))
        assertNull(watchDetailEndpoint("tag", "sport"))
        assertEquals("/tags/sport", watchDestination("tag", "sport"))
    }
}
