package com.kontur.market

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

internal enum class SiteTour(val id: String, val steps: List<Pair<String, String>>) {
    Autopilot("autopilot", listOf(
        "bridge" to "Это мостик: капитал автопилота, результат сегодня и просадка. Он виден на всех вкладках.",
        "tabs" to "Команда — кто копируется, Сделки — что скопировано и почему пропущено, Решения — что и почему сделал автопилот.",
        "switch" to "Здесь автопилот включается и выключается.",
    )),
    Traders("traders", listOf(
        "pulse" to "Три подборки: кто в форме, кого лучше копировать и у кого больше всего в игре.",
        "views" to "Виды рейтинга. «Для копирования» — по оценке Nebula.",
    )),
}

internal fun siteTourStep(tour: SiteTour, first: Int, available: Set<String>): Int? =
    (first until tour.steps.size).firstOrNull { tour.steps[it].first in available }

internal class SiteTourAnchors {
    val bounds = mutableStateMapOf<String, Rect>()
    var scrollTo: (suspend (String) -> Unit)? = null
}

internal val LocalSiteTour = compositionLocalOf<SiteTourAnchors?> { null }

@Composable
internal fun Modifier.siteTourAnchor(id: String): Modifier {
    val anchors = LocalSiteTour.current ?: return this
    DisposableEffect(anchors, id) { onDispose { anchors.bounds.remove(id) } }
    return onGloballyPositioned { coordinates ->
        val rect = coordinates.boundsInWindow()
        if (rect.width > 0 && rect.height > 0) anchors.bounds[id] = rect else anchors.bounds.remove(id)
    }
}

@Composable
internal fun SiteTourHost(tour: SiteTour, ready: Boolean, enabled: Boolean = !LocalStill.current, content: @Composable () -> Unit) {
    val still = LocalStill.current
    if (!enabled || LocalConfiguration.current.screenWidthDp <= 760) {
        content()
        return
    }
    val prefs = LocalContext.current.getSharedPreferences("kontur", 0)
    val key = "tour:" + tour.id
    var complete by remember(key) { mutableStateOf(prefs.getBoolean(key, false)) }
    val anchors = remember(tour) { SiteTourAnchors() }
    val scope = rememberCoroutineScope()
    var index by remember(tour) { mutableStateOf<Int?>(null) }
    var advancing by remember { mutableStateOf(false) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val available = anchors.bounds.keys.toSet()
    LaunchedEffect(ready, complete, available) {
        if (ready && !complete && !advancing && index == null) index = siteTourStep(tour, 0, available)
    }
    fun finish() {
        prefs.edit().putBoolean(key, true).apply()
        complete = true
    }
    fun advance(from: Int) {
        if (advancing) return
        advancing = true
        scope.launch {
            try {
                for (next in from + 1 until tour.steps.size) {
                    val id = tour.steps[next].first
                    anchors.scrollTo?.invoke(id)
                    if (id in anchors.bounds || withTimeoutOrNull(400) {
                            snapshotFlow { id in anchors.bounds }.first { it }
                        } == true) {
                        index = next
                        return@launch
                    }
                }
                finish()
            } finally {
                advancing = false
            }
        }
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.boundsInWindow().topLeft }) {
        CompositionLocalProvider(LocalSiteTour provides anchors.takeUnless { complete }) { content() }
        index?.takeIf { ready && !complete && !advancing }?.let { current ->
            val (id, message) = tour.steps[current]
            val anchor = anchors.bounds[id] ?: return@let
            val shape = RoundedCornerShape(16.dp)
            val density = LocalDensity.current
            Canvas(Modifier.fillMaxSize()) {
                val target = anchor.translate(-origin.x, -origin.y)
                val left = target.left.coerceIn(0f, size.width)
                val top = target.top.coerceIn(0f, size.height)
                val right = target.right.coerceIn(left, size.width)
                val bottom = target.bottom.coerceIn(top, size.height)
                val shade = Color(0x8005030A)
                drawRect(shade, size = Size(size.width, top))
                drawRect(shade, Offset(0f, bottom), Size(size.width, size.height - bottom))
                drawRect(shade, Offset(0f, top), Size(left, bottom - top))
                drawRect(shade, Offset(right, top), Size(size.width - right, bottom - top))
                drawRoundRect(Nb.brand3, Offset(left, top), Size(right - left, bottom - top),
                    androidx.compose.ui.geometry.CornerRadius(16.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
            }
            val position = remember(anchor, density) { SiteTourPosition(anchor, with(density) { 12.dp.roundToPx() }) }
            val card: @Composable () -> Unit = {
                Column(Modifier.width(320.dp).shadow(14.dp, shape).background(Nb.cardTop, shape)
                    .border(1.dp, Nb.brand3, shape).semantics { paneTitle = "Подсказка" }.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Шаг ${current + 1} из ${tour.steps.size}", color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(message, color = Nb.text2, fontSize = 13.5.sp, lineHeight = 19.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, androidx.compose.ui.Alignment.End)) {
                        NbSheetButton("Пропустить", primary = false, onClick = ::finish)
                        NbSheetButton(if (current == tour.steps.lastIndex) "Понятно" else "Дальше") { advance(current) }
                    }
                }
            }
            if (still) Layout(modifier = Modifier.matchParentSize(), content = card) { children, constraints ->
                val popup = children.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
                val at = position.calculatePosition(IntRect.Zero, IntSize(constraints.maxWidth, constraints.maxHeight),
                    layoutDirection, IntSize(popup.width, popup.height))
                layout(constraints.maxWidth, constraints.maxHeight) { popup.place(at.x, at.y) }
            } else Popup(position, properties = PopupProperties(focusable = false), content = card)
        }
    }
}

private class SiteTourPosition(private val target: Rect, private val margin: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val right = (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)
        val bottom = (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin)
        return IntOffset(target.left.roundToInt().coerceIn(margin, right),
            (target.bottom.roundToInt() + margin).coerceIn(margin, bottom))
    }
}
