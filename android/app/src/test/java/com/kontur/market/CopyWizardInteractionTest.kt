package com.kontur.market

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CopyWizardInteractionTest {
    @Test
    fun backKeepsTheSameDraftAndBlocksTheTraderStepInEditMode() {
        val draft = fixtureDraft()
        val rulesBack = copyPreviousStep(3, editing = false)
        assertEquals(2, rulesBack)
        assertEquals(1, copyPreviousStep(checkNotNull(rulesBack), editing = false))
        assertNull(copyPreviousStep(1, editing = false))
        assertEquals(2, copyPreviousStep(3, editing = true))
        assertNull(copyPreviousStep(2, editing = true))
        assertEquals(25.0, draft.payload(null).getDouble("amount"), 0.0)
        assertEquals(37, draft.payload(null).getInt("account"))
    }

    @Test
    fun repeatedSaveSkipsPostUntilTheFirstCompletesAndRetryKeepsTheDraft() = runBlocking {
        val draft = fixtureDraft()
        val gate = CopyWizardSubmission()
        val complete = CompletableDeferred<Unit>()
        val requests = mutableListOf<Pair<String, JSONObject>>()

        suspend fun post(path: String, body: JSONObject) {
            requests += path to body
            complete.await()
            if (requests.size == 1) throw ApiError("Проверка: создание копии отклонено")
        }

        suspend fun save() = gate.run { post(copyTradeMutation(null), draft.payload(null)) }

        val first = async(start = CoroutineStart.UNDISPATCHED) { runCatching { save() } }
        assertTrue(gate.sending.value)
        assertFalse(save())
        assertEquals(1, requests.size)
        complete.complete(Unit)
        assertTrue(first.await().exceptionOrNull() is ApiError)
        assertFalse(gate.sending.value)

        assertTrue(save())
        assertEquals(2, requests.size)
        assertEquals("/api/copy/trade", requests.last().first)
        assertEquals(requests.first().second.toString(), requests.last().second.toString())
        assertEquals(25.0, requests.last().second.getDouble("amount"), 0.0)
        assertEquals(37, requests.last().second.getInt("account"))
    }

    private fun fixtureDraft() = CopyDraft("0x" + "a".repeat(40), account = 37, amount = "25")
}
