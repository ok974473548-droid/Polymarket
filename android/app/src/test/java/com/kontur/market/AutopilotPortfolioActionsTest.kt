package com.kontur.market

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AutopilotPortfolioActionsTest {
    private val ui = BrowseSearchTestDriver(virtualDelay = true)

    @get:Rule
    val paparazzi = ui.paparazzi

    @Test
    fun saleOnlySubmitsCurrentQuoteAndRetainsAmountAfterOrderError() {
        val firstOrder = CompletableDeferred<JSONObject>()
        var closeCount = 0
        var freshQuoteCount = 0
        val api = FixtureApi { path, body ->
            val shares = body.getDouble("shares")
            when (path) {
                "/api/quote" -> {
                    if (shares == 3.5 && ++freshQuoteCount == 1) throw ApiError("Нет котировки")
                    JSONObject().put("receive", shares * .5).put("avg", .5)
                }
                "/api/order" -> firstOrder.await()
                else -> error("Unexpected endpoint $path")
            }
        }
        val row = JSONObject().put("title", "Тестовый рынок").put("outcome", "Yes")
            .put("shares", 10).put("token", "sale-token").put("condition", "sale-condition")
        val input = "Акции (у вас ${portfolioShares(10.0)})"
        val sell = "Продать по рынку"
        ui.interact({ PortfolioSale(api, 14, row, { closeCount++ }, { error("Unexpected sale") }, { error("Signed out") }) },
            { it.visible("Рассчитываем продажу…") && it.disabled(sell) },
            {
                if (!it.visible("Вы получите")) false else {
                    assertTrue(it.write(input, "3,5"))
                    assertTrue(it.click(sell))
                    assertTrue(api.bodies("/api/order").isEmpty())
                    true
                }
            },
            {
                if (!it.visible("Нет котировки")) false else {
                    assertEquals("3,5", it.editable(input))
                    assertTrue(it.disabled(sell))
                    it.clickTwice("Повторить расчёт")
                }
            },
            { it.visible("Вы получите") && !it.disabled(sell) && it.finishInput(input) },
            {
                assertTrue("Готово на клавиатуре не отправляет продажу", api.bodies("/api/order").isEmpty())
                it.clickTwice(sell)
            },
            {
                if (!it.disabled("25%")) false else {
                    assertTrue(it.disabled(input))
                    assertTrue(it.disabled(sell))
                    assertEquals(1, api.bodies("/api/order").size)
                    firstOrder.completeExceptionally(ApiError("Не удалось продать"))
                }
            },
            {
                if (!it.visible("Не удалось продать")) false else {
                    assertEquals("3,5", it.editable(input))
                    assertFalse(it.disabled(sell))
                    true
                }
            },
        )
        assertEquals(0, closeCount)
        assertEquals(listOf(10.0, 3.5, 3.5), api.bodies("/api/quote").map { it.getDouble("shares") })
        val placed = api.bodies("/api/order").single()
        assertEquals(3.5, placed.getDouble("shares"), 0.0)
        assertEquals(14, placed.getInt("account"))
        assertEquals("sale-token", placed.getString("token"))
        assertEquals("sale-condition", placed.getString("condition"))
    }

    @Test
    fun cancellationSurvivesBackAndRetriesSameOrderAfterFailure() {
        val firstCancel = CompletableDeferred<JSONObject>()
        val api = FixtureApi { path, _ ->
            check(path == "/api/order/cancel")
            firstCancel.await()
        }
        var closed = 0
        var underlyingBack = 0
        val dispatcher = object : OnBackPressedDispatcherOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val onBackPressedDispatcher = OnBackPressedDispatcher(Runnable { underlyingBack++ })
        }
        val order = JSONObject().put("id", 42)
        ui.interact({
            CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides dispatcher) {
                PortfolioCancelOrder(api, order, { closed++ }, { error("Unexpected successful cancellation") }, { error("Signed out") })
            }
        },
            {
                if (!it.clickTwice("Отменить заявку")) false else {
                    dispatcher.onBackPressedDispatcher.onBackPressed()
                    true
                }
            },
            {
                if (!it.visible("Отменяем…")) false else {
                    assertTrue(it.disabled("Отменяем…"))
                    assertTrue(it.disabled("Отмена"))
                    assertEquals(0, closed)
                    assertEquals(0, underlyingBack)
                    assertEquals(1, api.bodies("/api/order/cancel").size)
                    firstCancel.completeExceptionally(ApiError("Отмена недоступна"))
                }
            },
            { it.visible("Отмена недоступна") && it.click("Отменить заявку") },
            { it.visible("Отмена недоступна") && api.bodies("/api/order/cancel").size == 2 },
        )
        assertEquals(0, closed)
        assertEquals(listOf(42, 42), api.bodies("/api/order/cancel").map { it.getInt("id") })
    }

    @Test
    fun autopilotEnableRestoresDraftAndPreventsDuplicateSubmission() {
        val enable = CompletableDeferred<JSONObject>()
        val api = FixtureApi { path, _ ->
            when (path) {
                "/api/autopilot/settings" -> JSONObject()
                "/api/autopilot/enable" -> enable.await()
                else -> error("Unexpected endpoint $path")
            }
        }
        val data = JSONObject().put("settings", JSONObject().put("active_count", 3))
        val account = JSONObject().put("cash", 200)
        var mounted by mutableStateOf(true)
        val budget = "Бюджет, $"
        val count = "Игроков в составе"
        ui.interact({
            val holder = rememberSaveableStateHolder()
            if (mounted) holder.SaveableStateProvider("enable-autopilot") {
                PilotEnableSheet(api, data, account, { error("Unexpected close") }, { error("Unexpected enable") }, { error("Signed out") })
            } else Text("Экран пересоздаётся")
        },
            { it.write(budget, "37,5") && it.click("$count, 3") },
            { it.click("8", Role.RadioButton) },
            {
                if (!it.visible("$count, 8")) false else {
                    assertEquals("37,5", it.editable(budget))
                    mounted = false
                    true
                }
            },
            {
                if (!it.visible("Экран пересоздаётся")) false else {
                    mounted = true
                    true
                }
            },
            {
                if (!it.visible("Включить")) false else {
                    assertTrue(it.visible("$count, 8"))
                    assertEquals("37,5", it.editable(budget))
                    assertTrue(api.posts.isEmpty())
                    it.clickTwice("Включить")
                }
            },
            {
                if (!it.disabled("Включить")) false else {
                    assertTrue(it.disabled(budget))
                    assertTrue(it.disabled("$count, 8"))
                    assertEquals(1, api.bodies("/api/autopilot/enable").size)
                    enable.completeExceptionally(ApiError("Не удалось запустить автопилот"))
                }
            },
            {
                if (!it.visible("Не удалось запустить автопилот")) false else {
                    assertEquals("37,5", it.editable(budget))
                    assertTrue(it.visible("$count, 8"))
                    assertFalse(it.disabled("Включить"))
                    true
                }
            },
        )
        assertEquals(8, api.bodies("/api/autopilot/settings").single().getInt("active_count"))
        val request = api.bodies("/api/autopilot/enable").single()
        assertTrue(request.getBoolean("on"))
        assertEquals(37.5, request.getDouble("budget"), 0.0)
    }

    @Test
    fun compactWithdrawalKeepsTheActionInBoundsAndImeDoneDoesNotMoveMoney() {
        val api = FixtureApi { _, _ -> throw ApiError("Операция отклонена") }
        val drafts = AccountMoneyDrafts()
        val field = "Сумма, $"
        val withdraw = AccountMoneyAction.Withdraw
        ui.interact({
            val density = LocalDensity.current
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.size(320.dp, 340.dp)) {
                    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.5f)) {
                        AccountMoneyDialog(api, withdraw, 17, drafts, {}, {}, {})
                    }
                }
            }
        },
            { it.disabled(withdraw.button) && it.click(field) },
            { it.focused(field) && it.write(field, "0,99") },
            { it.disabled(withdraw.button) && it.visible("Введите сумму от 1 $.") && it.write(field, "12,34") },
            {
                if (it.disabled(withdraw.button)) false else {
                    val button = requireNotNull(it.bounds(withdraw.button))
                    val heading = requireNotNull(it.bounds(withdraw.title))
                    assertTrue(heading.top >= 0f && heading.bottom < button.top)
                    assertTrue(button.height >= 48f && button.bottom <= 340f)
                    it.finishInput(field)
                }
            },
            {
                assertTrue(api.posts.isEmpty())
                it.click(withdraw.button)
            },
            { it.visible("Операция отклонена") },
        )
        val request = api.bodies("/api/account/withdraw").single()
        assertEquals(12.34, request.getDouble("amount"), 0.0)
        assertEquals(17, request.getInt("id"))
    }

    @Test
    fun autopilotMoneyRestoresSourceAndAmountAndKeepsThemAfterFailure() {
        val deposit = CompletableDeferred<JSONObject>()
        val api = FixtureApi { path, _ ->
            check(path == "/api/account/deposit")
            deposit.await()
        }
        val autopilot = JSONObject().put("id", 17).put("cash", 60).put("total", 200)
        val main = JSONObject().put("cash", 250)
        var mounted by mutableStateOf(true)
        val input = "Сумма, $"
        val submit = "Пополнить автопилот"
        ui.interact({
            val holder = rememberSaveableStateHolder()
            if (mounted) holder.SaveableStateProvider("autopilot-money") {
                PilotMoneySheet(api, autopilot, main, "in", { error("Unexpected close") }, { error("Unexpected deposit") },
                    { error("Signed out") })
            } else Text("Экран пересоздаётся")
        },
            { it.click("Новые виртуальные", Role.RadioButton) },
            { it.disabled(submit) && it.write(input, "1000000000,01") },
            { it.disabled(submit) && it.visible("Максимальная сумма — 1 млрд $.") && it.write(input, "12,34") },
            { !it.disabled(submit) && it.finishInput(input) },
            {
                if (it.editable(input) != "12,34") false else {
                    assertTrue(api.posts.isEmpty())
                    mounted = false
                    true
                }
            },
            {
                if (!it.visible("Экран пересоздаётся")) false else {
                    mounted = true
                    true
                }
            },
            {
                if (!it.visible("Деньги автопилота")) false else {
                    assertEquals("12,34", it.editable(input))
                    assertTrue(it.visible(submit))
                    it.clickTwice(submit)
                }
            },
            {
                if (!it.disabled(submit)) false else {
                    assertTrue(it.disabled(input))
                    assertEquals(1, api.bodies("/api/account/deposit").size)
                    deposit.completeExceptionally(ApiError("Пополнение недоступно"))
                }
            },
            {
                if (!it.visible("Пополнение недоступно")) false else {
                    assertEquals("12,34", it.editable(input))
                    assertFalse(it.disabled(submit))
                    true
                }
            },
        )
        val request = api.bodies("/api/account/deposit").single()
        assertEquals(17, request.getInt("id"))
        assertEquals(12.34, request.getDouble("amount"), 0.0)
    }

    @Test
    fun portfolioSaleDraftWaitsForMatchingCurrentAccountAndPosition() {
        val api = FixtureApi { path, _ ->
            assertEquals("/api/quote", path)
            JSONObject().put("receive", 1.25)
        }
        val original = saleRow("Первоначальная позиция", "sale-condition", 10)
        val refreshed = saleRow("Актуальная позиция", "sale-condition", 8)
        val other = saleRow("Другой контракт", "other-condition", 60)
        var account by mutableStateOf<Int?>(14)
        var loaded by mutableStateOf(true)
        var rows by mutableStateOf<List<JSONObject>?>(listOf(original))
        var mounted by mutableStateOf(true)
        ui.interact({
            val holder = rememberSaveableStateHolder()
            if (mounted) holder.SaveableStateProvider("portfolio-sale") {
                val draft = rememberSaveable(saver = PortfolioSaleDraft.Saver) { PortfolioSaleDraft() }
                Box {
                    NbSheetButton(if (draft.target == null) "Продать позицию из списка" else "Черновик открыт") {
                        draft.open(14, original)
                    }
                    PortfolioSaleDraftSheet(draft, api, account, loaded, rows, { error("Unexpected order") }, { error("Signed out") })
                }
            } else Text("Пересоздаётся")
        },
            { it.click("Продать позицию из списка") },
            { it.write("Акции (у вас ${portfolioShares(10.0)})", "2,5") },
            {
                if (it.editable("Акции (у вас ${portfolioShares(10.0)})") != "2,5") false else {
                    mounted = false
                    true
                }
            },
            {
                if (!it.visible("Пересоздаётся")) false else {
                    account = null
                    rows = null
                    loaded = false
                    mounted = true
                    true
                }
            },
            {
                if (!it.visible("Черновик открыт")) false else {
                    assertFalse(it.visible("Продать позицию"))
                    account = 14
                    rows = listOf(other, refreshed)
                    loaded = true
                    true
                }
            },
            {
                if (!it.visible("Вы получите")) false else {
                    assertTrue(it.visible("Актуальная позиция · Да"))
                    assertEquals("2,5", it.editable("Акции (у вас ${portfolioShares(8.0)})"))
                    assertTrue(api.bodies("/api/order").isEmpty())
                    val quote = api.bodies("/api/quote").last()
                    assertEquals(2.5, quote.getDouble("shares"), 0.0)
                    assertEquals("sale-condition", quote.getString("condition"))
                    mounted = false
                    true
                }
            },
            {
                if (!it.visible("Пересоздаётся")) false else {
                    account = 22
                    mounted = true
                    true
                }
            },
            { it.visible("Продать позицию из списка") && !it.visible("Продать позицию") },
        )
        assertTrue(api.bodies("/api/order").isEmpty())
    }

    @Test
    fun portfolioSaleAlreadySubmittedDoesNotReopenAfterRecreation() {
        val order = CompletableDeferred<JSONObject>()
        val api = FixtureApi { path, _ ->
            when (path) {
                "/api/quote" -> JSONObject().put("receive", 5)
                "/api/order" -> order.await()
                else -> error("Unexpected endpoint $path")
            }
        }
        val position = saleRow("Открытая позиция", "sale-condition", 10)
        var mounted by mutableStateOf(true)
        ui.interact({
            val holder = rememberSaveableStateHolder()
            if (mounted) holder.SaveableStateProvider("portfolio-sale") {
                val draft = rememberSaveable(saver = PortfolioSaleDraft.Saver) { PortfolioSaleDraft() }
                Box {
                    NbSheetButton(if (draft.target == null) "Продать позицию из списка" else "Черновик открыт") {
                        draft.open(14, position)
                    }
                    PortfolioSaleDraftSheet(draft, api, 14, true, listOf(position), { error("Unexpected order") }, { error("Signed out") })
                }
            } else Text("Пересоздаётся")
        },
            { it.click("Продать позицию из списка") },
            { it.write("Акции (у вас ${portfolioShares(10.0)})", "2,5") },
            { it.visible("Вы получите") && it.clickTwice("Продать по рынку") },
            {
                if (!it.disabled("Продать по рынку")) false else {
                    assertEquals(1, api.bodies("/api/order").size)
                    mounted = false
                    true
                }
            },
            {
                if (!it.visible("Пересоздаётся")) false else {
                    mounted = true
                    true
                }
            },
            { it.visible("Продать позицию из списка") && !it.visible("Продать позицию") && it.click("Продать позицию из списка") },
            { it.editable("Акции (у вас ${portfolioShares(10.0)})") == "10" && it.visible("Вы получите") },
        )
        assertEquals(1, api.bodies("/api/order").size)
        assertEquals(listOf(2.5, 10.0), api.bodies("/api/quote").map { it.getDouble("shares") })
    }

    private fun saleRow(title: String, condition: String, shares: Int) = JSONObject().put("title", title).put("outcome", "Yes")
        .put("shares", shares).put("token", "sale-token").put("condition", condition)

    private inner class FixtureApi(private val response: suspend (String, JSONObject) -> Any) : Api(paparazzi.context) {
        val posts = mutableListOf<Pair<String, JSONObject>>()

        override suspend fun get(path: String): Any {
            check(path == "/api/session")
            return JSONObject().put("account", JSONObject().put("cash", 250))
        }

        override suspend fun post(path: String, body: JSONObject): Any {
            posts += path to JSONObject(body.toString())
            return response(path, body)
        }

        fun bodies(path: String) = posts.filter { it.first == path }.map { it.second }
    }
}
