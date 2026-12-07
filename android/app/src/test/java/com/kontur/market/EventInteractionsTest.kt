package com.kontur.market

import android.net.Uri
import android.view.MotionEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class EventInteractionsTest {
    private val driver = SurfaceInteractionDriver()
    @get:Rule val paparazzi = driver.paparazzi

    private fun fixture(name: String) = JSONObject(javaClass.getResource("/fixtures/$name.json")!!.readText())
    private fun event() = fixture("event")

    @Test fun ticketRepeatRunsEveryStageAndStopsWhenCancelled() {
        val time = EventTestTime()
        val scope = CoroutineScope(time)
        val ticks = mutableListOf<Pair<Long, RepeatStage>>()
        var amount = "0"
        val job = scope.launch {
            repeatWhilePressed { stage ->
                ticks += time.now to stage
                amount = ticketAmountStep(amount, stage.multiplier)
            }
        }
        time.advanceTo(379)
        assertTrue(ticks.isEmpty())
        time.advanceTo(380)
        assertEquals("1", amount)
        time.advanceTo(1570)
        assertEquals("8", amount)
        time.advanceTo(1740)
        assertEquals("13", amount)
        time.advanceTo(2950)
        assertEquals("68", amount)
        time.advanceTo(3060)
        assertEquals("93", amount)
        assertEquals(listOf(5, 10, 15, 20), ticks.mapIndexedNotNull { i, pair -> (i + 1).takeIf { pair.second.haptic } })
        job.cancel()
        time.advanceTo(4000)
        assertEquals(21, ticks.size)
        assertEquals("0", ticketAmountStep("3,12", -5))
        assertEquals("9.23", ticketAmountStep("8,225", 1))
        assertEquals("0.01", ticketPriceStep("", .01, 1))
        assertEquals("0.999", ticketPriceStep(".999", .001, 1))
        scope.cancel()
    }

    @Test fun theLiveTicketCountsBothFastClicksBeforeRecomposition() {
        val event = event()
        val ticket = eventTicket(event, null, 0)!!
        val api = EventFixtureApi(event)
        interact(
            { TicketSheet(api, ticket, {}, {}, layout = { form, _ -> form(false) }) },
            { nodes -> nodes.click("Больше на $1 (удерживайте — быстрее)", times = 2) },
            { nodes -> if (nodes.edited("2")) nodes.click("Меньше на $1 (удерживайте — быстрее)", times = 3) else false },
            { nodes -> nodes.edited("0") },
        )
    }

    @Test fun theEventHeaderDockAndUndoShareTheWatchlistState() {
        val event = event()
        val api = EventFixtureApi(event)
        interact(
            { EventScreen(api, marketRoute(event.getString("slug")), {}, {}) },
            { nodes -> nodes.click("В избранное") },
            { nodes ->
                if (nodes.countActions("Убрать из избранного") < 2) false
                else nodes.click("Убрать из избранного", bottom = true, times = 2)
            },
            { nodes -> nodes.click("Вернуть") },
            { nodes -> nodes.countActions("Убрать из избранного") == 2 && !nodes.visible("Вернуть") },
        )
        assertEquals(listOf(true, false, true), api.watchWrites.map { it.getBoolean("on") })
        assertTrue(api.watchWrites.all { it.getString("kind") == "event" && it.getString("key") == event.getString("slug") })
    }

    @Test fun thePeriodScrubberCommitsAtReleaseOrActiveCancellation() {
        val event = event()
        val api = EventFixtureApi(event)
        val route = marketRoute(event.getString("slug")) + "?w=1h"
        val lines = event.getJSONObject("view").getJSONArray("lines").length()
        interact(
            { EventScreen(api, route, {}, {}) },
            { nodes ->
                // the periods sit under the chart on its dark tile (Lab 11 «15а») — bring them into view first
                if (api.priceWindows.size < lines || !nodes.selected("1Ч")) return@interact false
                nodes.swipe(Offset(200f, 700f), Offset(200f, 300f))
                true
            },
            { nodes ->
                if (api.priceWindows.size < lines || !nodes.selected("1Ч")) return@interact false
                assertNull(nodes.bounds("Диапазон"))
                val first = nodes.bounds("1Ч") ?: return@interact false
                nodes.swipe(first.center, first.center, cancel = true, requireDown = true)
                true
            },
            { nodes ->
                assertEquals(List(lines) { "1h" }, api.priceWindows)
                assertTrue(nodes.selected("1Ч"))
                val first = nodes.bounds("1Ч") ?: return@interact false
                val middle = nodes.bounds("6Ч") ?: return@interact false
                nodes.swipe(first.center, middle.center, requireDown = true)
                true
            },
            { nodes ->
                if (!nodes.selected("6Ч") || api.priceWindows.size < lines * 2) return@interact false
                val middle = nodes.bounds("6Ч") ?: return@interact false
                val last = nodes.bounds("ВСЕ") ?: return@interact false
                nodes.swipe(middle.center, last.center, cancel = true, requireDown = true)
                true
            },
            { nodes -> nodes.selected("ВСЕ") && api.priceWindows.size >= lines * 3 },
        )
        assertEquals(listOf("1h", "6h", "max").flatMap { window -> List(lines) { window } }, api.priceWindows)
    }

    @Test fun touchingTheTabStripDoesNotStartASwipeOfThePane() {
        val e = event()
        var tab by mutableStateOf("chart")
        val chosen = mutableListOf<String>()
        interact(
            {
                EventBody(e, null, {}, null, "max", {}, { _, _, _ -> }, tab = tab, setTab = {
                    chosen += it
                    tab = it
                })
            },
            { nodes ->
                val strip = nodes.bounds("Сделки") ?: return@interact false
                nodes.swipe(Offset(strip.center.x, strip.center.y), Offset(27f, strip.center.y))
                true
            },
            { nodes ->
                assertTrue(chosen.isEmpty())
                val legend = nodes.bounds("Jon Ossoff 17%") ?: return@interact false
                val viewport = nodes.verticalScroll()?.second ?: return@interact false
                // The legend scrolls horizontally. Swipe in the visible chart area below it.
                assertTrue(legend.bottom < viewport.bottom)
                val y = (legend.bottom + viewport.bottom) / 2
                nodes.swipe(Offset(viewport.right - 32f, y), Offset(viewport.left + 32f, y),
                    requireDown = true)
                true
            },
            { nodes -> nodes.selected("Крупные держатели") },
        )
        assertEquals(listOf("holders"), chosen)
    }

    @Test fun theEventCapsuleSamplesTheChartCursorOnScroll() {
        val event = event()
        val view = event.getJSONObject("view")
        val contract = event.getJSONArray("contracts").getJSONObject(0)
        val line = view.getJSONArray("lines").getJSONObject(0)
        event.put("contracts", JSONArray().put(contract))
        view.put("kind", "single").put("lines", JSONArray().put(line))
        val prices = JSONArray(javaClass.getResource("/fixtures/lines.json")!!.readText())
            .getJSONObject(0).getJSONArray("points")
        val current = eventPercent(line.getDouble("price"))
        val hovered = eventPercent(prices.getJSONArray(0).getDouble(1))
        assertNotEquals(current, hovered)
        val api = EventFixtureApi(event, prices)
        interact(
            { EventScreen(api, marketRoute(event.getString("slug")), {}, {}) },
            { nodes -> nodes.visible("$current вероятность") && nodes.scrollTo(2) },
            { nodes ->
                val plot = nodes.bounds("График вероятности исходов") ?: return@interact false
                if (!nodes.visible(current)) return@interact false
                val nearStart = Offset(plot.left + 1, plot.center.y)
                nodes.hover(MotionEvent.ACTION_HOVER_ENTER, nearStart)
                nodes.hover(MotionEvent.ACTION_HOVER_MOVE, nearStart)
                true
            },
            { nodes ->
                if (!nodes.visible("$hovered вероятность")) return@interact false
                assertTrue(nodes.visible(current))
                assertFalse(nodes.visible(hovered))
                nodes.scrollBy(2f)
            },
            { nodes ->
                if (!nodes.visible(hovered)) return@interact false
                nodes.hover(MotionEvent.ACTION_HOVER_MOVE, Offset(5f, 80f))
                nodes.hover(MotionEvent.ACTION_HOVER_EXIT, Offset(5f, 80f))
                true
            },
            { nodes ->
                if (!nodes.visible("$current вероятность")) return@interact false
                assertTrue(nodes.visible(hovered))
                nodes.scrollBy(2f)
            },
            { nodes -> nodes.visible("$current вероятность") && nodes.visible(current) },
        )
    }

    @Test fun ticketCalibrationHintTogglesFromTheDisplayedQuestionMark() {
        val event = event().put("calibration", JSONObject("""{"bins":[{"lo":0,"hi":1,"won":0.46,"n":12345}]}"""))
        val ticket = eventTicket(event, null, 0)!!
        val explanation = requireNotNull(ticketCalibration(event, .17)).explanation
        assertTrue(explanation.contains("решённым ставкам"))
        interact(
            {
                TicketBody(ticket, ticket.outcome, {}, "buy", {}, "", {}, fixture("quote"), null, false, {},
                    sheetClose = {}, expanded = true, scrollPosition = 400)
            },
            { nodes ->
                val bounds = nodes.bounds("Как считается") ?: return@interact false
                assertFalse(nodes.visible(explanation))
                nodes.swipe(bounds.center, bounds.center, requireDown = true)
                true
            },
            { nodes ->
                if (!nodes.visible(explanation)) {
                    if (nodes.now >= 1950) {
                        assertTrue("After touch the question mark is ${nodes.stateDescription("Как считается")} at ${nodes.bounds("Как считается")}",
                            nodes.visible(explanation))
                    }
                    return@interact false
                }
                val bounds = nodes.bounds("Как считается") ?: return@interact false
                nodes.swipe(bounds.center, bounds.center, requireDown = true)
                true
            },
            { nodes -> !nodes.visible(explanation) && nodes.visible("Ставка") },
        )
    }

    @Test fun ticketBodyScrollsBeforeTheSameDownwardGestureCanCloseIt() {
        val event = event()
        val ticket = eventTicket(event, null, 0)!!
        val api = EventFixtureApi(event)
        var opened by mutableStateOf(true)
        val draggedPositions = mutableListOf<Float?>()
        var settledAt = 0L
        interact(
            { if (opened) TicketSheet(api, ticket, { opened = false }, {}) },
            { nodes -> nodes.verticalScroll() != null && nodes.scrollBy(100f) },
            { nodes ->
                val (offset, bounds) = nodes.verticalScroll() ?: return@interact false
                if (offset < 40 || bounds.height < 200) return@interact false
                val start = Offset(bounds.left + 24f, bounds.top + 24f)
                nodes.swipe(start, start.copy(y = start.y + 255f), requireDown = true)
                settledAt = nodes.now + 650L
                true
            },
            { nodes ->
                assertTrue("A gesture starting in scrolled contents must leave the sheet open", opened)
                val (offset, bounds) = nodes.verticalScroll() ?: return@interact false
                if (offset != 0f || nodes.now < settledAt) return@interact false
                val start = Offset(bounds.left + 24f, bounds.top + 24f)
                nodes.swipe(start, start.copy(y = start.y + 255f), requireDown = true) {
                    draggedPositions += it.bounds("Ставка")?.top
                }
                true
            },
            { nodes ->
                if (nodes.now >= 1950L) assertFalse("Pull from the top stayed open. Header positions: $draggedPositions", opened)
                !opened && !nodes.visible("Ставка")
            },
        )
    }

    @Test fun eventDataTipsExplainThinMarketsAndNewsWithoutTakingOverTheNewsLink() {
        val event = event().put("volume24h", 120)
        val reason = requireNotNull(marketThinReason(event))
        val now = 1796212800L
        val news = fixture("event_parity").getJSONArray("news").list()
        val first = news.first()
        val title = first.getString("title")
        val age = historyAgo(first.getLong("at").toDouble(), now.toDouble())
        val opened = mutableListOf<String>()
        val links = object : UriHandler { override fun openUri(uri: String) { opened += uri } }
        val hints = NbTooltipState()
        interact(
            {
                CompositionLocalProvider(LocalUriHandler provides links) {
                    NbTooltipHost(hints, Modifier.fillMaxSize()) {
                        Column(Modifier.padding(top = 85.dp, start = 14.dp, end = 14.dp)) {
                            EventHeader(event, null, false, {}, {})
                            EventNewsPanel(news, null, now)
                        }
                    }
                }
            },
            { nodes ->
                val target = nodes.bounds("мало сделок") ?: return@interact false
                nodes.hover(MotionEvent.ACTION_HOVER_ENTER, target.center)
                nodes.hover(MotionEvent.ACTION_HOVER_MOVE, target.center)
                true
            },
            { nodes ->
                if (!nodes.visible(reason)) return@interact false
                val target = nodes.bounds("$title, $age") ?: return@interact false
                nodes.hover(MotionEvent.ACTION_HOVER_MOVE, target.center)
                true
            },
            { nodes ->
                if (!nodes.visible("$title · $age")) return@interact false
                assertFalse(nodes.visible(reason))
                val target = nodes.bounds("$title, $age") ?: return@interact false
                nodes.swipe(target.center, target.center, requireDown = true)
                true
            },
            { opened == listOf(first.getString("link")) },
        )
    }

    private fun interact(content: @Composable () -> Unit, vararg steps: (SurfaceInteractionDriver.EventNodes) -> Boolean) =
        driver.interact(content, *steps)

    private inner class EventFixtureApi(private val e: JSONObject, private val prices: JSONArray = JSONArray()) : Api(paparazzi.context) {
        val watchWrites = mutableListOf<JSONObject>()
        val priceWindows = mutableListOf<String>()
        private var starred = false
        override suspend fun get(path: String): Any = when (path.substringBefore('?')) {
            "/api/watchlist" -> JSONArray().also {
                if (starred) it.put(JSONObject().put("kind", "event").put("key", e.getString("slug")))
            }
            "/api/event" -> JSONObject().put("data", e)
            "/api/prices" -> JSONObject().put("data", prices).also {
                priceWindows += requireNotNull(Uri.parse(path).getQueryParameter("window"))
            }
            "/api/news" -> JSONObject().put("data", JSONObject().put("items", JSONArray()))
            else -> JSONObject().put("data", JSONArray())
        }

        override suspend fun post(path: String, body: JSONObject): Any = when (path) {
            "/api/watchlist" -> {
                watchWrites += JSONObject(body.toString())
                delay(75)
                starred = body.getBoolean("on")
                JSONObject().put("on", starred)
            }
            "/api/quote" -> fixture("quote")
            else -> error("Unexpected fixture write: $path")
        }
    }
}
