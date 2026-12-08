package com.kontur.market

import android.webkit.CookieManager
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

internal data class FeedMessage(val kind: String, val data: JSONObject)

internal class LiveFeedCursor {
    @Volatile
    var lastEventId: String? = null
}

/** 3.17: what the live channel is doing now — the strip and the tests read it. */
internal enum class LiveState { CONNECTING, LIVE, WAITING, NO_NETWORK, SIGNED_OUT }

/**
 * 3.17: the pause before the next try after [failures] tries in a row that brought nothing: the base pause, then twice as
 * long each time up to a minute, with a little jitter so phones that lost the server together do not return together.
 */
internal fun liveBackoff(failures: Int, baseMs: Long, random: () -> Double = Math::random): Long {
    val grown = (baseMs * (1L shl failures.coerceIn(0, 6))).coerceAtMost(60_000L).coerceAtLeast(baseMs)
    return grown + (grown * .2 * random()).toLong()
}

internal fun liveFeed(api: Api, path: String, cursor: LiveFeedCursor? = null, onState: (LiveState) -> Unit = {}) =
    liveFeed(api.base, path, cursor, online = { NetworkWatch.online }, onState = onState) { base -> CookieManager.getInstance().getCookie(base) }

/**
 * Server-sent events with a cursor (only what was missed is sent again). 3.17: no tries while the phone has no network
 * (back within a second of it returning), longer pauses while the server keeps failing, and a 401 ends the channel
 * ([LiveState.SIGNED_OUT]) instead of knocking every few seconds with a session that is gone.
 */
internal fun liveFeed(
    base: String,
    path: String,
    cursor: LiveFeedCursor? = null,
    reconnectDelayMs: Long = 3000,
    online: () -> Boolean = { true },
    onState: (LiveState) -> Unit = {},
    cookie: (String) -> String? = { null },
) = callbackFlow {
    val active = AtomicReference<HttpURLConnection?>()
    val worker = launch(Dispatchers.IO) {
        var failures = 0
        while (isActive) {
            if (!online()) {
                onState(LiveState.NO_NETWORK)
                while (isActive && !online()) delay(1000)
                failures = 0
            }
            var heard = false
            try {
                onState(LiveState.CONNECTING)
                val connection = URL(base + path).openConnection() as HttpURLConnection
                active.set(connection)
                if (!isActive) break
                connection.connectTimeout = 10_000
                connection.readTimeout = 35_000
                connection.setRequestProperty("Accept", "text/event-stream")
                cursor?.lastEventId?.let { connection.setRequestProperty("Last-Event-ID", it) }
                cookie(base)?.let { connection.setRequestProperty("Cookie", it) }
                if (connection.responseCode == 401) {
                    onState(LiveState.SIGNED_OUT)
                    break
                }
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { input ->
                    onState(LiveState.LIVE)
                    var kind = ""
                    var id: String? = null
                    val data = StringBuilder()
                    while (isActive) {
                        val line = input.readLine() ?: break
                        when {
                            line.startsWith("id:") -> id = line.substringAfter(':').trim()
                            line.startsWith("event:") -> kind = line.substringAfter(':').trim()
                            line.startsWith("data:") -> data.appendLine(line.substringAfter(':').trimStart())
                            line.startsWith(":") -> heard = true // the server's keep-alive
                            line.isEmpty() -> {
                                if (kind.isNotEmpty() && data.isNotEmpty()) {
                                    runCatching { JSONObject(data.toString()) }.getOrNull()?.let { body ->
                                        id?.let { cursor?.lastEventId = it.takeUnless(String::isEmpty) }
                                        heard = true
                                        send(FeedMessage(kind, body))
                                    }
                                }
                                kind = ""
                                id = null
                                data.clear()
                            }
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: IOException) {
                // A disconnected foreground client resumes after the pause below.
            } finally {
                active.getAndSet(null)?.disconnect()
            }
            failures = if (heard) 0 else failures + 1
            onState(LiveState.WAITING)
            // the pause ends early when the network comes back after being lost
            val until = System.currentTimeMillis() + liveBackoff(failures - 1, reconnectDelayMs)
            var wasOnline = online()
            while (isActive && System.currentTimeMillis() < until) {
                delay(250)
                val now = online()
                if (now && !wasOnline) break
                wasOnline = now
            }
        }
    }
    awaitClose {
        worker.cancel()
        active.getAndSet(null)?.disconnect()
    }
}
