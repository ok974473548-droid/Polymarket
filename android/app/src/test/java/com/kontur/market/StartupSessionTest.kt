package com.kontur.market

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupSessionTest {
    @Test
    fun lateSuccessAndFailureLeaveServerEditorOpen() = runBlocking {
        for (fail in listOf(false, true)) {
            val st = AppState()
            val response = CompletableDeferred<JSONObject>()
            val request = launch(start = CoroutineStart.UNDISPATCHED) {
                checkStartupSession(st) { response.await() }
            }

            st.stage = Stage.SERVER
            if (fail) response.completeExceptionally(ApiError("Первый сервер недоступен"))
            else response.complete(JSONObject("""{"user":{"username":"old","is_admin":true},"account":{},"unread":4}"""))
            request.join()

            assertEquals(Stage.SERVER, st.stage)
            assertEquals("", st.offline)
            assertEquals("", st.user)
            assertFalse(st.admin)
            assertNull(st.account)
            assertEquals(0, st.unread)
        }
    }

    @Test
    fun cancelledRequestCannotFinishAReplacementCheck() = runBlocking {
        val st = AppState()
        val late = CompletableDeferred<JSONObject>()
        val old = launch(start = CoroutineStart.UNDISPATCHED) {
            checkStartupSession(st) { withContext(NonCancellable) { late.await() } }
        }
        st.stage = Stage.SERVER
        old.cancel()
        st.stage = Stage.CHECKING
        late.complete(JSONObject("""{"user":{"username":"old"}}"""))
        old.join()
        assertEquals(Stage.CHECKING, st.stage)
        assertEquals("", st.user)

        checkStartupSession(st) { JSONObject("""{"setup":true}""") }
        assertEquals(Stage.LOGIN, st.stage)
        assertTrue(st.setup)
    }

    @Test
    fun pageReplacementOnlyRedirectsTheActiveRoute() {
        val st = AppState()
        val search = "/search?q=gold"
        val result = "/event/gold"
        st.overlay = "/portfolio"
        st.replacePage(search, result)
        assertEquals("/portfolio", st.overlay)

        st.overlay = search
        st.replacePage(search, result)
        assertEquals(result, st.overlay)

        st.overlay = null
        st.replacePage("/", "/markets")
        assertEquals("/markets", st.overlay)
    }

    @Test
    fun noServerOpensForTheLastPersonWithTheirCopies() = runBlocking {
        // 3.16: no answer at start — the last person on this server gets the app with the copies on the phone
        val st = AppState()
        checkStartupSession(st, "anna") { throw java.net.ConnectException() }
        assertEquals(Stage.MAIN, st.stage)
        assertEquals("anna", st.user)
        // nobody signed in before — the old «Нет связи» screen
        val fresh = AppState()
        checkStartupSession(fresh, null) { throw java.net.ConnectException() }
        assertEquals(Stage.OFFLINE, fresh.stage)
        // the server says «sign in again» — never into the app
        val out = AppState()
        checkStartupSession(out, "anna") { throw SignedOut() }
        assertEquals(Stage.OFFLINE, out.stage)
        // a good answer remembers who signed in; signed out — forgotten
        var kept: String? = "x"
        checkStartupSession(AppState(), null, { kept = it }) { JSONObject("""{"user":{"username":"boris"}}""") }
        assertEquals("boris", kept)
        checkStartupSession(AppState(), "boris", { kept = it }) { JSONObject("""{"user":null}""") }
        assertNull(kept)
    }
}
