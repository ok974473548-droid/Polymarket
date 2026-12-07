package com.kontur.market

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class UiLabSurfaceTest {
    private val ui = BrowseSearchTestDriver(virtualDelay = true)

    @get:Rule
    val paparazzi = ui.paparazzi

    @Test
    fun tabletTourAdvancesOnlyAfterUserActionsAndPersistsCompletion() {
        tablet()
        val context = UiLabPreferencesContext(paparazzi.context)
        val prefs = context.getSharedPreferences("kontur", Context.MODE_PRIVATE)
        val key = "tour:autopilot"
        var mounted by mutableStateOf(true)
        val scroll = mutableListOf<String>()
        ui.interact({
            CompositionLocalProvider(LocalContext provides context) {
                if (mounted) SiteTourHost(SiteTour.Autopilot, ready = true, enabled = true) {
                    val tour = LocalSiteTour.current
                    SideEffect { tour?.scrollTo = { scroll += it } }
                    TourTargets(SiteTour.Autopilot)
                } else Text("Тур закрыт")
            }
        },
            {
                if (!it.visible("Шаг 1 из 3")) false else {
                    assertTrue(scroll.isEmpty())
                    it.click("Дальше")
                }
            },
            { it.visible("Шаг 2 из 3") && it.click("Дальше") },
            { it.visible("Шаг 3 из 3") && it.click("Понятно") },
            {
                if (!prefs.getBoolean(key, false) || it.visible("Шаг 3 из 3")) false else {
                    mounted = false
                    true
                }
            },
            { if (it.visible("Тур закрыт")) { mounted = true; true } else false },
            { it.visible("bridge") && !it.visible("Шаг 1 из 3") },
        )
        assertEquals(listOf("tabs", "switch"), scroll)
        assertTrue(prefs.getBoolean(key, false))
    }

    @Test
    fun skipPersistsOnRestartAndAppliesOnlyToItsOwnTabletTour() {
        tablet()
        val context = UiLabPreferencesContext(paparazzi.context)
        val prefs = context.getSharedPreferences("kontur", Context.MODE_PRIVATE)
        val keys = listOf("tour:traders", "tour:autopilot")
        var mounted by mutableStateOf(true)
        var tour by mutableStateOf(SiteTour.Traders)
        ui.interact({
            CompositionLocalProvider(LocalContext provides context) {
                if (mounted) SiteTourHost(tour, ready = true, enabled = true) { TourTargets(tour) }
                else Text("Тур закрыт")
            }
        },
            { it.visible("Шаг 1 из 2") && it.click("Пропустить") },
            {
                if (!prefs.getBoolean(keys[0], false) || it.visible("Шаг 1 из 2")) false else {
                    assertFalse(prefs.getBoolean(keys[1], false))
                    mounted = false
                    true
                }
            },
            { if (it.visible("Тур закрыт")) { mounted = true; true } else false },
            { if (it.visible("pulse") && !it.visible("Шаг 1 из 2")) { tour = SiteTour.Autopilot; true } else false },
            { it.visible("Шаг 1 из 3") },
        )
    }

    @Test
    fun ticketComboboxFocusesTextFiltersAndQuotesTheSelectedContract() {
        val api = FixtureApi()
        val contracts = (1..9).map { index ->
            JSONObject().put("condition", "condition-$index").put("accepting", true)
                .put("label", if (index == 9) "Кириллица финал" else "Контракт $index")
                .put("outcomes", JSONArray(listOf(
                    JSONObject().put("name", "Yes").put("price", .4).put("token", "token-$index-yes"),
                    JSONObject().put("name", "No").put("price", .6).put("token", "token-$index-no"),
                )))
        }
        val event = JSONObject().put("slug", "fixture-market").put("title", "Рынок билета").put("contracts", JSONArray(contracts))
        ui.interact(
            { TicketSheet(api, TicketFor(event, contracts.first(), 0), {}, {}) },
            { it.click("Исход, Контракт 1", Role.DropdownList) },
            { it.focused("Поиск в списке") && it.write("Поиск в списке", "нет совпадений") },
            { it.visible("Ничего не нашлось") && it.write("Поиск в списке", "КИРИЛЛИЦА") },
            { !it.visible("Контракт 2") && it.click("Кириллица финал", Role.RadioButton) },
            { it.visible("Исход, Кириллица финал") && !it.visible("Поиск в списке") && api.posts.any {
                it.first == "/api/quote" && it.second.optString("token") == "token-9-yes"
            } },
        )
        val quote = api.posts.last().second
        assertEquals("condition-9", quote.getString("condition"))
        assertEquals("token-9-yes", quote.getString("token"))
        assertTrue(api.posts.all { it.first == "/api/quote" })
    }

    @Test
    fun savedDensityCompactsActualSearchTradeRowsAndHeaders() {
        val context = UiLabPreferencesContext(paparazzi.context)
        val prefs = context.getSharedPreferences("kontur", Context.MODE_PRIVATE)
        val old = SettingsDensity.enabled
        SettingsDensity.update(context, false)
        fun trade(title: String) = JSONObject().put("title", title).put("event_slug", title).put("side", "BUY")
        var comfy = 0f
        var dense = 0f
        try {
            ui.interact(
                {
                    CompositionLocalProvider(LocalContext provides context) {
                        SearchTradeTable(listOf(trade("Первый рынок"), trade("Второй рынок")), {})
                    }
                },
                {
                    val first = it.bounds("Первый рынок") ?: return@interact false
                    val second = it.bounds("Второй рынок") ?: return@interact false
                    comfy = second.center.y - first.center.y
                    SettingsDensity.update(context, true)
                    true
                },
                {
                    val first = it.bounds("Первый рынок") ?: return@interact false
                    val second = it.bounds("Второй рынок") ?: return@interact false
                    dense = second.center.y - first.center.y
                    dense in 1f..<comfy
                },
            )
            assertEquals(8f, comfy - dense, 1f)
            assertTrue(prefs.getBoolean("denseLists", false))
            SettingsDensity.load(UiLabPreferencesContext(paparazzi.context))
            assertFalse(SettingsDensity.enabled)
            SettingsDensity.load(context)
            assertTrue(SettingsDensity.enabled)
        } finally {
            SettingsDensity.update(context, old)
        }
    }

    @Test
    fun headerPinMouseHoverShowsFullTooltipAndLeavingClosesIt() {
        val api = FixtureApi()
        val tooltip = NbTooltipState()
        val title = "Решение по ставке в июне"
        val label = title.take(22)
        val routes = mutableListOf<String>()
        ui.interact(
            {
                val pins = remember { SitePinCache() }
                CompositionLocalProvider(LocalSitePinCache provides pins) {
                    NbTooltipHost(tooltip, Modifier.fillMaxSize()) { SiteHotStrip(api) { routes += it } }
                }
            },
            { it.visible("51¢") && !it.visible(title) && it.hover(label) },
            { tooltip.owner == "hot-pin:rates-june" && it.visible(title) && it.leavePointer() },
            { tooltip.owner == null && !it.visible(title) && it.click(label) },
        )
        assertEquals(listOf("/event/rates-june"), routes)
        assertEquals(1, api.gets.count { it == "/api/event?slug=rates-june" })
    }

    @Test
    fun bellDisclosureRevealsFifthCopyAndCollapsesInsideTheSamePanel() {
        val api = FixtureApi()
        var read = 0
        val routes = mutableListOf<String>()
        ui.interact(
            { NotificationsScreen(api, {}, { routes += it }) { read++ } },
            { !it.visible("Копия 4") && it.click("Ещё 2 · копии") },
            {
                val collapse = it.bounds("Свернуть") ?: return@interact false
                val fifth = it.bounds("Копия 5") ?: return@interact false
                assertTrue(collapse.top > fifth.top)
                it.click("Свернуть")
            },
            { !it.visible("Копия 5") && it.visible("Копия 1") && it.visible("Ещё 2 · копии") },
        )
        assertEquals(1, read)
        assertTrue(routes.isEmpty())
        assertEquals(listOf("/api/notifications/read"), api.posts.map { it.first })
        assertEquals(0, api.posts.single().second.length())
    }

    @androidx.compose.runtime.Composable
    private fun TourTargets(tour: SiteTour) {
        Column {
            for ((id, _) in tour.steps) {
                Box(Modifier.fillMaxWidth().height(110.dp).siteTourAnchor(id)) { Text(id) }
            }
        }
    }

    private fun tablet() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 824, screenHeight = 900,
            density = Density.MEDIUM, orientation = ScreenOrientation.PORTRAIT))
    }

    private inner class FixtureApi : Api(paparazzi.context) {
        val gets = mutableListOf<String>()
        val posts = mutableListOf<Pair<String, JSONObject>>()

        override suspend fun get(path: String): Any {
            gets += path
            return when (path.substringBefore('?')) {
                "/api/hot" -> JSONArray()
                "/api/watchlist" -> JSONArray().put(JSONObject().put("kind", "event").put("key", "rates-june")
                    .put("label", "Решение по ставке в июне"))
                "/api/event" -> JSONObject().put("contracts", JSONArray().put(JSONObject().put("outcomes",
                    JSONArray().put(JSONObject().put("price", .505)))))
                "/api/notifications" -> JSONObject().put("unread", 5).put("rows", JSONArray((1..5).map { index ->
                    JSONObject().put("id", index).put("title", "Копия $index").put("body", "Открыта позиция")
                }))
                else -> error("Unexpected fixture GET: $path")
            }
        }

        override suspend fun post(path: String, body: JSONObject): Any {
            posts += path to JSONObject(body.toString())
            return when (path) {
                "/api/quote" -> JSONObject().put("balance", 100).put("shares", 2).put("min_size", 1)
                "/api/notifications/read" -> JSONObject().put("ok", true)
                else -> error("Unexpected fixture POST: $path")
            }
        }
    }
}

private class UiLabPreferencesContext(base: Context) : ContextWrapper(base) {
    private val files = mutableMapOf<String, SharedPreferences>()

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        files.getOrPut(name) { UiLabMemoryPreferences() }
}

private class UiLabMemoryPreferences : SharedPreferences {
    private val values = mutableMapOf<String, Any>()

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()
    override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
        (values[key] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
    override fun contains(key: String): Boolean = key in values
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val changes = mutableMapOf<String, Any?>()
        private var clear = false

        private fun set(key: String, value: Any?): SharedPreferences.Editor = apply { changes[key] = value }
        override fun putString(key: String, value: String?) = set(key, value)
        override fun putStringSet(key: String, values: MutableSet<String>?) = set(key, values?.toSet())
        override fun putInt(key: String, value: Int) = set(key, value)
        override fun putLong(key: String, value: Long) = set(key, value)
        override fun putFloat(key: String, value: Float) = set(key, value)
        override fun putBoolean(key: String, value: Boolean) = set(key, value)
        override fun remove(key: String) = set(key, null)
        override fun clear(): SharedPreferences.Editor = apply { clear = true }
        override fun commit(): Boolean {
            if (clear) values.clear()
            for ((key, value) in changes) {
                if (value == null) values.remove(key) else values[key] = value
            }
            changes.clear()
            clear = false
            return true
        }
        override fun apply() { commit() }
    }
}
