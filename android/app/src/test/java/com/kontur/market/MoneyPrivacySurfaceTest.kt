package com.kontur.market

import android.view.MotionEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MoneyPrivacySurfaceTest {
    private val driver = SurfaceInteractionDriver(unmerged = true)
    @get:Rule val paparazzi = driver.paparazzi

    @Test fun cancellingAPressInTheTicketRemasksItsFeePayoutAndCash() {
        val event = fixture("event")
        val ticket = eventTicket(event, null, 0)!!
        val quote = fixture("quote")
        verifyPeek(listOf("\$0,99", "\$139,57", "\$104,52"), MotionEvent.ACTION_CANCEL) {
            TicketSummary(ticket, 0, true, false, 25.0, null, quote, false)
        }
    }

    @Test fun releasingTheNotificationsDigestRemasksTheAutopilotResult() {
        val api = object : Api(paparazzi.context) {
            override suspend fun get(path: String): Any {
                check(path == "/api/notifications")
                return JSONObject("""{"digest":{"since":1,"result":17.25},"rows":[],"unread":0}""")
            }
        }
        verifyPeek(listOf("+\$17,25"), MotionEvent.ACTION_UP) { NotificationsScreen(api, {}, {}) }
    }

    @Test fun aPressOnTheCopyHistoryRowRevealsBothTradersAmounts() {
        val events = JSONArray(javaClass.getResource("/fixtures/ap_parity_events.json")!!.readText())
        verifyPeek(listOf("\$11,28", "\$1,55"), MotionEvent.ACTION_CANCEL) {
            TraderCopyActivityRow(events.getJSONObject(0), false, {}, {})
        }
    }

    private fun verifyPeek(amounts: List<String>, finish: Int, content: @Composable () -> Unit) {
        val saved = Triple(DisplayPrefs.hideMoney, DisplayPrefs.revealMoney, DisplayPrefs.vibration)
        var target = Offset.Zero
        var pressedAt = 0L
        try {
            DisplayPrefs.hideMoney = true
            DisplayPrefs.revealMoney = false
            DisplayPrefs.vibration = false
            driver.interact(
                { Column { Spacer(Modifier.height(60.dp)); content() } },
                { tree ->
                    val mask = tree.boundsWithText("••••") ?: return@interact false
                    assertFalse(amounts.any(tree::visible))
                    target = mask.center
                    pressedAt = tree.nowMillis
                    tree.finger(MotionEvent.ACTION_DOWN, target, pressedAt)
                },
                { tree ->
                    if (!amounts.all(tree::visible)) return@interact false
                    assertTrue(DisplayPrefs.revealMoney)
                    tree.finger(finish, target, pressedAt)
                    true
                },
                { tree ->
                    !DisplayPrefs.revealMoney && tree.visible("••••") && amounts.none(tree::visible)
                },
            )
        } finally {
            DisplayPrefs.hideMoney = saved.first
            DisplayPrefs.revealMoney = saved.second
            DisplayPrefs.vibration = saved.third
        }
    }

    private fun fixture(name: String) = JSONObject(javaClass.getResource("/fixtures/$name.json")!!.readText())
}
