package com.kontur.market

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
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

    // 3.19: новое меню — карточка «кто вошёл», группы «Разделы» и «Аккаунт», выход удержанием
    @Test fun menu() = paparazzi.snapshot { Frame { SiteMenu(true, {}, {}, unread = 3, username = "gleb") {} } }
    @Test fun settingsRows() = paparazzi.snapshot { Frame { Column(Modifier.padding(16.dp)) { NbCard {
        SettingsSection(Ic.Shield, "Вход")
        DevicePreference("Вход по отпечатку", Ic.Shield, true) {}
        DevicePreference("Отпечаток при открытии приложения", Ic.Shield, false) {}
    } } } }
    @Test fun menuGuest() = paparazzi.snapshot { Frame { SiteMenu(false, {}, {}, guest = true) {} } }
    @Test fun portfolio() = paparazzi.snapshot { Frame { AccountPreview() } }
    @Test fun portfolioLoading() = paparazzi.snapshot { Frame { AccountPreview(loaded = false) } }
    @Test fun portfolioError() = paparazzi.snapshot { Frame { AccountPreview(loaded = false, error = "Нет связи с сервером. Проверьте интернет.") } }

    @Test
    fun login() = paparazzi.snapshot { Frame { LoginScreen(Api(paparazzi.context), {}) } }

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
                null, false, {}, {}, {}, {},
                accounts = JSONObject("""{"autopilot_account_id":2,"accounts":[{"id":1,"kind":"main","total":412.3,"day_change":8.1,"positions":180,"unrealized":12.4},{"id":2,"kind":"autopilot","total":199.8,"day_change":4.3,"positions":135.5,"unrealized":-2.1},{"id":3,"kind":"copy","name":"Orion","total":367.36,"day_change":0,"positions":96.5,"unrealized":1.2}]}"""),
                pilot = JSONObject("""{"periods":{"7d":{"total":38.1}},"attention":[{"kind":"leader_out","title":"Bitcoin above 120K on December 31?","event_slug":"btc","player":"Orion","wallet":"0x1"}]}"""))
        }
    }

    @Test
    fun homeLower() = paparazzi.snapshot {
        val featured = JSONObject(text("event.json"))
        Frame {
            HomeBody(Loaded<JSONObject>().apply { data = JSONObject() }, Loaded<JSONObject>().apply { data = featured },
                lines().map { it.points }, JSONArray(text("traders.json")).list().take(3), JSONObject(), {}, 3, 0, {},
                false, {}, Loaded<List<JSONObject>>().apply { data = JSONArray(text("markets.json")).list() },
                null, false, {}, {}, {}, {},
                accounts = JSONObject("""{"autopilot_account_id":2,"accounts":[{"id":1,"kind":"main","total":412.3,"day_change":8.1,"positions":180,"unrealized":12.4},{"id":2,"kind":"autopilot","total":199.8,"day_change":4.3,"positions":135.5,"unrealized":-2.1},{"id":3,"kind":"copy","name":"Orion","total":367.36,"day_change":0,"positions":96.5,"unrealized":1.2}]}"""),
                list = androidx.compose.foundation.lazy.rememberLazyListState(6), pilot = JSONObject("""{"periods":{"7d":{"total":38.1}},"attention":[{"kind":"leader_out","title":"Bitcoin above 120K on December 31?","event_slug":"btc","player":"Orion","wallet":"0x1"}]}"""))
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
                // one question, a match being played, few trades: the chance with its bar and the badges
                val single = JSONObject(rows[2].toString()).put("count", 1).put("live", true).put("volume24h", 120.0)
                    .put("contracts", JSONArray().put(rows[2].getJSONArray("contracts").getJSONObject(0).put("change24h", .06)))
                (rows.take(2) + single).forEach { MarketTile(it, {}, androidx.compose.ui.Modifier.fillMaxWidth()) }
            }
        }
    }

    @Test
    fun marketShelves() = paparazzi.snapshot {
        val rows = JSONArray(text("markets.json")).list()
        Frame { BrowseShelves(fixtureApi(), rows, null, {}, "/markets", {}, {}, {}) }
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
    fun eventTiles() = paparazzi.snapshot {
        Frame { EventBody(JSONObject(text("event.json")), null, {}, lines(), "1w", {}, { _, _, _ -> }, list = androidx.compose.foundation.lazy.rememberLazyListState(4)) }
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

    /** 3.7: the person's block on the event page — positions, waiting orders — above the outcomes. */
    @Test
    fun eventMine() = paparazzi.snapshot {
        val e = JSONObject(text("event.json"))
        val accounts = JSONObject(text("accounts.json")).getJSONArray("accounts").list()
        val mine = eventMine(e.getString("slug"), listOf(MineAccount(accounts.first(), JSONArray(text("positions.json")),
            JSONArray(text("orders.json")), null, null)))
        Frame { Column(Modifier.padding(14.dp)) { EventMineCard(e, mine, {}, {}, {}) } }
    }

    /** 3.7: С1 — the outcome of the order stays in the sheet; С10 — the account line. */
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

    /** 3.7: С11 — selling shows what there is to sell; С12 — a large purchase is held. */
    @Test
    fun ticketSellAndHold() = paparazzi.snapshot {
        val e = JSONObject(text("event.json"))
        val c = e.getJSONArray("contracts").getJSONObject(0)
        Frame {
            Column {
                TicketBody(TicketFor(e, c, 0), 0, {}, "buy", {}, "60", {}, JSONObject(text("quote.json")), null, false, {},
                    accounts = listOf(TicketAccount(1, "Основной счёт", 412.3, 0.0)))
            }
        }
    }

    /** 3.8: П8 — open orders in one line; П9–П10 — the money log by day with its filter. */
    @Test
    fun portfolioOrdersAndLedger() = paparazzi.snapshot {
        val parity = JSONObject(text("portfolio_parity.json"))
        Frame {
            Column(Modifier.padding(14.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                PortfolioOrderBody(JSONArray(text("orders.json")).list(), null, false, {})
                PortfolioLedgerBody(parity.getJSONArray("ledger").list(), null)
            }
        }
    }

    /** 3.8: П5 — closed positions with what went in and came back; П3 — the sale result stays in the sheet. */
    @Test
    fun portfolioClosed() = paparazzi.snapshot {
        val parity = JSONObject(text("portfolio_parity.json"))
        Frame {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(14.dp)) {
                PortfolioPositionPane(parity.getJSONArray("positions_closed").list(), null, null, {}, 1, 100.0, "closed", {}, "", {},
                    "value", {}, {}, {}, PortfolioPositionDrawers())
            }
        }
    }

    /** 3.8: П1 — the back of the capital card carries the breakdown that was a block of its own. */
    @Test
    fun portfolioCardBack() = paparazzi.snapshot {
        val account = JSONObject(text("accounts.json")).getJSONArray("accounts").getJSONObject(0)
        Frame { Column(Modifier.padding(14.dp)) { PortfolioCapitalBack(account, 199.8) {} } }
    }

    /** 3.9: А2 — an autopilot bet can be sold from its sheet; А5 — what an action did, in the strip at the bottom. */
    @Test
    fun pilotBetSellAndMessage() = paparazzi.snapshot {
        val bet = JSONObject(text("ap_summary.json")).getJSONArray("open").getJSONObject(0)
        val board = UndoBoard(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
        board.say("Сохранено параметров: 3. Новые правила применятся при ближайшей проверке.")
        Frame {
            Column(Modifier.padding(14.dp)) {
                PilotBetDetailsBody(bet, bet.optLong("opened") + 3600, emptyList(), {}, {}, sell = {})
                UndoStrip(board)
            }
        }
    }

    @Test
    fun portfolioSold() = paparazzi.snapshot {
        val row = JSONArray(text("positions.json")).getJSONObject(0)
        Frame {
            PortfolioSaleSheet(row, "10", {}, null, {}, null, null, null, false, {}, {},
                done = ticketResult(JSONObject().put("status", "filled").put("filled", 10.0).put("avg", .62).put("fees", .05), false),
                market = {})
        }
    }

    @Test
    fun traders() = paparazzi.snapshot {
        Frame { TradersBody(JSONArray(text("traders.json")).list(), null, false, {}, "pnl", {}, "month", {}, "overall", {}, "", {}, {}) }
    }

    @Test
    fun tradersInForm() = paparazzi.snapshot {
        Frame { TradersBody(JSONArray(text("traders.json")).list(), null, false, {}, "pnl_15d", {}, "all", {}, "overall", {}, "", {}, {}) }
    }

    @Test
    fun tradersForCopying() = paparazzi.snapshot {
        Frame { TradersBody(JSONArray(text("traders.json")).list(), null, false, {}, "score", {}, "all", {}, "overall", {}, "", {}, {}) }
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
            "/api/markets" -> JSONArray(text("markets.json"))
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
}
