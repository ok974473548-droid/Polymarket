package com.kontur.market

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import java.io.StringReader
import kotlinx.coroutines.CancellationException
import android.webkit.CookieManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/** The server said «sign in first» (401). */
class SignedOut : Exception("Войдите заново")

/** The server refused with its own message ({"error": "…"}) or there is no connection. */
open class ApiError(message: String) : Exception(message)

/** 3.15 (О2): why a request did not reach the server. */
internal enum class NetworkFailure { TIMEOUT, UNREACHABLE, BROKEN }

internal fun networkFailureOf(e: Exception): NetworkFailure = when (e) {
    is java.net.SocketTimeoutException -> NetworkFailure.TIMEOUT
    is java.net.UnknownHostException, is java.net.ConnectException, is java.net.NoRouteToHostException -> NetworkFailure.UNREACHABLE
    else -> NetworkFailure.BROKEN
}

/** «Проверьте интернет» only when the phone really is offline; otherwise say what the server did. */
internal fun networkErrorText(failure: NetworkFailure, online: Boolean): String = when {
    !online -> "Нет интернета. Проверьте Wi-Fi или мобильную сеть."
    failure == NetworkFailure.TIMEOUT -> "Сервер не ответил вовремя. Попробуйте ещё раз."
    failure == NetworkFailure.UNREACHABLE -> "Не удаётся связаться с сервером. Он может быть выключен или перезапускаться."
    else -> "Связь с сервером прервалась. Попробуйте ещё раз."
}

/** An error status without the server's own words. */
internal fun serverErrorText(code: Int): String = when (code) {
    502, 503, 504 -> "Сервер перезапускается или перегружен — попробуйте через минуту ($code)"
    in 500..599 -> "Сбой на сервере ($code)"
    404 -> "Не найдено на сервере (404)"
    429 -> "Слишком много запросов — подождите немного (429)"
    else -> "Ошибка сервера ($code)"
}

/** Whether the phone has a network with internet now (true when it cannot be told). */
internal fun phoneOnline(ctx: Context): Boolean = runCatching {
    val manager = ctx.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
    val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
    caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
}.getOrDefault(true)

/**
 * JSON client for the native screens.
 * The session cookie is shared by authenticated requests and periodic notifications.
 */
open class Api(private val ctx: Context) {
    val base: String get() = Prefs.server(ctx) ?: Prefs.DEFAULT_SERVER

    open suspend fun get(path: String): Any = call("GET", path, null)
    open suspend fun post(path: String, body: JSONObject = JSONObject()): Any = call("POST", path, body)

    suspend fun obj(path: String): JSONObject = get(path) as? JSONObject ?: JSONObject()
    suspend fun arr(path: String): JSONArray = get(path) as? JSONArray ?: JSONArray()
    internal suspend fun requireObject(path: String): JSONObject =
        get(path) as? JSONObject ?: throw ApiError("Сервер вернул неожиданный ответ")

    private suspend fun call(method: String, path: String, body: JSONObject?): Any =
        if (method != "GET") try {
            // 3.17: money goes out through the queue that outlives the screen and checks a broken answer
            if (body != null && MoneySend.guards(path)) {
                MoneySend.send(base + "|" + (Repos.current?.user ?: ""), path, body,
                    post = { p, b -> withContext(Dispatchers.IO) { exchange(method, p, b, showErrorBody = false) } },
                    read = { p -> get(p) })
            } else withContext(Dispatchers.IO) { exchange(method, path, body, showErrorBody = false) }
        } finally {
            // 3.16: a write makes the money stores stale — every screen showing them reads again (a refused one costs one read)
            Repos.afterWrite(path)
            // a read asked after a write must see the state after it, never join a read that began before it
            synchronized(inflight) { inflight.clear() }
        }
        else {
            // The same GET asked by several parts of a screen at once (the header, the dock capsule, the page) goes to
            // the server once; each caller parses its own copy, so nobody shares a mutable JSONObject.
            val key = base + path
            val shared = synchronized(inflight) {
                inflight[key] ?: Shared.async { readGet(path) }.also { job ->
                    inflight[key] = job
                    job.invokeOnCompletion { synchronized(inflight) { if (inflight[key] === job) inflight.remove(key) } }
                }
            }
            val raw = shared.await()
            withContext(Dispatchers.Default) { interpret(raw, showErrorBody = false) }
        }

    /** One GET: the status and the body text, with cookies stored; parsing is left to each caller. */
    private fun readGet(path: String): Raw = transfer("GET", path, null) {}

    /** The reference page displays the JSON returned by a public example, including an HTTP error body. */
    suspend fun guideExample(path: String): Any = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { result ->
            try {
                result.resume(exchange("GET", path, null, showErrorBody=true) { connection ->
                    result.invokeOnCancellation { connection.disconnect() }
                    if (!result.isActive) throw CancellationException()
                })
            } catch (error: Exception) {
                if (result.isActive) result.resumeWithException(error)
            }
        }
    }

    private fun exchange(method: String, path: String, body: JSONObject?, showErrorBody: Boolean,
                         connected: (HttpURLConnection)->Unit = {}): Any =
        interpret(transfer(method, path, body, showErrorBody, connected), showErrorBody)

    internal class Raw(val code: Int, val text: String)

    private fun transfer(method: String, path: String, body: JSONObject?, showErrorBody: Boolean = false,
                         connected: (HttpURLConnection)->Unit): Raw {
        val server = base
        // 3.18: a server saved before this check, at an internet address over plain HTTP, gets nothing sent to it
        if (!Prefs.plainHttpAllowed(server)) throw ApiError(Prefs.PLAIN_HTTP_REFUSED)
        val c = try {
            URL(server + path).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw ApiError("Неверный адрес сервера")
        }
        var reusable = false
        // 3.17: once the whole request is written, a failure no longer means «not sent» — the server may have done it
        var written = false
        return try {
            connected(c)
            c.requestMethod = method
            c.connectTimeout = 12000
            c.readTimeout = 25000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("Accept-Encoding", "gzip")
            c.setRequestProperty("User-Agent", USER_AGENT)
            val cookieManager = CookieManager.getInstance()
            val cookies = cookieManager.getCookie(server)
            if (!cookies.isNullOrEmpty()) c.setRequestProperty("Cookie", cookies)
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                written = true
            }
            val code = c.responseCode
            val receivedCookies = c.headerFields.entries.filter { (name, _) -> name?.equals("Set-Cookie", ignoreCase = true) == true }
                .flatMap { it.value }
            if (receivedCookies.isNotEmpty()) {
                receivedCookies.forEach { cookieManager.setCookie(server, it) }
                cookieManager.flush()
            }
            val stream = (if (code >= 400) c.errorStream else c.inputStream)
            val raw = stream?.let { s ->
                (if (c.contentEncoding == "gzip") GZIPInputStream(s, 16 * 1024) else s).reader(Charsets.UTF_8).buffered(16 * 1024).use { it.readText() }
            } ?: ""
            reusable = true
            Raw(code, raw)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: ApiError) {
            throw e
        } catch (e: Exception) {
            val text = if (showErrorBody) "TypeError: Failed to fetch" else networkErrorText(networkFailureOf(e), phoneOnline(ctx))
            throw if (written && method != "GET") SendUnknown(text) else ApiError(text)
        } finally {
            // A fully read and closed response leaves its socket in the pool for the next request (no new TCP + TLS
            // handshake, 0.1–0.4 s each); only a broken exchange drops the connection.
            if (!reusable) c.disconnect()
        }
    }

    private fun interpret(response: Raw, showErrorBody: Boolean): Any {
        val code = response.code
        val raw = response.text
        if (showErrorBody) {
            if (raw.isBlank()) throw ApiError("SyntaxError: Failed to execute 'json' on 'Response': Unexpected end of JSON input")
            // JsonReader in strict mode accepts scalar roots when enclosed in a one-item array.
            try {
                JsonReader(StringReader("[$raw]")).use { reader ->
                    reader.beginArray()
                    reader.skipValue()
                    reader.endArray()
                    check(reader.peek() == JsonToken.END_DOCUMENT)
                }
            } catch (_: Exception) {
                throw ApiError("SyntaxError: Некорректный JSON")
            }
        }
        val parsed: Any = if (raw.isBlank()) JSONObject() else try {
            JSONTokener(raw).nextValue()
        } catch (_: org.json.JSONException) {
            if (code < 400 || showErrorBody) throw ApiError("Сервер вернул неожиданный ответ") else JSONObject()
        }
        if (code == 401 && !showErrorBody) throw SignedOut()
        if (code >= 400 && !showErrorBody) {
            val msg = (parsed as? JSONObject)?.optString("error")?.takeIf { it.isNotBlank() } ?: serverErrorText(code)
            throw ApiError(msg)
        }
        return parsed
    }

    companion object {
        /** Requests shared between callers outlive any one screen, so one caller leaving does not cancel the rest. */
        private val Shared = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val inflight = HashMap<String, Deferred<Raw>>()

        /** The page inside the app knows it runs in the native app by this mark (it hides its own bottom bar). */
        val USER_AGENT = "NebulaNative/${BuildConfig.VERSION_NAME} (Android)"
    }
}
