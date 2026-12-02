package com.kontur.market

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class SiteLayoutTest {
    @Test fun accountMenuUsesReportedTotalsAndPreservesPortfolioDestination() {
        val summary = JSONObject().put("autopilot_account_id", 9).put("accounts", JSONArray()
            .put(JSONObject().put("id", 1).put("kind", "main").put("total", 43.19).put("cash", 2))
            .put(JSONObject().put("id", 9).put("kind", "copy").put("name", "Старое имя").put("total", 2.15))
            .put(JSONObject().put("id", 12).put("kind", "copy").put("name", "Тест").put("total", 10))
            .put(JSONObject().put("id", 15).put("kind", "copy").put("name", JSONObject.NULL)))
        val rows = siteAccountRows(summary)
        assertEquals(listOf("Собственные ставки", "Автопилот", "Тест", "Копирование"), rows.map { it.label })
        assertEquals(listOf("/portfolio", "/portfolio?acc=9", "/portfolio?acc=12", "/portfolio?acc=15"), rows.map { it.path })
        assertEquals(55.34, rows.sumOf { it.total }, .00001)
    }

    @Test fun notificationsClassifyBothFieldsWithAutopilotFirst() {
        fun group(title: String, body: String) = bellGroup(JSONObject().put("title", title).put("body", body))
        assertEquals(BellGroup.Autopilot, group("Поиск", "Со СКАМЕЙКИ в состав"))
        assertEquals(BellGroup.Search, group("Событие", "новые рынки"))
        assertEquals(BellGroup.Search, group("Новое совпадение", ""))
        assertEquals(BellGroup.Copy, group("Открыта позиция", ""))
    }

    @Test fun digestUsesRussianPluralsAndSkipsZeroSections() {
        val sample = JSONObject().put("copy", 21).put("autopilot", 12).put("search", 3)
        assertEquals("21 копия · 12 решений автопилота · 3 по поискам", bellDigestCounts(sample))
        assertEquals("2 копии", bellDigestCounts(JSONObject().put("copy", 2)))
        assertEquals("", bellDigestCounts(JSONObject()))
        val expected = java.text.SimpleDateFormat("HH:mm", java.util.Locale("ru")).format(java.util.Date(1_150_000))
        assertEquals("с $expected", bellSince(1150, 1_300_000))
    }
}
