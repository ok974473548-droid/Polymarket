package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import me.saket.telephoto.flick.FlickToDismiss
import me.saket.telephoto.flick.FlickToDismissState
import me.saket.telephoto.flick.rememberFlickToDismissState
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState

/**
 * 3.22 (Telephoto): a picture opens full screen on a tap — pinch or double tap to zoom in, a flick up or down closes
 * it (as «Закрыть» and «назад» do). [content] is the small picture itself; without a picture the tap does nothing.
 */
@Composable
internal fun ZoomablePicture(url: String?, label: String?, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val context = LocalContext.current
    val base = remember(context) { Prefs.server(context) ?: Prefs.DEFAULT_SERVER }
    val src = remember(base, url) { Pictures.proxied(base, url) }
    var open by rememberSaveable(src) { mutableStateOf(false) }
    val tap = if (src == null) Modifier else Modifier.clickable(role = Role.Image, onClickLabel = "Открыть картинку") { open = true }
    Box(modifier.then(tap), content = content)
    if (open && src != null) PictureViewer(src, label) { open = false }
}

@OptIn(me.saket.telephoto.ExperimentalTelephotoApi::class)
@Composable
internal fun PictureViewer(src: String, label: String?, close: () -> Unit) {
    val latestClose by rememberUpdatedState(close)
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val calm = calmMotion
        val flick = rememberFlickToDismissState(dismissThresholdRatio = .12f, rotateOnDrag = !calm)
        val gesture = flick.gestureState
        if (gesture is FlickToDismissState.GestureState.Dismissing) LaunchedEffect(Unit) {
            delay(gesture.animationDuration.inWholeMilliseconds / 2)
            latestClose()
        }
        if (gesture is FlickToDismissState.GestureState.Dismissed) LaunchedEffect(Unit) { latestClose() }
        val shade = (1f - flick.offsetFraction).coerceIn(0f, 1f)
        Box(Modifier.fillMaxSize().background(ViewerShade.copy(alpha = .96f * shade))) {
            FlickToDismiss(flick, Modifier.fillMaxSize()) {
                val zoom = rememberZoomableImageState(rememberZoomableState())
                ZoomableAsyncImage(src, label, Modifier.fillMaxSize(), state = zoom)
            }
            NbClose(close, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(6.dp), color = Color.White.copy(alpha = .86f * shade))
            if (!label.isNullOrBlank()) Text(label, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(20.dp),
                color = Color.White.copy(alpha = .82f * shade), fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center, maxLines = 3)
        }
    }
}

private val ViewerShade = Color(0xFF0E0B14)
