package com.kontur.market

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SearchParityTest {
    private val fixture = JSONObject(javaClass.getResource("/fixtures/search_parity.json")!!.readText())

    @Test
    fun fullRequestRetainsAllRouteParamsAndRecordsPhraseOncePerSession() = runBlocking {
        val phrase = "трейдеры политика трамп"
        val route = sitePath("/search", mapOf("q" to phrase, "kind" to "traders", "wr_min" to "65",
            "category" to "politics", "sort" to "pnl", "offset" to "50", "ignored" to "1"))
        val parsed = SearchRoute.from(route)
        assertEquals(phrase, parsed.phrase)
        assertEquals(50, parsed.offset)
        assertFalse(parsed.home)
        val session = SearchSession(this)
        assertFalse(session.record(phrase, guest = true))
        assertEquals("1", siteQuery(parsed.endpoint(session.record(phrase, guest = false)))["record"])
        assertNull(siteQuery(parsed.endpoint(session.record(phrase, guest = false)))["record"])
        assertEquals(mapOf("wr_min" to "65", "category" to "politics", "sort" to "pnl"), parsed.facets)
        assertEquals(1, session.homeRevision)
        assertEquals(phrase, siteQuery(parsed.endpoint(false))["q"])
        assertTrue(SearchRoute.from("/search").home)
        assertTrue(SearchRoute.from("/search?offset=invalid").home)
        assertFalse(SearchRoute.from("/search?kind=events").home)
    }

    @Test
    fun chipsFacetsAndResetKeepUnaffectedRouteValues() {
        val phrase = "трейдеры политика трамп"
        val route = sitePath("/search", mapOf("kind" to "events", "q" to phrase, "category" to "politics", "offset" to "50", "price_max" to "0.2"))
        val result = fixture.getJSONObject("result")
        val chip = result.getJSONObject("parsed").getJSONArray("chips").getJSONObject(1)
        val removed = siteQuery(searchRemoveChip(route, phrase, chip))
        assertEquals("трейдеры трамп", removed["q"])
        assertEquals("0.2", removed["price_max"])
        assertNull(removed["category"])
        assertNull(removed["offset"])
        val facet = SearchFacet("Цена лидера", listOf(
            SearchOption("price_max", "0.2", "до $0,20"),
            SearchOption("price_min", "0.8", "от $0,80"),
        ))
        val filters = result.getJSONObject("filters")
        assertEquals("price_max=0.2", facet.selection(emptyMap(), filters)?.id)
        val selected = siteQuery(facet.updateRoute(route, "price_min=0.8", filters))
        assertEquals("0.8", selected["price_min"])
        assertEquals("none", selected["price_max"])
        assertNull(selected["offset"])
        assertEquals(mapOf("kind" to "events", "q" to phrase), siteQuery(searchReset(route)))
    }

    @Test
    fun savedSearchResolvesToCanonicalRouteWithoutRecordingAndValidatesLinks() = runBlocking {
        val saved = fixture.getJSONObject("home").getJSONArray("saved").list()
        assertEquals("/search?saved=12", searchSavedIdRoute(saved[0].optString("id")))
        assertEquals(mapOf("q" to "крипто", "kind" to "events", "price_max" to "0.2", "sort" to "hot"), siteQuery(searchSavedRoute(saved[0])))
        assertEquals(mapOf("q" to "трамп"), siteQuery(searchSavedRoute(saved[1])))
        assertEquals("крипто · Рынки · новых найдено: 2", searchSavedMeta(saved[0]))
        val session = SearchSession(this)
        session.markSaved("крипто")
        assertFalse(session.record("крипто", guest = false))
        assertNull(searchSafeRoute("//external.example"))
        assertNull(searchSafeRoute("/\\external.example"))
        assertEquals("/event/fixture-market", searchSafeRoute("/event/fixture-market"))
    }

    @Test
    fun groupedCountsAndTraderWinRateMatchApiData() {
        val result = fixture.getJSONObject("result")
        assertEquals(69, searchCount(result, "all", 0))
        val trader = result.getJSONObject("groups").getJSONObject("traders").getJSONArray("rows").getJSONObject(0)
        assertEquals(SearchWinRate(72.0, true), searchWinRate(trader.searchData()))
        trader.searchData().put("copy_n", 14)
        assertEquals(SearchWinRate(63.0, false), searchWinRate(trader.searchData()))
        val visit = searchVisitBody(trader)
        assertNotNull(visit)
        assertEquals("Трейдер", visit!!.getString("subtitle"))
        assertEquals("/traders/0x0123456789abcdef", visit.getString("url"))
    }

    @Test
    fun quickPaletteUsesWebOrderingDirectLinksPartitionsAndUrlEncoding() {
        val phrase = "трейдеры политика трамп"
        val result = fixture.getJSONObject("result")
        val data = paletteResults(JSONObject().put("fetched", 0).put("data", result), phrase, guest = false)
        assertEquals(listOf("Трейдеры", "Рынки", "Теги", "Моё", "Сделки", ""), data.sections.map(PaletteSection::title))
        assertEquals(65, data.sections[0].more)
        assertEquals(mapOf("q" to phrase, "kind" to "traders"), siteQuery(data.sections[0].route!!))
        assertEquals(listOf("Трейдеры", "Политика", "перевод", "раскладка", "похожие"), data.chips)
        assertTrue(data.relaxed)
        assertEquals(6, data.size)
        assertFalse(paletteResults(result, phrase, guest = true).sections.any { it.title == "Моё" })
        val redirect = paletteResults(JSONObject().put("go", "/traders/0xABC"), "0xABC", guest = false).sections.single().rows.single()
        assertEquals("Распознана ссылка или адрес", redirect.optString("subtitle"))
        assertNull(searchVisitBody(redirect))
        assertEquals("/api/search?q=%D1%82%D1%80%D0%B0%D0%BC%D0%BF", paletteEndpoint(" трамп "))
    }

    @Test
    fun homePaletteBuildsExactForgetBodiesAndProtectsGuestHistory() {
        val response = fixture.getJSONObject("home")
        val home = paletteHome(response, guest = false).sections
        assertEquals(listOf("Недавние запросы", "Вы открывали", "Сохранённые поиски", "Сейчас популярно", "Трейдеры в ударе", "Команды"),
            home.map(PaletteSection::title))
        val forgetQuery = paletteForget(home[0].rows[0])!!
        assertEquals("query", forgetQuery.getString("kind"))
        assertEquals("трамп", forgetQuery.getString("value"))
        val opened = home[1].rows[0]
        assertEquals("fixture:market", opened.getString("key"))
        val forgetOpen = paletteForget(opened)!!
        assertEquals("open", forgetOpen.getString("kind"))
        assertEquals("event:fixture:market", forgetOpen.getString("value"))
        assertEquals(3, home[4].rows.size)
        assertEquals(listOf("Сейчас популярно", "Трейдеры в ударе", "Команды"), paletteHome(response, guest = true).sections.map(PaletteSection::title))
        assertEquals("> автопилот", palettePrefix("@  автопилот", ">"))
        assertEquals("/autopilot?tab=candidates", paletteCommands("КАНДИДАТЫ автопилот").single().optString("url"))
        assertEquals(0..4, paletteMarkRange("Trump wins tomorrow", "# misses trump"))
    }
}
