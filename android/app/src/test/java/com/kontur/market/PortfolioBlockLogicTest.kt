package com.kontur.market

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** 3.8, блок «Портфель»: the arithmetic and the wording behind the new parts, on the server's own row shapes. */
class PortfolioBlockLogicTest {
    @Test fun aPriceAtTheEdgeSaysTheOutcomeIsWaitingForThePayout() {
        assertEquals("≈ выигрыш · ждёт итога" to true, positionSettling(.996))
        assertEquals("≈ проигрыш · ждёт итога" to false, positionSettling(.004))
        assertNull(positionSettling(.5))
        assertNull(positionSettling(.99))
        assertNull(positionSettling(null))
    }

    @Test fun aRedeemedPositionShowsWhatWentInAndWhatCameBack() {
        // won: 50 shares bought for $20, redeemed for $50 → realized +30
        val won = closedResult(JSONObject().put("status", "redeemed").put("payout", 50.0).put("realized", 30.0))
        assertEquals("Выигрыш", won.label)
        assertEquals(20.0, won.invested!!, 1e-9)
        assertEquals(50.0, won.received!!, 1e-9)
        assertEquals(1.5, won.pct!!, 1e-9)
        // lost: nothing paid, the cost is the loss
        val lost = closedResult(JSONObject().put("status", "redeemed").put("payout", 0.0).put("realized", -12.0))
        assertEquals("Проигрыш", lost.label)
        assertEquals(12.0, lost.invested!!, 1e-9)
        assertEquals(-1.0, lost.pct!!, 1e-9)
        // sold: the server keeps no cost, so only the result is shown
        val sold = closedResult(JSONObject().put("status", "closed").put("realized", 4.0))
        assertEquals("Продана", sold.label)
        assertNull(sold.invested)
        assertNull(sold.pct)
        assertEquals(4.0, sold.profit!!, 1e-9)
    }

    @Test fun anOpenOrderReadsAsOneLine() {
        val order = JSONObject().put("side", "buy").put("outcome", "Yes").put("shares", 40.0).put("price", .91).put("filled", 0.0)
        assertEquals("Купить «Да» · 40 акц. по ${portfolioPrice(.91)} · исполнено 0 из 40 · без срока", portfolioOpenOrderLine(order))
        val sell = JSONObject().put("side", "sell").put("outcome", "No").put("shares", 10.0).put("price", .3).put("filled", 2.5)
            .put("expires", 1_800_000_000L)
        val line = portfolioOpenOrderLine(sell)
        assertTrue(line.startsWith("Продать «Нет» · 10 акц."))
        assertTrue(line.contains("исполнено 2,5 из 10"))
        assertTrue(line.contains(" · до "))
    }

    @Test fun theMoneyLogHidesReservesUnlessAskedForEverything() {
        val kinds = listOf("deposit", "withdraw", "transfer_in", "transfer_out", "trade", "reserve", "release", "redeem")
        val rows = kinds.map { JSONObject().put("kind", it) }
        fun shown(filter: String) = portfolioLedgerShown(rows, filter).map { it.optString("kind") }
        assertEquals(kinds - setOf("reserve", "release"), shown("main"))
        assertEquals(kinds, shown("all"))
        assertEquals(listOf("deposit", "withdraw", "transfer_in", "transfer_out"), shown("money"))
        assertEquals(listOf("trade"), shown("trade"))
        assertEquals(listOf("redeem"), shown("redeem"))
        assertEquals(portfolioLedgerFilters.first().first, "main")
    }

    @Test fun aLedgerLineSaysWhatHowMuchAndWhatIsLeft() {
        val line = portfolioLedgerLine(JSONObject().put("kind", "deposit").put("amount", 500.0).put("balance_after", 1200.0))
        assertTrue(line, line.startsWith("Пополнение · +"))
        assertTrue(line, line.contains(" · баланс "))
    }

    @Test fun theBackOfTheCardCarriesTheBreakdown() {
        val parts = portfolioBreakdown(JSONObject().put("invested", 80.0).put("positions", 95.0).put("unrealized", 15.0).put("profit", 40.0))
        assertEquals(listOf("Вложено", "Стоит сейчас", "Открытый результат", "Без переоценки"), parts.map { it.first })
        assertEquals(25.0, parts[3].second!!, 1e-9)
        assertTrue(parts[2].third && !parts[0].third)
    }
}
