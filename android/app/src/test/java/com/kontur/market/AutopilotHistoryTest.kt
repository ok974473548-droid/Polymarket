package com.kontur.market

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.android.resources.Density
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import java.util.TimeZone

class AutopilotHistoryTest {
    private val serviceError = "Проверка: сервер временно недоступен"

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 824, screenHeight = 1678, density = Density.XHIGH),
        theme = "android:Theme.Material.NoActionBar",
        maxPercentDifference = 0.1,
    )

    private fun fixture(name: String) = javaClass.getResource("/fixtures/ap_parity_$name.json")!!.readText()
    private val now get() = JSONObject(fixture("summary")).getDouble("at")
    private val state get() = JSONObject(fixture("state"))

    private fun capture(content: @Composable () -> Unit) {
        val savedTimeZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            paparazzi.snapshot {
                CompositionLocalProvider(LocalStill provides true) {
                    NebulaTheme { Box(Modifier.fillMaxSize().background(Nb.bg)) { content() } }
                }
            }
        } finally {
            TimeZone.setDefault(savedTimeZone)
        }
    }

    private fun view(
        copies: Boolean = false,
        status: String = if (copies) "" else "open",
        reason: String? = null,
        details: String? = null,
        loading: Boolean = false,
        empty: Boolean = false,
        error: String? = null,
    ) {
        val rows = when {
            loading || error != null -> null
            empty -> emptyList()
            else -> JSONArray(fixture(if (copies) "events" else "bets")).list().filter { status == "" || it.optString("status") == status }
        }
        val market = rows?.firstOrNull { "bet${it.optInt("id")}" == details && it.optString("status") == "open" }
        val quote = market?.let { row ->
            val key = "${row.optInt("id")}:${row.optString("token_id")}:${row.optDouble("shares")}"
            mapOf(key to SalePreview(row.optDouble("shares"), 1.17))
        }.orEmpty()
        capture {
            val scroll = if (details == null) 0 else with(LocalDensity.current) { (if (copies) 130.dp else 125.dp).roundToPx() }
            val list = rememberLazyListState(if (details == null) 0 else if (copies) 2 else 1, scroll)
            PilotBetsBody(rows, error, state.getJSONObject("settings"), copies, status, reason, listOfNotNull(details), quote,
                {}, {}, {}, {}, {}, {}, {}, now, list)
        }
    }

    @Test fun betsOpen() = view()
    @Test fun betsOpenDetails() = view(details = "bet2")
    @Test fun betsClosed() = view(status = "closed")
    @Test fun betsClosedDetails() = view(status = "closed", details = "bet91")
    @Test fun betsAll() = view(status = "")
    @Test fun betsLoading() = view(loading = true)
    @Test fun betsEmpty() = view(empty = true)
    @Test fun betsError() = view(error = serviceError)

    @Test fun copies() = view(copies = true)
    @Test fun copiesDetails() = view(copies = true, details = "ev1")
    @Test fun copiesFilled() = view(copies = true, status = "filled")
    @Test fun copiesWaiting() = view(copies = true, status = "waiting")
    @Test fun copiesSkipped() = view(copies = true, status = "skipped")
    @Test fun copiesSkippedDetails() = view(copies = true, status = "skipped", details = "ev2")
    @Test fun copiesFailed() = view(copies = true, status = "failed")
    @Test fun copiesReason() = view(copies = true, status = "skipped", reason = "Цена ушла")
    @Test fun copiesLoading() = view(copies = true, loading = true)
    @Test fun copiesEmpty() = view(copies = true, empty = true)
    @Test fun copiesError() = view(copies = true, error = serviceError)

    @Test fun rulesSummary() = rules(0)
    @Test fun rulesDetails() = rules(4)
    @Test fun rulesComparison() = capture {
        Column(Modifier.padding(14.dp)) { BacktestComparison(state.getJSONObject("stats"), JSONObject(fixture("backtest")), null) }
    }
    @Test fun rulesBacktest() = backtest(response = JSONObject(fixture("backtest")))
    @Test fun rulesBacktestEmpty() = backtest(response = JSONObject().put("result", JSONObject.NULL))
    @Test fun rulesBacktestLoading() = backtest()
    @Test fun rulesBacktestError() = backtest(error = serviceError)
    @Test fun rulesBacktestRunning() = backtest(response = JSONObject(fixture("backtest")), running = true)

    private fun backtest(response: JSONObject? = null, error: String? = null, running: Boolean = false) = capture {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
            PilotBacktestBody(state, response, error, running, {}, now) {}
        }
    }

    private fun rules(index: Int) = capture {
        PilotPolicyBody(state, JSONObject(fixture("backtest")), null, {}, {}, {}, rememberLazyListState(index)) {}
    }

    @Test fun rulesDeposit() = money(AccountMoneyAction.Deposit, "100")
    @Test fun rulesWithdraw() = money(AccountMoneyAction.Withdraw, "25")
    @Test fun rulesWithdrawHold() = money(AccountMoneyAction.Withdraw, "25", hold = .25f)
    @Test fun rulesDepositError() = money(AccountMoneyAction.Deposit, "100", error = "Проверка: операция отклонена")
    @Test fun rulesWithdrawError() = money(AccountMoneyAction.Withdraw, "25", error = "Проверка: операция отклонена")
    @Test fun rulesDepositDraftRestored() = restoredMoney(AccountMoneyAction.Deposit, "100")
    @Test fun rulesWithdrawDraftRestored() = restoredMoney(AccountMoneyAction.Withdraw, "25")

    private fun money(action: AccountMoneyAction, amount: String, error: String? = null, hold: Float? = null) = capture {
        AccountMoneyDialogBody(action, amount, error, sending = false, close = {}, onAmount = {}, holdProgress = hold) {}
    }

    private fun restoredMoney(action: AccountMoneyAction, amount: String) {
        val drafts = AccountMoneyDrafts()
        drafts.update(action, accountId = 2, amount = amount, now = 10)
        money(action, drafts.amount(action, accountId = 2, now = 1_000))
    }

    @Test fun accountAmountDraftExpiresAndStaysWithItsActionAndAccount() {
        val drafts = AccountMoneyDrafts()
        drafts.update(AccountMoneyAction.Deposit, 2, "100", now = 10)
        assertEquals("", drafts.amount(AccountMoneyAction.Withdraw, 2, now = 30))
        assertEquals("", drafts.amount(AccountMoneyAction.Deposit, 3, now = 30))
        assertEquals("100", drafts.amount(AccountMoneyAction.Deposit, 2, now = 600_009))
        assertEquals("", drafts.amount(AccountMoneyAction.Deposit, 2, now = 600_010))
    }

    @Test fun accountAmountRequestsUseExplicitAccountAndValidateMinimum() = runBlocking {
        val requests = mutableListOf<Pair<String, JSONObject>>()
        val api = object : Api(paparazzi.context) {
            override suspend fun post(path: String, body: JSONObject): Any {
                requests += path to body
                return JSONObject()
            }
        }
        api.sendAccountMoney(AccountMoneyAction.Deposit, 2, 100.0)
        api.sendAccountMoney(AccountMoneyAction.Withdraw, 2, 25.0)
        api.sendAccountMoney(AccountMoneyAction.Deposit, null, 100.0)
        assertEquals(listOf("/api/account/deposit", "/api/account/withdraw", "/api/account/deposit"), requests.map { it.first })
        assertEquals(listOf(100.0, 25.0, 100.0), requests.map { it.second.getDouble("amount") })
        assertEquals(2, requests[0].second.getInt("id"))
        assertEquals(2, requests[1].second.getInt("id"))
        assertFalse(requests[2].second.has("id"))
        assertFalse(runCatching { api.sendAccountMoney(AccountMoneyAction.Withdraw, 2, .99) }.isSuccess)
        assertEquals(3, requests.size)
    }
}
