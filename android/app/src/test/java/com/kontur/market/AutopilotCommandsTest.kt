package com.kontur.market

import app.cash.paparazzi.Paparazzi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AutopilotCommandsTest {
    @get:Rule
    val paparazzi = Paparazzi()

    private val address = "0x1111111111111111111111111111111111111111"

    @Test
    fun firstEnableSavesCountBeforeFundingAndStopsIfSettingsFail() = runBlocking {
        val calls = mutableListOf<Pair<String, JSONObject>>()
        enablePilotWithBudget(12, 125.25) { path, body ->
            calls += path to body
            JSONObject()
        }
        assertEquals(listOf("/api/autopilot/settings", "/api/autopilot/enable"), calls.map { it.first })
        assertEquals(12, calls[0].second.getInt("active_count"))
        assertEquals(1, calls[0].second.length())
        assertTrue(calls[1].second.getBoolean("on"))
        assertEquals(125.25, calls[1].second.getDouble("budget"), 0.0)
        calls.clear()
        val error = runCatching {
            enablePilotWithBudget(12, 125.25) { path, body ->
                calls += path to body
                throw ApiError("Не удалось сохранить настройки")
            }
        }.exceptionOrNull()
        assertTrue(error is ApiError)
        assertEquals(listOf("/api/autopilot/settings"), calls.map { it.first })
    }

    @Test
    fun transferAndWithdrawAlwaysTargetTheAutopilotAccount() = runBlocking {
        val calls = mutableListOf<Pair<String, JSONObject>>()
        val post: suspend (String, JSONObject) -> Any = { route, body ->
            calls += route to body
            JSONObject()
        }
        movePilotMoney(37, 25.75, withdraw = false, newMoney = false, post = post)
        movePilotMoney(37, 10.25, withdraw = true, newMoney = false, post = post)
        movePilotMoney(37, 50.0, withdraw = false, newMoney = true, post = post)
        assertEquals(listOf("/api/account/transfer", "/api/account/withdraw", "/api/account/deposit"), calls.map { it.first })
        assertEquals(listOf(37, 37, 37), calls.map { it.second.getInt("id") })
        assertEquals(listOf(25.75, 10.25, 50.0), calls.map { it.second.getDouble("amount") })
    }

    @Test
    fun playerActionsAndBothRiskResetScopesSendTheExpectedWallet() = runBlocking {
        val calls = mutableListOf<Pair<String, JSONObject>>()
        val post: suspend (String, JSONObject) -> Any = { route, body ->
            calls += route to body
            JSONObject().put("card", JSONObject().put("state", "active"))
        }
        postPilotPlayerAction(address, "bench", post)
        val restored = postPilotPlayerAction(address, "restore", post)
        postPilotRiskReset(address, post)
        postPilotRiskReset(null, post)
        assertEquals("active", restored?.optJSONObject("card")?.optString("state"))
        assertEquals(listOf("/api/autopilot/action", "/api/autopilot/action", "/api/autopilot/risk/reset",
            "/api/autopilot/risk/reset"), calls.map { it.first })
        assertEquals(listOf("bench", "restore"), calls.take(2).map { it.second.getString("action") })
        assertEquals(listOf(address, address, address), calls.take(3).map { it.second.getString("wallet") })
        assertEquals(1, calls[2].second.length())
        assertEquals(0, calls[3].second.length())
    }

    @Test
    fun repeatedReviewDoesNotSubmitWhileTheFirstRequestIsInFlight() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val requests = mutableListOf<Pair<String, JSONObject>>()
        val api = object : Api(paparazzi.context) {
            override suspend fun post(path: String, body: JSONObject): Any {
                requests += path to body
                release.await()
                return JSONObject().put("ok", true)
            }
        }
        val submission = TeamSubmission()
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            assertTrue(submission.send(api, "", "review") { assertEquals(true, it?.optBoolean("ok")) })
        }
        assertFalse(submission.send(api, "", "review") { error("Duplicate request completed") })
        release.complete(Unit)
        first.join()
        assertFalse(submission.sending)
        assertEquals(1, requests.size)
        assertEquals("/api/autopilot/review", requests.single().first)
        assertEquals(0, requests.single().second.length())
    }
}
