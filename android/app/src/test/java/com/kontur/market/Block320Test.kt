package com.kontur.market

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** 3.20: разделы сайта 1.51 в приложении — разбор ответов и подписи. */
class Block320Test {
    @Test fun walletAddressIsZeroXAndFortyHexDigits() {
        assertTrue(isWalletAddress("0x" + "a".repeat(40)))
        assertTrue(isWalletAddress("  0x" + "AbCdEf0123".repeat(4) + " "))
        assertFalse(isWalletAddress("0x" + "a".repeat(39)))
        assertFalse(isWalletAddress("0x" + "g".repeat(40)))
        assertEquals("0x123456…abcdef", shortAddress("0x1234567890" + "0".repeat(24) + "abcdef"))
    }

    @Test fun tradingHoursShiftToThePhoneClock() {
        val utc = List(24) { if (it == 22) 5 else 0 }
        val moscow = localHours(utc, 3)
        assertEquals(5, moscow[1])            // 22:00 UTC → 01:00 по Москве
        assertEquals(0, moscow[22])
        assertEquals(5, localHours(utc, -5)[17])
        assertEquals(24, localHours(emptyList(), 2).size)
    }

    @Test fun holdingAndPaceReadAsWords() {
        assertEquals("—", holdText(null))
        assertEquals("меньше часа", holdText(0.01))
        assertEquals("12 ч", holdText(0.5))
        assertEquals("3 дн.", holdText(3.2))
        assertEquals("—", perDayText(null))
        assertEquals("14", perDayText(13.6))
    }

    @Test fun linkLevelsAndReasons() {
        assertEquals("сильная связь" to BadgeTone.ERROR, linkLevel("strong"))
        assertEquals("возможная связь" to BadgeTone.WARNING, linkLevel("medium"))
        assertEquals(BadgeTone.NEUTRAL, linkLevel("weak").second)
        val row = JSONObject().put("markets", 3).put("same", 0).put("counter", 2).put("funder", JSONArray().put("0xabc"))
        assertEquals("3 общих рынков · 2 раз — напротив его сделок · общий источник денег", linkWhy(row))
        assertEquals("", linkWhy(JSONObject()))
    }

    @Test fun moneyFlowNamesTheQuestionWhenThereAreSeveral() {
        val flow = JSONObject().put("rows", JSONArray()
            .put(JSONObject().put("condition", "c1").put("outcome", "Yes").put("bought", 120.0).put("sold", 20.0).put("net", 100.0))
            .put(JSONObject().put("condition", "c2").put("outcome", "No").put("bought", 0.0).put("sold", 0.0).put("net", 0.0))
            .put(JSONObject().put("condition", "c3").put("outcome", "No").put("title", "Кто победит?").put("bought", 5.0).put("sold", 50.0).put("net", -45.0)))
        val single = JSONObject().put("contracts", JSONArray().put(JSONObject().put("condition", "c1")))
        assertEquals(listOf("Да", "Нет"), flowLines(flow, single).map { it.label })
        val multi = JSONObject().put("contracts", JSONArray()
            .put(JSONObject().put("condition", "c1").put("label", "Франция")).put(JSONObject().put("condition", "c9")))
        val lines = flowLines(flow, multi)
        assertEquals(listOf("Франция · Да", "Кто победит? · Нет"), lines.map { it.label })
        assertEquals(-45.0, lines[1].net, 1e-9)
        assertTrue(flowSpan(JSONObject()).contains("24"))
        assertEquals("за последние 6,5 ч (40 сделок)", flowSpan(JSONObject().put("partial", true).put("hours", 6.5).put("trades", 40)))
    }

    private fun pair(arb: JSONObject?) = JSONObject()
        .put("pm", JSONObject().put("title", "Will X win?").put("yes_ask", 0.42))
        .put("other", JSONObject().put("venue", "kalshi").put("title", "X wins").put("yes_ask", 0.49))
        .put("gap", -0.07).put("match", 0.81).apply { if (arb != null) put("arb", arb) }

    @Test fun pairsAndArbitrageReadPlainly() {
        assertEquals("Kalshi", pairVenue(pair(null)))
        assertEquals("Pinnacle", pairVenue(JSONObject().put("other", JSONObject().put("venue", "bookmaker").put("book", "Pinnacle"))))
        assertEquals("Букмекер", pairVenue(JSONObject().put("other", JSONObject().put("venue", "bookmaker"))))
        assertEquals("−7 п.", gapText(-0.07))
        assertEquals("+12 п.", gapText(0.12))
        assertEquals("0 п.", gapText(0.001))
        assertNull(arbHow(pair(null)))
        val how = arbHow(pair(JSONObject().put("side", "yes_pm").put("cost", 0.962).put("profit", 0.038).put("pct", 0.039)
            .put("days", 40.0).put("annual", 0.36)))!!
        assertTrue(how, how.startsWith("Купить «Да» на Polymarket и «Нет» Kalshi: $0.962 за пару"))
        assertTrue(how, how.contains("≈40 дн."))
        assertTrue(how, how.contains("% годовых"))
        val short = arbHow(pair(JSONObject().put("side", "no_pm").put("cost", 0.99).put("profit", 0.01).put("days", 1.0).put("annual", JSONObject.NULL)))!!
        assertTrue(short, short.contains("Купить «Нет» на Polymarket и «Да» Kalshi"))
        assertTrue(short, short.contains("до суток"))
        assertFalse(short, short.contains("годовых"))
    }

    @Test fun arbitrageMetaTellsWhetherTheComparisonIsReady() {
        assertTrue(arbMeta(JSONObject()).startsWith("Сравнение ещё не готово"))
        val m = arbMeta(JSONObject().put("at", System.currentTimeMillis() / 1000.0).put("total", 12).put("arbs", 2).put("bookmakers", true)
            .put("counts", JSONObject().put("polymarket", 7689).put("kalshi", 22639)).put("notes", JSONArray().put("Котировки старше часа")))
        assertTrue(m, m.contains("7689 рынков Polymarket с 22639 Kalshi"))
        assertTrue(m, m.contains("пар 12, вилок 2"))
        assertTrue(m, m.endsWith(" · Котировки старше часа"))
        assertFalse(m, m.contains("The Odds API"))
    }

    @Test fun fearAndGreedTones() {
        assertEquals(Nb.red, fngTone(10))
        assertEquals(Nb.gold, fngTone(50))
        assertEquals(Nb.green, fngTone(90))
    }

    @Test fun calendarGroupsByThePhoneDay() {
        val zone: ZoneId = ZoneOffset.UTC
        val today = LocalDate.of(2026, 12, 8)
        fun at(day: Int, hour: Int) = JSONObject().put("end", LocalDate.of(2026, 12, day).atTime(hour, 0).toEpochSecond(ZoneOffset.UTC).toDouble())
        val groups = calendarGroups(listOf(at(11, 9), at(8, 20), at(9, 1), at(8, 10)), zone, today)
        assertEquals(listOf("Сегодня", "Завтра", "11 декабря, пт"), groups.map { it.first })
        assertEquals(2, groups[0].second.size)
        assertEquals("10:00", clockText(groups[0].second[0].optDouble("end"), zone))
    }

    @Test fun externalWalletsKeepMissingNumbersMissing() {
        val data = JSONObject().put("wallets", JSONArray()
            .put(JSONObject().put("id", 3).put("venue", "limitless").put("venue_name", "Limitless").put("address", "0xabc")
                .put("label", "").put("error", "timeout").put("value", JSONObject.NULL).put("rows", JSONArray()))
            .put(JSONObject().put("id", 4).put("venue", "polymarket").put("venue_name", "Polymarket").put("address", "0xdef")
                .put("error", JSONObject.NULL).put("value", 12.5).put("cost", 10.0).put("pnl", 2.5).put("at", 100.0)
                .put("rows", JSONArray().put(JSONObject().put("title", "Q")))))
        val ws = extWallets(data)
        assertEquals(2, ws.size)
        assertNull(ws[0].value)
        assertEquals("timeout", ws[0].error)
        assertNull(ws[1].error)
        assertEquals(2.5, ws[1].pnl!!, 1e-9)
        assertEquals(1, ws[1].rows.size)
        assertTrue(extWallets(null).isEmpty())
    }

    @Test fun menuHasAnAnalyticsGroup() {
        val groups = siteMenuGroups(admin = false, guest = false).toMap()
        assertEquals(listOf("/analytics", "/calendar", "/arbitrage", "/wallets"), groups["Аналитика"]!!.map { it.second })
        assertFalse("/wallets" in siteMenuLinks(admin = false, guest = true).map { it.second })
        assertTrue("/arbitrage" in siteMenuLinks(admin = false, guest = true).map { it.second })
        assertTrue(paletteCommands("вилки").any { it.optString("url") == "/arbitrage" })
    }
}
