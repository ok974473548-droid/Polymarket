package com.kontur.market

import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal class LocalServer : Closeable {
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

internal class LocalRequest(val method: String, val headers: Map<String, String>, private val socket: Socket) {
    fun reply(status: Int, mime: String, body: String) = reply(status, mime, body.toByteArray(Charsets.UTF_8))

    fun reply(status: Int, mime: String, bytes: ByteArray) {
        val headers = "HTTP/1.1 $status Fixture\r\nContent-Type: $mime\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        val output = socket.getOutputStream()
        output.write(headers.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }
}
