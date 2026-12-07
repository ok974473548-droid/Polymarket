package com.kontur.market

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.android.resources.Density
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class PortfolioPositionsTest {
    // lists remember open/closed for the whole app run; each test starts from the defaults
    @Before fun freshLists() = ListMemory.open.clear()

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 824, screenHeight = 1678, density = Density.XHIGH),
        theme = "android:Theme.Material.NoActionBar",
        maxPercentDifference = .1,
    )

    private fun fixture(name: String) = javaClass.getResource("/fixtures/$name.json")!!.readText()
    private fun portfolio() = JSONObject(fixture("portfolio_parity"))
    private fun openPositions() = JSONArray(fixture("positions")).list()
    private fun accountTotal() = JSONObject(fixture("accounts")).getJSONArray("accounts").getJSONObject(0).getDouble("total")
    private fun closedPositions() = portfolio().getJSONArray("positions_closed").list()

    @Composable
    private fun Frame(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalStill provides true) {
            NebulaTheme { Box(Modifier.fillMaxSize().background(Nb.bg)) { content() } }
        }
    }

    @Composable
    private fun Positions(
        rows: List<JSONObject>? = openPositions(),
        status: String = "open",
        sort: String = "value",
        query: String = "",
        error: String? = null,
        drawer: Boolean = false,
        swipe: SwipeReveal? = null,
        picker: String? = null,
    ) {
        val drawers = remember {
            PortfolioPositionDrawers().apply {
                if (drawer) {
                    val token = openPositions().first().getString("token")
                    toggle(token)
                    prices[token] = points(portfolio().getJSONArray("prices"))
                }
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
            Gap(54)
            PortfolioPositionPane(rows, error, null, {}, 1, accountTotal(), status, {},
                query, {}, sort, {}, {}, {}, drawers, portfolio().getLong("at"), picker, swipe)
        }
    }

    @Test fun positions() = paparazzi.snapshot { Frame { Positions() } }
    @Test fun closed() = paparazzi.snapshot { Frame { Positions(closedPositions(), status = "closed") } }
    @Test fun sorted() = paparazzi.snapshot { Frame { Positions(sort = "name") } }
    @Test fun search() = paparazzi.snapshot { Frame { Positions(query = "Vance") } }
    @Test fun searchEmpty() = paparazzi.snapshot { Frame { Positions(query = "несуществующий рынок") } }
    @Test fun empty() = paparazzi.snapshot { Frame { Positions(emptyList()) } }
    @Test fun closedEmpty() = paparazzi.snapshot { Frame { Positions(emptyList(), status = "closed") } }
    @Test fun loading() = paparazzi.snapshot { Frame { Positions(rows = null) } }
    @Test fun closedLoading() = paparazzi.snapshot { Frame { Positions(rows = null, status = "closed") } }
    @Test fun error() = paparazzi.snapshot { Frame { Positions(rows = null, error = "Проверка: сервер временно недоступен") } }
    @Test fun closedError() = paparazzi.snapshot {
        Frame { Positions(rows = null, status = "closed", error = "Проверка: сервер временно недоступен") }
    }
    @Test fun statusPicker() = paparazzi.snapshot { Frame { Positions(picker = "status") } }
    @Test fun sortPicker() = paparazzi.snapshot { Frame { Positions(picker = "sort") } }
    @Test fun drawer() = paparazzi.snapshot { Frame { Positions(drawer = true) } }
    @Test fun riskTooltip() = paparazzi.snapshot {
        Frame {
            Box(Modifier.fillMaxSize()) {
                Positions()
                TeamTipLabel("Высокий риск: 71% счёта", Modifier.align(Alignment.TopCenter).padding(top = 221.dp))
            }
        }
    }
    @Test fun swipeLeft() = paparazzi.snapshot { Frame { Positions(swipe = SwipeReveal.Left) } }
    @Test fun swipeRight() = paparazzi.snapshot { Frame { Positions(swipe = SwipeReveal.Right) } }

    @Composable
    private fun Sale(part: Int, quoteError: String? = null, actionError: String? = null, sending: Boolean = false) {
        val row = openPositions().first()
        val shares = portfolioDecimal(saleShares(row.getDouble("shares"), part))
        Frame {
            Positions()
            PortfolioSaleSheet(row, shares, {}, part.takeUnless { it == 100 }, {},
                if (quoteError == null) portfolio().getJSONObject("sell_quotes").getJSONObject(shares) else null,
                quoteError, actionError, sending, {}, {},
            )
        }
    }

    @Test fun saleMax() = paparazzi.snapshot { Sale(100) }
    @Test fun sale25() = paparazzi.snapshot { Sale(25) }
    @Test fun sale50() = paparazzi.snapshot { Sale(50) }
    @Test fun sale75() = paparazzi.snapshot { Sale(75) }
    @Test fun salePending() = paparazzi.snapshot { Sale(50, sending = true) }
    @Test fun saleQuoteError() = paparazzi.snapshot { Sale(100, quoteError = "Проверка: не удалось получить стакан") }
    @Test fun saleSubmitError() = paparazzi.snapshot { Sale(75, actionError = "Проверка: операция отклонена") }

    @Test fun quantityAndAccount() {
        val position = openPositions().first()
        val max = position.getDouble("shares")
        assertEquals(listOf(651.75, 1303.50, 1955.26, 2607.019044), listOf(25, 50, 75, 100).map { saleShares(max, it) })
        val body = portfolioSalePayload(3, position, saleShares(max, 75))
        assertEquals(3, body.getInt("account"))
        assertEquals(position.getString("token"), body.getString("token"))
        assertEquals(position.getString("condition"), body.getString("condition"))
        assertEquals("sell", body.getString("side"))
        assertEquals("market", body.getString("type"))
        assertEquals(1955.26, body.getDouble("shares"), 0.0)
        assertEquals(max, validPortfolioSaleShares("2607.019044", max) ?: -1.0, 0.0)
        assertEquals(0.15, validPortfolioSaleShares("0,15", max) ?: -1.0, 0.0)
        assertNull(validPortfolioSaleShares("0.015", max))
        assertNull(validPortfolioSaleShares("2607.02", max))
    }
}
