package com.kontur.market

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BrowseSearchContentTest {
    private val ui = BrowseSearchTestDriver()

    @get:Rule
    val paparazzi = ui.paparazzi

    @Test
    fun catalogueTileOpensTheNamedLeaderOfAnEventWithSeveralQuestions() {
        val api = FixtureApi()
        val markets = JSONArray(fixture("markets")).list().take(2)
        api.markets = JSONArray(markets)
        val open = mutableListOf<String>()
        // 3.14 (Р2): the tile names the leading questions and buys «Да» of the one pressed
        val leader = tileOutcomes(markets[0]).leaders.first()
        ui.interact(
            { BrowseMarketsScreen(api, "/markets?view=list", {}, { open += it }, {}, guest = true) },
            { it.visible(markets[0].optString("title")) && it.visible(leader.name) },
            { it.click("Да " + marketCents(leader.price), Role.Button) },
        )
        val target = open.single()
        assertEquals("/event/${markets[0].optString("slug")}", target.substringBefore('?'))
        assertEquals(mapOf("contract" to leader.contract.getString("condition"), "outcome" to "0"), siteQuery(target))
    }

    @Test
    fun savedMarketsUseTheEventResponseAndOfferAFallbackLinkWhenMissing() {
        val api = FixtureApi()
        val event = JSONObject(fixture("event"))
        val slug = event.getString("slug")
        api.watches.put(saved("event", slug, "Сохранённый рынок"))
        api.watches.put(saved("event", "missing-market", "Недоступный рынок"))
        api.event = event
        val open = mutableListOf<String>()
        ui.interact(
            { WatchlistScreen(api, {}, { open += it }, "/watchlist?tab=markets") },
            { it.visible(event.getString("title")) && it.visible("Jon Ossoff") && it.visible("Alexandria Ocasio-Cortez") },
            { it.visible("Событие недоступно или завершено.") && it.click("Недоступный рынок") },
            { it.click(event.getString("title")) },
        )
        assertEquals(listOf("/event/missing-market", "/event/$slug"), open.map { it.substringBefore('?') })
        assertEquals(setOf(slug, "missing-market"), api.requests("/api/event").map { siteQuery(it)["slug"] }.toSet())
    }

    @Test
    fun emptyWatchlistTabsLeadToTheRightDiscoveryScreens() {
        val api = FixtureApi()
        var route by mutableStateOf("/watchlist")
        val open = mutableListOf<String>()
        ui.interact(
            { WatchlistScreen(api, {}, { open += it }, route, { route = it }) },
            { it.visible("Здесь пока пусто") && it.click("Найти трейдеров") },
            { it.click("Рынки 0") },
            { it.visible("Здесь пока пусто") && it.click("Открыть рынки") },
            { it.click("Теги 0") },
            { it.visible("Здесь пока пусто") && it.click("Открыть теги") },
        )
        assertEquals(listOf("/traders", "/markets", "/tags"), open)
        assertTrue(api.requests("/api/event").isEmpty())
        assertTrue(api.posts.isEmpty())
    }

    @Test
    fun watchTraderSwipesCopyRightAndRemoveLeft() {
        val api = FixtureApi()
        api.watches.put(saved("trader", wallet, "Alpha"))
        val open = mutableListOf<String>()
        ui.interact(
            { WatchlistScreen(api, {}, { open += it }) },
            { it.visible("Alpha") && it.swipe("Alpha", rightward = true) },
            { open.isNotEmpty() && it.swipe("Alpha", rightward = false) },
            { it.visible("Здесь пока пусто") },
        )
        assertEquals(listOf("/copy-trading/new?leader=$wallet"), open)
        val (endpoint, payload) = api.posts.single()
        assertEquals("/api/watchlist", endpoint)
        assertEquals("trader", payload.getString("kind"))
        assertEquals(wallet, payload.getString("key"))
        assertFalse(payload.getBoolean("on"))
    }

    @Test
    fun searchEmptyOverviewOffersTradesWithItsOwnEmptyState() {
        val api = FixtureApi()
        var route by mutableStateOf("/search?q=пусто")
        ui.interact(
            { SearchScreen(api, {}, { route = it }, route) },
            { it.visible("Ничего не найдено") && it.click("Сделки по запросу") },
            { it.visible("Сделок не найдено") && it.click("Рынки") },
            { it.visible("Ничего не найдено") && it.visible("Попробуйте убрать часть условий или поискать во вкладке «Всё».") },
        )
        assertEquals(listOf(null, "trades", "events"), api.requests("/api/search/full").map { siteQuery(it)["kind"] })
        assertTrue(api.requests("/api/search/full").all { siteQuery(it)["q"] == "пусто" })
    }

    @Test
    fun searchResultStarsUseTheirOwnKeysAndOpeningTheTagRecordsAVisit() {
        val api = FixtureApi()
        val open = mutableListOf<String>()
        var route by mutableStateOf("/search?q=fixture&kind=events")
        ui.interact(
            { SearchScreen(api, {}, {
                if (it.startsWith("/search")) route = it else open += it
            }, route) },
            { it.visible("Trump wins") && it.click("В избранное") },
            { it.visible("Убрать из избранного") && it.click("Трейдеры") },
            { it.visible("Alpha") && it.click("В избранное") },
            { it.visible("Убрать из избранного") && it.click("Теги") },
            { it.visible("Политика") && it.click("В избранное") },
            { it.visible("Убрать из избранного") && it.click("Политика") },
        )
        assertEquals(listOf("/tags/politics"), open)
        val stars = api.posts.filter { it.first == "/api/watchlist" }.map { it.second }
        assertEquals(listOf("event" to "fixture-market", "trader" to wallet, "tag" to "politics"), stars.map {
            it.getString("kind") to it.getString("key")
        })
        assertTrue(stars.all { it.getBoolean("on") })
        val visit = api.posts.single { it.first == "/api/search/visit" }.second
        assertEquals("tag", visit.getString("kind"))
        assertEquals("politics", visit.getString("key"))
        assertEquals("/tags/politics", visit.getString("url"))
    }

    @Test
    fun traderResultShowsTagLabelsAndSendsOneBenchRequestWhilePending() {
        val api = FixtureApi()
        val finish = CompletableDeferred<Unit>()
        api.holdBench = finish
        ui.interact(
            { SearchScreen(api, {}, {}, "/search?q=Alpha&kind=traders") },
            { it.visible("Кит") && it.visible("Активный") && it.visible("Серия убытков") && it.visible("custom") },
            { it.clickTwice("На скамейку автопилота") },
            {
                if (!it.disabled("На скамейку автопилота")) false else {
                    assertEquals(1, api.posts.size)
                    finish.complete(Unit)
                    true
                }
            },
            { it.visible("На скамейку автопилота") && !it.disabled("На скамейку автопилота") },
        )
        val (endpoint, payload) = api.posts.single()
        assertEquals("/api/autopilot/action", endpoint)
        assertEquals(2, payload.length())
        assertEquals(wallet, payload.getString("wallet"))
        assertEquals("bench", payload.getString("action"))
    }

    @Test
    fun guestBenchPromptsLoginFromTheSearchResult() {
        val api = FixtureApi()
        var logins = 0
        ui.interact(
            { SearchScreen(api, {}, {}, "/search?q=Alpha&kind=traders", guest = true, login = { logins++ }) },
            { it.click("На скамейку автопилота") },
        )
        assertEquals(1, logins)
        assertTrue(api.posts.isEmpty())
    }

    private fun fixture(name: String) = javaClass.getResource("/fixtures/$name.json")!!.readText()
    private fun saved(kind: String, key: String, label: String) = JSONObject().put("kind", kind).put("key", key).put("label", label)

    private inner class FixtureApi : Api(paparazzi.context) {
        var watches = JSONArray()
        var markets = JSONArray()
        var event: JSONObject? = null
        var holdBench: CompletableDeferred<Unit>? = null
        private val gets = mutableListOf<String>()
        val posts = mutableListOf<Pair<String, JSONObject>>()

        fun requests(path: String) = gets.filter { it.substringBefore('?') == path }

        override suspend fun get(path: String): Any {
            gets += path
            val query = siteQuery(path)
            return when (path.substringBefore('?')) {
                "/api/hot" -> JSONArray()
                "/api/markets" -> markets
                "/api/watchlist" -> JSONArray(watches.toString())
                "/api/trader" -> JSONObject().put("stats", JSONObject().put("name", "Alpha"))
                "/api/event" -> event?.takeIf { it.optString("slug") == query["slug"] }?.let {
                    JSONObject().put("fetched", 1234).put("data", JSONObject(it.toString()))
                } ?: throw ApiError("Событие не найдено")
                "/api/search/full" -> {
                    val kind = query["kind"] ?: "all"
                    val result = JSONObject(fixture("search_parity")).getJSONObject("result").put("kind", kind)
                    if (query["q"] == "пусто") result.put("groups", JSONObject()).put("rows", JSONArray())
                    else {
                        val rows = result.getJSONObject("groups").getJSONObject(kind).getJSONArray("rows")
                        if (kind == "traders") rows.getJSONObject(0).getJSONObject("data")
                            .put("tags", JSONArray(listOf("whale", "active", "loser", "custom")))
                        result.put("rows", rows)
                    }
                }
                else -> error("Unexpected fixture request: $path")
            }
        }

        override suspend fun post(path: String, body: JSONObject): Any {
            posts += path to JSONObject(body.toString())
            when (path) {
                "/api/watchlist" -> {
                    val items = watches.list().filterNot { it.getString("kind") == body.getString("kind") && it.getString("key") == body.getString("key") }
                    val on = body.getBoolean("on")
                    watches = JSONArray(if (on) items + body else items)
                    return JSONObject().put("on", on)
                }
                "/api/search/visit" -> Unit
                "/api/autopilot/action" -> holdBench?.await()
                else -> error("Unexpected fixture write: $path")
            }
            return JSONObject().put("ok", true)
        }
    }

    private val wallet = "0x0123456789abcdef"
}
