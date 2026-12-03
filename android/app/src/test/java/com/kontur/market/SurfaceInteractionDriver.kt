package com.kontur.market

import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume

internal class SurfaceInteractionDriver(private val unmerged: Boolean = false) {
    private var inspectFrame: () -> Unit = {}
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 412, screenHeight = 839, density = Density.MEDIUM),
        theme = "android:Theme.Material.NoActionBar",
        snapshotHandler = discardFrames { inspectFrame() },
    )

    fun interact(content: @Composable () -> Unit, vararg steps: (EventNodes) -> Boolean) {
        val time = EventTestTime()
        val clock = BroadcastFrameClock()
        val runtime = CoroutineScope(time + clock)
        val recomposer = Recomposer(runtime.coroutineContext)
        runtime.launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        }
        var root: ViewRootForTest? = null
        var localView: View? = null
        val view = ComposeView(paparazzi.context).apply {
            setParentCompositionContext(recomposer)
            setContent {
                val child = LocalView.current
                SideEffect { root = child as ViewRootForTest; localView = child }
                CompositionLocalProvider(LocalStill provides true, LocalLifecycleOwner provides owner) { NebulaTheme(content = content) }
            }
        }
        var step = 0
        var frame = 0L
        var dense = emptyList<String>()
        var gesture: EventSwipe? = null
        inspectFrame = {
            time.advanceTo(++frame * 50)
            Snapshot.sendApplyNotifications()
            clock.sendFrame(frame * 50_000_000L)
            val tree = root?.semanticsOwner?.let { if (unmerged) it.unmergedRootSemanticsNode else it.rootSemanticsNode }
            val child = localView
            val pending = gesture
            if (pending != null) {
                if (child != null && tree != null) {
                    pending.observe?.invoke(EventNodes(tree.testTree().toList(), child, time.now) { gesture = it })
                    if (pending.dispatch(child, time.now)) gesture = null
                }
            } else if (tree != null && child != null) {
                val nodes = EventNodes(tree.testTree().toList(), child, time.now) { gesture = it }
                dense = nodes.labels()
                if (step < steps.size && steps[step](nodes)) step++
            }
        }
        try {
            paparazzi.gif(view, start = 0L, end = 2000L, fps = 20)
            assertEquals("Stopped at action ${step + 1}, visible labels: $dense", steps.size, step)
        } finally {
            inspectFrame = {}
            view.disposeComposition()
            recomposer.cancel()
            runtime.cancel()
        }
    }

    private fun SemanticsNode.testTree(): Sequence<SemanticsNode> = sequence {
        yield(this@testTree)
        children.forEach { yieldAll(it.testTree()) }
    }

    class EventNodes internal constructor(
        private val nodes: List<SemanticsNode>,
        private val view: View,
        val now: Long,
        private val dispatch: (EventSwipe) -> Unit,
    ) {
        private fun SemanticsNode.labels(): List<String> =
            config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

        fun labels() = nodes.flatMap { it.labels() }
        fun visible(label: String) = nodes.any { label in it.labels() }
        fun edited(text: String) = nodes.any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == text }
        fun selected(label: String) = nodes.any { label in it.labels() && it.config.getOrNull(SemanticsProperties.Selected) == true }
        fun stateDescription(label: String): String? = nodes.firstNotNullOfOrNull { node ->
            if (label in node.labels()) node.config.getOrNull(SemanticsProperties.StateDescription) else null
        }
        fun bounds(label: String): Rect? = nodes.firstOrNull { label in it.labels() }?.boundsInRoot
            ?.takeIf { it.width > 0f && it.height > 0f }
        fun fullyVisibleBounds(label: String): Rect? = nodes.firstNotNullOfOrNull { node ->
            node.boundsInRoot.takeIf { bounds -> label in node.labels() && !bounds.isEmpty &&
                bounds.width >= node.size.width - 1 && bounds.height >= node.size.height - 1 }
        }
        fun boundsWithText(label: String): Rect? = nodes.firstNotNullOfOrNull { node ->
            node.boundsInRoot.takeIf { !it.isEmpty && node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label } }
        }
        fun verticalScroll(): Pair<Float, Rect>? = nodes.firstNotNullOfOrNull { node ->
            node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let { it.value() to node.boundsInRoot }
        }
        fun countActions(label: String) = actions(label).size
        private fun actions(label: String) = nodes.filter {
            label in it.labels() && !it.config.contains(SemanticsProperties.Disabled) &&
                it.config.contains(SemanticsActions.OnClick) && it.boundsInRoot.height > 0
        }

        fun click(label: String, bottom: Boolean = false, times: Int = 1): Boolean {
            val candidates = actions(label)
            val node = if (bottom) candidates.maxByOrNull { it.boundsInRoot.top } else candidates.minByOrNull { it.boundsInRoot.top }
            val action = node?.config?.getOrNull(SemanticsActions.OnClick)?.action ?: return false
            repeat(times) { action() }
            return true
        }

        fun swipe(from: Offset, to: Offset, cancel: Boolean = false, requireDown: Boolean = false,
                  observe: ((EventNodes) -> Unit)? = null) {
            dispatch(EventSwipe(from, to, cancel, requireDown, observe))
        }

        fun scrollTo(index: Int): Boolean = nodes.firstNotNullOfOrNull {
            it.config.getOrNull(SemanticsActions.ScrollToIndex)?.action
        }?.invoke(index) == true

        fun scrollBy(delta: Float): Boolean = nodes.firstNotNullOfOrNull {
            it.config.getOrNull(SemanticsActions.ScrollBy)?.action
        }?.invoke(0f, delta) == true

        val nowMillis get() = now

        fun finger(action: Int, at: Offset, downTime: Long): Boolean {
            val pointer = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
            val coords = MotionEvent.PointerCoords().apply { x = at.x; y = at.y; pressure = 1f }
            val event = MotionEvent.obtain(downTime, now, action, 1, arrayOf(pointer), arrayOf(coords), 0, 0,
                1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            try { return view.dispatchTouchEvent(event) } finally { event.recycle() }
        }

        fun hover(action: Int, at: Offset) {
            val pointer = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
            val coords = MotionEvent.PointerCoords().apply { x = at.x; y = at.y }
            val event = MotionEvent.obtain(now, now, action, 1, arrayOf(pointer), arrayOf(coords), 0, 0, 1f, 1f, 0, 0,
                InputDevice.SOURCE_MOUSE, 0)
            try {
                view.dispatchGenericMotionEvent(event)
            } finally {
                event.recycle()
            }
        }
    }

    internal class EventSwipe(
        private val from: Offset,
        private val to: Offset,
        private val cancel: Boolean,
        private val requireDown: Boolean,
        val observe: ((EventNodes) -> Unit)?,
    ) {
        private var index = 0
        private var start = 0L
        private val moves = if (from == to) 0 else 6

        fun dispatch(view: View, time: Long): Boolean {
            val action = when (index) {
                0 -> MotionEvent.ACTION_DOWN.also { start = time }
                moves + 1 -> if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val at = if (moves == 0) from else from + (to - from) * (index.coerceAtMost(moves).toFloat() / moves)
            val pointer = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
            val coords = MotionEvent.PointerCoords().apply { x = at.x; y = at.y; pressure = 1f }
            val event = MotionEvent.obtain(start, time, action, 1, arrayOf(pointer), arrayOf(coords), 0, 0, 1f, 1f, 0, 0,
                InputDevice.SOURCE_TOUCHSCREEN, 0)
            try {
                val delivered = view.dispatchTouchEvent(event)
                if (index == 0 && requireDown) assertTrue("Touch down at $at missed the gesture target", delivered)
            } finally { event.recycle() }
            return ++index == moves + 2
        }
    }
}

@OptIn(InternalCoroutinesApi::class)
internal class EventTestTime : CoroutineDispatcher(), Delay {
    private data class Task(val time: Long, val order: Int, val run: Runnable)
    private val queue = PriorityQueue(compareBy<Task> { it.time }.thenBy { it.order })
    private var next = 0
    var now = 0L
        private set

    override fun isDispatchNeeded(context: CoroutineContext) = false
    override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()

    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
        val task = Task(now + timeMillis, next++, Runnable { continuation.resume(Unit) })
        queue.add(task)
        continuation.invokeOnCancellation { queue.remove(task) }
    }

    override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle {
        val task = Task(now + timeMillis, next++, block)
        queue.add(task)
        return DisposableHandle { queue.remove(task) }
    }

    fun advanceTo(target: Long) {
        while (queue.peek()?.let { it.time <= target } == true) {
            val task = queue.remove()
            now = task.time
            task.run.run()
        }
        now = target
    }
}
