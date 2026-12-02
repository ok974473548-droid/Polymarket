package com.kontur.market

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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.SnapshotHandler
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
import java.lang.reflect.Proxy

class SearchInteractionsTest {
    private var inspectFrame: () -> Unit = {}

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 1100, screenHeight = 850, density = Density.MEDIUM,
            orientation = ScreenOrientation.LANDSCAPE),
        theme = "android:Theme.Material.NoActionBar",
        snapshotHandler = discardFrames { inspectFrame() },
    )

    // Gradle's Android compile boot classpath omits java.desktop, which supplies Paparazzi's BufferedImage signature.
    private fun discardFrames(inspect: () -> Unit): SnapshotHandler {
        val handler = SnapshotHandler::class.java
        val frame = SnapshotHandler.FrameHandler::class.java
        return Proxy.newProxyInstance(handler.classLoader, arrayOf(handler)) { _, method, _ ->
            if (method.name != "newFrameHandler") null
            else Proxy.newProxyInstance(frame.classLoader, arrayOf(frame)) { _, action, _ ->
                if (action.name == "handle") inspect()
                null
            }
        } as SnapshotHandler
    }

    private fun fixture() = JSONObject(javaClass.getResource("/fixtures/search_parity.json")!!.readText())

    @Test
    fun resetAndFindDispatchTheOriginalScreenActions() {
        val api = FixtureApi(fixture())
        var route by mutableStateOf("/search?q=initial&kind=events&category=politics&price_max=0.2&sort=volume&offset=50")
        interact(
            { SearchScreen(api, {}, { route = it }, route) },
            { it.click("Сбросить фильтры") },
            {
                if (api.searchQueries().none { query -> query["q"] == "initial" && query["offset"] == "0" }) false
                else it.write("Поиск", "  новый рынок  ")
            },
            { it.click("Найти") },
            {
                if (api.searchQueries().none { query -> query["q"] == "новый рынок" } || !it.visible("Сбросить фильтры")) false
                else it.click("Найти", twice = true)
            },
            { api.searchQueries().count { query -> query["q"] == "новый рынок" } == 2 },
        )
        val searches = api.searchQueries()
        assertEquals("50", searches[0]["offset"])
        assertEquals("politics", searches[0]["category"])
        assertEquals(mapOf("q" to "initial", "kind" to "events", "offset" to "0"), searches[1])
        assertEquals(mapOf("q" to "новый рынок", "kind" to "events", "offset" to "0", "record" to "1"), searches[2])
        assertEquals(mapOf("q" to "новый рынок", "kind" to "events", "offset" to "0"), searches[3])
        assertEquals(4, searches.size)
    }

    @Test
    fun savedRowActionsUseNumericFlagsAndExcludeOverlappingWrites() {
        val api = FixtureApi(fixture())
        val finishNotify = CompletableDeferred<Unit>()
        val finishDelete = CompletableDeferred<Unit>()
        api.holdNotify = finishNotify
        api.holdDelete = finishDelete
        interact(
            { SearchScreen(api, {}, {}, "/search") },
            {
                val toggle = it.action("Оповещения вкл.") ?: return@interact false
                val delete = it.action("Удалить") ?: return@interact false
                assertTrue(toggle())
                assertTrue(toggle())
                assertTrue(delete())
                true
            },
            {
                if (api.postsFor("/api/search/saved/update").isEmpty() || !it.disabled("Оповещения вкл.")) false
                else {
                    assertEquals(1, api.posts.size)
                    assertTrue(it.disabled("Удалить"))
                    finishNotify.complete(Unit)
                    true
                }
            },
            { !it.disabled("Удалить") && !it.visible("Оповещения вкл.") && it.click("Удалить", twice = true) },
            {
                if (api.postsFor("/api/search/saved/delete").isEmpty()) false
                else {
                    assertEquals(1, api.postsFor("/api/search/saved/delete").size)
                    assertTrue(it.visible("Мои рынки"))
                    finishDelete.complete(Unit)
                    true
                }
            },
            { !it.visible("Мои рынки") },
        )
        assertEquals(2, api.posts.size)
        assertEquals("12", api.posts[0].second.getString("id"))
        assertFalse(api.posts[0].second.getBoolean("notify"))
        assertEquals("12", api.posts[1].second.getString("id"))
    }

    @Test
    fun saveSheetUsesBothSwitchCallbacksAndPostsOnlyOnce() {
        val api = FixtureApi(fixture())
        val finishSave = CompletableDeferred<Unit>()
        api.holdSave = finishSave
        interact(
            { SearchScreen(api, {}, {}, "/search?q=fixture&kind=events&category=crypto") },
            { it.click("Сохранить поиск") },
            { it.click("Оповещать о новых результатах") && it.click("Показывать в быстром поиске") },
            { it.write("Название", "Мой фильтр") },
            { it.click("Сохранить", twice = true) },
            {
                if (api.postsFor("/api/search/saved").isEmpty() || !it.disabled("Сохранить")) false
                else {
                    assertTrue(it.disabled("Отмена"))
                    finishSave.complete(Unit)
                    true
                }
            },
            { !it.visible("Показывать в быстром поиске") },
        )
        val payload = api.postsFor("/api/search/saved").single()
        assertEquals("Мой фильтр", payload.getString("name"))
        assertEquals("fixture", payload.getString("query"))
        assertEquals("events", payload.getString("kind"))
        assertEquals("crypto", payload.getJSONObject("params").getString("category"))
        assertFalse(payload.getBoolean("notify"))
        assertFalse(payload.getBoolean("pinned"))
    }

    @Test
    fun wideEventYesOpensTheMarketAndRecordsOneVisit() =
        assertEventPreviewAction("Купить Да", "/event/fixture-market")

    @Test
    fun wideEventNoOpensTheSecondOutcomeAndRecordsOneVisit() =
        assertEventPreviewAction("Купить Нет", "/event/fixture-market?outcome=1")

    @Test
    fun wideEventOpenUsesTheSearchResultLink() =
        assertEventPreviewAction("Открыть", "/event/fixture-market")

    private fun assertEventPreviewAction(label: String, target: String) {
        val api = FixtureApi(fixture(), paletteKind = "events")
        val opened = mutableListOf<String>()
        var closed = 0
        interact(
            { SearchPalette(api, "Trump", false, rememberSearchSession(), { closed++ }, { opened += it }, {}, {}) },
            { it.visible("За 24 ч") && it.click(label, twice = true) },
        )
        assertEquals(listOf(target), opened)
        assertEquals(1, closed)
        val visit = api.postsFor("/api/search/visit").single()
        assertEquals("fixture-market", visit.getString("key"))
        assertEquals("event", visit.getString("kind"))
        assertEquals("/event/fixture-market", visit.getString("url"))
    }

    @Test
    fun wideTraderPreviewCopiesAndBenchesWithSitePayloads() {
        val trader = "0x0123456789abcdef"
        val api = FixtureApi(fixture(), paletteKind = "traders")
        val releaseBench = CompletableDeferred<Unit>()
        api.holdBench = releaseBench
        val opened = mutableListOf<String>()
        var closed = 0
        interact(
            { SearchPalette(api, "Alpha", false, rememberSearchSession(), { closed++ }, { opened += it }, {}, {}) },
            { it.visible("Винрейт копии") && it.click("На скамейку", twice = true) },
            {
                if (api.postsFor("/api/autopilot/action").isEmpty()) false
                else {
                    releaseBench.complete(Unit)
                    true
                }
            },
            { !it.disabled("На скамейку") && it.click("Копировать", twice = true) },
        )
        assertEquals(listOf("/copy-trading/new?leader=$trader"), opened)
        assertEquals(1, closed)
        assertTrue(api.postsFor("/api/search/visit").isEmpty())
        val bench = api.postsFor("/api/autopilot/action").single()
        assertEquals("bench", bench.getString("action"))
        assertEquals(trader, bench.getString("wallet"))
    }

    @Test
    fun wideTraderProfileUsesTheSearchResultLinkAndRecordsOneVisit() {
        val trader = "0x0123456789abcdef"
        val profileApi = FixtureApi(fixture(), paletteKind = "traders")
        val profileRoutes = mutableListOf<String>()
        interact(
            { SearchPalette(profileApi, "Alpha", false, rememberSearchSession(), {}, { profileRoutes += it }, {}, {}) },
            { it.click("Профиль", twice = true) },
            { profileApi.postsFor("/api/search/visit").isNotEmpty() },
        )
        assertEquals(listOf("/traders/$trader"), profileRoutes)
        assertEquals(trader, profileApi.postsFor("/api/search/visit").single().getString("key"))
    }

    @Test
    fun wideTagPreviewTogglesTheStarAndOpensTheTag() {
        val api = FixtureApi(fixture(), paletteKind = "tags")
        val finishWatch = CompletableDeferred<Unit>()
        api.holdWatch = finishWatch
        val routes = mutableListOf<String>()
        interact(
            { SearchPalette(api, "# политика", false, rememberSearchSession(), {}, { routes += it }, {}, {}) },
            { it.click("В избранное", twice = true) },
            {
                if (api.postsFor("/api/watchlist").isEmpty()) false
                else {
                    assertEquals(1, api.postsFor("/api/watchlist").size)
                    assertTrue(it.visible("В избранное"))
                    finishWatch.complete(Unit)
                    true
                }
            },
            { it.visible("Убрать из избранного") && it.click("Открыть") },
            { api.postsFor("/api/search/visit").isNotEmpty() },
        )
        val star = api.postsFor("/api/watchlist").single()
        assertEquals("tag", star.getString("kind"))
        assertEquals("politics", star.getString("key"))
        assertTrue(star.getBoolean("on"))
        assertEquals(listOf("/tags/politics"), routes)
        assertEquals("Тег", api.postsFor("/api/search/visit").single().getString("subtitle"))
    }

    @Test
    fun wideGuestBenchPromptsLoginWithoutAWrite() {
        val api = FixtureApi(fixture(), paletteKind = "traders")
        var logins = 0
        interact(
            { SearchPalette(api, "Alpha", true, rememberSearchSession(), {}, {}, { logins++ }, {}) },
            { it.click("На скамейку") },
        )
        assertEquals(1, logins)
        assertTrue(api.posts.isEmpty())
    }

    private fun interact(content: @Composable () -> Unit, vararg steps: (SearchNodes) -> Boolean) {
        val clock = BroadcastFrameClock()
        val runtime = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(runtime.coroutineContext)
        // Layoutlib reuses its Android dispatcher across tests. Run interaction frames with this view's own clock.
        runtime.launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        var root: ViewRootForTest? = null
        val view = ComposeView(paparazzi.context).apply {
            setParentCompositionContext(recomposer)
            setContent {
                val local = LocalView.current as ViewRootForTest
                SideEffect { root = local }
                CompositionLocalProvider(LocalStill provides true) { NebulaTheme(content = content) }
            }
        }
        var step = 0
        var frame = 0L
        var last = SearchNodes(emptyList())
        inspectFrame = {
            Snapshot.sendApplyNotifications()
            clock.sendFrame(++frame * 50_000_000L)
            root?.let { owner ->
                last = SearchNodes(owner.semanticsOwner.rootSemanticsNode.testTree().toList())
                if (step < steps.size && steps[step](last)) step++
            }
        }
        try {
            paparazzi.gif(view, start = 0L, end = 1500L, fps = 20)
            assertEquals("Stopped at action ${step + 1}. Visible labels: ${last.labels()}", steps.size, step)
        } finally {
            inspectFrame = {}
            view.disposeComposition()
            recomposer.cancel()
            runtime.cancel()
        }
    }

    private fun SemanticsNode.testTree(): Sequence<SemanticsNode> = sequence {
        yield(this@testTree)
        for (child in children) yieldAll(child.testTree())
    }

    private class SearchNodes(private val nodes: List<SemanticsNode>) {
        private fun SemanticsNode.labels(): List<String> =
            config.getOrNull(SemanticsProperties.Text).orEmpty().map(AnnotatedString::text) +
                config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

        private fun node(label: String, predicate: (SemanticsNode) -> Boolean = { true }): SemanticsNode? =
            nodes.firstOrNull { label in it.labels() && predicate(it) }

        fun labels() = nodes.flatMap { it.labels() }
        fun visible(label: String) = node(label) != null
        fun disabled(label: String) = node(label) { it.config.contains(SemanticsProperties.Disabled) } != null
        fun action(label: String): (() -> Boolean)? =
            node(label) { !it.config.contains(SemanticsProperties.Disabled) && it.config.contains(SemanticsActions.OnClick) }
                ?.config?.getOrNull(SemanticsActions.OnClick)?.action

        fun click(label: String, twice: Boolean = false): Boolean {
            val click = action(label) ?: return false
            val used = click()
            if (twice) click()
            return used
        }

        fun write(label: String, value: String): Boolean = node(label) { it.config.contains(SemanticsActions.SetText) }
            ?.config?.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(value)) == true
    }

    private inner class FixtureApi(private val data: JSONObject, private val paletteKind: String = "events") : Api(paparazzi.context) {
        private val home = data.getJSONObject("home")
        private val routes = mutableListOf<String>()
        private val stars = JSONArray()
        val posts = mutableListOf<Pair<String, JSONObject>>()
        var holdSave: CompletableDeferred<Unit>? = null
        var holdNotify: CompletableDeferred<Unit>? = null
        var holdDelete: CompletableDeferred<Unit>? = null
        var holdBench: CompletableDeferred<Unit>? = null
        var holdWatch: CompletableDeferred<Unit>? = null

        init {
            home.getJSONArray("saved").getJSONObject(0).put("notify", 1)
            home.getJSONArray("saved").getJSONObject(1).put("notify", 0)
        }

        fun searchQueries() = routes.filter { it.startsWith("/api/search/full?") }.map(::siteQuery)
        fun postsFor(path: String) = posts.filter { it.first == path }.map { it.second }

        override suspend fun get(path: String): Any {
            routes += path
            val result = data.getJSONObject("result")
            return when (path.substringBefore('?')) {
                "/api/search/home" -> JSONObject(home.toString())
                "/api/watchlist" -> JSONArray(stars.toString())
                "/api/search" -> JSONObject(result.toString()).apply {
                    getJSONObject("parsed").put("kind", paletteKind)
                    put("groups", JSONObject().put(paletteKind, getJSONObject("groups").getJSONObject(paletteKind)))
                }
                "/api/search/full" -> {
                    val kind = siteQuery(path)["kind"] ?: "events"
                    JSONObject(result.toString()).put("kind", kind).put("rows", result.getJSONObject("groups")
                        .getJSONObject(kind).getJSONArray("rows"))
                }
                else -> error("Unexpected fixture query: $path")
            }
        }

        override suspend fun post(path: String, body: JSONObject): Any {
            posts += path to JSONObject(body.toString())
            when (path) {
                "/api/search/saved" -> holdSave?.await()
                "/api/search/saved/update" -> {
                    holdNotify?.await()
                    home.getJSONArray("saved").list().first { it.optString("id") == body.getString("id") }
                        .put("notify", if (body.getBoolean("notify")) 1 else 0)
                }
                "/api/search/saved/delete" -> {
                    holdDelete?.await()
                    home.put("saved", JSONArray(
                        home.getJSONArray("saved").list().filter { it.optString("id") != body.getString("id") }
                    ))
                }
                "/api/autopilot/action" -> holdBench?.await()
                "/api/watchlist" -> {
                    holdWatch?.await()
                    stars.put(body)
                    return JSONObject().put("on", body.getBoolean("on"))
                }
                "/api/search/visit" -> Unit
                else -> error("Unexpected fixture write: $path")
            }
            return JSONObject().put("ok", true)
        }
    }
}
