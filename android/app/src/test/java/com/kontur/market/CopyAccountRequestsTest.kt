package com.kontur.market

import app.cash.paparazzi.Paparazzi
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CopyAccountRequestsTest {
    @get:Rule
    val paparazzi = Paparazzi()

    @Test
    fun copyingUsesTheSelectedAccountForDepositWithdrawAndTransfer() = runBlocking {
        val requests = mutableListOf<Pair<String, JSONObject>>()
        val api = object : Api(paparazzi.context) {
            override suspend fun post(path: String, body: JSONObject): Any {
                requests += path to body
                return JSONObject()
            }
        }
        val profiles = listOf(JSONObject().put("id", 8), JSONObject().put("id", 37))
        val selected = checkNotNull(copySelectedProfile(profiles, 37)).getInt("id")
        api.sendAccountMoney(AccountMoneyAction.Deposit, selected, 150.0)
        api.transferCopyCash(selected, 25.32)
        api.sendAccountMoney(AccountMoneyAction.Withdraw, selected, 20.25)
        assertEquals(listOf("/api/account/deposit", "/api/account/transfer", "/api/account/withdraw"), requests.map { it.first })
        assertEquals(listOf(37, 37, 37), requests.map { it.second.getInt("id") })
        assertEquals(listOf(150.0, 25.32, 20.25), requests.map { it.second.getDouble("amount") })
        assertTrue(runCatching { api.sendAccountMoney(AccountMoneyAction.Withdraw, selected, .5) }.isFailure)
        assertEquals(3, requests.size)
    }
}
