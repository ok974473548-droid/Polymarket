package com.kontur.market

import androidx.biometric.BiometricPrompt
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** 3.12, блок «Оболочка»: the lock's delay and messages, the menu without the dock's items, the server check, people search. */
class ShellBlockLogicTest {
    @Test fun lockDelayIsTheChosenMinutes() {
        assertTrue(lockDue(0, 0))
        assertTrue(lockDue(10, 0))
        assertFalse(lockDue(59_000, 1))
        assertTrue(lockDue(60_000, 1))
        assertFalse(lockDue(4 * 60_000L, 5))
        assertTrue(lockDue(15 * 60_000L, 15))
        assertEquals(listOf(0, 1, 5, 15), Prefs.LOCK_DELAYS)
        assertEquals("Сразу", lockDelayLabel(0))
        assertEquals("Через 15 мин", lockDelayLabel(15))
        assertTrue(lockDelayNote(5).contains("дольше 5 мин"))
    }

    @Test fun cancelledFingerprintIsExplainedInPlainWords() {
        assertTrue(lockErrorText(BiometricPrompt.ERROR_USER_CANCELED, "Authentication canceled by user").startsWith("Проверка отменена"))
        assertTrue(lockErrorText(BiometricPrompt.ERROR_NEGATIVE_BUTTON, "Cancel").startsWith("Проверка отменена"))
        assertTrue(lockErrorText(BiometricPrompt.ERROR_LOCKOUT, "Too many attempts").startsWith("Слишком много попыток"))
        // anything else keeps the phone's own words
        assertEquals("Датчик занят", lockErrorText(BiometricPrompt.ERROR_HW_UNAVAILABLE, "Датчик занят"))
        assertEquals("Телефон не смог проверить отпечаток", lockErrorText(999, ""))
    }

    @Test fun menuLeavesOutWhatTheDockHas() {
        val paths = siteMenuLinks(admin = false, guest = false).map { it.second }
        for (dock in Tab.entries) assertFalse(dock.path in paths)
        assertEquals("/notify", paths.first())
        assertEquals("/settings", paths.last())
        assertFalse("/admin" in paths)
        assertTrue("/admin" in siteMenuLinks(admin = true, guest = false).map { it.second })
        val guest = siteMenuLinks(admin = false, guest = true).map { it.second }
        assertFalse("/notify" in guest)
        assertFalse("/settings" in guest)
    }

    @Test fun serverCheckTellsANebulaServerFromAnythingElse() {
        assertEquals(ServerProbe.Ok("1.48.2"), serverProbeOf(200, """{"ok":true,"version":"1.48.2"}"""))
        assertEquals("Сервер отвечает · версия 1.48.2", serverProbeText(serverProbeOf(200, """{"ok":true,"version":"1.48.2"}""")))
        assertEquals(ServerProbe.Fail("это не сервер Nebula"), serverProbeOf(200, "<html>router</html>"))
        assertEquals(ServerProbe.Fail("это не сервер Nebula"), serverProbeOf(200, """{"hello":1}"""))
        assertEquals(ServerProbe.Fail("ответ 502"), serverProbeOf(502, ""))
        assertEquals("Сервер не отвечает: ответ 502", serverProbeText(ServerProbe.Fail("ответ 502")))
    }

    @Test fun peopleSearchMatchesPartOfTheName() {
        val users = listOf("Andrey", "admin", "Gleb", "olga").map { JSONObject().put("username", it) }
        assertEquals(users, adminUserFilter(users, "  "))
        assertEquals(listOf("Andrey", "admin"), adminUserFilter(users, "a").filter { it.optString("username").lowercase().startsWith("a") }.map { it.optString("username") })
        assertEquals(listOf("Gleb"), adminUserFilter(users, "LE").map { it.optString("username") })
        assertTrue(adminUserFilter(users, "zz").isEmpty())
    }
}
