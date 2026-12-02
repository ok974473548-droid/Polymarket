package com.kontur.market

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/** What a screen shows: the last good data (kept while refreshing), an error, and whether a load is running. */
class Loaded<T> {
    var data by mutableStateOf<T?>(null)
    var error by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    internal var nonce by mutableIntStateOf(0)
    fun refresh() { nonce++ }
}

/**
 * Loads at once, again on refresh() and every [everySec] seconds while the screen is shown. A failed refresh keeps the
 * figures on screen (the error shows only when there is nothing to show), as the site does. Signed out → [onSignedOut].
 */
@Composable
fun <T> rememberLoad(vararg keys: Any?, everySec: Int = 30, onSignedOut: () -> Unit, retained: Loaded<T>? = null, load: suspend () -> T): Loaded<T> {
    val st = remember(*keys, retained) { retained ?: Loaded<T>() }
    val page = LocalSitePageReads.current
    LaunchedEffect(st, st.nonce, page?.revision) {
        while (true) {
            st.busy = true
            try {
                st.data = page.trackRead(load)
                st.error = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: SignedOut) {
                onSignedOut()
                return@LaunchedEffect
            } catch (e: Exception) {
                st.error = e.message ?: "Ошибка"
            } finally {
                st.busy = false
            }
            delay(everySec * 1000L)
        }
    }
    return st
}
