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
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 780, screenHeight = 1688, density = com.android.resources.Density.XHIGH), theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 0.1)

    private fun text(name: String) = javaClass.getResource("/fixtures/$name")!!.readText()

    @Composable
    private fun Frame(content: @Composable () -> Unit) = androidx.compose.runtime.CompositionLocalProvider(LocalStill provides true) { NebulaTheme { Box(Modifier.fillMaxSize().background(Nb.bg)) { content() } } }

    @Composable
    private fun AccountPreview(section: String = "positions", loaded: Boolean = true, error: String? = null) {
        val summary = JSONObject(text("accounts.json"))
        val accounts = summary.getJSONArray("accounts").list()
        val rows = Loaded<List<JSONObject>>().apply { data = JSONArray(text(if (section == "orders") "orders.json" else "positions.json")).list() }
        PortfolioAccountBody(accounts, if (loaded) accounts.first() else null, summary.optInt("autopilot_account_id"), error, {},
            "1w", {}, Loaded<JSONArray>().apply { data = JSONArray() }, section, {}, "open", {}, rows, {}, {}, {}, {}, null, {})
    }

    @Test fun portfolio() = paparazzi.snapshot { Frame { AccountPreview() } }
    @Test fun portfolioLoading() = paparazzi.snapshot { Frame { AccountPreview(loaded = false) } }
    @Test fun portfolioError() = paparazzi.snapshot { Frame { AccountPreview(loaded = false, error = "Нет связи с сервером. Проверьте интернет.") } }

    @Test
    fun login() = paparazzi.snapshot { Frame { LoginScreen(Api(paparazzi.context), {}, {}) } }

    @Test
    fun autopilot() = paparazzi.snapshot {
        val summary = JSONObject(text("ap_summary.json"))
        Frame { AutopilotBody(Pilot(summary, JSONObject(text("ap_state.json"))), null, false, {}, {}) }
    }

    @Test
    fun home() = paparazzi.snapshot {
        val featured = JSONObject(text("event.json"))
        Frame {
            HomeBody(JSONObject(), null, {}, JSONArray(text("traders.json")).list().take(3), JSONObject(), {},
                featured, null, {}, 3, 0, {}, Loaded<List<Line>>().apply { data = lines() }, false, {},
                JSONArray(text("markets.json")).list(), null, {}, {}, { _, _, _ -> })
        }
    }

    @Test
    fun dock() = paparazzi.snapshot {
        Frame { SiteDock(Tab.HOME, false, {}, {}, {}, {}) }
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
        Frame { EventBody(JSONObject(text("event.json")), null, {}, lines(), "1w", {}, { _, _, _ -> }) }
    }

    @Test
    fun ticket() = paparazzi.snapshot {
        val e = JSONObject(text("event.json"))
        val c = e.getJSONArray("contracts").getJSONObject(0)
        Frame {
            TicketBody(TicketFor(e, c, 0), 0, {}, "buy", {}, "25", {}, JSONObject(text("quote.json")), null, false, {})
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
        val state = JSONObject(text("ap_team.json"))
        Frame { RulesBody(state, null, {}, false, null, {}, {}) }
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
            TicketBody(TicketFor(e, c, 0), 0, {}, "buy", {}, "100", {}, JSONObject(text("quote_limit.json")), null, false, {},
                type = "limit", priceText = "16,5", book = JSONObject(text("book.json")))
        }
    }

    @Test
    fun portfolioOrders() = paparazzi.snapshot {
        Frame { AccountPreview(section = "orders") }
    }

    private fun fixtureApi(): Api = object : Api(paparazzi.context) {
        override suspend fun get(path: String): Any = when (path.substringBefore('?')) {
            "/api/autopilot" -> JSONObject(text("ap_team.json")).put("risk", JSONObject().put("updated", 1796000000).put("buy_paused", false))
            "/api/autopilot/bets" -> JSONObject(text("ap_summary.json")).getJSONArray("open")
            "/api/autopilot/candidates" -> JSONObject().put("rows", JSONObject(text("ap_team.json")).getJSONObject("players").getJSONArray("active"))
            "/api/autopilot/player" -> JSONObject().put("in_roster", true).put("name", "Thee4").put("kind_label", "Направленный").put("card", JSONObject(text("ap_team.json")).getJSONObject("players").getJSONArray("active").getJSONObject(0))
            "/api/autopilot/decisions", "/api/copy/events" -> JSONArray()
            "/api/autopilot/backtest" -> JSONObject().put("result", JSONObject.NULL)
            "/api/copy/profiles" -> JSONArray(text("copy_profiles.json"))
            "/api/copy/trades" -> JSONArray(text("copy_trades.json"))
            "/api/admin/users", "/api/admin/invites", "/api/watchlist" -> JSONArray()
            "/api/search/home" -> JSONObject().put("recent", JSONArray().put("биткоин")).put("saved", JSONArray())
            "/api/notifications" -> JSONObject().put("rows", JSONArray().put(JSONObject().put("id", 1)
                .put("title", "Лимитная заявка исполнена").put("body", "Виртуальный счёт").put("at", 1796000000)))
            "/api/tags" -> JSONObject().put("rows", JSONArray().put(JSONObject().put("slug", "crypto").put("label", "Crypto").put("count", 12)))
            else -> error("Нет тестового ответа для $path")
        }
        override suspend fun post(path: String, body: JSONObject): Any {
            require(path == "/api/notifications/read")
            return JSONObject()
        }
    }

    @Test fun siteAmounts() {
        val accounts = JSONObject(text("accounts.json")).getJSONArray("accounts").list()
        org.junit.Assert.assertEquals(979.458228, portfolioTotal(accounts), 0.000001)
        org.junit.Assert.assertEquals(-0.20, pilotResult(JSONObject(text("ap_summary.json")), "7d"), 0.005)
        val curve = JSONArray(text("trader_curve.json"))
        val monthly = (0 until curve.length()).map { i -> JSONObject().put("t", 1700000000L + i * 86400L).put("pnl", curve.getDouble(i)) }
        org.junit.Assert.assertEquals("+$2 536", Fmt.wholeMoney(traderChange(monthly, 30)!!, true))
        val quote = JSONObject(text("quote.json"))
        org.junit.Assert.assertEquals(25.0, quote.getDouble("cost"), 0.0001)
        org.junit.Assert.assertEquals("$0,99", quote.amount("fees"))
        org.junit.Assert.assertEquals("$139,57", quote.amount("to_win"))
    }

    @Test fun bets() = paparazzi.snapshot { Frame { PilotSections(fixtureApi(), "/autopilot?tab=bets", {}, {}, {}) } }
    @Test fun candidates() = paparazzi.snapshot { Frame { PilotSections(fixtureApi(), "/autopilot?tab=team&view=candidates", {}, {}, {}) } }
    @Test fun policy() = paparazzi.snapshot { Frame { PilotSections(fixtureApi(), "/autopilot?tab=settings", {}, {}, {}) } }
    @Test fun player() = paparazzi.snapshot { Frame { PilotPlayer(fixtureApi(), "fixture", {}, {}) } }
    @Test fun searchHome() = paparazzi.snapshot { Frame { SearchScreen(fixtureApi(), {}, {}, "/search") } }
    @Test fun notifications() = paparazzi.snapshot { Frame { NotificationsScreen(fixtureApi(), {}, {}) } }
    @Test fun tags() = paparazzi.snapshot { Frame { TagsScreen(fixtureApi(), {}, {}) } }
    @Test fun overviewTiles() = paparazzi.snapshot { Frame { PilotOverviewTiles(JSONObject(text("ap_summary.json")),
        JSONObject().put("account", JSONObject(text("accounts.json")).getJSONArray("accounts").getJSONObject(1)), "7d", {}) } }

    @Test fun serviceGuide() = paparazzi.snapshot { Frame { ApiGuide(fixtureApi(), {}) } }
    @Test fun admin() = paparazzi.snapshot { Frame { AdminScreen(fixtureApi(), {}) } }
    @Test fun copyProfile() = paparazzi.snapshot { Frame { CopyProfileScreen(fixtureApi(), JSONArray(text("copy_profiles.json")).getJSONObject(0).getInt("id"), {}, {}) } }
}
