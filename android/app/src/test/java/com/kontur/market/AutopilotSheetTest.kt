package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test

/** Static sheet states from the same fixture responses as the Pixel 7 web captures. */
class AutopilotSheetTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6.copy(
        screenWidth = 824, screenHeight = 1678, density = Density.XHIGH,
    ), theme = "android:Theme.Material.NoActionBar", maxPercentDifference = 0.1)

    private fun fixture(file: String) = JSONObject(requireNotNull(javaClass.getResource("/fixtures/$file.json")).readText())
    private fun state() = fixture("ap_parity_state")
    private fun sessionAccount() = fixture("accounts").getJSONArray("accounts").getJSONObject(0)
    private fun readOnlyApi() = object : Api(paparazzi.context) {
        override suspend fun get(path: String): Any = when (path) {
            "/api/session" -> JSONObject().put("account", sessionAccount())
            else -> error("Unexpected route: $path")
        }
        override suspend fun post(path: String, body: JSONObject): Any = error("Unexpected write: $path")
    }

    private fun riskState(waiting: Boolean) = state().apply {
        getJSONObject("risk").apply {
            put("state", "paused").put("buy_paused", true).put("drawdown_latched", !waiting)
            put("data_paused", waiting).put("valuation_complete", !waiting)
            put("reason", if (waiting) "" else "Просадка достигла предела")
            put("drawdown_pct", if (waiting) JSONObject.NULL else getDouble("limit_pct"))
        }
    }

    @Composable
    private fun Frame(blur: Boolean = false, body: @Composable ColumnScope.() -> Unit, sheet: @Composable () -> Unit = {}) {
        CompositionLocalProvider(LocalStill provides true) {
            NebulaTheme {
                Box(Modifier.fillMaxSize().background(Nb.bg)) {
                    Box(Modifier.fillMaxSize().then(if (blur) Modifier.blur(7.dp) else Modifier)
                        .background(Brush.verticalGradient(listOf(Color(0xFF291931), Nb.bg, Nb.bg)))) {
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxWidth().height(56.dp).background(Nb.bg).padding(horizontal = 14.dp)) {
                                Text("Nebula", Modifier.align(Alignment.CenterStart), color = Nb.text, fontSize = 17.sp)
                                Icon(Ic.Bell, null, Modifier.align(Alignment.CenterEnd), Nb.muted)
                            }
                            body()
                        }
                        Box(Modifier.align(Alignment.BottomCenter)) { SiteDock(Tab.AUTOPILOT, false, {}, {}, {}, {}) }
                    }
                    sheet()
                }
            }
        }
    }

    @Composable
    private fun Overview(state: JSONObject = state(), risk: Boolean = false) {
        val summary = fixture("ap_parity_summary")
        PilotHeader(state, summary, false, {}, {}, {})
        PilotTabs(0, 12) {}
        if (risk) PilotRisk(state) {}
        AutopilotBody(Pilot(summary, state), null, false, {}, {}, includeHeader = false)
    }

    @Test fun intro() = paparazzi.snapshot { Frame(body = { PilotIntroBody(8) {} }) }

    @Test fun enable() = paparazzi.snapshot {
        val initial = state().put("account", JSONObject.NULL).put("enabled", false)
        Frame(blur = true, body = { PilotIntroBody(8) {} }) {
            PilotEnableSheet(readOnlyApi(), initial, sessionAccount(), {}, {}, {})
        }
    }

    @Test fun pause() = paparazzi.snapshot {
        Frame(body = { Overview() }) { PilotPauseSheet(false, {}) {} }
    }

    @Test fun riskLatched() = paparazzi.snapshot { Frame(body = { Overview(riskState(false), risk = true) }) }
    @Test fun riskWait() = paparazzi.snapshot { Frame(body = { Overview(riskState(true), risk = true) }) }
    @Test fun riskReset() = paparazzi.snapshot {
        Frame(blur = true, body = { Overview(riskState(false), risk = true) }) {
            PilotRiskReset(readOnlyApi(), null, {}, {}, {})
        }
    }

    @Composable
    private fun Money(mode: String, newMoney: Boolean, amount: String, holdProgress: Float? = null) {
        val account = state().getJSONObject("account")
        val sheet = PilotMoneyForm(mode, newMoney, amount, account.getDouble("cash"),
            sessionAccount().getDouble("cash"), account.getDouble("total"))
        Frame(blur = true, body = { Overview() }) {
            PilotMoneyBody(sheet, {}, {}, {}, {}, {}, holdProgress)
        }
    }

    @Test fun moneyTransfer() = paparazzi.snapshot { Money("in", false, "52.26") }
    @Test fun moneyDeposit() = paparazzi.snapshot { Money("in", true, "500") }
    @Test fun moneyWithdraw() = paparazzi.snapshot { Money("out", false, "98.23") }
    @Test fun moneyWithdrawHold() = paparazzi.snapshot { Money("out", false, "98.23", holdProgress = .30f) }
}
