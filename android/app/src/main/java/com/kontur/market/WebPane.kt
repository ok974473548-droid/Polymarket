package com.kontur.market

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.File

/**
 * The site's pages inside the app (markets, traders, an event, settings…) — one WebView for the whole app, so a page
 * keeps its state between visits. The session is the same as the native screens' (one cookie store).
 */
class WebHost(private val activity: Activity) {
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    @SuppressLint("SetJavaScriptEnabled")
    val view: WebView = WebView(activity).apply {
        setBackgroundColor(0xFF0B0712.toInt())
        val s = settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.setSupportZoom(false)
        // KonturAndroid — the site's settings know they run in the app; NebulaNative — the page hides its own bottom bar
        s.userAgentString = s.userAgentString + " KonturAndroid/" + BuildConfig.VERSION_NAME + " NebulaNative/" + BuildConfig.VERSION_NAME
        // 1.43: passkeys inside the app — for the site that lists this app in /.well-known/assetlinks.json
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
            WebSettingsCompat.setWebAuthenticationSupport(s, WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP)
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        addJavascriptInterface(Bridge(), "KonturAndroid")
        webChromeClient = WebChromeClient()
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val base = Uri.parse(Prefs.server(activity) ?: return false)
                if (req.url.host == base.host && req.url.port == base.port) return false
                runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, req.url)) }   // other sites — in the browser
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                loading = true
                error = null
            }

            override fun onPageFinished(view: WebView, url: String?) {
                loading = false
                CookieManager.getInstance().flush()
            }

            override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                if (req.isForMainFrame) {
                    loading = false
                    error = err.description?.toString() ?: "Нет связи"
                }
            }
        }
    }

    /** Show a path of the site; an already open page of the same address stays as it is. */
    fun show(path: String) {
        val url = (Prefs.server(activity) ?: Prefs.DEFAULT_SERVER) + path
        if (view.url != url) view.loadUrl(url)
    }

    fun reload() { error = null; view.reload() }

    inner class Bridge {
        @JavascriptInterface
        fun info(): String = JSONObject().put("version", BuildConfig.VERSION_NAME).put("notifications", "background").put("native", true).toString()

        @JavascriptInterface
        fun changeServer() { /* the native «Ещё» screen changes the server */ }

        /** Save text to Downloads (a WebView cannot download blob links). Returns a message for the person. */
        @JavascriptInterface
        fun saveFile(name: String, mime: String, text: String): String = try {
            val safe = name.replace(Regex("[^\\w.\\-]"), "_")
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safe)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                }
                val uri = activity.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("нет доступа к «Загрузкам»")
                activity.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                "Отчёт сохранён в «Загрузки»: $safe"
            } else {
                val dir = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)!!
                File(dir, safe).writeText(text, Charsets.UTF_8)
                "Отчёт сохранён: ${dir.absolutePath}/$safe"
            }
        } catch (e: Exception) {
            "Не удалось сохранить отчёт: ${e.message}"
        }
    }
}

/** A site page in the app's frame: a thin progress line while it loads, an error card with a retry. */
@Composable
fun WebPane(host: WebHost, path: String, modifier: Modifier = Modifier) {
    LaunchedEffect(path) { host.show(path) }
    Box(modifier.fillMaxSize()) {
        AndroidView(
            factory = { (host.view.parent as? ViewGroup)?.removeView(host.view); host.view },
            modifier = Modifier.fillMaxSize(),
            onRelease = { (it.parent as? ViewGroup)?.removeView(it) },
        )
        if (host.loading) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter), color = Nb.brand, trackColor = Nb.bg)
        host.error?.let { msg ->
            Column(Modifier.fillMaxSize().padding(16.dp)) { ErrorCard(msg) { host.reload() } }
        }
    }
}
