package com.kontur.market

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/** 3.14, блок «Рынки»: topic titles, named leaders, refreshing loaded pages, closed events, deadlines and the new shelves. */
class MarketsBlockLogicTest {
    private fun card(slug: String, price: Double = .4, closed: Boolean = false, end: String = "", tags: List<String> = emptyList(),
        contracts: Int = 1, count: Int = contracts): JSONObject {
        val list = JSONArray()
        repeat(contracts) { i ->
            list.put(JSONObject().put("condition", "$slug-$i").put("label", "Исход $i")
                .put("outcomes", JSONArray().put(JSONObject().put("name", "Yes").put("price", price - i * .1).put("token", "t$slug$i"))
                    .put(JSONObject().put("name", "No").put("price", 1 - price + i * .1).put("token", "n$slug$i"))))
        }
        return JSONObject().put("slug", slug).put("title", slug).put("closed", closed).put("end", end).put("count", count)
            .put("contracts", list).put("tags", JSONArray(tags.map { JSONObject().put("slug", it).put("label", it.uppercase()) }))
    }

    @Test fun topicTitleComesFromTheStarThenTheLink() {
        assertEquals("Политика", browseTagTitle(null, "/tags/politics?l=%D0%9F%D0%BE%D0%BB%D0%B8%D1%82%D0%B8%D0%BA%D0%B0", "politics"))
        assertEquals("Мой тег", browseTagTitle("Мой тег", "/tags/politics?l=X", "politics"))
        assertEquals("Us election", browseTagTitle(null, "/tags/us-election", "us-election"))
        // the label survives a change of sort
        assertEquals("Крипто", siteQuery(siteWithQuery("/tags/crypto?l=Крипто", "sort" to "new"))["l"])
    }

    @Test fun severalQuestionsShowTheirLeadersByName() {
        val event = card("pres", price = .3, contracts = 2, count = 128)
        val tile = tileOutcomes(event)
        assertFalse(tile.single)
        assertEquals(listOf("Исход 0", "Исход 1"), tile.leaders.map { it.name })
        assertEquals(126, tile.more)
        // the highest price leads even when the server's order differs
        val swapped = JSONObject(event.toString())
        val list = swapped.getJSONArray("contracts")
        swapped.put("contracts", JSONArray().put(list.get(1)).put(list.get(0)))
        assertEquals("Исход 0", tileOutcomes(swapped).leaders.first().name)
        val single = tileOutcomes(card("one", price = .17))
        assertTrue(single.single)
        assertEquals(.17, single.leaders.single().price!!, 1e-9)
    }

    @Test fun refreshKeepsLoadedPagesFreshAndDropsClosedOnes() {
        var catalog = BrowseCatalog().append((1..20).map { card("a$it") }).append((1..20).map { card("b$it") })
        assertEquals(40, catalog.cards.size)
        // a card on the second page changed price, another one closed
        val second = (1..20).map { if (it == 3) card("b3", price = .9) else if (it == 4) card("b4", closed = true) else card("b$it") }
        catalog = catalog.merge(20, second)
        assertEquals(39, catalog.cards.size)
        assertEquals(.9, yesPrice(catalog.cards.first { browseCardKey(it) == "b3" }.getJSONArray("contracts").getJSONObject(0)), 1e-9)
        // a newcomer on the first page appears at the top
        catalog = catalog.merge(0, listOf(card("new")) + (1..19).map { card("a$it") })
        assertEquals("new", browseCardKey(catalog.cards.first()))
        assertEquals(listOf(0, 20), catalog.refreshOffsets(listOf(25, 30)))
        assertEquals(listOf(0), BrowseCatalog().refreshOffsets(listOf(3)))
    }

    @Test fun closedEventsAreLeftOutOfTheList() {
        val page = listOf(card("open"), card("shut", closed = true)) + (1..18).map { card("x$it") }
        val catalog = BrowseCatalog().append(page)
        assertFalse(catalog.cards.any { browseCardKey(it) == "shut" })
        assertTrue(catalog.hasMore) // the server's page was full
        val allShut = card("q").apply { getJSONArray("contracts").getJSONObject(0).put("closed", true) }
        assertTrue(browseCardClosed(allShut))
    }

    @Test fun deadlinesAreShortAndTheLastDayCountsDown() {
        val now = Instant.parse("2026-12-08T12:00:00Z").epochSecond
        val utc = ZoneOffset.UTC
        assertEquals("осталось 2:30:05", tileDeadline("2026-12-08T14:30:05Z", now, utc)?.text)
        assertTrue(tileDeadline("2026-12-08T14:30:05Z", now, utc)!!.ticking)
        assertEquals("через 30 ч", tileDeadline("2026-12-09T18:00:00Z", now, utc)?.text)
        assertEquals("через 4 дн", tileDeadline("2026-12-12T13:00:00Z", now, utc)?.text)
        assertEquals("до 31 дек", tileDeadline("2026-12-31T12:00:00Z", now, utc)?.text)
        assertEquals("до 8 ноя 2028", tileDeadline("2028-11-08T04:59:00Z", now, utc)?.text)
        assertEquals("ждёт итога", tileDeadline("2026-12-01T00:00:00Z", now, utc)?.text)
        assertNull(tileDeadline("", now, utc))
    }

    @Test fun endingSoonShelfTakesTwoDaysSoonestFirst() {
        val now = Instant.parse("2026-12-08T12:00:00Z").epochSecond
        val cards = listOf(card("late", end = "2026-12-20T00:00:00Z"), card("b", end = "2026-12-09T20:00:00Z"),
            card("a", end = "2026-12-08T13:00:00Z"), card("a", end = "2026-12-08T13:00:00Z"),
            card("gone", end = "2026-12-08T13:00:00Z", closed = true), card("past", end = "2026-12-07T00:00:00Z"))
        assertEquals(listOf("a", "b"), browseEndingSoon(cards, now).map(::browseCardKey))
    }

    @Test fun relatedTopicsComeFromTheShownMarkets() {
        val cards = listOf(card("1", tags = listOf("politics", "trump", "all")), card("2", tags = listOf("politics", "trump", "senate")),
            card("3", tags = listOf("politics", "senate", "hide-from-new")), card("4", tags = listOf("politics", "economy")))
        assertEquals(listOf("trump" to "TRUMP", "senate" to "SENATE"), browseRelatedTags(cards, "politics"))
    }

    @Test fun listTitleCountsMarkets() {
        assertEquals("Показано 40 рынков", browseListTitle(40, true))
        assertEquals("Всего 21 рынок", browseListTitle(21, false))
        assertEquals("Всего 3 рынка", browseListTitle(3, false))
        assertEquals("Всего 12 рынков", browseListTitle(12, false))
    }

    @Test fun thinMarketsGetAShortLabel() {
        val quiet = card("q").put("volume24h", 100.0).put("liquidity", 50_000.0)
        assertEquals("мало сделок", tileThinLabel(quiet))
        val shallow = card("s").put("volume24h", 10_000.0).put("liquidity", 300.0)
        assertEquals("тонкий стакан", tileThinLabel(shallow))
        assertNull(tileThinLabel(card("ok").put("volume24h", 10_000.0).put("liquidity", 50_000.0)))
    }

    @Test fun screenerExamplesAreItsOwnWords() {
        val words = screenerChoices.values.flatten().map { it.value }.filter(String::isNotEmpty) + browseCategories.values.map(String::lowercase)
        screenerExamples.forEach { phrase -> assertTrue(phrase, words.any { it in phrase }) }
    }
}
