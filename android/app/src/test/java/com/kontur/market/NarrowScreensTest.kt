package com.kontur.market

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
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
/** 2.6.3: the same screens on a 360 dp phone with the system font at 130 % — words must not break, text must not spill. */
class NarrowScreensTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 720, screenHeight = 1600, density = com.android.resources.Density.XHIGH, fontScale = 1.3f), theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 0.1)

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
        val summary = JSONObject(text("ap_parity_summary.json"))
        Frame { AutopilotBody(Pilot(summary, JSONObject(text("ap_parity_state.json"))), null, false, {}, {}) }
    }

    @Test
    fun home() = paparazzi.snapshot {
        val featured = JSONObject(text("event.json"))
        Frame {
            HomeBody(Loaded<JSONObject>().apply { data = JSONObject() }, Loaded<JSONObject>().apply { data = featured },
                lines().map { it.points }, JSONArray(text("traders.json")).list().take(3), JSONObject(), {}, 3, 0, {},
                false, {}, Loaded<List<JSONObject>>().apply { data = JSONArray(text("markets.json")).list() },
                null, false, {}, {}, {}, {})
        }
    }

    @Test
    fun dock() = paparazzi.snapshot {
        Frame { SiteDock(Tab.HOME, {}, {}) }
    }

    @Test
    fun markets() = paparazzi.snapshot {
        val rows = JSONArray(text("markets.json")).list()
        // 3.14: the large market tiles of «Рынки» (the old list screen is gone)
        Frame {
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.padding(14.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                rows.take(3).forEach { MarketTile(it, {}, androidx.compose.ui.Modifier.fillMaxWidth()) }
            }
        }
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
            TicketBody(TicketFor(e, c, 0), 0, {}, "buy", {}, "25", {}, JSONObject(text("quote.json")), null, false, {},
                sheetClose = {}, expanded = true)
        }
    }

    @Test
    fun traders() = paparazzi.snapshot {
        Frame { TradersBody(JSONArray(text("traders.json")).list(), null, false, {}, "pnl", {}, "month", {}, "overall", {}, "", {}, {}) }
    }

    @Test
    fun trader() = paparazzi.snapshot {
        Frame { TraderProfileBody(TraderPanelData(profile = JSONObject(text("trader.json"))), ProfileRequest(), TraderActions(), user = "Orion") }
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
    fun journal() = paparazzi.snapshot { Frame { PilotJournalBody(JSONArray(text("ap_parity_journal.json")).list(), null, "", {}, now = JSONObject(text("ap_parity_summary.json")).optLong("at")) } }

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
                type = "limit", priceText = "0,165", book = JSONObject(text("book.json")), sheetClose = {}, expanded = true)
        }
    }

    @Test
    fun portfolioOrders() = paparazzi.snapshot {
        Frame { AccountPreview(section = "orders") }
    }

    private val stableApi: Api by lazy { newFixtureApi() }
    private fun fixtureApi(): Api = stableApi

    private fun newFixtureApi(): Api = object : Api(paparazzi.context) {
        override suspend fun get(path: String): Any = when (path.substringBefore('?')) {
            "/api/autopilot" -> JSONObject(text("ap_parity_state.json"))
            "/api/autopilot/summary" -> JSONObject(text("ap_parity_summary.json"))
            "/api/autopilot/bets" -> JSONArray(text("ap_parity_bets.json"))
            "/api/autopilot/candidates" -> JSONObject(text("ap_parity_candidates.json"))
            "/api/autopilot/player" -> JSONObject(text("ap_parity_player.json"))
            "/api/autopilot/decisions" -> JSONArray(text("ap_parity_decisions.json"))
            "/api/autopilot/backtest" -> JSONObject(text("ap_parity_backtest.json"))
            "/api/copy/events" -> JSONArray()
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

    @Test fun bets() = paparazzi.snapshot { Frame { StablePilotScreenFixture("bets", fixtureApi(), ::text) } }
    @Test fun candidates() = paparazzi.snapshot { Frame { StablePilotScreenFixture("candidates", fixtureApi(), ::text) } }
    @Test fun policy() = paparazzi.snapshot { Frame { StablePilotScreenFixture("policy", fixtureApi(), ::text) } }
    @Test fun player() = paparazzi.snapshot { Frame { StablePilotScreenFixture("player", fixtureApi(), ::text) } }
    @Test fun searchHome() = paparazzi.snapshot {
        val home = JSONObject(text("search_parity.json")).getJSONObject("home")
        Frame { SearchScreen(fixtureApi(), {}, {}, "/search", initialHome = home) }
    }
    @Test fun notifications() = paparazzi.snapshot {
        val row = JSONObject().put("id", 1).put("title", "Лимитная заявка исполнена")
            .put("body", "Виртуальный счёт").put("at", 1796000000)
        val state = Loaded<JSONObject>().apply { data = JSONObject().put("rows", JSONArray().put(row)) }
        Frame { NotificationsBody(state, {}, {}, {}, {}, {}, nowMillis = 1796001200000) }
    }
    @Test fun tags() = paparazzi.snapshot { Frame { TagsScreen(fixtureApi(), {}, {}) } }
    @Test fun overviewTiles() = paparazzi.snapshot { Frame { OverviewTiles(JSONObject(text("ap_parity_summary.json")), JSONObject(text("ap_parity_state.json")), "7d", {}) } }

    @Test fun serviceGuide() = paparazzi.snapshot { Frame { ApiGuide(fixtureApi(), "Orion", {}, {}) } }
    @Test fun admin() = paparazzi.snapshot {
        val fixture = JSONObject(text("admin_parity.json"))
        Frame {
            AdminBody(fixture.getJSONArray("invites").list(), fixture.getJSONArray("users").list(),
                null, null, "Orion", {}, {}, {}, {}, now = fixture.getDouble("now"))
        }
    }
    @Test fun copyProfile() = paparazzi.snapshot {
        val profiles = JSONArray(text("copy_profiles.json"))
        val trades = JSONArray(text("copy_trades.json"))
        Frame { StableCopyProfileFixture(fixtureApi(), profiles, trades) }
    }

    /** 3.15: the shared elements — badges by tone, «×» 48 dp, a sending key, an error that retries itself, stale data. */
    @Test
    fun commonElements() = paparazzi.snapshot { Frame { CommonElementsPreview() } }

    @Test
    fun marketShelves() = paparazzi.snapshot {
        val rows = JSONArray(text("markets.json")).list()
        Frame { BrowseShelves(fixtureApi(), rows, null, {}, "/markets", {}, {}, {}) }
    }

    @Test
    fun ticketResult() = paparazzi.snapshot {
        val e = JSONObject(text("event.json"))
        val c = e.getJSONArray("contracts").getJSONObject(0)
        Frame {
            TicketBody(TicketFor(e, c, 0), 0, {}, "buy", {}, "", {}, JSONObject(text("quote.json")), null, false, {},
                done = true, sheetClose = {}, expanded = true,
                result = ticketResult(JSONObject().put("status", "filled").put("filled", 41.2).put("avg", .485).put("fees", .21), true),
                accounts = listOf(TicketAccount(1, "Основной счёт", 412.3, 0.0)))
        }
    }

    @Test
    fun eventMine() = paparazzi.snapshot {
        val e = JSONObject(text("event.json"))
        val accounts = JSONObject(text("accounts.json")).getJSONArray("accounts").list()
        val mine = eventMine(e.getString("slug"), listOf(MineAccount(accounts.first(), JSONArray(text("positions.json")),
            JSONArray(text("orders.json")), null, null)))
        Frame { androidx.compose.foundation.layout.Column(Modifier.padding(14.dp)) { EventMineCard(e, mine, {}, {}, {}) } }
    }
}
