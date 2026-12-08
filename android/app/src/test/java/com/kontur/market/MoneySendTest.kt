package com.kontur.market

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** 3.17: money actions — one at a time, beyond the screen, and checked when the answer is lost. */
class MoneySendTest {
    private val owner = "https://a|anna"
    private lateinit var journal: MemoryPendingJournal
    private lateinit var work: CoroutineScope

    @Before fun setUp() {
        journal = MemoryPendingJournal()
        work = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        MoneySend.journal = journal
        MoneySend.scope = work
        MoneySend.online = { true }
        MoneySend.checkPauses = listOf(1L, 1L, 1L)
        MoneySend.settleMs = 0
        MoneySend.clock = System::currentTimeMillis
    }

    @After fun tearDown() {
        work.cancel()
        MoneySend.journal = null
        MoneySend.scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        MoneySend.checkPauses = listOf(1500L, 4000L, 8000L, 15_000L)
        MoneySend.settleMs = 15_000L
        MoneySend.online = { NetworkWatch.online }
    }

    private val summary = JSONObject().put("accounts", JSONArray().put(JSONObject().put("id", 7).put("kind", "main")))
    private fun now() = System.currentTimeMillis() / 1000.0
    private fun order(id: Int, created: Double = now(), amount: Double = 25.0) = JSONObject().put("id", id).put("token", "T")
        .put("side", "buy").put("type", "market").put("source", "manual").put("amount", amount).put("status", "filled")
        .put("created", created)
    private val buy = JSONObject().put("token", "T").put("side", "buy").put("type", "market").put("amount", 25.0)

    private fun reader(orders: () -> JSONArray, open: JSONArray = JSONArray(), activity: JSONArray = JSONArray()): suspend (String) -> Any = { path ->
        when {
            path == "/api/accounts/summary" -> summary
            path.startsWith("/api/account/orders") && path.endsWith("status=open") -> open
            path.startsWith("/api/account/orders") -> orders()
            path.startsWith("/api/account/activity") -> activity
            else -> error(path)
        }
    }

    @Test fun onlyMoneyGoesThroughTheQueue() {
        assertTrue(MoneySend.guards("/api/order"))
        assertTrue(MoneySend.guards("/api/order/cancel"))
        assertTrue(MoneySend.guards("/api/account/transfer"))
        assertTrue(MoneySend.guards("/api/copy/trade/update"))
        assertFalse(MoneySend.guards("/api/quote"))
        assertFalse(MoneySend.guards("/api/orders"))
        assertFalse(MoneySend.guards("/api/watch"))
    }

    @Test fun aLostAnswerIsFoundInTheOrders() = runBlocking {
        val answer = MoneySend.send(owner, "/api/order", buy, post = { _, _ -> throw SendUnknown("Сервер не ответил") },
            read = reader({ JSONArray().put(order(41)) }))
        assertEquals(41, (answer as JSONObject).getInt("id"))
        // the journal is empty again: nothing left to check at the next start
        assertTrue(journal.rows.isEmpty())
    }

    @Test fun anOlderOrLargerOrderIsNotTakenForIt() = runBlocking {
        val stale = order(1, created = now() - 600)
        val other = order(2, amount = 50.0)
        val error = runCatching {
            MoneySend.send(owner, "/api/order", buy, post = { _, _ -> throw SendUnknown("x") },
                read = reader({ JSONArray().put(stale).put(other) }))
        }.exceptionOrNull()
        assertTrue(error is ApiError && error !is SendUnknown)
        assertEquals("Заявка не дошла до сервера — связь оборвалась. Можно отправить ещё раз", error!!.message)
    }

    @Test fun whenTheCheckCannotTellItSaysSo() = runBlocking {
        val error = runCatching {
            MoneySend.send(owner, "/api/order", buy, post = { _, _ -> throw SendUnknown("x") },
                read = { throw ApiError("Нет связи") })
        }.exceptionOrNull()
        assertTrue(error is SendUnknown)
        assertTrue(error!!.message!!.contains("Посмотрите «Заявки» в портфеле"))
        // the autopilot's switch leaves no trace to look for
        val pilot = runCatching {
            MoneySend.send(owner, "/api/autopilot/enable", JSONObject().put("on", true), post = { _, _ -> throw SendUnknown("x") },
                read = reader({ JSONArray() }))
        }.exceptionOrNull()
        assertTrue(pilot is SendUnknown)
    }

    @Test fun aMissingAnswerIsBelievedOnlyAfterTheServerHadTime() = runBlocking {
        MoneySend.settleMs = 60_000
        MoneySend.checkPauses = listOf(1L, 1L)
        val reads = AtomicInteger()
        val error = runCatching {
            MoneySend.send(owner, "/api/order", buy, post = { _, _ -> throw SendUnknown("x") },
                read = reader({ reads.incrementAndGet(); JSONArray() }))
        }.exceptionOrNull()
        // too early to say «did not reach»: it could still be on its way
        assertTrue(error is SendUnknown)
        assertEquals(2, reads.get())
    }

    @Test fun moneyMovementsAndCancelsAreCheckedToo() = runBlocking {
        val moved = JSONArray().put(JSONObject().put("kind", "transfer_in").put("amount", 100.0).put("at", now()))
        val transfer = MoneySend.send(owner, "/api/account/transfer", JSONObject().put("id", 9).put("amount", 100.0),
            post = { _, _ -> throw SendUnknown("x") }, read = reader({ JSONArray() }, activity = moved))
        assertTrue((transfer as JSONObject).optBoolean("checked"))
        val deposit = runCatching {
            MoneySend.send(owner, "/api/account/deposit", JSONObject().put("amount", 100.0),
                post = { _, _ -> throw SendUnknown("x") }, read = reader({ JSONArray() }, activity = moved))
        }.exceptionOrNull()
        assertEquals("Пополнение не дошло до сервера — связь оборвалась. Деньги на месте, можно повторить", deposit!!.message)
        // a cancel went through when the order is no longer open
        val cancel = MoneySend.send(owner, "/api/order/cancel", JSONObject().put("id", 5),
            post = { _, _ -> throw SendUnknown("x") }, read = reader({ JSONArray() }, open = JSONArray().put(JSONObject().put("id", 6))))
        assertTrue((cancel as JSONObject).optBoolean("checked"))
    }

    @Test fun twoTapsSendOnceAndActionsGoInTurn() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val posts = mutableListOf<String>()
        val post: suspend (String, JSONObject) -> Any = { path, body ->
            synchronized(posts) { posts += path + body.optInt("id") }
            if (body.optInt("id") == 1) gate.await()
            JSONObject().put("status", "filled")
        }
        val read = reader({ JSONArray() })
        val first = async { MoneySend.send(owner, "/api/order", JSONObject().put("id", 1), post, read) }
        val twice = async { MoneySend.send(owner, "/api/order", JSONObject().put("id", 1), post, read) }
        delay(100)
        val second = async { MoneySend.send(owner, "/api/order/cancel", JSONObject().put("id", 2), post, read) }
        delay(100)
        // the second action waits for the first one to finish
        assertEquals(listOf("/api/order1"), synchronized(posts) { posts.toList() })
        gate.complete(Unit)
        first.await(); twice.await(); second.await()
        assertEquals(listOf("/api/order1", "/api/order/cancel2"), posts)
    }

    @Test fun closingTheScreenDoesNotCutTheSendOff() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val sent = CompletableDeferred<Unit>()
        val caller = launch {
            MoneySend.send(owner, "/api/order", buy, post = { _, _ -> gate.await(); sent.complete(Unit); JSONObject().put("status", "open") },
                read = reader({ JSONArray() }))
        }
        delay(100)
        val told = async { withTimeout(3000) { MoneySend.late.first() } }
        caller.cancelAndJoin()
        gate.complete(Unit)
        withTimeout(3000) { sent.await() }
        assertEquals("Заявка выставлена и ждёт цены", told.await())
    }

    @Test fun anActionLeftWhenTheAppClosedIsToldOnce() = runBlocking {
        val at = System.currentTimeMillis()
        journal.put(PendingMoney("a", owner, "/api/order", buy.toString(), at))
        journal.put(PendingMoney("b", owner, "/api/account/withdraw", JSONObject().put("amount", 5.0).toString(), at))
        journal.put(PendingMoney("c", "https://a|boris", "/api/order", buy.toString(), at))
        val said = MoneySend.recover(owner, reader({ JSONArray().put(order(3)) }))
        assertEquals(listOf("Заявка, отправленная перед закрытием приложения, прошла",
            "Вывод, отправленный перед закрытием приложения, не дошёл до сервера"), said)
        // another person's action stays for them
        assertEquals(setOf("c"), journal.rows.keys)
        // a server that cannot be asked now: kept for the next start
        journal.put(PendingMoney("d", owner, "/api/order", buy.toString(), at))
        assertTrue(MoneySend.recover(owner) { throw ApiError("Нет связи") }.isEmpty())
        assertTrue(journal.rows.containsKey("d"))
    }

    @Test fun outcomesAreSaidPlainly() {
        assertEquals("Перевод не дошёл до сервера — связь оборвалась. Деньги на месте, можно повторить",
            MoneySend.missingText("/api/account/transfer"))
        assertEquals("Связь оборвалась, и проверить, прошёл ли вывод, не удалось. Посмотрите движение денег в портфеле, прежде чем повторять",
            MoneySend.unknownText("/api/account/withdraw"))
        assertEquals("Пополнение выполнено", MoneySend.doneText("/api/account/deposit", null))
        assertEquals("Заявка не исполнена: Нет ликвидности",
            MoneySend.doneText("/api/order", JSONObject().put("status", "rejected").put("reason", "Нет ликвидности")))
    }
}

/** 3.17: the live channel — longer pauses while the server fails, none while there is no network, gone with the session. */
class LiveChannelTest {
    @Test fun pausesGrowToAMinute() {
        assertEquals(3000L, liveBackoff(0, 3000) { 0.0 })
        assertEquals(6000L, liveBackoff(1, 3000) { 0.0 })
        assertEquals(24_000L, liveBackoff(3, 3000) { 0.0 })
        assertEquals(60_000L, liveBackoff(9, 3000) { 0.0 })
        assertEquals(72_000L, liveBackoff(9, 3000) { 1.0 })
    }

    @Test fun aGoneSessionEndsTheChannel() = runBlocking {
        val server = LocalServer()
        val hits = AtomicInteger()
        server.createContext("/api/stream") { hits.incrementAndGet(); it.reply(401, "application/json", "{}") }
        val states = mutableListOf<LiveState>()
        try {
            val job = launch(Dispatchers.Default) {
                liveFeed("http://127.0.0.1:" + server.port, "/api/stream", reconnectDelayMs = 50,
                    onState = { synchronized(states) { states += it } }).collect {}
            }
            withTimeout(3000) { while (synchronized(states) { LiveState.SIGNED_OUT !in states }) delay(20) }
            delay(400)
            assertEquals(1, hits.get())
            job.cancelAndJoin()
        } finally {
            server.close()
        }
    }

    @Test fun noTriesWithoutANetwork() = runBlocking {
        val server = LocalServer()
        val hits = AtomicInteger()
        server.createContext("/api/stream") { hits.incrementAndGet(); it.reply(200, "text/event-stream", "event: notify\ndata: {}\n\n") }
        var online = false
        try {
            val got = CompletableDeferred<FeedMessage>()
            val job = launch(Dispatchers.Default) {
                liveFeed("http://127.0.0.1:" + server.port, "/api/stream", reconnectDelayMs = 5000, online = { online })
                    .collect { got.complete(it) }
            }
            delay(600)
            assertEquals(0, hits.get())
            online = true
            assertEquals("notify", withTimeout(3000) { got.await() }.kind)
            job.cancelAndJoin()
        } finally {
            server.close()
        }
    }

    @Test fun pricesRefreshTheMoneyAtMostEveryTenSeconds() {
        val session = RepoSession("https://a", "anna", null)
        session.onLive("prices", now = 100_000)
        session.onLive("prices", now = 105_000)
        assertEquals(1, session.accounts.stale.value)
        session.onLive("prices", now = 111_000)
        assertEquals(2, session.accounts.stale.value)
        session.onLive("autopilot")
        assertEquals(1, session.autopilotState.stale.value)
        assertEquals(2, session.accounts.stale.value)
    }
}

/** 3.17: the ticket's model — the preview, one send, the outcome. */
class TicketModelTest {
    @Test fun sendsOnceAndKeepsTheReasonOfAFailure() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val gate = CompletableDeferred<Unit>()
        val orders = AtomicInteger()
        var fail = false
        val model = TicketModel({ path, _ ->
            when (path) {
                "/api/quote" -> JSONObject().put("shares", 10)
                else -> { orders.incrementAndGet(); gate.await(); if (fail) throw ApiError("Недостаточно средств") else JSONObject().put("status", "filled").put("filled", 10.0).put("avg", .5) }
            }
        }, scope)
        try {
            assertFalse(model.ready())
            model.watchQuote(JSONObject(), {}, pauseMs = 0, everyMs = 60_000)
            withTimeout(3000) { while (model.quote == null) delay(10) }
            assertTrue(model.ready())
            var outcome: TicketResult? = null
            model.submit(JSONObject(), buy = true, onSignedOut = {}) { made, _ -> outcome = made }
            model.submit(JSONObject(), buy = true, onSignedOut = {}) { _, _ -> }
            delay(100)
            assertTrue(model.sending)
            gate.complete(Unit)
            withTimeout(3000) { while (model.sending) delay(10) }
            assertEquals(1, orders.get())
            assertNotNull(outcome)
            assertFalse(model.ready())
            model.again()
            fail = true
            var reason: String? = null
            model.submit(JSONObject(), buy = true, onSignedOut = {}) { _, why -> reason = why }
            withTimeout(3000) { while (reason == null) delay(10) }
            assertEquals("Недостаточно средств", model.sendError)
            // changing the order clears the reason
            model.formChanged()
            assertNull(model.sendError)
        } finally {
            scope.cancel()
        }
    }
}
