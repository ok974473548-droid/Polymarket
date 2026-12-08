package com.kontur.market

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** What a screen shows: the last good data (kept while refreshing), an error, and whether a load is running. */
class Loaded<T> {
    var data by mutableStateOf<T?>(null)
    var error by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    /** 3.15 (О8): when the data shown was read, in ms — for «данные от HH:MM» after a failed refresh. */
    var loadedAt by mutableStateOf(0L)
    internal var nonce by mutableIntStateOf(0)
    private var generation = 0
    fun refresh() { nonce++ }

    internal suspend fun read(onSignedOut: () -> Unit, load: suspend () -> T): Boolean {
        val request = ++generation
        val context = currentCoroutineContext()
        busy = true
        try {
            val result = load()
            context.ensureActive()
            if (generation == request) {
                data = result
                error = null
                loadedAt = System.currentTimeMillis()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: SignedOut) {
            context.ensureActive()
            if (generation == request) onSignedOut()
            return false
        } catch (e: Exception) {
            context.ensureActive()
            if (generation == request) error = e.message ?: "Ошибка"
        } finally {
            if (generation == request) busy = false
        }
        return generation == request
    }
}

/**
 * Loads on foreground entry, on refresh(), and every [everySec] seconds while started. A failed refresh keeps the
 * last good data. Signed out → [onSignedOut].
 */
@Composable
fun <T> rememberLoad(vararg keys: Any?, everySec: Int = 30, onSignedOut: () -> Unit, retained: Loaded<T>? = null, load: suspend () -> T): Loaded<T> {
    val st = remember(*keys, retained) { retained ?: Loaded<T>() }
    val page = LocalSitePageReads.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val started = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    val read by rememberUpdatedState(load)
    val signedOut by rememberUpdatedState(onSignedOut)
    val back = NetworkWatch.returns
    LaunchedEffect(st, st.nonce, page, page?.revision, lifecycle, started, back) {
        if (!started) return@LaunchedEffect
        while (true) {
            if (!st.read({ signedOut() }) { page.trackRead(read) }) return@LaunchedEffect
            delay(everySec * 1000L)
        }
    }
    return st
}
