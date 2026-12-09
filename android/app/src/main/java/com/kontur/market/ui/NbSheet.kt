package com.kontur.market

import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.activity.addCallback
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.launch
import kotlin.math.min

internal enum class SheetDetent { Expanded, Half, Peek, Closed }
internal enum class SheetPull { Scroll, Surface, Disabled }

internal fun ticketSheetRelease(position: Float, velocity: Float, expanded: Float, half: Float,
                                peek: Float, closed: Float, fling: Float): SheetDetent {
    if (velocity > fling) return SheetDetent.Closed
    if (velocity < -fling) return SheetDetent.Expanded
    return listOf(SheetDetent.Expanded to expanded, SheetDetent.Half to half,
        SheetDetent.Peek to peek, SheetDetent.Closed to closed).minBy { kotlin.math.abs(position - it.second) }.first
}

private val sheetSpring = CubicBezierEasing(.34f, 1.08f, .64f, 1f)

private class SheetDismiss { var run: (() -> Unit)? = null }

internal val LocalNbSheetDismiss = staticCompositionLocalOf<((() -> Unit)?) -> Unit> { { } }

/** The mobile Nebula dialog: scrollable body, grab handle, and dismissal from the top of the body. */
@Composable
internal fun NbSheet(
    title: String,
    onClose: () -> Unit,
    tall: Boolean = false,
    fullScreen: Boolean = false,
    scrollBody: Boolean = true,
    canDismiss: () -> Boolean = { true },
    hideHeader: Boolean = false,
    startExpanded: Boolean = false,
    modifier: Modifier = Modifier,
    containerColor: Color = if (fullScreen) Color(0xFFE2DBEC) else Color(0xF0FFFFFF),
    headerColor: Color = Color.White.copy(alpha = .018f),
    fillHeight: Boolean = false,
    bodyPadding: PaddingValues = if (scrollBody) PaddingValues(16.dp) else PaddingValues(0.dp),
    titleSize: TextUnit = 17.sp,
    bodyScrollState: ScrollState = rememberScrollState(),
    bodySpacing: Dp = 12.dp,
    enterFromBottom: Boolean = true,
    ticketDetents: Boolean = false,
    onDismissRequest: (() -> Unit)? = null,
    pull: SheetPull = SheetPull.Scroll,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val still = calmMotion
    val dismiss = remember { SheetDismiss() }
    val layer: @Composable () -> Unit = {
        SheetLayer(title, onClose, tall, fullScreen, scrollBody, canDismiss, hideHeader, startExpanded,
            modifier, containerColor, headerColor, fillHeight, bodyPadding, titleSize, bodyScrollState, bodySpacing,
            enterFromBottom, ticketDetents, onDismissRequest, pull, dismiss, footer, content)
    }
    // Paparazzi captures a single window; use the same layer in its snapshot frame.
    if (still) {
        BackHandler { dismiss.run?.invoke() }
        SheetSnapshotFrame(layer)
    } else {
        SheetWindow({ dismiss.run?.invoke() }, layer)
    }
}

@Composable
private fun SheetWindow(close: () -> Unit, content: @Composable () -> Unit) {
    val host = LocalView.current
    val parent = rememberCompositionContext()
    val viewId = rememberSaveable { View.generateViewId() }
    val latestContent by rememberUpdatedState(content)
    val latestClose by rememberUpdatedState(close)
    val blurRadius = with(LocalDensity.current) { 7.dp.roundToPx() }
    DisposableEffect(host, parent, viewId, blurRadius) {
        // Compose UI 1.7 measures a full-width Dialog against Configuration.screenHeightDp,
        // independently of the space its window actually receives after the keyboard opens.
        val modal = ComponentDialog(host.context, R.style.Theme_Kontur_Sheet)
        val window = requireNotNull(modal.window)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        window.setSoftInputMode(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING else WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        window.setDimAmount(0f)
        val hostFlags = (host.rootView.layoutParams as? WindowManager.LayoutParams)?.flags ?: 0
        if (hostFlags and WindowManager.LayoutParams.FLAG_SECURE != 0) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = blurRadius }
        }
        modal.setCanceledOnTouchOutside(false)
        modal.onBackPressedDispatcher.addCallback { latestClose() }
        val dialogView = ComposeView(modal.context).apply {
            id = viewId
            setParentCompositionContext(parent)
            setViewTreeLifecycleOwner(host.findViewTreeLifecycleOwner())
            setViewTreeViewModelStoreOwner(host.findViewTreeViewModelStoreOwner())
            setViewTreeSavedStateRegistryOwner(host.findViewTreeSavedStateRegistryOwner())
            setContent {
                CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides modal) {
                    Box(Modifier.fillMaxSize().semantics { dialog() }) { CelebrateLayer { latestContent() } }
                }
            }
        }
        modal.setContentView(dialogView)
        modal.show()
        onDispose {
            modal.dismiss()
            dialogView.disposeComposition()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SheetLayer(
    title: String,
    onClose: () -> Unit,
    tall: Boolean,
    fullScreen: Boolean,
    scrollBody: Boolean,
    canDismiss: () -> Boolean,
    hideHeader: Boolean,
    startExpanded: Boolean,
    modifier: Modifier,
    containerColor: Color,
    headerColor: Color,
    fillHeight: Boolean,
    bodyPadding: PaddingValues,
    titleSize: TextUnit,
    bodyScroll: ScrollState,
    bodySpacing: Dp,
    enterFromBottom: Boolean,
    ticketDetents: Boolean,
    onDismissRequest: (() -> Unit)?,
    pull: SheetPull,
    dismissAction: SheetDismiss,
    footer: (@Composable () -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val still = calmMotion
    val latestClose by rememberUpdatedState(onClose)
    val latestCanDismiss by rememberUpdatedState(canDismiss)
    val latestDismissRequest by rememberUpdatedState(onDismissRequest)
    val initial = if (tall && !startExpanded) SheetDetent.Half else SheetDetent.Expanded
    val state = remember(initial) {
        AnchoredDraggableState(
            initialValue = initial,
            positionalThreshold = { it * .25f },
            velocityThreshold = { with(density) { 700.dp.toPx() } },
            snapAnimationSpec = tween(340, easing = siteEnter),
            decayAnimationSpec = exponentialDecay(),
        )
    }
    val entrance = remember { Animatable(if (still) 0f else 1f) }
    LaunchedEffect(entrance) { entrance.animateTo(0f, tween(if (still) 0 else 500, easing = siteEnter)) }
    var sheetHeight by remember { mutableFloatStateOf(0f) }
    var dragOrigin by remember { mutableFloatStateOf(Float.NaN) }
    var closing by remember { mutableStateOf(false) }
    var atDetent by remember { mutableStateOf(initial) }
    val startsAtTop = remember { mutableStateOf(true) }
    // И10: the sheet sinks after the back gesture and closes when it is released
    var backProgress by remember { mutableFloatStateOf(0f) }
    androidx.activity.compose.PredictiveBackHandler(!closing) { events ->
        try {
            events.collect { backProgress = it.progress }
            dismissAction.run?.invoke()
            if (!closing) backProgress = 0f
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            backProgress = 0f
            throw cancelled
        }
    }

    Box(Modifier.fillMaxSize()) {
        val closedPosition = state.anchors.positionOf(SheetDetent.Closed)
        val shade = (1f - entrance.value) * if (closing && closedPosition.isFinite() && dragOrigin.isFinite()) {
            1f - ((state.offset - dragOrigin) / (closedPosition - dragOrigin).coerceAtLeast(1f)).coerceIn(0f, 1f)
        } else 1f
        Box(Modifier.matchParentSize().graphicsLayer { alpha = shade }.background(Color(0xBD050409))
            .pointerInput(Unit) { detectTapGestures(onTap = { dismissAction.run?.invoke() }) })
        val safe = WindowInsets.safeDrawing.union(WindowInsets.mandatorySystemGestures.only(WindowInsetsSides.Bottom))
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(safe)) {
            val viewport = with(density) { maxHeight.toPx() }
            val shortWindow = maxHeight < 320.dp
            val expanded = viewport * when { fullScreen -> 0f; ticketDetents -> .06f; else -> .08f }
            val half = if (tall && !ticketDetents) {
                // Keep the fixed heading and actions reachable when the IME shortens the window.
                (viewport - with(density) { 320.dp.toPx() }).coerceAtLeast(expanded + 1f).coerceAtMost(viewport * .38f)
            } else viewport * .38f
            val peek = (viewport - with(density) { 160.dp.toPx() }).coerceIn(half, viewport)
            val hasPeek = ticketDetents && tall && peek > half && peek < viewport
            SideEffect {
                state.updateAnchors(DraggableAnchors {
                    SheetDetent.Expanded at expanded
                    if (tall) SheetDetent.Half at half
                    if (hasPeek) SheetDetent.Peek at peek
                    SheetDetent.Closed at viewport
                }, newTarget = if (closing) SheetDetent.Closed else atDetent)
            }

            fun origin(): Float = when (atDetent) {
                SheetDetent.Half -> half
                SheetDetent.Peek -> peek
                SheetDetent.Closed -> viewport
                SheetDetent.Expanded -> expanded
            }
            fun position(): Float = state.offset.takeUnless(Float::isNaN) ?: origin()

            fun moveTo(detent: SheetDetent, duration: Int, curve: CubicBezierEasing, afterClose: (() -> Unit)? = null) {
                scope.launch {
                    state.anchoredDrag(targetValue = detent) { anchors, target ->
                        val end = anchors.positionOf(target)
                        if (end.isFinite()) {
                            animate(position(), end, animationSpec = tween(if (still) 0 else duration, easing = curve)) { value, velocity ->
                                dragTo(value, velocity)
                            }
                        }
                    }
                    if (detent == SheetDetent.Closed) {
                        latestClose()
                        afterClose?.invoke()
                    } else {
                        atDetent = detent
                        dragOrigin = Float.NaN
                    }
                }
            }

            fun dismiss(duration: Int = 340, afterClose: (() -> Unit)? = null): Boolean {
                if (closing || !latestCanDismiss()) return false
                closing = true
                if (dragOrigin.isNaN()) dragOrigin = position()
                moveTo(SheetDetent.Closed, duration, siteExit, afterClose)
                return true
            }

            fun drag(delta: Float, head: Boolean): Float {
                if (closing || state.offset.isNaN()) return 0f
                val start = origin()
                val current = position()
                val target = if (head && tall) current + delta else (current + delta).coerceAtLeast(start)
                dragOrigin = if (target > start && !(head && hasPeek)) start else Float.NaN
                return state.dispatchRawDelta(target - current)
            }

            fun finish(velocity: Float, head: Boolean) {
                if (closing) return
                val delta = position() - origin()
                val threshold = min(with(density) { 140.dp.toPx() }, sheetHeight * .25f)
                val fast = with(density) { (if (head) 700.dp else 600.dp).toPx() }
                val moved = with(density) { (if (head) 12.dp else 24.dp).toPx() }
                if (head && hasPeek && kotlin.math.abs(delta) > with(density) { 5.dp.toPx() }) {
                    val target = ticketSheetRelease(position(), velocity, expanded, half, peek, viewport, with(density) { 800.dp.toPx() })
                    if (target == SheetDetent.Closed) {
                        if (!dismiss(210)) moveTo(atDetent, 340, sheetSpring)
                    } else moveTo(target, 340, siteEnter)
                    return
                }
                if (delta > 0f && (delta > threshold || (velocity > fast && delta > moved)) && dismiss(210)) return
                if (head && tall && atDetent == SheetDetent.Half && delta < with(density) { -30.dp.toPx() }) {
                    moveTo(SheetDetent.Expanded, 340, siteEnter)
                } else {
                    moveTo(atDetent, 340, sheetSpring)
                }
            }

            val dragLatest by rememberUpdatedState<(Float, Boolean) -> Float>(::drag)
            val finishLatest by rememberUpdatedState<(Float, Boolean) -> Unit>(::finish)
            val connection = remember(state, bodyScroll, ticketDetents) {
                object : NestedScrollConnection {
                    private var pulling = false

                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        if (source != NestedScrollSource.UserInput) return Offset.Zero
                        if (!pulling && (!ticketDetents || !startsAtTop.value || bodyScroll.value != 0 || available.y <= 0f)) {
                            return Offset.Zero
                        }
                        // The ticket follows a downward pull before the scroll view handles overscroll at its top.
                        val delta = dragLatest(available.y, false)
                        if (delta > 0f) pulling = true
                        return Offset(0f, delta)
                    }

                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        if (source != NestedScrollSource.UserInput || available.y <= 0f || !startsAtTop.value) return Offset.Zero
                        val delta = dragLatest(available.y, false)
                        if (delta > 0f) pulling = true
                        return Offset(0f, delta)
                    }

                    override suspend fun onPreFling(available: Velocity): Velocity {
                        if (!pulling) return Velocity.Zero
                        pulling = false
                        finishLatest(available.y, false)
                        return Velocity(0f, available.y)
                    }
                }
            }

            SideEffect {
                dismissAction.run = {
                    val request = latestDismissRequest
                    if (request == null) dismiss()
                    else if (!closing && latestCanDismiss()) request()
                }
            }
            val y = position().coerceIn(expanded, viewport)
            val visibleY = if (dragOrigin.isNaN()) y else dragOrigin.coerceIn(expanded, viewport)
            val translation = (y - visibleY).coerceAtLeast(0f)
            val maxSheetHeight = with(density) { (viewport - visibleY).toDp() }
            val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
            val edgeToEdge = fullScreen && visibleY == 0f
            val sheetShape = if (edgeToEdge) RoundedCornerShape(0.dp) else shape
            val heightModifier = if (fillHeight || fullScreen) Modifier.height(maxSheetHeight)
                else Modifier.heightIn(max = maxSheetHeight)
            val pullModifier = when (pull) {
                SheetPull.Scroll -> Modifier.nestedScroll(connection)
                SheetPull.Surface -> Modifier.nestedScroll(connection)
                    .draggable(rememberDraggableState { dragLatest(it, false) }, Orientation.Vertical,
                        onDragStopped = { finishLatest(it, false) })
                SheetPull.Disabled -> Modifier
            }
            Column(
                modifier.align(Alignment.BottomCenter).fillMaxWidth().then(heightModifier)
                    .onSizeChanged { sheetHeight = it.height.toFloat() }
                    .graphicsLayer {
                        val back = siteEnter.transform(backProgress.coerceIn(0f, 1f))
                        translationY = translation + (if (enterFromBottom) entrance.value * sheetHeight else 0f) + back * 56.dp.toPx()
                        if (back > 0f) {
                            scaleX = 1f - .05f * back
                            scaleY = 1f - .05f * back
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(.5f, 1f)
                        }
                    }
                    .clip(sheetShape).background(containerColor).then(if (edgeToEdge) Modifier else Modifier.sheetEdge())
                    .then(pullModifier)
                    .pointerInput(scrollBody, bodyScroll) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            startsAtTop.value = !scrollBody || bodyScroll.value == 0
                        }
                    }
                    .pointerInput(Unit) { detectTapGestures() },
            ) {
                if (!hideHeader) {
                    val headerDrag = rememberDraggableState { dragLatest(it, true) }
                    val tapModifier = if (tall) Modifier.clickable(indication = null, interactionSource = null) {
                        if (!closing) {
                            val next = if (atDetent == SheetDetent.Expanded) SheetDetent.Half else SheetDetent.Expanded
                            moveTo(next, 340, siteEnter)
                        }
                    } else Modifier
                    Box(Modifier.fillMaxWidth().background(headerColor)
                        .draggable(headerDrag, Orientation.Vertical, onDragStopped = { finishLatest(it, true) })
                        .then(tapModifier)) {
                        Box(Modifier.align(Alignment.TopCenter).padding(top = if (shortWindow) 3.dp else 8.dp).size(42.dp, 4.dp)
                            .clip(RoundedCornerShape(9.dp)).background(Nb.text.copy(alpha = .22f)))
                        Row(Modifier.fillMaxWidth().padding(start = 15.dp, end = 13.dp,
                            top = if (shortWindow) 7.dp else 18.dp, bottom = if (shortWindow) 0.dp else 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(title, Modifier.weight(1f).semantics { heading() }, color = Nb.text, fontSize = titleSize,
                                lineHeight = 22.sp, fontWeight = FontWeight.Bold)
                            Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { dismiss() }
                                .semantics { contentDescription = "Закрыть" }, contentAlignment = Alignment.Center) {
                                Canvas(Modifier.size(18.dp)) {
                                    val start = size.width / 4f
                                    val end = size.width * .75f
                                    drawLine(Nb.muted, Offset(start, start), Offset(end, end), 1.35.dp.toPx(), StrokeCap.Round)
                                    drawLine(Nb.muted, Offset(start, end), Offset(end, start), 1.35.dp.toPx(), StrokeCap.Round)
                                }
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.line))
                }
                val scroll = if (scrollBody) Modifier.verticalScroll(bodyScroll) else Modifier
                val closeFromContent: ((() -> Unit)?) -> Unit = { dismiss(afterClose = it); Unit }
                Column(Modifier.fillMaxWidth().weight(1f, fill = fillHeight || fullScreen).then(scroll).padding(bodyPadding),
                    verticalArrangement = Arrangement.spacedBy(bodySpacing)) {
                    CompositionLocalProvider(LocalNbSheetDismiss provides closeFromContent) { content() }
                }
                footer?.invoke()
            }
        }
    }
}

private fun Modifier.sheetEdge(): Modifier = drawWithContent {
    drawContent()
    val stroke = 1.dp.toPx()
    val inset = stroke / 2
    val right = size.width - inset
    val radius = 22.dp.toPx()
    val path = Path().apply {
        moveTo(inset, size.height)
        lineTo(inset, radius)
        quadraticTo(inset, inset, radius, inset)
        lineTo(right - radius, inset)
        quadraticTo(right, inset, right, radius)
        lineTo(right, size.height)
    }
    drawPath(path, Color(0x267048E0), style = Stroke(stroke))
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun NbConfirmSheet(
    title: String,
    message: String,
    onClose: () -> Unit,
    confirmText: String = "Подтвердить",
    danger: Boolean = false,
    hold: Boolean = false,
    enabled: Boolean = true,
    onConfirm: () -> Unit,
) = NbSheet(title, onClose, canDismiss = { enabled }) {
    val dismiss = LocalNbSheetDismiss.current
    Text(message, color = Nb.muted, fontSize = 14.sp, lineHeight = 21.sp)
    FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NbSheetButton("Отмена", Modifier.weight(1f), enabled = enabled, primary = false) { dismiss(null) }
        if (hold) HoldButton("Удерживайте: ${confirmText.lowercase()}", Modifier.weight(1f), enabled = enabled, durationMs = 800,
            danger = danger, vibrate = false, onConfirm = onConfirm)
        else NbSheetButton(confirmText, Modifier.weight(1f), enabled = enabled, danger = danger, onClick = onConfirm)
    }
}
