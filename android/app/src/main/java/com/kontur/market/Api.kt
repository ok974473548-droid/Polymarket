package com.kontur.market

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import java.io.StringReader
import kotlinx.coroutines.CancellationException
import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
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
class ApiError(message: String) : Exception(message)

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

    private suspend fun call(method: String, path: String, body: JSONObject?): Any = withContext(Dispatchers.IO) {
        exchange(method, path, body, showErrorBody=false)
    }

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
                         connected: (HttpURLConnection)->Unit = {}): Any {
        val server = base
        val c = try {
            URL(server + path).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw ApiError("Неверный адрес сервера")
        }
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
                (if (c.contentEncoding == "gzip") GZIPInputStream(s) else s).bufferedReader(Charsets.UTF_8).use { it.readText() }
            } ?: ""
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
                val msg = (parsed as? JSONObject)?.optString("error")?.takeIf { it.isNotBlank() } ?: "Ошибка сервера ($code)"
                throw ApiError(msg)
            }
            parsed
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: SignedOut) {
            throw e
        } catch (e: ApiError) {
            throw e
        } catch (e: Exception) {
            throw ApiError(if (showErrorBody) "TypeError: Failed to fetch" else "Нет связи с сервером. Проверьте интернет.")
        } finally {
            c.disconnect()
        }
    }

    companion object {
        /** The page inside the app knows it runs in the native app by this mark (it hides its own bottom bar). */
        val USER_AGENT = "NebulaNative/${BuildConfig.VERSION_NAME} (Android)"
    }
}
