package com.kontur.market

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** 3.13, блок «Главная»: «needs attention», today's percent, topic links, live refresh and the traders' shelf. */
class HomeBlockLogicTest {
    private val accounts = JSONObject("""{"autopilot_account_id":2,"accounts":[{"id":1,"kind":"main"},{"id":2,"kind":"autopilot","paused":true}]}""")
    private val pilot = JSONObject("""{"attention":[{"kind":"leader_out","title":"BTC 120K","event_slug":"btc","player":"Orion","wallet":"0x1"},
        {"kind":"other","title":"x"}]}""")

    @Test fun pauseComesFirstThenPlayersWhoLeft() {
        val alerts = homeAlerts(accounts, pilot)
        assertEquals(2, alerts.size)
        assertEquals("pause", alerts[0].key)
        assertEquals("/autopilot", alerts[0].route)
        assertTrue(alerts[1].text.startsWith("Orion вышел из «BTC 120K»"))
        // a running autopilot and no attention rows — nothing to show
        val running = JSONObject("""{"autopilot_account_id":2,"accounts":[{"id":2,"paused":false}]}""")
        assertTrue(homeAlerts(running, JSONObject()).isEmpty())
        assertTrue(homeAlerts(null, null).isEmpty())
    }

    @Test fun todayShowsItsShareOfTheMorningMoney() {
        val up = homeDayText(1012.0, 12.0).replace(' ', ' ').replace(' ', ' ')
        assertTrue(up, up.startsWith("▲ "))
        assertTrue(up, up.contains("1,2%"))
        assertTrue(up, up.endsWith(" сегодня"))
        assertTrue(homeDayText(990.0, -10.0).startsWith("▼ "))
        // nothing at the start of the day — no percent at all
        assertFalse(homeDayText(5.0, 5.0).contains("%"))
    }

    @Test fun topicsOpenTagPages() {
        assertEquals("/tags", homeTopicRoute("Все темы", ""))
        assertTrue(homeTopicRoute("Политика", "politics").startsWith("/tags/politics?l="))
        assertEquals(listOf("politics", "economy", "crypto", "sports", "tech", ""), homeTopics.map { it.second })
    }

    @Test fun moneyFollowsTheLiveEventsThatMoveIt() {
        for (kind in listOf("account", "copy", "fill", "autopilot")) assertTrue(kind, homeLiveRefresh(kind))
        assertFalse(homeLiveRefresh("prices"))
        assertFalse(homeLiveRefresh("notify"))
    }

    @Test fun tradersShelfIndexCountsTheBlocksAboveIt() {
        // title, money, feature, «more markets» — and for a person also the tiles
        assertEquals(4, homeTradersIndex(guest = true, alerts = false, steps = false, watched = false))
        assertEquals(5, homeTradersIndex(guest = false, alerts = false, steps = false, watched = false))
        assertEquals(8, homeTradersIndex(guest = false, alerts = true, steps = true, watched = true))
    }
}
