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

internal fun liveFeed(api: Api, path: String, cursor: LiveFeedCursor? = null) =
    liveFeed(api.base, path, cursor) { base -> CookieManager.getInstance().getCookie(base) }

internal fun liveFeed(
    base: String,
    path: String,
    cursor: LiveFeedCursor? = null,
    reconnectDelayMs: Long = 3000,
    cookie: (String) -> String? = { null },
) = callbackFlow {
    val active = AtomicReference<HttpURLConnection?>()
    val worker = launch(Dispatchers.IO) {
        while (isActive) {
            try {
                val connection = URL(base + path).openConnection() as HttpURLConnection
                active.set(connection)
                if (!isActive) break
                connection.connectTimeout = 10_000
                connection.readTimeout = 35_000
                connection.setRequestProperty("Accept", "text/event-stream")
                cursor?.lastEventId?.let { connection.setRequestProperty("Last-Event-ID", it) }
                cookie(base)?.let { connection.setRequestProperty("Cookie", it) }
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { input ->
                    var kind = ""
                    var id: String? = null
                    val data = StringBuilder()
                    while (isActive) {
                        val line = input.readLine() ?: break
                        when {
                            line.startsWith("id:") -> id = line.substringAfter(':').trim()
                            line.startsWith("event:") -> kind = line.substringAfter(':').trim()
                            line.startsWith("data:") -> data.appendLine(line.substringAfter(':').trimStart())
                            line.isEmpty() -> {
                                if (kind.isNotEmpty() && data.isNotEmpty()) {
                                    runCatching { JSONObject(data.toString()) }.getOrNull()?.let { body ->
                                        id?.let { cursor?.lastEventId = it.takeUnless(String::isEmpty) }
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
                // A disconnected foreground client resumes after the stream retry delay.
            } finally {
                active.getAndSet(null)?.disconnect()
            }
            delay(reconnectDelayMs)
        }
    }
    awaitClose {
        worker.cancel()
        active.getAndSet(null)?.disconnect()
    }
}
