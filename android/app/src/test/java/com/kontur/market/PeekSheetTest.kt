package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** 3.1 (Lab 12): markets and traders open as a sheet over the section instead of a new page. */
class PeekSheetTest {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, theme = "android:Theme.Material.NoActionBar")

    @Composable private fun Frame(body: @Composable () -> Unit) {
        CompositionLocalProvider(LocalStill provides true) {
            NebulaTheme { Box(Modifier.fillMaxSize().background(Nb.bg)) { body() } }
        }
    }

    private fun outcome(name: String, price: Double, token: String) =
        JSONObject().put("name", name).put("price", price).put("token", token)

    private fun contract(id: String, label: String, yes: Double) = JSONObject().put("condition", id).put("label", label)
        .put("outcomes", JSONArray().put(outcome("Yes", yes, "$id-y")).put(outcome("No", 1 - yes, "$id-n")))

    private fun single() = JSONObject().put("slug", "btc-120k").put("title", "Bitcoin above 120K on December 31?")
        .put("volume", 4_200_000.0).put("count", 1).put("contracts", JSONArray().put(contract("c1", "", .37)))

    private fun multi() = JSONObject().put("slug", "pm").put("title", "Next Prime Minister of Israel?").put("volume", 18_400_000.0)
        .put("count", 6).put("contracts", JSONArray().apply {
            listOf("Naftali Bennett" to .41, "Benjamin Netanyahu" to .27, "Gadi Eizenkot" to .09, "Yair Lapid" to .07,
                "Avigdor Liberman" to .04, "Benny Gantz" to .03).forEachIndexed { i, (n, p) -> put(contract("m$i", n, p)) }
        })

    private val week = (0 until 40).map { 1_700_000_000L + it * 15_000L to .30 + it * .002 + if (it % 3 == 0) .01 else 0.0 }

    @Test fun routesThatPeek() {
        assertEquals(PeekTarget.Market("btc-120k"), peekTarget("/event/btc-120k"))
        assertEquals(PeekTarget.Trader("0x" + "a".repeat(40)), peekTarget("/traders/0x" + "a".repeat(40)))
        assertNull(peekTarget("/event/btc-120k?contract=c1&outcome=1"))
        assertNull(peekTarget("/traders/someone"))
        assertNull(peekTarget("/portfolio"))
        assertNull(peekTarget("/ap/player/0x" + "a".repeat(40)))
    }

    @Test fun marketSingle() = paparazzi.snapshot { Frame {
        MarketPeekSheet("btc-120k", single(), null, {}, week, {}, {}, {})
    } }

    @Test fun marketMulti() = paparazzi.snapshot { Frame {
        MarketPeekSheet("pm", multi(), null, {}, emptyList(), {}, {}, {})
    } }

    @Test fun marketLoading() = paparazzi.snapshot { Frame {
        MarketPeekSheet("pm", null, null, {}, emptyList(), {}, {}, {})
    } }

    @Test fun trader() = paparazzi.snapshot { Frame {
        val row = JSONObject().put("wallet", "0x" + "a".repeat(40)).put("name", "Orion").put("known", true)
            .put("pnl", 313_177.0).put("pnl_15d", 32_193.0).put("settled", 412).put("wins", 148).put("per_week", 41.0)
            .put("score", 78.0).put("kind_label", "Направленный")
        TraderPeekSheet("0x" + "a".repeat(40), row, null, {}, {}, {}, {})
    } }

    @Test fun traderUnknown() = paparazzi.snapshot { Frame {
        TraderPeekSheet("0x" + "b".repeat(40), JSONObject().put("known", false), null, {}, {}, {}, {})
    } }
}
