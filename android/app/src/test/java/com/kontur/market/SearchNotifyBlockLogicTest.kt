package com.kontur.market

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** 3.11, блок «Поиск и уведомления»: groups by the server's kind, where a note without a link leads, «новое» at saved searches. */
class SearchNotifyBlockLogicTest {
    private fun note(json: String) = JSONObject(json)

    @Test fun serverKindWinsOverWordsInTheText() {
        // a copy whose text mentions «состав» used to fall into the autopilot group
        assertEquals(BellGroup.Copy, bellGroup(note("""{"kind":"copy","title":"Скопирована сделка","body":"состав команды Real"}""")))
        assertEquals(BellGroup.Search, bellGroup(note("""{"kind":"search","title":"Новое по поиску «трамп»"}""")))
        assertEquals(BellGroup.Autopilot, bellGroup(note("""{"kind":"autopilot","title":"Решение"}""")))
        // old rows without a kind are still sorted by their words
        assertEquals(BellGroup.Autopilot, bellGroup(note("""{"title":"Игрок на скамейке"}""")))
    }

    @Test fun noteWithoutLinkLeadsByItsKind() {
        assertEquals("/autopilot?tab=journal", bellTarget(note("""{"kind":"autopilot","link":""}""")))
        assertEquals("/search", bellTarget(note("""{"kind":"search","link":null}""")))
        assertEquals("/copy-trading", bellTarget(note("""{"kind":"copy"}""")))
        assertEquals("/event/x", bellTarget(note("""{"kind":"copy","link":"/event/x"}""")))
    }

    @Test fun savedSearchesWithUnreadNotesAreFresh() {
        val rows = listOf(
            note("""{"kind":"search","read":0,"link":"/search?saved=7"}"""),
            note("""{"kind":"search","read":1,"link":"/search?saved=8"}"""),
            note("""{"kind":"copy","read":0,"link":"/search?saved=9"}"""),
        )
        assertEquals(setOf("7"), bellSavedFresh(rows))
    }

    @Test fun hiddenSavedSearchAndClearedHistoryLeaveTheHomeView() {
        val home = JSONObject("""{"saved":[{"id":"1"},{"id":"2"}],"recent":["a","b"]}""")
        var shown = searchHomeAfterWrite(home, searchSavedDelete("1"))
        shown = searchHomeAfterWrite(shown, searchClearHistory())
        assertEquals(1, shown.getJSONArray("saved").length())
        assertEquals(0, shown.getJSONArray("recent").length())
        assertEquals(2, home.getJSONArray("saved").length())
    }
}
