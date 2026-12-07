package com.kontur.market

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** 3.9, блок «Автопилот»: when the page reads again, what can be sold, the plain message in the strip. */
class AutopilotBlockLogicTest {
    private fun bet() = JSONObject(javaClass.classLoader!!.getResource("fixtures/ap_summary.json").readText())
        .getJSONArray("open").getJSONObject(0)

    @Test fun priceMovesOnlyRevalueTheSummaryAndNotOftenerThanEveryFiveSeconds() {
        assertEquals(PilotLive.Summary, pilotLiveAction("prices", 10_000, 6_000))
        assertEquals(PilotLive.None, pilotLiveAction("prices", 10_000, 2_000))
        // the capital in the header still follows prices, every 30 s
        assertEquals(PilotLive.Full, pilotLiveAction("prices", 31_000, 6_000))
        assertEquals(PilotLive.Full, pilotLiveAction("copy", 0, 0))
        assertEquals(PilotLive.Full, pilotLiveAction("fill", 1_500, 0))
        assertEquals(PilotLive.None, pilotLiveAction("fill", 500, 0))
        assertEquals(PilotLive.None, pilotLiveAction("notify", 99_000, 99_000))
    }

    @Test fun anOpenBetBecomesTheRowOfTheSaleSheet() {
        val row = pilotSaleRow(bet())!!
        assertEquals(bet().getString("token_id"), row.getString("token"))
        assertEquals(bet().getString("condition_id"), row.getString("condition"))
        assertEquals(5.19, row.getDouble("shares"), 1e-9)
        assertEquals("Kings vs. Suns", row.getString("title"))
        assertNull(pilotSaleRow(bet().put("status", "closed")))
        assertNull(pilotSaleRow(bet().put("shares", 0.0)))
        assertNull(pilotSaleRow(JSONObject().put("shares", 3.0)))
    }

    @Test fun thePlayerWhoLeftPointsAtTheirOpenBetInThatEvent() {
        val mine = bet().put("leader_out", true)
        val other = bet().put("wallet", "0xother").put("leader_out", true)
        val attention = JSONObject().put("wallet", mine.getString("wallet").uppercase()).put("event_slug", mine.getString("event_slug"))
            .put("title", mine.getString("title"))
        assertSame(mine, pilotLeaderOutBet(attention, listOf(other, mine)))
        assertNull(pilotLeaderOutBet(JSONObject().put("wallet", "0xnobody"), listOf(mine)))
    }

    @Test fun aPlainMessageHasNothingToTakeBackAndReplacesAPendingUndo() {
        val board = UndoBoard(CoroutineScope(Dispatchers.Unconfined))
        var committed = false
        board.offer("Заявка отменена", {}, { committed = true })
        board.say("Сохранено", error = false)
        assertTrue(committed)
        assertNull(board.notice!!.undo)
        assertEquals("Сохранено", board.notice!!.text)
        board.say("Ошибка", error = true)
        assertTrue(board.notice!!.error)
    }
}
