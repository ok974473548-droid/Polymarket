package com.kontur.market

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LoadRecoveryTest {
    @Test
    fun cancelledRefreshCannotReplaceLastGoodValueOrClearNewRequestBusyFlag() = runBlocking {
        val loaded = Loaded<String>().apply { data = "saved" }
        val late = CompletableDeferred<String>()
        val fresh = CompletableDeferred<String>()
        val old = launch(start = CoroutineStart.UNDISPATCHED) {
            loaded.read({ error("Unexpected sign-out") }) { withContext(NonCancellable) { late.await() } }
        }
        old.cancel()
        val current = launch(start = CoroutineStart.UNDISPATCHED) {
            loaded.read({ error("Unexpected sign-out") }) { fresh.await() }
        }

        late.complete("obsolete")
        old.join()
        assertEquals("saved", loaded.data)
        assertNull(loaded.error)
        assertTrue(loaded.busy)

        fresh.complete("current")
        current.join()
        assertEquals("current", loaded.data)
        assertFalse(loaded.busy)
    }

    @Test
    fun failedReadKeepsExistingDataAndRetryClearsError() = runBlocking {
        val loaded = Loaded<String>().apply { data = "saved" }
        val signedOut = { error("Unexpected sign-out") }

        assertTrue(loaded.read(signedOut) { throw ApiError("Ошибка сервера") })
        assertEquals("saved", loaded.data)
        assertEquals("Ошибка сервера", loaded.error)
        assertFalse(loaded.busy)

        assertTrue(loaded.read(signedOut) { "current" })
        assertEquals("current", loaded.data)
        assertNull(loaded.error)
        assertFalse(loaded.busy)
    }
}

class LoadLifecycleTest {
    private val ui = BrowseSearchTestDriver(virtualDelay = true)
    @get:Rule val paparazzi = ui.paparazzi

    @Test
    fun pollingPausesOnStopAndRefreshesImmediatelyOnStart() {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        var reads = 0
        var stoppedFrames = 0
        ui.interact(
            {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    val state = rememberLoad("lifecycle", everySec = 1, onSignedOut = {}) { "Данные ${++reads}" }
                    Text(state.data.orEmpty())
                }
            },
            {
                assertEquals(0, reads)
                owner.lifecycle.currentState = Lifecycle.State.STARTED
                true
            },
            {
                if (!it.visible("Данные 1")) false else {
                    owner.lifecycle.currentState = Lifecycle.State.CREATED
                    true
                }
            },
            {
                assertEquals(1, reads)
                assertTrue(it.visible("Данные 1"))
                if (++stoppedFrames < 24) false else {
                    owner.lifecycle.currentState = Lifecycle.State.STARTED
                    true
                }
            },
            { it.visible("Данные 2") },
        )
        assertEquals(2, reads)
    }
}
