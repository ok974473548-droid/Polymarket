package com.kontur.market

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test

/**
 * Screenshots of the native screens drawn from saved server answers (test account on a local server).
 * `gradle recordPaparazziDebug` writes them to app/src/test/snapshots; `verifyPaparazziDebug` compares.
 */
class ScreensTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 0.1)

    private fun text(name: String) = javaClass.getResource("/fixtures/$name")!!.readText()

    @Composable
    private fun Frame(content: @Composable () -> Unit) = androidx.compose.runtime.CompositionLocalProvider(LocalStill provides true) { NebulaTheme { Box(Modifier.fillMaxSize().background(Nb.bg)) { content() } } }

    @Test
    fun portfolio() = paparazzi.snapshot {
        Frame { PortfolioBody(Portfolio.of(JSONObject(text("accounts.json")), JSONArray(text("positions.json"))), null, false, {}, {}) }
    }

    @Test
    fun portfolioLoading() = paparazzi.snapshot { Frame { PortfolioBody(null, null, true, {}, {}) } }

    @Test
    fun portfolioError() = paparazzi.snapshot { Frame { PortfolioBody(null, "Нет связи с сервером. Проверьте интернет.", false, {}, {}) } }

    @Test
    fun login() = paparazzi.snapshot { Frame { LoginScreen(Api(paparazzi.context), {}, {}) } }

    @Test
    fun autopilot() = paparazzi.snapshot {
        val summary = JSONObject(text("ap_summary.json"))
        // a month of results so the curve has a shape (the test account is one day old)
        val curve = JSONArray()
        var v = 200.0
        for (i in 0 until 60) { v += kotlin.math.sin(i / 5.0) * 1.8 + 0.35; curve.put(JSONArray().put(1_796_000_000 + i * 3600).put(v)) }
        summary.put("curve", curve)
        Frame { AutopilotBody(Pilot(summary, JSONObject(text("ap_state.json"))), null, false, {}, {}) }
    }

    @Test
    fun markets() = paparazzi.snapshot {
        val rows = JSONArray(text("markets.json")).list()
        Frame { MarketsBody(rows, "oi", {}, null, false, {}, androidx.compose.foundation.lazy.rememberLazyListState(), {}, { _, _, _ -> }) }
    }

    private fun lines(): List<Line> {
        val a = JSONArray(text("lines.json"))
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val p = o.getJSONArray("points")
            Line(o.getString("name"), listOf(Nb.brand, Nb.brand3, Nb.brand2)[i], (0 until p.length()).map { p.getJSONArray(it).let { x -> x.getLong(0) to x.getDouble(1) } })
        }
    }

    @Test
    fun event() = paparazzi.snapshot {
        Frame { EventBody(JSONObject(text("event.json")), null, {}, lines(), "1w", {}, { _, _, _ -> }, {}) }
    }

    @Test
    fun ticket() = paparazzi.snapshot {
        val e = JSONObject(text("event.json"))
        val c = e.getJSONArray("contracts").getJSONObject(0)
        Frame {
            TicketBody(TicketFor(e, c, 0), 0, {}, "buy", {}, "25", {}, JSONObject(text("quote.json")), null, false, {}, {})
        }
    }

    @Test
    fun traders() = paparazzi.snapshot {
        Frame { TradersBody(JSONArray(text("traders.json")).list(), null, false, {}, "pnl", {}, "month", {}, "overall", {}, "", {}, {}) }
    }

    @Test
    fun trader() = paparazzi.snapshot {
        val curve = JSONArray(text("trader_curve.json")).let { a -> (0 until a.length()).map { a.getDouble(it) } }
        Frame { TraderBody(TraderData(JSONObject(text("trader.json")), curve, JSONArray(text("trader_positions.json")).list()), null, {}, "OPEN", {}, {}, {}) }
    }

    @Test
    fun copy() = paparazzi.snapshot {
        val p = JSONArray(text("copy_profiles.json")).list().map { CopyProfile(it, JSONArray(text("copy_trades.json")).list()) }
        Frame { CopyBody(p, null, false, {}, {}, {}, { _, _ -> }, {}) }
    }

    @Test
    fun rules() = paparazzi.snapshot {
        val s = JSONObject(text("ap_team.json")).getJSONObject("settings")
        Frame { RulesBody(s, null, {}, mutableMapOf<String, Any>("active_count" to 10), false, {}, {}) }
    }

    @Test
    fun team() = paparazzi.snapshot { Frame { TeamBody(Team(JSONObject(text("ap_team.json"))), null, false, {}, {}) { _, _ -> } } }

    @Test
    fun journal() = paparazzi.snapshot { Frame { JournalBody(JSONArray(text("ap_log.json")).list(), null, {}, {}) } }

    @Test
    fun round() = paparazzi.snapshot {
        Frame { RoundBody(JSONObject(text("round_event.json")), JSONObject(text("round.json")), null, {}, { _, _, _ -> }, {}) }
    }

    @Test
    fun ticketLimit() = paparazzi.snapshot {
        val e = JSONObject(text("event.json"))
        val c = e.getJSONArray("contracts").getJSONObject(0)
        Frame {
            TicketBody(TicketFor(e, c, 0), 0, {}, "buy", {}, "100", {}, JSONObject(text("quote_limit.json")), null, false, {}, {},
                type = "limit", priceText = "16,5", book = JSONObject(text("book.json")))
        }
    }

    @Test
    fun portfolioOrders() = paparazzi.snapshot {
        Frame { PortfolioBody(Portfolio.of(JSONObject(text("accounts.json")), JSONArray(), JSONArray(text("orders.json"))), null, false, {}, {}) }
    }
}
