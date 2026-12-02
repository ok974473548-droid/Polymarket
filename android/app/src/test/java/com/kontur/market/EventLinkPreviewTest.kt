package com.kontur.market

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class EventLinkPreviewTest {
    private fun response() = JSONObject(
        """
        {"fetched":1796210050,"data":{"title":"Тестовый рынок","volume":1200,"end":"2026-12-02T11:14:10Z","contracts":[
          {"closed":true,"label":"Закрыт","outcomes":[{"price":1}]},
          {"closed":false,"label":"Действующий","change24h":0.049,"outcomes":[{"price":0.44}]},
          {"closed":false,"label":"Следующий","outcomes":[{"price":0.63}]}
        ]}}
        """.trimIndent(),
    )

    @Test fun contractQueriesShareTheEventSlug() {
        assertEquals("рынок + 2", eventLinkSlug("/event/%D1%80%D1%8B%D0%BD%D0%BE%D0%BA%20+%202?contract=c2&outcome=1#prices"))
        assertEquals(eventLinkSlug("/event/same?contract=a"), eventLinkSlug("/event/same?contract=b"))
        assertNull(eventLinkSlug("/event/"))
        assertNull(eventLinkSlug("/event/%zz"))
        assertNull(eventLinkSlug("/event/same/extra"))
        assertNull(eventLinkSlug("/traders/same"))
    }

    @Test fun previewUsesFirstOpenContractAndTheEventVolume() {
        val preview = eventPreviewData(response())!!
        assertEquals("Тестовый рынок", preview.title)
        assertEquals("Действующий", preview.label)
        assertEquals(0.44, preview.price!!, 0.0)
        assertEquals("+5 п. за сутки", preview.delta)
        assertEquals(1200.0, preview.volume!!, 0.0)
        assertTrue(eventPreviewDate(preview.end!!, ZoneId.of("UTC"))!!.startsWith("2 дек"))
        assertNull(eventPreviewDate("bad date", ZoneId.of("UTC")))
    }

    @Test fun closedMarketsFallbackAndMissingQuotesRemainVisible() {
        val preview = eventPreviewData(JSONObject("""{"contracts":[{"closed":true,"label":null,"change24h":-0.003},{"closed":true}]}"""))!!
        assertEquals("шанс «Да»", preview.label)
        assertNull(preview.price)
        assertNull(preview.delta)
        assertNull(preview.volume)
        assertNull(eventPreviewData(JSONObject()))
    }

    @Test fun concurrentAndRepeatedHoverShareOneGetEvenAfterLeaving() = runBlocking {
        val requests = mutableListOf<String>()
        val started = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<JSONObject>()
        val cache = EventPreviewCache(this) { path ->
            requests += path
            started.complete(Unit)
            answer.await()
        }
        val first = async { cache.load(eventLinkSlug("/event/market%20%26%20lab?contract=1")!!) }
        started.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) { cache.load(eventLinkSlug("/event/market%20%26%20lab?contract=2")!!) }
        first.cancelAndJoin()
        answer.complete(response())
        assertEquals("Действующий", second.await()?.label)
        assertEquals(0.44, cache.load("market & lab")!!.price!!, 0.0)
        assertEquals(listOf("/api/event?slug=market%20%26%20lab"), requests)
    }

    @Test fun failedGetCanBeRetriedOnTheNextHover() = runBlocking {
        val requests = mutableListOf<String>()
        val cache = EventPreviewCache(this) { path ->
            requests += path
            if (requests.size == 1) throw ApiError("fixture error")
            response()
        }
        assertNull(cache.load("retry"))
        assertEquals(0.44, cache.load("retry")!!.price!!, 0.0)
        assertEquals(0.44, cache.load("retry")!!.price!!, 0.0)
        assertEquals(listOf("/api/event?slug=retry", "/api/event?slug=retry"), requests)
    }
}
