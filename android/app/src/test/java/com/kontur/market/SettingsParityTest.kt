package com.kontur.market

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SettingsParityTest {
    @Test
    fun notificationPermissionIsRequestedOnlyWhenAndroidCanShowThePrompt() {
        val ask = SettingsNotificationAction.RequestPermission
        val system = SettingsNotificationAction.OpenSettings
        assertEquals(ask, settingsNotificationAction(true, false, false, false))
        assertEquals(ask, settingsNotificationAction(true, false, true, true))
        assertEquals(system, settingsNotificationAction(true, false, true, false))
        assertEquals(system, settingsNotificationAction(true, true, true, false))
        assertEquals(system, settingsNotificationAction(false, true, false, false))
    }

    @Test
    fun passwordRequiresMatchingValidInputAndSendsOnlyServerFields() {
        val body = settingsPasswordBody("old password", "new password", "new password")
        assertEquals("old password", body.getString("current"))
        assertEquals("new password", body.getString("password"))
        assertEquals(2, body.length())
        assertEquals("Пароли не совпадают",
            runCatching { settingsPasswordBody("old password", "changed123", "changed234") }.exceptionOrNull()?.message)
        assertTrue(runCatching { settingsPasswordBody("old password", "short", "short") }.isFailure)
        assertTrue(runCatching { settingsPasswordBody("", "changed123", "changed123") }.isFailure)
    }

    @Test
    fun serviceTileStateUsesActualHealthAndManualMoneyResponse() {
        val health = JSONObject("""
            {"version":"2.6.0","uptime":180,"threads":5,
             "stream":{"running":true,"connected":false,"leaders":4,"silent":0.45},
             "copy_delay":{"stream":{"copies":14,"total_s":0.42,"total_p90_s":1.7}},
             "jobs":[{"job":"a","failing":null},{"job":"b","failing":"late"}],
             "csp":{"mode":"enforce","reports":3}}
        """.trimIndent())
        val money = JSONObject("""{"ok":false,"accounts":8,"errors":2,"drifts":1,"at":100}""")
        val tiles = settingsServiceTiles(health, money, 200.0).associateBy { it.label }
        assertEquals(6, tiles.size)
        assertEquals("нет связи", tiles.getValue("Поток сделок").value)
        assertEquals("тишина 450 мс · лидеров 4", tiles.getValue("Поток сделок").note)
        assertTrue(tiles.getValue("Поток сделок").bad)
        assertEquals("420 мс", tiles.getValue("Копия через поток").value)
        assertTrue(tiles.getValue("Копия через поток").bad)
        assertEquals("2 расхожд.", tiles.getValue("Проверка денег").value)
        assertEquals("8 счетов · 1 мин назад · 1 мелких", tiles.getValue("Проверка денег").note)
        assertEquals("1 с ошибкой", tiles.getValue("Фоновые задачи").value)
        assertEquals("включена", tiles.getValue("Защита страниц (CSP)").value)
        assertEquals("работает 3 мин", tiles.getValue("Версия").note)
        assertEquals("/api/admin/money-check?run=1", settingsMoneyCheckPath)
    }

    @Test
    fun healthyJobsStartCollapsedAndOverdueOrFailedJobsStartOpen() {
        assertFalse(settingsJobsExpanded(emptyList()))
        assertFalse(settingsJobsExpanded(listOf(JSONObject("""{"failing":null,"overdue":0}"""))))
        assertTrue(settingsJobsExpanded(listOf(JSONObject("""{"failing":null,"overdue":18}"""))))
        assertTrue(settingsJobsExpanded(listOf(JSONObject("""{"failing":"timeout","overdue":0}"""))))
        assertEquals("сходится", settingsServiceTiles(JSONObject(), JSONObject("""{"ok":true}"""), 1.0)[2].value)
    }

    @Test
    fun rumUsesSiteMetricDeviceOrderAndWebUnits() {
        val data = JSONObject("""
            {"overall":[{"metric":"inp","device":"mobile","p75":249,"n":5,"good":false},
                        {"metric":"nav","device":"desktop","p75":1400,"n":3,"good":false},
                        {"metric":"cls","device":"mobile","p75":0.08,"n":9,"good":true}],
             "before":[{"metric":"loaf","device":"desktop","over":true,"n":2}],
             "pages":[{"page":"copy-trading","metric":"lcp","device":"mobile","p75":2200,"n":2,"good":true}]}
        """.trimIndent())
        val rows = settingsRumRows(data)
        assertEquals(listOf("Все страницы", "Неделей раньше", "Копирование"), rows.map { it.label })
        assertEquals(10, rows[0].cells.size)
        assertEquals(SettingsRumCell("249 мс", 5, false), rows[0].cells[0])
        assertNull(rows[0].cells[1])
        assertEquals(SettingsRumCell("1,4 с", 3, false), rows[0].cells[3])
        assertEquals(SettingsRumCell("0,08", 9, true), rows[0].cells[6])
        assertEquals(SettingsRumCell("дольше 12 с", 2, false), rows[1].cells[9])
        assertEquals(SettingsRumCell("2,2 с", 2, true), rows[2].cells[4])
        assertTrue(settingsRumRows(JSONObject()).isEmpty())
    }
}
