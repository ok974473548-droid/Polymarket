package com.kontur.market

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** 3.16: stores, the copies on the phone and the checked money of the accounts. */
class DataLayerTest {
    private fun account(id: Int, kind: String = "main", total: Double = 100.0) = JSONObject()
        .put("id", id).put("kind", kind).put("name", "Счёт $id").put("cash", 60.0).put("reserved", 0.0)
        .put("positions", 40.0).put("total", total)

    private fun summary(vararg accounts: JSONObject) = JSONObject().put("accounts", JSONArray(accounts.toList()))
        .put("autopilot_account_id", 2)

    @After fun reset() { Repos.useStore(null); runBlocking { Repos.forget() } }

    @Test fun accountsAreCheckedWhenTheyArrive() {
        val ok = decodeAccounts(summary(account(1), account(2, "autopilot", 50.0)))
        assertEquals(150.0, ok.summary.total, 1e-9)
        assertEquals(1, ok.summary.mainAccount?.id)
        assertTrue(ok.summary.account(2)!!.autopilot)
        assertTrue(ok.summary.account(1)!!.addsUp())
        // a missing figure is not «$0»: the whole answer is refused
        val missing = account(1).apply { remove("cash") }
        assertEquals("Сервер прислал неполные данные о счетах",
            assertThrows(MoneyDataError::class.java) { decodeAccounts(summary(missing)) }.message)
        assertThrows(MoneyDataError::class.java) { decodeAccounts(JSONObject().put("accounts", "нет")) }
        // a figure that is not a number, or the same account twice
        val nan = JSONObject(account(1).toString().replace("\"total\":100", "\"total\":\"NaN\""))
        assertThrows(MoneyDataError::class.java) { decodeAccounts(summary(nan)) }
        assertEquals("Сервер прислал счёт дважды",
            assertThrows(MoneyDataError::class.java) { decodeAccounts(summary(account(1), account(1))) }.message)
        // fields the app does not know yet are fine
        assertNotNull(decodeAccounts(summary(account(1).put("new_field", 1))))
    }

    @Test fun oneReadServesEveryScreen() = runBlocking {
        var now = 1_000L
        var reads = 0
        val repo = Repo("/x", { it as JSONObject }, { it.toString() }, freshMs = 4000, clock = { now })
        val read: suspend (String) -> Any = { reads++; JSONObject().put("n", reads) }
        repo.refresh(read, null, "k")
        now += 1000
        repo.refresh(read, null, "k")
        assertEquals(1, reads)
        // a write makes it stale: the next screen reads again
        repo.invalidate()
        now += 1
        repo.refresh(read, null, "k")
        assertEquals(2, reads)
        // a forced read asked after the last one goes out; past the fresh window too
        now += 1
        repo.refresh(read, null, "k", force = true)
        assertEquals(3, reads)
        now += 5000
        repo.refresh(read, null, "k")
        assertEquals(4, reads)
        assertEquals(4, repo.state.value.data!!.getInt("n"))
    }

    @Test fun aFailureKeepsTheLastGoodDataAndSignedOutGoesUp() = runBlocking {
        var now = 0L
        val repo = Repo("/x", { it as JSONObject }, { it.toString() }, clock = { now })
        repo.refresh({ JSONObject().put("ok", 1) }, null, "k")
        now += 10_000
        repo.refresh({ throw ApiError("Сбой на сервере (500)") }, null, "k")
        assertEquals(1, repo.state.value.data!!.getInt("ok"))
        assertEquals("Сбой на сервере (500)", repo.state.value.error)
        assertFalse(repo.state.value.busy)
        now += 10_000
        var signedOut = false
        try { repo.refresh({ throw SignedOut() }, null, "k") } catch (_: SignedOut) { signedOut = true }
        assertTrue(signedOut)
        // bad money is refused like any other failure: the screen keeps the last good accounts
        val accounts = Repo("/a", { decodeAccounts(it as JSONObject) }, { it.raw.toString() }, clock = { now })
        accounts.refresh({ summary(account(1)) }, null, "a")
        now += 10_000
        accounts.refresh({ summary(account(1).apply { remove("total") }) }, null, "a")
        assertEquals(100.0, accounts.state.value.data!!.summary.total, 1e-9)
        assertEquals("Сервер прислал неполные данные о счетах", accounts.state.value.error)
    }

    @Test fun theDiskCopyOpensTheScreenAtOnce() = runBlocking {
        val store = MemorySnapshotStore()
        val first = Repo("/x", { it as JSONObject }, { it.toString() }, clock = { 500L })
        first.refresh({ JSONObject().put("v", 7) }, store, "k")
        // the next run of the app: the store starts empty and fills from the phone before the network answers
        val next = Repo("/x", { it as JSONObject }, { it.toString() })
        next.warm(store, "k")
        assertEquals(7, next.state.value.data!!.getInt("v"))
        assertTrue(next.state.value.fromDisk)
        assertEquals(500L, next.state.value.savedAt)
        // a broken copy is ignored, not shown
        store.write("bad", "{не json", 1)
        val broken = Repo("/x", { it as JSONObject }, { it.toString() })
        broken.warm(store, "bad")
        assertNull(broken.state.value.data)
    }

    @Test fun eachPersonHasTheirOwnCopiesAndLeavingForgetsThem() = runBlocking {
        val store = MemorySnapshotStore()
        Repos.useStore(store)
        val anna = Repos.session("https://a", "anna")
        assertSame(anna, Repos.session("https://a", "anna"))
        val boris = Repos.session("https://a", "boris")
        assertNotSame(anna, boris)
        assertNotEquals(anna.key(anna.accounts), boris.key(boris.accounts))
        boris.accounts.refresh({ summary(account(1)) }, store, boris.key(boris.accounts))
        assertNotNull(store.read(boris.key(boris.accounts)))
        Repos.forget()
        assertNull(store.read(boris.key(boris.accounts)))
        assertNull(boris.accounts.state.value.data)
        assertNull(Repos.current)
    }

    @Test fun writesThatMoveMoneyMakeTheMoneyStale() {
        val session = Repos.session("https://a", "anna")
        val before = session.accounts.stale.value
        Repos.afterWrite("/api/watchlist")
        Repos.afterWrite("/api/search/recent/forget")
        assertEquals(before, session.accounts.stale.value)
        Repos.afterWrite("/api/order")
        assertEquals(before + 1, session.accounts.stale.value)
        assertEquals(1, session.autopilotState.stale.value)
        // the market list is not money
        assertEquals(0, session.marketsTop.stale.value)
    }

    @Test fun noAutopilotIsSaidOnce() {
        val session = RepoSession("https://a", "anna", null)
        runBlocking { session.autopilotSummary.refresh({ JSONObject.NULL }, null, "p") }
        assertTrue(session.autopilotSummary.state.value.data!!.optBoolean(HOME_NO_PILOT))
    }
}
