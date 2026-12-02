package com.kontur.market

import app.cash.paparazzi.Paparazzi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SiteSessionCommandsTest {
    @get:Rule
    val paparazzi = Paparazzi()

    @Test
    fun sessionWritesUseSitePayloadsSuppressDuplicatesAndRecoverFromFailure() = runBlocking {
        val finishLogin = CompletableDeferred<Unit>()
        val finishSetup = CompletableDeferred<Unit>()
        val requests = mutableListOf<Pair<String, JSONObject>>()
        val loginError = ApiError("Неверный логин или пароль")
        val api = object : Api(paparazzi.context) {
            var loginAttempts = 0

            override suspend fun post(path: String, body: JSONObject): Any {
                requests += path to body
                when (path) {
                    "/api/auth/login" -> {
                        loginAttempts++
                        finishLogin.await()
                        if (loginAttempts == 1) throw loginError
                    }
                    "/api/auth/setup" -> finishSetup.await()
                    "/api/auth/logout" -> throw SignedOut()
                    else -> error("Unexpected fixture request")
                }
                return JSONObject().put("ok", true)
            }
        }
        val commands = SiteSessionCommands(api)
        val login = async(start = CoroutineStart.UNDISPATCHED) {
            runCatching { commands.login(" fixture ", " first-passphrase ") }
        }
        assertTrue(commands.sending.value)
        assertFalse(commands.login("fixture", "second-passphrase"))
        assertEquals(1, requests.size)
        finishLogin.complete(Unit)
        assertSame(loginError, login.await().exceptionOrNull())
        assertFalse(commands.sending.value)
        assertTrue(commands.login("fixture", "correct-passphrase"))

        val setup = async(start = CoroutineStart.UNDISPATCHED) { commands.setup("new-fixture", "new-passphrase") }
        assertTrue(commands.sending.value)
        assertFalse(commands.setup("other-fixture", "other-passphrase"))
        assertEquals(3, requests.size)
        finishSetup.complete(Unit)
        assertTrue(setup.await())
        assertTrue(runCatching { commands.logout() }.exceptionOrNull() is SignedOut)
        assertFalse(commands.sending.value)

        assertEquals(listOf("/api/auth/login", "/api/auth/login", "/api/auth/setup", "/api/auth/logout"),
            requests.map { it.first })
        val bodies = requests.map { it.second }
        assertEquals("fixture", bodies[0].getString("username"))
        assertEquals(" first-passphrase ", bodies[0].getString("password"))
        assertEquals("correct-passphrase", bodies[1].getString("password"))
        assertEquals("new-fixture", bodies[2].getString("username"))
        assertEquals("new-passphrase", bodies[2].getString("password"))
        assertEquals(listOf(2, 2, 2, 0), bodies.map { it.length() })
    }
}
