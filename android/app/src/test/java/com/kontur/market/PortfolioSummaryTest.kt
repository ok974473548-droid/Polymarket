package com.kontur.market

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.android.resources.Density
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PortfolioSummaryTest {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 824, screenHeight = 1678, density = Density.XHIGH),
        theme = "android:Theme.Material.NoActionBar",
        maxPercentDifference = .1,
    )

    private fun fixture(name: String) = javaClass.getResource("/fixtures/$name.json")!!.readText()
    private val accounts get() = JSONObject(fixture("accounts")).getJSONArray("accounts").list()
    private val parity get() = JSONObject(fixture("portfolio_parity"))
    private val serviceError = "Проверка: сервер временно недоступен"
    private val moneyError = "Проверка: операция отклонена"

    private fun capture(content: @Composable () -> Unit) = paparazzi.snapshot {
        CompositionLocalProvider(LocalStill provides true) {
            NebulaTheme { Box(Modifier.fillMaxSize().background(Nb.bg)) { content() } }
        }
    }

    private fun view(accountId: Int? = 1, start: Int = 0, error: String? = null) {
        val all = accounts
        val account = all.firstOrNull { it.optInt("id") == accountId }
        val positions = JSONArray(fixture("positions")).list().takeIf { accountId == 1 }.orEmpty()
        val history = parity.getJSONObject("history").optJSONObject(accountId.toString())?.optJSONArray("1w")
        capture {
            val loadedHistory = Loaded<JSONArray>().apply { data = history }
            val loadedRows = Loaded<List<JSONObject>>().apply { data = positions }
            PortfolioAccountBody(all, account, 2, error, {}, "1w", {}, loadedHistory, "positions", {}, "open", {}, loadedRows,
                {}, {}, {}, {}, null, {}, list = rememberLazyListState(start))
        }
    }

    @Test fun main() = view()
    @Test fun selectedAccount() = view(start = 2)
    @Test fun autopilotAccount() = view(accountId = 2, start = 2)
    @Test fun copyAccount() = view(accountId = 3, start = 2)
    @Test fun breakdown() = view(start = 5)
    @Test fun aggregateExplanation() = capture {
        Box(Modifier.padding(horizontal = 14.dp, vertical = 40.dp)) { PortfolioAggregateCard(accounts, initiallyExpanded = true) }
    }
    @Test fun loading() = view(accountId = null)
    @Test fun missingMain() = view(accountId = null, error = "Основной счёт не найден")
    @Test fun error() = view(accountId = null, error = serviceError)

    @Test fun deposit() = accountMoney(AccountMoneyAction.Deposit, "100")
    @Test fun depositError() = accountMoney(AccountMoneyAction.Deposit, "100", error = moneyError)
    @Test fun depositDraftRestored() = accountMoney(AccountMoneyAction.Deposit, restored(AccountMoneyAction.Deposit, "100"))
    @Test fun withdraw() = accountMoney(AccountMoneyAction.Withdraw, "25")
    @Test fun withdrawHold() = accountMoney(AccountMoneyAction.Withdraw, "25", hold = .25f)
    @Test fun withdrawError() = accountMoney(AccountMoneyAction.Withdraw, "25", error = moneyError)
    @Test fun withdrawDraftRestored() = accountMoney(AccountMoneyAction.Withdraw, restored(AccountMoneyAction.Withdraw, "25"))

    private fun restored(action: AccountMoneyAction, amount: String): String {
        val drafts = AccountMoneyDrafts()
        drafts.update(action, accountId = null, amount = amount, now = 100)
        return drafts.amount(action, accountId = null, now = 200)
    }

    private fun accountMoney(action: AccountMoneyAction, amount: String, error: String? = null, hold: Float? = null) = capture {
        AccountMoneyDialogBody(action, amount, error, sending = false, close = {}, onAmount = {}, holdProgress = hold) {}
    }

    @Test fun summaryPreservesServerTotalsWithoutCountingRepeatedAccounts() {
        val all = accounts
        val total = aggregatePortfolioAccounts(listOf(all[1]) + all)
        assertEquals(3, total.count)
        assertEquals(979.458228, total.total, .000001)
        assertEquals("$979,46", portfolioMoney(total.total))
        assertEquals(450.983993, total.cash, .000001)
        assertEquals(490.809155, total.positions, .000001)
        assertEquals(514.350927, total.invested, .000001)
        assertEquals(-23.541772, total.profit, .000001)
    }

    @Test fun summaryRejectsMissingMainAndUnknownValues() {
        val all = accounts
        assertTrue(runCatching { aggregatePortfolioAccounts(all.drop(1)) }.isFailure)
        val unknown = JSONObject(all[1].toString()).apply { put("cash", JSONObject.NULL) }
        assertEquals("Неизвестный показатель cash счёта 2", runCatching { aggregatePortfolioAccounts(listOf(all[0], unknown)) }.exceptionOrNull()?.message)
    }
}
