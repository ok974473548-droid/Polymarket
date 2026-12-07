package com.kontur.market

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** 3.7, блок «Событие и тикет»: the arithmetic behind the new parts, on the server's own row shapes. */
class Block3LogicTest {
    private fun event() = JSONObject(javaClass.classLoader!!.getResource("fixtures/event.json").readText()).let { it.optJSONObject("data") ?: it }

    private fun account(id: Int, kind: String, cash: Double = 100.0) =
        JSONObject().put("id", id).put("kind", kind).put("name", if (kind == "main") "Основной" else "Копия $id").put("cash", cash)

    private fun position(slug: String, token: String, shares: Double, value: Double = shares * .5, condition: String = "0xc") =
        JSONObject().put("event_slug", slug).put("token", token).put("condition", condition).put("shares", shares)
            .put("value", value).put("cost", shares * .4).put("outcome", "Yes")

    @Test fun mineKeepsOnlyThisEventAndPutsTheMainAccountFirst() {
        val main = account(1, "main")
        val copy = account(7, "copy")
        val mine = eventMine("e", listOf(
            MineAccount(copy, JSONArray(listOf(position("e", "t1", 5.0), position("other", "t1", 9.0))), null,
                JSONArray(listOf(JSONObject().put("event_slug", "e").put("filled", 2.0).put("created", 20.0),
                    JSONObject().put("event_slug", "e").put("filled", 0.0).put("created", 10.0))), null),
            MineAccount(main, JSONArray(listOf(position("e", "t1", 3.0), position("e", "t2", 0.0))),
                JSONArray(listOf(JSONObject().put("event_slug", "e").put("id", 4))),
                JSONArray(listOf(JSONObject().put("event_slug", "e").put("filled", 1.0).put("created", 5.0))), null),
        ), autopilotId = 7)
        assertEquals(listOf(1, 7), mine.accounts.map { it.optInt("id") })
        assertEquals(listOf(3.0, 5.0), mine.positions.map { it.row.optDouble("shares") })
        assertEquals(1, mine.orders.size)
        // unfilled orders are no trades; trades go in time order
        assertEquals(listOf(5.0, 20.0), mine.fills.map { it.row.optDouble("created") })
        assertEquals(8.0, mine.held("t1").sumOf { it.row.optDouble("shares") }, 1e-9)
        assertFalse(mine.empty)
        assertTrue(EventMine.NONE.empty)
        assertEquals("Автопилот", mineAccountName(copy, mine.autopilotId))
        assertEquals("Основной счёт", mineAccountName(main, mine.autopilotId))
    }

    @Test fun rowOutcomeIsFoundByTokenThenByName() {
        val c = JSONObject().put("outcomes", JSONArray(listOf(JSONObject().put("token", "a"), JSONObject().put("token", "b"))))
        assertEquals(1, mineOutcome(c, JSONObject().put("token", "b")))
        assertEquals(1, mineOutcome(c, JSONObject().put("token", "z").put("outcome", "No")))
        assertEquals(0, mineOutcome(null, JSONObject().put("outcome", "Yes")))
    }

    @Test fun winnersAreTheOutcomesPricedAtOne() {
        fun c(label: String, yes: Double, closed: Boolean = true) = JSONObject().put("label", label).put("closed", closed)
            .put("condition", label).put("outcomes", JSONArray(listOf(JSONObject().put("name", "Yes").put("price", yes),
                JSONObject().put("name", "No").put("price", 1 - yes))))
        val single = JSONObject().put("contracts", JSONArray(listOf(c("", 0.0))))
        assertEquals(listOf("Нет"), eventWinners(single))
        val many = JSONObject().put("contracts", JSONArray(listOf(c("Анна", 1.0), c("Борис", 0.0), c("Вера", .5, closed = false))))
        assertEquals(listOf("Анна", "Борис — Нет"), eventWinners(many))
    }

    @Test fun tradeMarksSitOnTheirLineAtTheChanceOfThatLine() {
        val e = event()
        val line = e.getJSONObject("view").getJSONArray("lines").getJSONObject(0)
        val condition = line.getString("condition")
        val contract = eventContracts(e).first { it.optString("condition") == condition }
        val noToken = contract.getJSONArray("outcomes").getJSONObject(1).getString("token")
        val fills = listOf(
            MineRow(account(1, "main"), JSONObject().put("condition", condition).put("token", line.getString("token"))
                .put("avg", .2).put("side", "buy").put("filled", 10.0).put("created", 100.0)),
            MineRow(account(1, "main"), JSONObject().put("condition", condition).put("token", noToken)
                .put("avg", .7).put("side", "sell").put("filled", 4.0).put("created", 200.0)),
            MineRow(account(1, "main"), JSONObject().put("condition", "elsewhere").put("avg", .5).put("created", 1.0)),
        )
        val marks = chartMarks(e, listOf(line), fills)
        assertEquals(2, marks.size)
        assertEquals(.2, marks[0].chance, 1e-9)
        assertEquals(.3, marks[1].chance, 1e-9)
        assertTrue(marks[0].buy)
        assertTrue(marks[0].text.startsWith("Вы купили 10"))
        assertTrue(marks[1].text.startsWith("Вы продали 4"))
        val frame = ChartFrame(0, 1190, listOf(line.getString("name")), listOf(Nb.brand), listOf(false),
            listOf(DoubleArray(CHART_STEPS)), 0.0, 1.0)
        assertSame(marks[0], chartMarkNear(marks, frame, 10))
        assertNull(chartMarkNear(marks, frame, 100))
    }

    @Test fun orderResultSaysWhatHappened() {
        val filled = ticketResult(JSONObject().put("status", "filled").put("filled", 40.0).put("avg", .5).put("fees", .3), true)
        assertEquals("Куплено 40 акц. по " + portfolioPrice(.5), filled.title)
        assertTrue(filled.detail.startsWith("Потрачено $20"))
        assertTrue(filled.ok && filled.bought)
        val waiting = ticketResult(JSONObject().put("status", "open").put("filled", 0.0), true)
        assertEquals("Заявка размещена", waiting.title)
        assertFalse(waiting.bought)
        assertFalse(ticketResult(JSONObject().put("status", "rejected"), true).ok)
    }

    @Test fun largePurchasesAreHeld() {
        assertTrue(ticketNeedsHold(true, 100.0, 1000.0))
        assertTrue(ticketNeedsHold(true, 30.0, 50.0))
        assertFalse(ticketNeedsHold(true, 30.0, 1000.0))
        assertFalse(ticketNeedsHold(false, 500.0, 1000.0))
        assertFalse(ticketNeedsHold(true, null, 10.0))
    }

    @Test fun buyingGoesToTheMainAccountAndSellingToTheHolders() {
        val summary = JSONObject().put("autopilot_account_id", 7)
            .put("accounts", JSONArray(listOf(account(1, "main", 250.0), account(7, "copy", 40.0), account(9, "copy"))))
        val mine = eventMine("e", listOf(MineAccount(account(7, "copy"), JSONArray(listOf(position("e", "t", 12.0))), null, null, null)))
        assertEquals(listOf(1), ticketAccounts(summary, mine, "t", "buy", null).map { it.id })
        val sell = ticketAccounts(summary, mine, "t", "sell", 7)
        assertEquals(listOf(7), sell.map { it.id })
        assertEquals("Автопилот", sell[0].name)
        assertEquals(12.0, sell[0].shares, 1e-9)
        // nothing held: the main account, so the server can say so
        assertEquals(listOf(1), ticketAccounts(summary, mine, "other", "sell", null).map { it.id })
        assertTrue(ticketAccounts(null, mine, "t", "buy", null).isEmpty())
    }

    @Test fun crumbIsTheFirstRealTag() {
        val e = JSONObject().put("tags", JSONArray(listOf(JSONObject().put("slug", "all"), JSONObject().put("slug", "us politics").put("label", "Политика США"))))
        assertEquals("Политика США" to "/tags/us%20politics", eventCrumb(e))
        assertNull(eventCrumb(JSONObject()))
        assertNull(eventCrumb(null))
    }

    @Test fun liveQuotesGoIntoACopy() {
        val e = event()
        val token = eventContracts(e).first().getJSONArray("outcomes").getJSONObject(0).getString("token")
        val copy = eventWithQuotes(e, mapOf(token to .77))
        assertEquals(.77, eventContracts(copy).first().getJSONArray("outcomes").getJSONObject(0).getDouble("price"), 1e-9)
        assertNotEquals(.77, eventContracts(e).first().getJSONArray("outcomes").getJSONObject(0).optDouble("price"), 1e-9)
    }

    @Test fun endDateIsWrittenInRussian() {
        assertTrue(eventEndDate(JSONObject().put("end", "2028-11-08T04:59:00Z"))!!.endsWith("2028"))
        assertNull(eventEndDate(JSONObject()))
    }
}
