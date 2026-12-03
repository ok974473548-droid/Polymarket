package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import java.util.TimeZone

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
    private fun Frame(
        blur: Boolean = false,
        toolbarOn: Boolean? = null,
        pauseNotice: String? = null,
        capsule: PilotCapsulePresentation? = null,
        body: @Composable ColumnScope.() -> Unit,
        sheet: @Composable () -> Unit = {},
    ) {
        CompositionLocalProvider(LocalStill provides true) {
            NebulaTheme {
                Box(Modifier.fillMaxSize().background(Nb.bg)) {
                    SiteDockHost(Tab.AUTOPILOT, {}, {}, modifier = Modifier.fillMaxSize().then(if (blur) Modifier.blur(7.dp) else Modifier)
                        .background(Brush.verticalGradient(listOf(Color(0xFF291931), Nb.bg, Nb.bg)))) {
                        Box(Modifier.fillMaxSize()) {
                            Column(Modifier.fillMaxSize()) {
                                PilotSiteTop("Тестовый пользователь", capsule != null, {}, {}, {}, {})
                                Column(Modifier.fillMaxWidth().weight(1f), content = body)
                                toolbarOn?.let { enabled ->
                                    PilotToolbar(enabled, false, {}, {}, {}, {}, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp))
                                }
                            }
                            pauseNotice?.let { PilotPauseNotice(it, Modifier.align(Alignment.BottomCenter).padding(bottom = 66.dp)) }
                            if (capsule != null) Box(Modifier.fillMaxWidth().padding(top = 5.dp, end = 52.dp)) {
                                AutopilotCapsule(capsule.summary, capsule.period, capsule.account, capsule.expanded, capsule.copy, {}, {})
                            }
                        }
                    }
                    sheet()
                }
            }
        }
    }

    @Composable
    private fun Overview(
        state: JSONObject = state(), risk: Boolean = false, undo: Boolean? = null, hold: Boolean = false, scrolled: Boolean = false,
    ) {
        val summary = fixture("ap_parity_summary")
        if (!scrolled) {
            PilotHeader(state, summary, false, {}, {}, {}, holdPreview = hold)
            undo?.let { PilotUndoNotice(it, 5, false) {} }
            PilotTabs(0, 12) {}
            if (risk) PilotRisk(state) {}
        } else Gap(19)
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
    @Test fun pauseHold() = paparazzi.snapshot { Frame(toolbarOn = true, body = { Overview(hold = true) }) }
    @Test fun paused() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val state = state().put("enabled", false).put("resume_at", fixture("ap_parity_summary").getLong("at") + 3600)
            paparazzi.snapshot { Frame(toolbarOn = false, pauseNotice = "Пауза до ср 12:14", body = { Overview(state) }) }
        } finally {
            TimeZone.setDefault(original)
        }
    }
    @Test fun pauseUndo() = paparazzi.snapshot {
        Frame(toolbarOn = false, body = { Overview(state().put("enabled", false), undo = false) })
    }
    @Test fun pauseUndone() = paparazzi.snapshot { Frame(toolbarOn = true, body = { Overview(undo = true) }) }

    @Test fun riskLatched() = paparazzi.snapshot { Frame(toolbarOn = true, body = { Overview(riskState(false), risk = true) }) }
    @Test fun riskWait() = paparazzi.snapshot { Frame(toolbarOn = true, body = { Overview(riskState(true), risk = true) }) }
    @Test fun riskReset() = paparazzi.snapshot {
        Frame(blur = true, body = { Overview(riskState(false), risk = true) }) {
            PilotRiskReset(readOnlyApi(), null, {}, {}, {})
        }
    }

    @Composable
    private fun ScrolledRisk(expanded: Boolean) {
        val state = riskState(waiting = false)
        val capsule = PilotCapsulePresentation(fixture("ap_parity_summary"), "all", state.getJSONObject("account"), expanded, null)
        Frame(toolbarOn = true, capsule = capsule, body = { Overview(state, scrolled = true) })
    }

    @Test fun riskScrolled() = paparazzi.snapshot { ScrolledRisk(false) }
    @Test fun riskCapsule() = paparazzi.snapshot { ScrolledRisk(true) }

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
