package com.kontur.market

import android.view.KeyEvent
import android.view.View
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SearchRecoveryTest {
    private var inspectFrame: () -> Unit = {}

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 1100, screenHeight = 850, density = Density.MEDIUM,
            orientation = ScreenOrientation.LANDSCAPE),
        theme = "android:Theme.Material.NoActionBar",
        snapshotHandler = discardFrames { inspectFrame() },
    )

    @Test
    fun fullSearchRetriesTheSamePageAndLetsTheUserChangeThePriceBound() {
        val api = FixtureApi()
        api.failNextGet = "/api/search/full"
        var route by mutableStateOf("/search?q=крипто&kind=events&price_max=0.2&offset=50")
        interact(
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
    fun cancellingTheSaveSheetDiscardsTheDraftWithoutPosting() {
        val api = FixtureApi()
        interact(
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
        interact(
            { SearchScreen(api, {}, {}, "/search") },
            { it.visible("Недавние запросы") && it.clickTwice("Очистить историю") },
            {
                if (!it.disabled("Очистить историю")) false else {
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
        interact(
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
    fun palettePrefixAndControlEnterDriveTheFullSearchRoute() {
        val api = FixtureApi()
        val routes = mutableListOf<String>()
        var closes = 0
        interact(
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
        interact(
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
        interact(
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

    private fun interact(content: @Composable () -> Unit, vararg steps: (Nodes) -> Boolean) {
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        scope.launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        var owner: View? = null
        val view = ComposeView(paparazzi.context).apply {
            setParentCompositionContext(recomposer)
            setContent {
                val root = LocalView.current
                SideEffect { owner = root }
                CompositionLocalProvider(LocalStill provides true) { NebulaTheme(content = content) }
            }
        }
        var frame = 0L
        var step = 0
        var labels = emptyList<String>()
        inspectFrame = {
            Snapshot.sendApplyNotifications()
            clock.sendFrame(++frame * 50_000_000L)
            owner?.let { androidView ->
                val tree = (androidView as ViewRootForTest).semanticsOwner.rootSemanticsNode
                val nodes = Nodes(tree, androidView)
                labels = nodes.labels()
                if (step < steps.size && steps[step](nodes)) step++
            }
        }
        try {
            paparazzi.gif(view, start = 0L, end = 2000L, fps = 20)
            assertEquals("Stopped at action ${step + 1}. Visible labels: $labels", steps.size, step)
        } finally {
            inspectFrame = {}
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
        }
    }

    private class Nodes(root: SemanticsNode, private val view: View) {
        private val nodes = buildList { addTree(root) }
        private fun MutableList<SemanticsNode>.addTree(node: SemanticsNode) {
            add(node)
            for (child in node.children) addTree(child)
        }
        private fun SemanticsNode.labels() = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            config.getOrNull(SemanticsProperties.Text).orEmpty().map(AnnotatedString::text)
        fun labels() = nodes.flatMap { it.labels() }
        fun visible(label: String) = count(label) > 0
        fun count(label: String) = nodes.count { label in it.labels() }
        fun disabled(label: String) = nodes.any { label in it.labels() && it.config.contains(SemanticsProperties.Disabled) }
        fun editable(label: String) = nodes.firstNotNullOfOrNull { node ->
            if (label in node.labels()) node.config.getOrNull(SemanticsProperties.EditableText)?.text else null
        }
        fun write(label: String, text: String) = nodes.firstNotNullOfOrNull { node ->
            if (label in node.labels()) node.config.getOrNull(SemanticsActions.SetText)?.action else null
        }?.invoke(AnnotatedString(text)) == true
        private fun clickAction(label: String, role: Role? = null) = nodes.firstNotNullOfOrNull { node ->
            if (label in node.labels() && (role == null || node.config.getOrNull(SemanticsProperties.Role) == role) &&
                !node.config.contains(SemanticsProperties.Disabled)) node.config.getOrNull(SemanticsActions.OnClick)?.action else null
        }
        fun click(label: String, role: Role? = null) = clickAction(label, role)?.invoke() == true
        fun clickTwice(label: String): Boolean {
            val action = clickAction(label) ?: return false
            val used = action()
            action()
            return used
        }
        fun key(code: Int, modifiers: Int) = view.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, modifiers))
        fun scrollTo(index: Int) = nodes.firstNotNullOfOrNull { it.config.getOrNull(SemanticsActions.ScrollToIndex)?.action }?.invoke(index) == true
    }

    private inner class FixtureApi : Api(paparazzi.context) {
        private val data = JSONObject(javaClass.getResource("/fixtures/search_parity.json")!!.readText())
        private val gets = mutableListOf<String>()
        val posts = mutableListOf<Pair<String, JSONObject>>()
        var holdClear: CompletableDeferred<Unit>? = null
        var failNextGet: String? = null
        var failMarketPage = false

        fun requests(path: String) = gets.filter { it.substringBefore('?') == path }

        override suspend fun get(path: String): Any {
            gets += path
            val endpoint = path.substringBefore('?')
            if (endpoint == failNextGet) {
                failNextGet = null
                throw ApiError("Временная ошибка")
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

        private fun market(slug: String, title: String) = JSONObject().put("slug", slug).put("title", title)
    }
}
