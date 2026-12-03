package com.kontur.market

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SiteDockParityTest {
    private val ui = SurfaceInteractionDriver()
    @get:Rule val paparazzi = ui.paparazzi
    private val labels = listOf("Главная", "Рынки", "Трейдеры", "Автопилот", "Портфель", "Меню")

    @Test
    fun allSixActionsStayBelowTheScrollingViewport() {
        val actions = mutableListOf<String>()
        var selected by mutableStateOf(Tab.HOME)
        var initial = emptyList<Rect>()
        ui.interact({
            Box(Modifier.fillMaxSize()) {
                SiteDockHost(selected, { selected = it; actions += it.path }, { actions += "menu" }, Modifier.width(320.dp)) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(4.dp)) {
                        items(80) { Text("Строка $it", Modifier.height(56.dp)) }
                    }
                }
            }
        },
            { nodes ->
                val bounds = labels.mapNotNull(nodes::bounds)
                if (bounds.size != 6) false else {
                    initial = bounds
                    assertTrue(bounds.zipWithNext().all { (a, b) -> a.right <= b.left && a.top == b.top })
                    assertTrue(bounds.all { it.width >= 48 && it.height >= 48 })
                    val page = nodes.verticalScroll()!!.second
                    assertEquals(320f, page.width, 1f)
                    assertTrue("Scrollable items must end above the navigation targets", page.bottom <= bounds.first().top)
                    assertEquals(labels.toSet(), nodes.labels().filterNot { it.startsWith("Строка ") }.toSet())
                    nodes.scrollTo(35)
                }
            },
            { nodes ->
                val page = nodes.verticalScroll() ?: return@interact false
                if (page.first == 0f) false else {
                    assertTrue(page.second.bottom <= initial.first().top)
                    assertEquals(initial, labels.map(nodes::bounds))
                    nodes.scrollTo(79)
                }
            },
            { nodes ->
                val last = nodes.bounds("Строка 79")
                if (last == null || last.bottom > initial.first().top) false else {
                    assertEquals(4f, nodes.verticalScroll()!!.second.bottom - last.bottom, 1f)
                    assertEquals(initial, labels.map(nodes::bounds))
                    labels.forEach { assertTrue(nodes.click(it)) }
                    true
                }
            },
            { nodes -> nodes.selected("Портфель") && initial == labels.map(nodes::bounds) },
        )
        assertEquals(listOf("/", "/markets", "/traders", "/autopilot", "/portfolio", "menu"), actions)
    }

    @Test fun guestDockKeepsHeaderSearch() = checkShell(guest = true)
    @Test fun signedInDockKeepsHeaderSearch() = checkShell(guest = false)

    private fun checkShell(guest: Boolean) {
        val api = object : Api(paparazzi.context) {
            override suspend fun get(path: String): Any = when (path.substringBefore('?')) {
                "/api/hot", "/api/search/recent" -> JSONArray()
                else -> JSONObject()
            }
        }
        val state = AppState().apply { if (!guest) user = "demo" }
        val back = object : OnBackPressedDispatcherOwner {
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        }
        val header = if (guest) "Поиск рынков и трейдеров" else "Умный поиск: рынки, трейдеры, теги"
        ui.interact({
            CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides back) {
                Box(Modifier.fillMaxSize()) {
                    if (guest) GuestRoutes(api, state, {}, {})
                    else SignedInRoutes(api, state, remember { SiteSessionCommands(api) }, {}) {}
                }
            }
        },
            { nodes ->
                if (labels.any { !nodes.visible(it) } || nodes.bounds(header) == null) false else {
                    assertTrue(nodes.bounds(header)!!.bottom < nodes.bounds("Меню")!!.top)
                    nodes.click(header)
                }
            },
            { nodes -> nodes.visible("Отмена") && nodes.edited("") },
        )
    }

    @Test
    fun detailRoutesSelectTheCorrespondingDockItemAndUtilityRoutesHaveNone() {
        assertEquals(Tab.MARKETS, siteDockSection("/event/fixture?outcome=1"))
        assertEquals(Tab.MARKETS, siteDockSection("/tags/politics?sort=new"))
        assertEquals(Tab.TRADERS, siteDockSection("/traders/0x123?tab=trades"))
        assertEquals(Tab.AUTOPILOT, siteDockSection("/autopilot?tab=team"))
        assertEquals(Tab.HOME, siteDockSection("/?show=traders"))
        assertNull(siteDockSection("/tags"))
        assertNull(siteDockSection("/search?q=tag"))
        assertNull(siteDockSection("/watchlist"))
    }
}
