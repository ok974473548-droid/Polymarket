package com.kontur.market

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

class SearchRecoveryTest {
    private val ui = BrowseSearchTestDriver()

    @get:Rule
    val paparazzi = ui.paparazzi

    @Test
    fun fullSearchRetriesTheSamePageAndLetsTheUserChangeThePriceBound() {
        val api = FixtureApi()
        api.failNextGet = "/api/search/full"
        var route by mutableStateOf("/search?q=крипто&kind=events&price_max=0.2&offset=50")
        ui.interact(
            { SearchScreen(api, {}, { route = it }, route) },
            { it.visible("Временная ошибка") && it.clickTwice("Повторить") },
            { it.click("Цена лидера, до $0,20", role = Role.DropdownList) },
            { it.click("от $0,80", role = Role.RadioButton) },
            { api.requests("/api/search/full").size == 3 && it.visible("Цена лидера, от $0,80") },
        )
        val queries = api.requests("/api/search/full").map(::siteQuery)
        val original = mapOf("q" to "крипто", "kind" to "events", "price_max" to "0.2", "offset" to "50")
        assertEquals(original + ("record" to "1"), queries[0])
        assertEquals(original, queries[1])
        assertEquals(original + mapOf("price_max" to "none", "price_min" to "0.8", "offset" to "0"), queries[2])
    }

    @Test
    fun anUnexpectedSearchRootShowsAnErrorAndCanBeRetried() {
        val api = FixtureApi()
        api.nextSearchResponse = JSONArray()
        ui.interact(
            { SearchScreen(api, {}, {}, "/search?q=fixture&kind=events") },
            { it.visible("Сервер вернул неожиданный ответ") && it.click("Повторить") },
            { api.requests("/api/search/full").size == 2 && it.visible("Цена лидера, до $0,20") },
        )
    }

    @Test
    fun aLateRedirectFromAnOldSearchIsIgnoredAfterChangingTheQuery() {
        val api = FixtureApi()
        var late: Continuation<Any>? = null
        api.fullRead = { path ->
            if (siteQuery(path)["q"] == "old") suspendCoroutine { late = it } else null
        }
        var route by mutableStateOf("/search?q=old&kind=events")
        val redirects = mutableListOf<String>()
        ui.interact(
            { SearchScreen(api, {}, {}, route, replace = { redirects += it }) },
            { if (late == null) false else { route = "/search?q=new&kind=events"; true } },
            {
                if (!it.visible("Цена лидера, до $0,20")) false else {
                    late!!.resume(JSONObject().put("go", "/event/old"))
                    true
                }
            },
            { it.editable("Поиск") == "new" && it.visible("Цена лидера, до $0,20") },
        )
        assertTrue(redirects.isEmpty())
        assertEquals(listOf("old", "new"), api.requests("/api/search/full").map { siteQuery(it)["q"] })
    }

    @Test
    fun cancellingTheSaveSheetDiscardsTheDraftWithoutPosting() {
        val api = FixtureApi()
        ui.interact(
            { SearchScreen(api, {}, {}, "/search?q=fixture&kind=events") },
            { it.click("Сохранить поиск") },
            { it.write("Название", "Новый черновик") },
            { it.click("Отмена") },
            { !it.visible("Оповещать о новых результатах") && it.click("Сохранить поиск") },
            { it.editable("Название") == "fixture" && it.click("Отмена") },
            { !it.visible("Оповещать о новых результатах") },
        )
        assertTrue(api.posts.isEmpty())
    }

    @Test
    fun clearingFullSearchHistoryReloadsHomeAfterOneEmptyPost() {
        val api = FixtureApi()
        val response = CompletableDeferred<Unit>()
        api.holdClear = response
        ui.interact(
            { SearchScreen(api, {}, {}, "/search") },
            { it.visible("Недавние запросы") && it.clickTwice("Очистить историю") },
            {
                // 3.11 (П4): the history leaves the page at once, one post is in flight
                if (it.visible("Недавние запросы") || api.posts.isEmpty()) false else {
                    assertEquals(1, api.posts.size)
                    response.complete(Unit)
                    true
                }
            },
            { api.requests("/api/search/home").size == 2 && !it.visible("Недавние запросы") && it.visible("Попробуйте") },
        )
        assertEquals("/api/search/recent/clear", api.posts.single().first)
        assertEquals(0, api.posts.single().second.length())
    }

    @Test
    fun shortSearchRetriesThenClearsTheFieldAndRecentQueriesSeparately() {
        val api = FixtureApi()
        api.failNextGet = "/api/search"
        val response = CompletableDeferred<Unit>()
        api.holdClear = response
        ui.interact(
            { SearchPalette(api, "Trump", false, rememberSearchSession(), {}, {}, {}, {}) },
            { it.visible("Временная ошибка") && it.clickTwice("Повторить") },
            { it.visible("За 24 ч") && it.click("Очистить") },
            { it.editable("Поиск") == "" && it.visible("Недавние запросы") && it.clickTwice("Очистить") },
            {
                if (!it.disabled("Очистить")) false else {
                    assertEquals(1, api.posts.size)
                    response.complete(Unit)
                    true
                }
            },
            { !it.visible("Недавние запросы") && it.visible("Вы открывали") && api.requests("/api/search/home").size == 2 },
        )
        assertEquals(listOf("Trump", "Trump"), api.requests("/api/search").map { siteQuery(it)["q"] })
        assertEquals("/api/search/recent/clear", api.posts.single().first)
        assertEquals(0, api.posts.single().second.length())
    }

    @Test
    fun allResultsIsReachableBesideThePrefixesAt320Dp() {
        var opened = 0
        ui.interact(
            { Box(Modifier.fillMaxSize()) { Box(Modifier.width(320.dp)) { PaletteFooter(true, {}, { opened++ }) } } },
            { nodes ->
                val button = nodes.bounds("Все результаты") ?: return@interact false
                assertTrue("Кнопка целиком в пределах 320 dp: $button", button.left >= 0f && button.right <= 320f)
                assertTrue("Цель нажатия не ниже 48 dp: $button", button.height >= 48f)
                nodes.click("Все результаты", role = Role.Button)
            },
        )
        assertEquals(1, opened)
    }

    @Test
    fun palettePrefixAndControlEnterDriveTheFullSearchRoute() {
        val api = FixtureApi()
        val routes = mutableListOf<String>()
        var closes = 0
        ui.interact(
            { SearchPalette(api, "Trump", false, rememberSearchSession(), { closes++ }, { routes += it }, {}, {}) },
            { it.click("@ трейдеров") },
            { it.editable("Поиск") == "@ Trump" && it.click("# теги") },
            { it.editable("Поиск") == "# Trump" && it.key(KeyEvent.KEYCODE_ENTER, KeyEvent.META_CTRL_ON) },
        )
        assertEquals(1, closes)
        assertEquals(listOf("/search?q=%23%20Trump"), routes)
        assertTrue(api.posts.isEmpty())
    }

    @Test
    fun searchChordUsesThePhysicalKeyWithControlOrMeta() {
        fun chord(meta: Int, action: Int = KeyEvent.ACTION_DOWN, repeat: Int = 0, key: Int = KeyEvent.KEYCODE_K) =
            KeyEvent(0, 0, action, key, repeat, meta).isPaletteShortcut()

        assertTrue(chord(KeyEvent.META_CTRL_ON))
        assertTrue(chord(KeyEvent.META_META_ON))
        assertFalse(chord(0))
        assertFalse(chord(KeyEvent.META_CTRL_ON, action = KeyEvent.ACTION_UP))
        assertFalse(chord(KeyEvent.META_CTRL_ON, repeat = 1))
        assertFalse(chord(KeyEvent.META_CTRL_ON, key = KeyEvent.KEYCODE_L))
    }

    @Test
    fun screenerOptionsStayVisibleWhenFoldedAndRemovalChangesTheDispatchedPhrase() {
        val api = FixtureApi()
        val routes = mutableListOf<String>()
        ui.interact(
            { BrowseMarketsScreen(api, "/markets", { routes += it }, { routes += it }, {}, guest = true) },
            { it.click("Подобрать рынки фразой") },
            { it.click("Категория, любой темы", role = Role.DropdownList) },
            { it.click("Крипто", role = Role.RadioButton) },
            { it.click("Цена, любая", role = Role.DropdownList) },
            { it.click("30–70¢", role = Role.RadioButton) },
            { it.visible("«крипто цена 30-70¢»") && it.click("Подобрать рынки фразой") },
            { !it.visible("Цена, 30–70¢") && it.count("Убрать условие") == 2 && it.click("Убрать условие") },
            { it.count("Убрать условие") == 1 && it.click("Подобрать рынки фразой") },
            { it.visible("«цена 30-70¢»") && it.click("Найти") },
        )
        assertEquals(listOf("цена 30-70¢"), routes.map { siteQuery(it)["q"] })
    }

    @Test
    fun catalogueRetryKeepsThePageOffsetAndExistingCards() {
        val api = FixtureApi()
        api.failMarketPage = true
        ui.interact(
            { BrowseMarketsScreen(api, "/markets?category=crypto&sort=volume", {}, {}, {}, guest = true) },
            { it.scrollTo(24) },
            { it.click("Загрузить ещё") },
            { it.visible("Временная ошибка") && it.click("Повторить") },
            { it.visible("Рынок на второй странице") && !it.visible("Повторить") },
            { it.scrollTo(4) },
            { it.visible("Рынок 1") },
        )
        assertEquals(listOf("0", "20", "20"), api.requests("/api/markets").map { siteQuery(it)["offset"] })
        assertTrue(api.requests("/api/markets").all { siteQuery(it).entries.containsAll(mapOf("tag" to "crypto", "order" to "volume").entries) })
    }

    @Test
    fun catalogueRetryRefreshesOffsetZeroEvenAfterAnEmptyPage() {
        val api = FixtureApi()
        var reads = 0
        api.marketRead = {
            when (++reads) {
                1 -> JSONArray()
                2 -> throw ApiError("Временная ошибка")
                else -> JSONArray().put(api.market("recovered", "Рынок после повтора"))
            }
        }
        ui.interact(
            { BrowseMarketsScreen(api, "/markets?category=crypto", {}, {}, {}, guest = true) },
            { it.visible("Активных рынков в этой категории нет.") && it.drag("Рынки", yDelta = 270f) },
            { it.visible("Временная ошибка") && it.clickTwice("Повторить") },
            { it.visible("Рынок после повтора") && !it.visible("Повторить") },
        )
        assertEquals(listOf("0", "0", "0"), api.requests("/api/markets").map { siteQuery(it)["offset"] })
    }

    @Test
    fun changingCatalogueFilterCancelsManualPaginationAndIgnoresItsLateSignOut() {
        val api = FixtureApi()
        var late: Continuation<JSONArray>? = null
        var oldRequest: Job? = null
        api.marketRead = { path ->
            val query = siteQuery(path)
            when {
                query["tag"] == "politics" -> JSONArray().put(api.market("politics", "Рынок нового фильтра"))
                query["offset"] == "0" -> JSONArray((1..20).map { api.market("market-$it", "Рынок $it") })
                else -> {
                    oldRequest = currentCoroutineContext()[Job]
                    suspendCoroutine { late = it }
                }
            }
        }
        var route by mutableStateOf("/markets?category=crypto")
        var signedOut = 0
        ui.interact(
            { BrowseMarketsScreen(api, route, { route = it }, {}, { signedOut++ }) },
            { it.scrollTo(24) },
            { it.click("Загрузить ещё") },
            { if (late == null) false else { route = "/markets?category=politics"; true } },
            {
                if (!it.visible("Рынок нового фильтра")) false else {
                    assertTrue(oldRequest?.isCancelled == true)
                    late!!.resumeWithException(SignedOut())
                    true
                }
            },
            { it.visible("Рынок нового фильтра") && !it.visible("Войдите заново") },
        )
        assertEquals(0, signedOut)
    }

    private inner class FixtureApi : Api(paparazzi.context) {
        private val data = JSONObject(javaClass.getResource("/fixtures/search_parity.json")!!.readText())
        private val gets = mutableListOf<String>()
        val posts = mutableListOf<Pair<String, JSONObject>>()
        var holdClear: CompletableDeferred<Unit>? = null
        var failNextGet: String? = null
        var failMarketPage = false
        var nextSearchResponse: Any? = null
        var fullRead: (suspend (String) -> Any?)? = null
        var marketRead: (suspend (String) -> Any)? = null

        fun requests(path: String) = gets.filter { it.substringBefore('?') == path }

        override suspend fun get(path: String): Any {
            gets += path
            val endpoint = path.substringBefore('?')
            if (endpoint == failNextGet) {
                failNextGet = null
                throw ApiError("Временная ошибка")
            }
            if (endpoint == "/api/markets") marketRead?.let { return it(path) }
            if (endpoint == "/api/search/full") {
                nextSearchResponse?.let { nextSearchResponse = null; return it }
                fullRead?.invoke(path)?.let { return it }
            }
            val result = JSONObject(data.getJSONObject("result").toString())
            return when (endpoint) {
                "/api/search/home" -> JSONObject(data.getJSONObject("home").toString())
                "/api/search" -> result.apply { getJSONObject("parsed").put("kind", "events") }
                "/api/search/full" -> result.put("kind", "events").put("filters", JSONObject().put("price_max", "0.2"))
                    .put("rows", result.getJSONObject("groups").getJSONObject("events").getJSONArray("rows"))
                "/api/watchlist" -> JSONArray()
                "/api/markets" -> when (siteQuery(path)["offset"]) {
                    "0" -> if (!failMarketPage) JSONArray() else JSONArray((1..20).map { market("market-$it", "Рынок $it") })
                    "20" -> if (failMarketPage) {
                        failMarketPage = false
                        throw ApiError("Временная ошибка")
                    } else JSONArray().put(market("last-market", "Рынок на второй странице"))
                    else -> error("Unexpected market pagination: $path")
                }
                else -> error("Unexpected fixture query: $path")
            }
        }

        override suspend fun post(path: String, body: JSONObject): Any {
            posts += path to JSONObject(body.toString())
            check(path == "/api/search/recent/clear") { "Unexpected fixture write: $path" }
            holdClear?.await()
            data.getJSONObject("home").put("recent", JSONArray())
            return JSONObject().put("ok", true)
        }

        fun market(slug: String, title: String) = JSONObject().put("slug", slug).put("title", title)
    }
}
