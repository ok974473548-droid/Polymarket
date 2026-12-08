package com.kontur.market

import androidx.compose.ui.unit.dp
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject

/** Only a recognised provider's video player can be embedded. The Nebula session and navigation stay native. */
@Composable
internal fun EventBroadcast(event: JSONObject) {
    if (!event.optBoolean("live") || event.optBoolean("closed") || event.optBoolean("ended")) return
    val url = Uri.parse(event.optString("resolution"))
    if (url.scheme != "https" || url.userInfo != null) return
    val host = url.host?.removePrefix("www.")?.removePrefix("m.") ?: return
    val first = url.pathSegments.firstOrNull() ?: return
    val source: String?
    val site: String
    when (host) {
        "kick.com" -> { if (!Regex("[A-Za-z0-9_-]+").matches(first)) return; site = "Kick"; source = "https://player.kick.com/$first?muted=true&autoplay=true" }
        "youtube.com", "youtu.be" -> {
            val id = if (host == "youtu.be") first else url.getQueryParameter("v") ?: url.pathSegments.getOrNull(1)?.takeIf { first in setOf("embed","live","shorts") }
            if (id == null || !Regex("[A-Za-z0-9_-]{6,20}").matches(id)) return
            site = "YouTube"; source = "https://www.youtube-nocookie.com/embed/$id?mute=1&playsinline=1"
        }
        "twitch.tv" -> { if (first in setOf("directory","videos","p","settings")) return; site = "Twitch"; source = null }
        else -> return
    }
    var shown by rememberSaveable(url.toString()) { mutableStateOf(source != null) }
    val external = LocalUriHandler.current
    NbCard {
        Text("В эфире · $site")
        if (shown && source != null) {
            AndroidView(factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            request.isForMainFrame && (request.url.scheme != "https" || request.url.host != Uri.parse(source).host)
                    }
                    loadUrl(source)
                }
            }, modifier = Modifier.fillMaxWidth().aspectRatio(16f/9), onRelease = { it.stopLoading(); it.destroy() })
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (source != null) NbSoftKey(if (shown) "Скрыть" else "Показать трансляцию", small = true) { shown = !shown }
            NbSoftKey("Открыть на $site", small = true) { external.openUri(url.toString()) } }
    }
}
