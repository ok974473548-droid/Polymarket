package com.kontur.market

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CopyParityTest {
    private val wallet = "0x1111111111111111111111111111111111111111"

    @Test
    fun newCopyUsesNamedPresetsAndNullForUnlimitedRules() {
        val draft = CopyDraft(wallet, "Имя", 37).pick(copyRanges.first { it.key == "mid" }).copy(slip = "any", notify = false)
        val request = draft.payload(null)
        assertEquals("/api/copy/trade", copyTradeMutation(null))
        assertEquals(37, request.getInt("account"))
        assertEquals(wallet, request.getString("leader"))
        assertEquals("fixed", request.getString("sizing"))
        assertEquals(10.0, request.getDouble("amount"), 0.0)
        assertEquals(25.0, request.getDouble("percent"), 0.0)
        assertTrue(request.isNull("max_per_trade"))
        assertTrue(request.isNull("daily_limit"))
        assertEquals(0.2, request.getDouble("price_min"), 0.0)
        assertEquals(0.8, request.getDouble("price_max"), 0.0)
        assertEquals("any", request.getString("slippage"))
        assertFalse(request.getBoolean("notify"))
        assertFalse(request.has("id"))
    }

    @Test
    fun editConvertsServerFractionToPercentageAndKeepsAccount() {
        val source = JSONObject().put("leader", wallet).put("account", 37).put("sizing", "percent")
            .put("percent", 25).put("nickname", JSONObject.NULL).put("slippage", .07)
        val draft = CopyDraft.edit(source)
        assertEquals("", draft.nickname)
        assertEquals("7", draft.slip)
        val request = draft.copy(low = "0,12", high = "0,68", max = "5,5", daily = "52", custom = true).payload(9)
        assertEquals("/api/copy/trade/update", copyTradeMutation(9))
        assertEquals(9, request.getInt("id"))
        assertEquals(37, request.getInt("account"))
        assertEquals(7.0, request.getDouble("slippage"), 0.0)
        assertEquals(0.12, request.getDouble("price_min"), 0.0)
        assertEquals(0.68, request.getDouble("price_max"), 0.0)
        assertEquals(5.5, request.getDouble("max_per_trade"), 0.0)
        assertEquals(52.0, request.getDouble("daily_limit"), 0.0)
    }

    @Test
    fun invalidWalletSizingLimitsPriceAndSlippageDoNotGenerateRequests() {
        val draft = CopyDraft(wallet, account = 37)
        val invalid = listOf(draft.copy(leader = "0xbad"), draft.copy(account = null), draft.copy(amount = "1"),
            draft.copy(sizing = "percent", percent = "1001"), draft.copy(max = ".5"), draft.copy(low = ".8", high = ".5"),
            draft.copy(high = "1.001"), draft.copy(slip = "51"), draft.copy(slip = "NaN"))
        invalid.forEach { assertTrue(runCatching { it.payload(null) }.isFailure) }
        val accepted = draft.copy(slip = "0").payload(null)
        assertEquals(0.0, accepted.getDouble("slippage"), 0.0)
    }

    @Test
    fun failedTransferCanReuseCreatedProfileAndZeroSkipsTheTransfer() = runBlocking {
        var profile: Int? = null
        var failed = false
        val requests = mutableListOf<Pair<String, JSONObject>>()
        val post: suspend (String, JSONObject) -> Any = { path, data ->
            requests += path to data
            if (path == "/api/copy/profile") JSONObject().put("id", 37)
            else throw ApiError("Недостаточно средств")
        }
        try {
            createFundedCopyProfile("Имя", 8.2, profile, { profile = it }, post)
        } catch (_: ApiError) {
            failed = true
        }
        assertTrue(failed)
        assertEquals(37, profile)
        assertEquals(37, createFundedCopyProfile("Имя", 0.0, profile, { error("Повторное создание") }, post))
        assertEquals(listOf("/api/copy/profile", "/api/account/transfer"), requests.map { it.first })
        assertEquals("Имя", requests[0].second.getString("name"))
        assertEquals(37, requests[1].second.getInt("id"))
        assertEquals(8.2, requests[1].second.getDouble("amount"), 0.0)
        assertEquals("25", copyTransferPart(100.03, 25))
        assertEquals("50.01", copyTransferPart(100.03, 50))
        assertEquals("100.03", copyTransferPart(100.03, 100))
        assertEquals(.01, copyTransferAmount("0,01", .01)!!, 0.0)
        assertNull(copyTransferAmount("0,009", .01))
    }

    @Test
    fun selectsExistingProfileWithWebFallbackAndUsesActualTabRequests() {
        val profiles = listOf(JSONObject().put("id", 1), JSONObject().put("id", 37))
        assertEquals(37, copySelectedProfile(profiles, 37)?.getInt("id"))
        assertEquals(1, copySelectedProfile(profiles, 9)?.getInt("id"))
        assertEquals("copies", copyTab("unknown"))
        assertEquals("activity", copyTab("activity"))
        assertEquals("/api/account/positions?id=37&status=open", copyTabRequest(37, "positions", ""))
        assertEquals("/api/copy/events?account=37&status=failed", copyTabRequest(37, "activity", "failed"))
        assertEquals("/api/copy/events?account=37&status=", copyTabRequest(37, "activity", "unknown"))
        assertEquals("/api/copy/trades?account=37", copyTabRequest(37, "copies", ""))
        assertNull(copyTabRequest(37, "settings", ""))
        assertEquals("/copy-trading?profile=37", copyProfileRoute(37))
    }

    @Test
    fun wizardReadsTheEditedCopyLeaderAndEightRankedChoices() = runBlocking {
        val requests = mutableListOf<String>()
        val get: suspend (String) -> Any = { path ->
            requests += path
            when (path) {
                "/api/copy/profiles" -> JSONArray().put(JSONObject().put("id", 37))
                "/api/copy/trade?id=9" -> JSONObject().put("id", 9).put("leader", wallet).put("account", 37)
                "/api/trader?wallet=$wallet" -> JSONObject().put("stats", JSONObject().put("name", "Лидер"))
                "/api/traders?size=8" -> JSONObject().put("rows", JSONArray().put(JSONObject().put("wallet", wallet)))
                else -> error("Unexpected fixture request: $path")
            }
        }
        val source = loadCopyWizardSource(9, "", get)
        assertEquals(37, source.profiles.single().getInt("id"))
        assertEquals(9, source.edit?.getInt("id"))
        assertEquals("Лидер", source.leader?.getJSONObject("stats")?.getString("name"))
        assertEquals(wallet, loadCopyRanking(get).single().getString("wallet"))
        assertEquals(listOf("/api/copy/profiles", "/api/copy/trade?id=9", "/api/trader?wallet=$wallet", "/api/traders?size=8"), requests)
        assertEquals(2, copyInitialStep(9, false, 37))
        assertEquals(2, copyInitialStep(null, true, 37))
        assertEquals(1, copyInitialStep(null, true, null))
    }

    @Test
    fun copyWritesTargetOnlyTheSelectedProfileOrTrade() {
        val writes = listOf(copyRename(37, "  Политика "),
            copyPause(CopyRecord.Profile, 37, true), copyPause(CopyRecord.Trade, 9, false),
            copyDelete(CopyRecord.Profile, 37), copyDelete(CopyRecord.Trade, 9))
        assertEquals(listOf("/api/copy/profile/rename", "/api/copy/profile/pause", "/api/copy/trade/pause",
            "/api/copy/profile/delete", "/api/copy/trade/delete"), writes.map { it.path })
        assertEquals(listOf(37, 37, 9, 37, 9), writes.map { it.body.getInt("id") })
        assertEquals("Политика", writes[0].body.getString("name"))
        assertTrue(writes[1].body.getBoolean("paused"))
        assertFalse(writes[2].body.getBoolean("paused"))
        assertEquals(listOf(1, 1), writes.takeLast(2).map { it.body.length() })
    }

    @Test
    fun activityDecodesChecksAndSummarizesDelayWithLiveSource() {
        val rows = listOf(
            JSONObject().put("at", 91).put("leader_ts", 90).put("source", "stream"),
            JSONObject().put("at", 102).put("leader_ts", 90),
            JSONObject().put("at", 89).put("leader_ts", 90).put("source", "stream"),
        )
        assertEquals("Задержка копии: медиана 1,0 с, 9 из 10 — быстрее 12 с · из живого потока 67%", copyDelaySummary(rows))
        assertNull(copyDelaySummary(listOf(JSONObject())))
        assertEquals(listOf(CopyCheck("Цена", "10%", true), CopyCheck("Лимит", "", false)),
            copyActivityChecks("""[["Цена","10%",true],["Лимит",null,false]]"""))
        assertTrue(copyActivityChecks("error").isEmpty())
    }
}
