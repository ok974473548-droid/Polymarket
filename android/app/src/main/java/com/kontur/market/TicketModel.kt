package com.kontur.market

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 3.17: the ticket's logic without its drawing — the server's preview of the order (/api/quote, again every 5 s), one send
 * at a time, the result and the reason a send failed. The form itself (side, sum, price…) stays with the screen, which
 * keeps it through a restart of the app.
 */
internal class TicketModel(
    private val post: suspend (String, JSONObject) -> Any,
    /** Tests run the model on their own scope; on a phone it is the model's own. */
    private val workScope: CoroutineScope? = null,
) : ViewModel() {
    var quote by mutableStateOf<JSONObject?>(null)
        private set
    var quoteError by mutableStateOf<String?>(null)
        private set
    var sending by mutableStateOf(false)
        private set
    var result by mutableStateOf<TicketResult?>(null)
    var sendError by mutableStateOf<String?>(null)

    private val scope get() = workScope ?: viewModelScope
    private var quoting: Job? = null

    /** The form changed: the old preview and its error no longer describe it. */
    fun formChanged() {
        quote = null
        quoteError = null
        sendError = null
    }

    /** Previews [body] after a short pause, then every [everyMs]; a newer form replaces it. Null — nothing to preview. */
    fun watchQuote(body: JSONObject?, onSignedOut: () -> Unit, pauseMs: Long = 300, everyMs: Long = 5000) {
        quoting?.cancel()
        if (body == null) return
        quoting = scope.launch {
            delay(pauseMs)
            while (true) {
                try {
                    quote = post("/api/quote", body) as? JSONObject
                    quoteError = null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: SignedOut) {
                    onSignedOut()
                    return@launch
                } catch (e: Exception) {
                    quoteError = e.message
                    quote = null
                }
                delay(everyMs)
            }
        }
    }

    /** Can the order go now: not sending, nothing shown yet, a fresh preview without error. */
    fun ready(): Boolean = !sending && result == null && quote != null && quoteError == null

    /**
     * Sends the order once. The send itself goes through the money queue, so it reaches its end even if the ticket is
     * closed meanwhile; this model only waits for it to show the outcome.
     */
    fun submit(payload: JSONObject, buy: Boolean, onSignedOut: () -> Unit, after: (TicketResult?, String?) -> Unit) {
        if (sending) return
        sending = true
        sendError = null
        scope.launch {
            try {
                val answer = post("/api/order", payload) as? JSONObject ?: JSONObject()
                val made = ticketResult(answer, buy)
                result = made
                after(made, null)
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                onSignedOut()
            } catch (e: Exception) {
                // С1: the reason stays in the sheet until the person changes the order
                val reason = e.message ?: "Заявка не отправлена — проверьте связь и попробуйте ещё раз"
                sendError = reason
                after(null, reason)
            } finally {
                sending = false
            }
        }
    }

    fun again() { result = null }
}
