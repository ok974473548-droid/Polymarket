package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PortfolioChartHistoryTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6.copy(
        screenWidth = 824, screenHeight = 1678, density = Density.XHIGH,
    ), theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 0.1)

    private fun fixture(name: String) = requireNotNull(javaClass.getResource("/fixtures/$name.json")).readText()
    private fun portfolio() = JSONObject(fixture("portfolio_parity"))
    private fun account() = JSONObject(fixture("accounts")).getJSONArray("accounts").getJSONObject(0)
    private fun orders() = JSONArray(fixture("orders")).list()
    private fun orderHistory() = portfolio().getJSONArray("orders_done").list()
    private fun ledger() = portfolio().getJSONArray("ledger").list()

    @Composable
    private fun Frame(section: String? = null, history: Boolean = false, body: @Composable () -> Unit) {
        CompositionLocalProvider(LocalStill provides true) {
            NebulaTheme {
                SiteDockHost(Tab.PORTFOLIO, {}, {}) {
                    Column(Modifier.fillMaxSize().background(Nb.bg)) {
                        Box {
                            PilotSiteTop("Тестовый пользователь", true, {}, {}, {}, {})
                            Box(Modifier.fillMaxWidth().padding(top = 5.dp, end = 52.dp)) {
                                PortfolioCapsule(portfolioMoney(account().portfolioValue("total"))) {}
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (section != null) {
                                    SiteScrollableSegment(listOf("positions" to "Позиции", "orders" to "Открытые заявки", "history" to "История"), section, {})
                                }
                                if (section == "history") {
                                    SiteScrollableSegment(listOf("ledger" to "Движение средств", "orders" to "Заявки"), if (history) "orders" else "ledger", {})
                                }
                                body()
                                Spacer(Modifier.height(48.dp + LocalSiteDockClearance.current))
                            }
                            PortfolioFloatingActions(account(), 2, {}, {}, Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp + LocalSiteDockClearance.current))
                        }
                    }
                }
            }
        }
    }

    private fun chart(period: String = "1w", empty: Boolean = false, explain: Boolean = false, cursor: Int? = null) = paparazzi.snapshot {
        Frame {
            val data = if (empty) emptyList() else points(portfolio().getJSONObject("history").getJSONObject("1").getJSONArray(period))
            PortfolioCapitalChart(account(), "Собственные ставки", period, {}, data, {}, initiallyExplained = explain, selectedPoint = cursor)
        }
    }

    @Test fun guest() = paparazzi.snapshot {
        CompositionLocalProvider(LocalStill provides true) {
            NebulaTheme { AutopilotGuest(Api(paparazzi.context), {}, {}, {}, section = Tab.PORTFOLIO) }
        }
    }
    @Test fun login() = paparazzi.snapshot {
        CompositionLocalProvider(LocalStill provides true) {
            NebulaTheme { AutopilotGuest(Api(paparazzi.context), {}, {}, {}, startLogin = true, section = Tab.PORTFOLIO) }
        }
    }

    @Test fun chart1d() = chart("1d")
    @Test fun chart1w() = chart()
    @Test fun chart1m() = chart("1m")
    @Test fun chartYtd() = chart("ytd")
    @Test fun chartAll() = chart("all")
    @Test fun chartEmpty() = chart(empty = true)
    @Test fun chartCursor() = chart(cursor = 4)
    @Test fun resultExplanation() = chart(explain = true)

    @Test fun openOrders() = paparazzi.snapshot { Frame("orders") { PortfolioOrderBody(orders(), null, false, {}) } }
    @Test fun ordersEmpty() = paparazzi.snapshot { Frame("orders") { PortfolioOrderBody(emptyList(), null, false, {}) } }
    @Test fun ordersError() = paparazzi.snapshot { Frame("orders") { PortfolioOrderBody(null, "Проверка: раздел временно недоступен", false, {}) } }
    @Test fun ordersLoading() = paparazzi.snapshot { Frame("orders") { PortfolioOrderBody(null, null, false, {}) } }
    @Test fun orderHistoryRows() = paparazzi.snapshot { Frame("history", history = true) { PortfolioOrderBody(orderHistory(), null, true, {}) } }
    @Test fun orderHistoryEmpty() = paparazzi.snapshot { Frame("history", history = true) { PortfolioOrderBody(emptyList(), null, true, {}) } }
    @Test fun orderHistoryError() = paparazzi.snapshot { Frame("history", history = true) { PortfolioOrderBody(null, "Проверка: раздел временно недоступен", true, {}) } }
    @Test fun orderHistoryLoading() = paparazzi.snapshot { Frame("history", history = true) { PortfolioOrderBody(null, null, true, {}) } }
    @Test fun ledgerRows() = paparazzi.snapshot { Frame("history") { PortfolioLedgerBody(ledger(), null) } }
    @Test fun ledgerEmpty() = paparazzi.snapshot { Frame("history") { PortfolioLedgerBody(emptyList(), null) } }
    @Test fun ledgerError() = paparazzi.snapshot { Frame("history") { PortfolioLedgerBody(null, "Проверка: раздел временно недоступен") } }
    @Test fun ledgerLoading() = paparazzi.snapshot { Frame("history") { PortfolioLedgerBody(null, null) } }
    @Test fun orderCancelConfirm() = paparazzi.snapshot {
        Box {
            Frame("orders") { PortfolioOrderBody(orders(), null, false, {}) }
            CompositionLocalProvider(LocalStill provides true) { NebulaTheme { PortfolioCancelPrompt({}, {}) } }
        }
    }

    @Test fun priceFormattingFollowsMarketTick() {
        assertEquals("$0,24", portfolioPrice(.235))
        assertEquals("$0,995", portfolioPrice(.995))
        assertEquals("$0,99", portfolioPrice(.99))
        assertEquals("<$0,001", portfolioPrice(.00025))
    }
}
