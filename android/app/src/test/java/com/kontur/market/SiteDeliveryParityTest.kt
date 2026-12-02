package com.kontur.market

import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteDeliveryParityTest {
    @Test
    fun foregroundStreamResumesWithItsCursorAndClearsTheCapsuleWhileAway() = runBlocking {
        val foreground = MutableStateFlow(false)
        val opened = Channel<Pair<String?, String?>>(Channel.UNLIMITED)
        val updates = Channel<JSONObject?>(Channel.UNLIMITED)
        val received = mutableListOf<String>()
        val connectionCount = AtomicInteger()
        var haptics = 0

        withLocalServer { server, base ->
            server.createContext("/api/stream") { exchange ->
                val index = connectionCount.incrementAndGet()
                opened.trySend(exchange.headers["last-event-id"] to exchange.headers["cookie"])
                val stream = if (index == 1) {
                    "id: boot.10\nevent: copy\ndata: {\"status\":\"skipped\"}\n\n" +
                        "id: boot.11\nevent: copy\ndata: {\"status\":\"failed\"}\n\n" +
                        "id: boot.12\nevent: copy\ndata: {}\n\n" +
                        "id: boot.13\nevent: notify\ndata: {}\n\n" +
                        "id: boot.14\nevent: copy\ndata: {\"status\":\"filled\",\n" +
                        "data: \"who\":\"Orion\",\"outcome\":\"YES\",\"amount\":10.25,\"title\":\"Рынок\"}\n\n"
                } else {
                    "id: boot.15\nevent: copy\ndata: {\"status\":\"filled\",\"side\":\"sell\",\"outcome\":\"No\"}\n\n"
                }
                exchange.reply(200, "text/event-stream", stream)
            }
            val cursor = LiveFeedCursor()
            val lifecycle = launch {
                collectSiteLiveFeed(
                    foreground,
                    connect = { liveFeed(base, "/api/stream", cursor, reconnectDelayMs = 9000) { "sid=fixture" } },
                    publishCopy = { updates.trySend(it) },
                    onEvent = { received += it.kind },
                    haptic = { haptics++ },
                    copyTimeoutMs = 700,
                )
            }
            try {
                assertNull(withTimeoutOrNull(120) { opened.receive() })
                foreground.value = true
                assertEquals(null to "sid=fixture", withTimeout(3000) { opened.receive() })
                val first = withTimeout(3000) { updates.receive() }
                assertEquals("Копия: Orion · Да · $10,25 · Рынок", first?.let(::siteCopyMessage))
                assertEquals(listOf("copy", "copy", "copy", "notify", "copy"), received)
                assertEquals(1, haptics)

                foreground.value = false
                withTimeout(450) { assertNull(updates.receive()) }
                assertNull(withTimeoutOrNull(200) { opened.receive() })
                assertEquals(1, haptics)

                foreground.value = true
                assertEquals("boot.14" to "sid=fixture", withTimeout(3000) { opened.receive() })
                val second = withTimeout(3000) { updates.receive() }
                assertEquals("Продажа · Нет", second?.let(::siteCopyMessage))
                withTimeout(2000) { assertNull(updates.receive()) }
                assertEquals(2, haptics)
                assertEquals(2, connectionCount.get())
            } finally {
                lifecycle.cancelAndJoin()
            }
        }
    }

    @Test
    fun notificationPollingUsesTheSessionAndOnlyAlertsTheNewestUnreadInBackground() = runBlocking {
        withLocalServer { server, base ->
            val requested = Channel<Pair<String, String?>>(Channel.UNLIMITED)
            server.createContext("/api/notifications") { exchange ->
                requested.trySend(exchange.method to exchange.headers["cookie"])
                exchange.reply(200, "application/json", """
                    {"rows":[
                      {"id":12,"title":"Копия","body":"Куплен исход","link":"/event/test?contract=example","read":false},
                      {"id":11,"link":"/autopilot","read":1},
                      {"id":10,"link":"/notify","read":0},
                      {"id":9,"read":0},{"id":8,"read":0},{"id":7,"read":0},{"id":6,"read":0},
                      {"id":5,"read":0},{"id":5,"read":0},{"title":"Без id"}
                    ]}
                """.trimIndent())
            }
            val items = fetchSiteNotifications(base, "sid=fixture")
            assertNotNull(items)
            assertEquals("GET" to "sid=fixture", withTimeout(1000) { requested.receive() })
            val rows = requireNotNull(items)
            assertEquals("Куплен исход", rows.first().body)
            assertEquals("/event/test?contract=example", siteNotificationRoute(base, rows.first().link))

            val first = notificationDelivery(rows, listOf("10"), ready = false, foreground = false, permitted = true)
            assertTrue(first.alerts.isEmpty())
            assertEquals(listOf("10", "12", "11", "9", "8", "7", "6", "5"), first.seen)
            assertTrue(notificationDelivery(rows, first.seen, ready = true, foreground = false, permitted = true).alerts.isEmpty())
            assertTrue(notificationDelivery(rows, emptyList(), ready = true, foreground = true, permitted = true).alerts.isEmpty())
            assertTrue(notificationDelivery(rows, emptyList(), ready = true, foreground = false, permitted = false).alerts.isEmpty())

            val background = notificationDelivery(rows, listOf("10"), ready = true, foreground = false, permitted = true)
            assertEquals(listOf("6", "7", "8", "9", "12"), background.alerts.map(SiteNotification::id))
        }
    }

    @Test
    fun notificationNavigationKeepsLocalPathsAndRejectsOtherOrigins() {
        val base = "https://nebula.test"
        assertEquals("/portfolio?acc=2", siteNotificationRoute(base, "https://nebula.test:443/portfolio?acc=2#detail"))
        assertEquals("/autopilot", siteNotificationRoute(base, "autopilot"))
        assertEquals("/notify", siteNotificationRoute(base, "/copy/../notify"))
        assertNull(siteNotificationRoute(base, "https://external.test/autopilot"))
        assertNull(siteNotificationRoute(base, "//external.test/portfolio"))
        assertNull(siteNotificationRoute(base, "http://nebula.test/portfolio"))
        assertNull(siteNotificationRoute(base, "https://nebula.test:1234/portfolio"))
        assertNull(siteNotificationRoute(base, "https://actor@nebula.test/portfolio"))
    }

    private suspend fun withLocalServer(check: suspend (LocalServer, String) -> Unit) {
        val server = LocalServer()
        try {
            check(server, "http://127.0.0.1:" + server.port)
        } finally {
            server.close()
        }
    }

    private class LocalServer : Closeable {
        private val handlers = ConcurrentHashMap<String, (LocalRequest) -> Unit>()
        private val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = socket.localPort
        private val worker = Thread({
            while (!socket.isClosed) {
                val connection = try {
                    socket.accept()
                } catch (error: SocketException) {
                    if (socket.isClosed) break
                    throw error
                }
                connection.use { client ->
                    client.soTimeout = 2000
                    val input = client.getInputStream().bufferedReader(Charsets.US_ASCII)
                    val request = input.readLine()?.split(' ') ?: return@use
                    val headers = generateSequence { input.readLine() }
                        .takeWhile { it.isNotEmpty() }
                        .associate { it.substringBefore(':').lowercase(Locale.ROOT) to it.substringAfter(':').trim() }
                    val path = request[1].substringBefore('?')
                    val exchange = LocalRequest(request[0], headers, client)
                    val handle = handlers[path]
                    if (handle == null) exchange.reply(404, "text/plain", "Unexpected route") else handle(exchange)
                }
            }
        }, "nebula-loopback").apply { isDaemon = true; start() }

        fun createContext(path: String, handler: (LocalRequest) -> Unit) {
            handlers[path] = handler
        }

        override fun close() {
            socket.close()
            worker.join(2500)
        }
    }

    private class LocalRequest(val method: String, val headers: Map<String, String>, private val socket: Socket) {
        fun reply(status: Int, mime: String, body: String) {
            val bytes = body.toByteArray(Charsets.UTF_8)
            val headers = "HTTP/1.1 $status Fixture\r\nContent-Type: $mime\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
            val output = socket.getOutputStream()
            output.write(headers.toByteArray(Charsets.US_ASCII))
            output.write(bytes)
            output.flush()
        }
    }
}
