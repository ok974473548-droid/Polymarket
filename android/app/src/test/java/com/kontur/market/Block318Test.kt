package com.kontur.market

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** 3.18: notifications without Firebase, the widget, the app's own health log and the home-only plain HTTP. */
class Block318Test {
    private fun account(id: Int, kind: String, total: Double, day: Double? = null, paused: Boolean = false) = JSONObject()
        .put("id", id).put("kind", kind).put("name", "Счёт $id").put("cash", total).put("reserved", 0.0)
        .put("positions", 0.0).put("total", total).put("paused", paused).apply { if (day != null) put("day_change", day) }

    private fun body(vararg accounts: JSONObject) =
        JSONObject().put("accounts", JSONArray(accounts.toList())).put("autopilot_account_id", 2).toString()

    @Test fun widgetHidesMoneyWhenSignedOutOrLocked() {
        val b = body(account(1, "main", 100.0))
        assertEquals("Войдите в приложении", widgetFace(b, 0, locked = false, signedIn = false, now = 0).note)
        val locked = widgetFace(b, 0, locked = true, signedIn = true, now = 0)
        assertEquals("••••", locked.total)
        assertFalse(locked.note.contains("$"))
    }

    @Test fun widgetShowsTotalDayAndPilot() {
        val now = 1_800_000_000_000L
        val face = widgetFace(body(account(1, "main", 100.0, 5.0), account(2, "autopilot", 50.0, -2.0, paused = true)),
            now - 120_000, locked = false, signedIn = true, now = now)
        assertEquals(Fmt.usd(150.0), face.total)
        assertEquals(Fmt.signedUsd(3.0) + " за день", face.change)
        assertTrue(face.note, face.note.startsWith("Автопилот на паузе · данные "))
    }

    @Test fun widgetRefusesBrokenCopy() {
        assertEquals("—", widgetFace("{\"accounts\":\"нет\"}", 0, false, true, 0).total)
        assertEquals("—", widgetFace(null, 0, false, true, 0).total)
        assertEquals("—", widgetFace("не json", 0, false, true, 0).total)
    }

    @Test fun plainHttpOnlyAtHome() {
        listOf("https://polycontur.up.railway.app", "http://192.168.1.10:8787", "http://10.0.0.2", "http://172.20.1.1:80",
            "http://127.0.0.1:8787", "http://localhost:8787", "http://nas.local:8787", "http://100.101.1.2",
            "http://[::1]:8787", "http://box.home.arpa", "http://user@192.168.0.5").forEach { assertTrue(it, Prefs.plainHttpAllowed(it)) }
        listOf("http://example.com", "http://8.8.8.8", "http://172.32.0.1", "http://100.128.0.1", "http://192.169.1.1",
            "http://192.168.1.1@evil.com", "http://1.2.3", "http://300.1.1.1").forEach { assertFalse(it, Prefs.plainHttpAllowed(it)) }
    }

    @Test fun notificationChannelsAndGroups() {
        assertEquals(NotifyChannel.AUTOPILOT, notifyChannelOf("autopilot"))
        assertEquals(NotifyChannel.ALERTS, notifyChannelOf("search"))
        assertEquals(NotifyChannel.TRADES, notifyChannelOf("copy"))
        assertEquals(NotifyChannel.TRADES, notifyChannelOf(""))
        assertEquals(NotifyChannel.values().size, NotifyChannel.values().map { it.id }.toSet().size)
        fun n(k: Int) = List(k) { SiteNotification("$it", "t", "b", "/", true) }
        assertEquals("1 новое", groupSummaryText(n(1)))
        assertEquals("3 новых", groupSummaryText(n(3)))
        assertEquals("5 новых", groupSummaryText(n(5)))
        assertEquals("21 новое", groupSummaryText(n(21)))
    }

    @Test fun backgroundCheckTellsSignedOutApart() {
        LocalServer().use { server ->
            server.createContext("/api/notifications") { it.reply(401, "application/json", "{\"error\":\"нет\"}") }
            assertSame(NotificationFetch.SignedOut, fetchNotifications("http://127.0.0.1:" + server.port, null))
            server.createContext("/api/notifications") {
                it.reply(200, "application/json", "{\"rows\":[{\"id\":7,\"kind\":\"autopilot\",\"title\":\"A\",\"body\":\"B\",\"link\":\"/autopilot\",\"read\":0}]}")
            }
            val rows = fetchNotifications("http://127.0.0.1:" + server.port, null) as NotificationFetch.Rows
            assertEquals("autopilot", rows.items.single().kind)
            assertTrue(rows.items.single().unread)
            server.createContext("/api/notifications") { it.reply(503, "text/plain", "busy") }
            assertSame(NotificationFetch.Failed, fetchNotifications("http://127.0.0.1:" + server.port, null))
        }
        // the session cookie never goes in the clear to an internet address
        assertSame(NotificationFetch.Failed, fetchNotifications("http://example.com", "session=x"))
        assertEquals(0, postNotificationAction("http://example.com", "session=x", "/api/notifications/read", "{}"))
    }

    @Test fun crashRecordIsShortAndNamesOurCode() {
        val error = RuntimeException("outer", IllegalStateException("Пустой счёт"))
        val e = crashEntry(error, "main", "portfolio", 5)
        assertEquals("crash", e.kind)
        assertTrue(e.text, e.text.startsWith("Сбой IllegalStateException: Пустой счёт"))
        assertTrue(e.text, e.text.contains("Block318Test."))
        assertFalse(e.text.contains("поток"))
        assertTrue(crashEntry(Error("x"), "nebula-widget", "home", 0).text.endsWith("поток nebula-widget"))
        assertEquals(e, HealthEntry.of(e.json()))
    }

    @Test fun rumPagesMatchServerSections() {
        assertEquals("home", rumPage("home"))
        assertEquals("portfolio", rumPage("portfolio"))
        assertEquals("autopilot", rumPage("/autopilot?tab=bets"))
        assertEquals("trader", rumPage("/trader/0xabc"))
        assertEquals("event", rumPage("/event/some-slug"))
        assertEquals("copy-trading", rumPage("/copy"))
        assertEquals("other", rumPage("/app-settings"))
    }

    @Test fun speedNumbersAreTakenOnceAndHoldNoText() {
        Health.takeNumbers()
        Health.screen = "portfolio"
        Health.frame(20)
        assertNull(Health.takeNumbers())
        Health.frame(80)
        Health.started(1500)
        val sent = Health.takeNumbers()!!
        assertEquals("mobile", sent.getString("device"))
        val items = sent.getJSONArray("items")
        assertEquals(2, items.length())
        assertEquals("loaf", items.getJSONObject(0).getString("m"))
        assertEquals("portfolio", items.getJSONObject(0).getString("p"))
        assertEquals(1500L, items.getJSONObject(1).getLong("v"))
        assertEquals(setOf("m", "p", "v"), items.getJSONObject(0).keys().asSequence().toSet())
        assertNull(Health.takeNumbers())
        repeat(100) { Health.frame(60) }
        assertEquals(60, Health.takeNumbers()!!.getJSONArray("items").length())
        Health.screen = "home"
    }
}
