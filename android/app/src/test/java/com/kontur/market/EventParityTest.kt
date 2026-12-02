package com.kontur.market

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class EventParityTest {
    @get:Rule
    val paparazzi =
        Paparazzi(
            deviceConfig =
                DeviceConfig.PIXEL_6.copy(
                    screenWidth = 824,
                    screenHeight = 1678,
                    density = Density.XHIGH,
                ),
            theme = "android:Theme.Material.NoActionBar",
            maxPercentDifference = .1,
        )

    private fun fixture(name: String) =
        requireNotNull(javaClass.getResource("/fixtures/$name.json")).readText()

    private val event by lazy { JSONObject(fixture("event")) }
    private val extra by lazy { JSONObject(fixture("event_parity")) }
    private val contracts by lazy { event.getJSONArray("contracts").list() }
    private val lines by lazy {
        val data = JSONArray(fixture("lines")).list().associateBy { it.getString("name") }
        event
            .getJSONObject("view")
            .getJSONArray("lines")
            .list()
            .map {
                Line(
                    it.getString("name"),
                    Color(android.graphics.Color.parseColor(it.getString("color"))),
                    points(data[it.getString("name")]?.optJSONArray("points")),
                )
            }
            .take(4)
    }

    @Composable
    private fun Bet(t: TicketFor, mode: String, sheet: Boolean = true) {
        val limit = mode == "limit"
        val sell = mode in setOf("sell", "book")
        val guest = mode == "guest"
        TicketBody(
            t,
            t.outcome,
            {},
            if (sell) "sell" else "buy",
            {},
            if (mode in setOf("buy", "preview", "alert")) "25" else "",
            {},
            if (guest) null else JSONObject(fixture(if (limit) "quote_limit" else "quote")),
            null,
            false,
            {},
            type = if (limit) "limit" else "market",
            priceText = "0.17",
            book = JSONObject(fixture("book")),
            bookOpen = mode == "book",
            guest = guest,
            sheetClose = if (sheet) ({}) else null,
            scrollPosition =
                when (mode) {
                    "preview" -> 620
                    "book" -> 680
                    else -> 0
                },
        )
    }

    private fun screen(
        state: String,
        tab: String = "chart",
        index: Int = 0,
        sheet: String? = null,
    ) =
        paparazzi.snapshot {
            val event =
                when (state) {
                    "round" -> JSONObject(fixture("round_event"))
                    "single",
                    "match",
                    "asset",
                    "closed" ->
                        JSONObject(this.event.toString()).apply {
                            if (state == "closed") {
                                put("closed", true)
                                getJSONArray("contracts").list().forEach {
                                    it.put("closed", true).put("accepting", false)
                                }
                            } else {
                                getJSONObject("view").put("kind", state)
                                if (state == "single") {
                                    put("contracts", JSONArray().put(contracts.first()))
                                    getJSONObject("view").apply {
                                        put("lines", JSONArray().put(getJSONArray("lines").get(0)))
                                    }
                                }
                            }
                        }
                    else -> this.event
                }
            val dataLines =
                when (state) {
                    "single" -> lines.take(1)
                    "compare" ->
                        lines +
                            Line(
                                "Прошлый период",
                                Nb.muted,
                                lines.first().points.map { (t, v) -> t + 604800L to v },
                                previous = true,
                            )
                    else -> lines
                }
            val linked = state in setOf("linked", "holders")
            val query =
                when {
                    linked ->
                        "?contract=" +
                            extra.getString("condition") +
                            if (state == "holders") "&side=1" else "&outcome=1"
                    state == "tags" -> "?alltags=1"
                    else -> ""
                }
            val uri = Uri.parse("/event/" + event.getString("slug") + query)
            CompositionLocalProvider(LocalStill provides true) {
                NebulaTheme {
                    Box(Modifier.fillMaxSize().background(Nb.bg)) {
                        SiteDockHost(Tab.MARKETS, {}, {}) {
                            Column {
                                EventTop(
                                    "Orion",
                                    event.getString("title").takeIf { index > 0 },
                                    null,
                                    {},
                                    {},
                                    {},
                                    {},
                                    {},
                                )
                                Box(Modifier.weight(1f)) {
                                    EventBody(
                                        event.takeUnless { state in setOf("error", "loading") },
                                        if (state == "error") "Сервис временно недоступен" else null,
                                        {},
                                        dataLines,
                                        if (state == "compare") "1w" else "max",
                                        {},
                                        { _, _, _ -> },
                                        Watch(false) {},
                                        tab = tab,
                                        route = uri,
                                        list = rememberLazyListState(index),
                                        round = {
                                            RoundBody(
                                                event,
                                                JSONObject(fixture("round")),
                                                null,
                                                {},
                                                { _, _, _ -> },
                                                {},
                                                embedded = true,
                                            )
                                        },
                                        initialRules = state == "expanded",
                                        initialRange = state == "range",
                                        inlineTicket = { Bet(it, "inline", sheet = false) },
                                        news = {
                                            EventNewsPanel(
                                                extra.getJSONArray("news").list(),
                                                null,
                                                now = 1796212800L,
                                            )
                                        },
                                    ) {
                                        if (tab == "holders")
                                            HolderPanel(
                                                contracts,
                                                if (linked) contracts[2] else contracts[0],
                                                if (linked) 1 else 0,
                                                {},
                                                {},
                                                if (linked) extra.getJSONArray("holders").list()
                                                else emptyList(),
                                                null,
                                                {},
                                            )
                                        if (tab == "trades") {
                                            val rows =
                                                when (state) {
                                                    "empty" -> emptyList()
                                                    "more" ->
                                                        extra.getJSONArray("trades").list() +
                                                            extra.getJSONArray("more").list()
                                                    else -> extra.getJSONArray("trades").list()
                                                }
                                            TradesPanel(
                                                rows,
                                                null,
                                                true,
                                                true,
                                                true,
                                                state == "large",
                                                {},
                                                {},
                                                {},
                                                {},
                                                {},
                                                if (state == "more" || state == "empty") null else ({}),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (sheet != null) {
                            val t = TicketFor(event, contracts[0], 0)
                            Bet(t, sheet)
                            if (sheet == "alert") EventAlertBody(t, {}) { _, _ -> }
                        }
                    }
                }
            }
        }

    @Test fun main() = screen("main")

    @Test fun tags() = screen("tags")

    @Test fun loading() = screen("loading")

    @Test fun error() = screen("error")

    @Test fun single() = screen("single", index = 3)

    @Test fun match() = screen("match", index = 3)

    @Test fun asset() = screen("asset", index = 3)

    @Test fun round() = screen("round", index = 3)

    @Test fun closed() = screen("closed")

    @Test fun compare() = screen("compare", index = 3)

    @Test fun chart() = screen("chart", index = 3)

    @Test fun range() = screen("range", index = 3)

    @Test fun outcomes() = screen("outcomes", index = 4)

    @Test fun rules() = screen("rules", index = 10)

    @Test fun rulesExpanded() = screen("expanded", index = 10)

    @Test fun news() = screen("news", index = 12)

    @Test fun holders() = screen("holders", "holders", 3)

    @Test fun holdersEmpty() = screen("empty", "holders", 3)

    @Test fun trades() = screen("trades", "trades", 3)

    @Test fun tradesEmpty() = screen("empty", "trades", 3)

    @Test fun tradesLarge() = screen("large", "trades", 3)

    @Test fun tradesMore() = screen("more", "trades", 3)

    @Test fun linkedTicket() = screen("linked", index = 11)

    @Test fun ticketBuy() = screen("ticket", index = 4, sheet = "buy")

    @Test fun ticketPreview() = screen("ticket", index = 4, sheet = "preview")

    @Test fun ticketLimit() = screen("ticket", index = 4, sheet = "limit")

    @Test fun ticketSell() = screen("ticket", index = 4, sheet = "sell")

    @Test fun guestTicket() = screen("ticket", index = 4, sheet = "guest")

    @Test fun book() = screen("ticket", index = 4, sheet = "book")

    @Test fun alert() = screen("ticket", index = 4, sheet = "alert")

    @Test
    fun linkedOutcomeAndUnknownContract() {
        val t = requireNotNull(eventTicket(event, extra.getString("condition"), 1))
        assertEquals(contracts[2].getString("condition"), t.contract.getString("condition"))
        assertEquals(
            "No",
            t.contract.getJSONArray("outcomes").getJSONObject(t.outcome).getString("name"),
        )
        val fallback = requireNotNull(eventTicket(event, "missing", 8))
        assertEquals(eventContracts(event).first(), fallback.contract)
        assertEquals(0, fallback.outcome)
    }

    @Test
    fun chartBounds() {
        val day = LocalDate.of(2026, 2, 15).atStartOfDay(ZoneId.systemDefault())
        val end = day.plusDays(1).toEpochSecond() - 1
        assertEquals(
            "&start=${day.toEpochSecond()}&end=$end",
            eventHistoryRange("max", "2026-02-15", "2026-02-15", ""),
        )
        assertEquals("&since=60", eventHistoryRange("max", "", "", "1970-01-01T00:01:00Z"))
        assertEquals("", eventHistoryRange("1h", "", "", "1970-01-01T00:01:00Z"))
    }

    @Test
    fun alertRequestAndPreview() {
        val request = eventAlertPayload("Рынок", false, 27)
        assertEquals("Дешевле 27¢ · Рынок", request.getString("name"))
        assertEquals("Рынок цена до 27¢", request.getString("query"))
        assertTrue(request.getBoolean("notify"))
        val q = JSONObject(fixture("quote"))
        assertEquals("140", portfolioShares(q.portfolioValue("shares")))
        assertEquals("$139,57", portfolioMoney(q.portfolioValue("to_win")))
        assertEquals("$0,99", portfolioMoney(q.portfolioValue("fees")))
    }
}
