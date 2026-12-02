package com.kontur.market

import android.content.Context
import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
 * 2.0: the native screens' client for the Nebula server. The session lives in the WebView's cookie store, so the
 * native screens, the web screens inside the app and the background notifications share one sign-in.
 * No Origin header is sent: the server checks it only when present (a browser always sends it).
 */
class Api(private val ctx: Context) {
    val base: String get() = Prefs.server(ctx) ?: Prefs.DEFAULT_SERVER

    suspend fun get(path: String): Any = call("GET", path, null)
    suspend fun post(path: String, body: JSONObject = JSONObject()): Any = call("POST", path, body)

    suspend fun obj(path: String): JSONObject = get(path) as? JSONObject ?: JSONObject()
    suspend fun arr(path: String): JSONArray = get(path) as? JSONArray ?: JSONArray()

    private suspend fun call(method: String, path: String, body: JSONObject?): Any = withContext(Dispatchers.IO) {
        val url = base + path
        val c = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw ApiError("Неверный адрес сервера")
        }
        try {
            c.requestMethod = method
            c.connectTimeout = 12000
            c.readTimeout = 25000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("Accept-Encoding", "gzip")
            c.setRequestProperty("User-Agent", USER_AGENT)
            val cookies = CookieManager.getInstance().getCookie(base)
            if (!cookies.isNullOrEmpty()) c.setRequestProperty("Cookie", cookies)
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            c.headerFields["Set-Cookie"]?.forEach { CookieManager.getInstance().setCookie(base, it) }
            CookieManager.getInstance().flush()
            val stream = (if (code >= 400) c.errorStream else c.inputStream)
            val raw = stream?.let { s ->
                (if (c.contentEncoding == "gzip") GZIPInputStream(s) else s).bufferedReader(Charsets.UTF_8).use { it.readText() }
            } ?: ""
            val parsed: Any = if (raw.isBlank()) JSONObject() else try {
                JSONTokener(raw).nextValue()
            } catch (e: Exception) {
                JSONObject()
            }
            if (code == 401) throw SignedOut()
            if (code >= 400) {
                val msg = (parsed as? JSONObject)?.optString("error")?.takeIf { it.isNotBlank() } ?: "Ошибка сервера ($code)"
                throw ApiError(msg)
            }
            parsed
        } catch (e: SignedOut) {
            throw e
        } catch (e: ApiError) {
            throw e
        } catch (e: Exception) {
            throw ApiError("Нет связи с сервером. Проверьте интернет.")
        } finally {
            c.disconnect()
        }
    }

    companion object {
        /** The page inside the app knows it runs in the native app by this mark (it hides its own bottom bar). */
        val USER_AGENT = "NebulaNative/${BuildConfig.VERSION_NAME} (Android)"
    }
}
