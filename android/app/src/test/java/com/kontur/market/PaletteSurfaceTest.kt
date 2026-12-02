package com.kontur.market

import android.view.KeyEvent
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import app.cash.paparazzi.DeviceConfig
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PaletteSurfaceTest {
    private val ui = BrowseSearchTestDriver()

    @get:Rule
    val paparazzi = ui.paparazzi

    @Test
    fun backClosesThePaletteBeforeUnderlyingNavigationEvenWithARevealedRow() {
        phone()
        val api = FixtureApi()
        var showing by mutableStateOf(true)
        var closed = 0
        var underlyingBack = 0
        val dispatcher = object : OnBackPressedDispatcherOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val onBackPressedDispatcher = OnBackPressedDispatcher(Runnable { underlyingBack++ })
        }
        ui.interact({
            CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides dispatcher) {
                Box {
                    Text("Исходный экран")
                    if (showing) SearchPalette(api, "", false, rememberSearchSession(),
                        { closed++; showing = false }, { error("The palette must not navigate on Back") }, {}, {})
                }
            }
        },
            { it.visible("Недавние запросы") && it.drag("трамп", xDelta = -90f) },
            {
                if (!it.visible("Удалить")) false else {
                    dispatcher.onBackPressedDispatcher.onBackPressed()
                    true
                }
            },
            {
                if (it.visible("Отмена")) false else {
                    assertTrue(it.visible("Исходный экран"))
                    assertEquals(1, closed)
                    assertEquals(0, underlyingBack)
                    dispatcher.onBackPressedDispatcher.onBackPressed()
                    true
                }
            },
        )
        assertEquals(1, underlyingBack)
        assertTrue(api.posts.isEmpty())
    }

    @Test
    fun shortPhoneDragKeepsThePaletteAndLongPullFromTheTopOfTheListClosesIt() {
        phone()
        val api = FixtureApi()
        var showing by mutableStateOf(true)
        var closed = 0
        ui.interact(
            { if (showing) SearchPalette(api, "", false, rememberSearchSession(), { closed++; showing = false }, {}, {}, {}) },
            { it.visible("Недавние запросы") && it.drag("Поиск", yDelta = 60f) },
            {
                assertEquals(0, closed)
                it.visible("Отмена") && it.drag("Недавние запросы", yDelta = 224f)
            },
            { !it.visible("Отмена") && closed == 1 },
        )
        assertTrue(api.posts.isEmpty())
    }

    @Test
    fun leftSwipesForgetOnlyTheTwoHistoryRowsWithTheirDistinctKeys() {
        phone()
        val api = FixtureApi()
        val open = mutableListOf<String>()
        var closed = 0
        ui.interact(
            { SearchPalette(api, "", false, rememberSearchSession(), { closed++ }, { open += it }, {}, {}) },
            { it.swipe("трамп", rightward = false) },
            { !it.visible("трамп") && it.visible("Недавние запросы") && it.visible("Открытый рынок") && api.posts.size == 1 },
            { it.swipe("Открытый рынок", rightward = false) },
            { !it.visible("Открытый рынок") && it.visible("Сохранённые поиски") && api.posts.size == 2 },
        )
        assertEquals(0, closed)
        assertTrue(open.isEmpty())
        assertEquals(listOf("/api/search/recent/forget", "/api/search/recent/forget"), api.posts.map { it.first })
        assertEquals(listOf("query" to "трамп", "open" to "event:fixture:market"), api.posts.map { (_, body) ->
            body.getString("kind") to body.getString("value")
        })
    }

    @Test
    fun widePaletteRetainsItsLayerOnPullAndShowsTheSelectedResultTags() {
        val api = FixtureApi()
        var closed = 0
        ui.interact(
            { SearchPalette(api, "fixture", false, rememberSearchSession(), { closed++ }, {}, {}, {}) },
            {
                it.visible("Тема один") && it.visible("Тема два") && it.visible("Тема три") && it.visible("Тема четыре") &&
                    !it.visible("Тема пять") && it.drag("Trump wins", yDelta = 220f)
            },
            {
                assertEquals(0, closed)
                it.visible("Купить Да") && it.key(KeyEvent.KEYCODE_DPAD_DOWN, 0)
            },
            {
                it.visible("Кит") && it.visible("Активный") && it.visible("Направленный") &&
                    it.visible("Винрейт копии") && !it.visible("Тема один")
            },
        )
        assertEquals(0, closed)
        assertTrue(api.posts.isEmpty())
    }

    private fun phone() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 400, screenHeight = 850,
            density = Density.MEDIUM, orientation = ScreenOrientation.PORTRAIT))
    }

    private inner class FixtureApi : Api(paparazzi.context) {
        private val sample = JSONObject(javaClass.getResource("/fixtures/search_parity.json")!!.readText())
        val posts = mutableListOf<Pair<String, JSONObject>>()
        private val home = sample.getJSONObject("home").apply {
            getJSONArray("opened").getJSONObject(0).put("title", "Открытый рынок")
        }

        override suspend fun get(path: String): Any = when (path.substringBefore('?')) {
            "/api/search/home" -> JSONObject(home.toString())
            "/api/watchlist" -> JSONArray()
            "/api/search" -> sample.getJSONObject("result").apply {
                getJSONObject("parsed").put("kind", "events")
                val groups = getJSONObject("groups")
                val events = groups.getJSONObject("events")
                events.getJSONArray("rows").getJSONObject(0).getJSONObject("data").put("tag_labels",
                    JSONArray(listOf("Тема один", "Тема два", "Тема три", "Тема четыре", "Тема пять")))
                val traders = groups.getJSONObject("traders")
                traders.getJSONArray("rows").getJSONObject(0).getJSONObject("data").put("behaviour", "directional")
                    .put("tags", JSONArray(listOf("whale", "active")))
                put("groups", JSONObject().put("events", events).put("traders", traders))
            }
            else -> error("Unexpected fixture request: $path")
        }

        override suspend fun post(path: String, body: JSONObject): Any {
            check(path == "/api/search/recent/forget") { "Unexpected fixture write: $path" }
            posts += path to JSONObject(body.toString())
            val value = body.getString("value")
            when (body.getString("kind")) {
                "query" -> home.put("recent", JSONArray(home.getJSONArray("recent").searchStrings().filterNot { it == value }))
                "open" -> home.put("opened", JSONArray(home.getJSONArray("opened").list().filterNot { it.getString("key") == value }))
                else -> error("Unexpected history kind")
            }
            return JSONObject().put("ok", true)
        }
    }
}
