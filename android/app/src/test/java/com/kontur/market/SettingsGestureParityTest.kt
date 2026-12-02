package com.kontur.market

import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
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
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume

class SettingsGestureParityTest {
    private var inspectFrame: () -> Unit = {}

    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 412, screenHeight = 1400, density = Density.MEDIUM),
        theme = "android:Theme.Material.NoActionBar",
        snapshotHandler = discardFrames { inspectFrame() },
    )

    @Test fun portfolioCashIsMaskedUntilHeldAndRemasksOnRelease() {
        val previous = Triple(DisplayPrefs.hideMoney, DisplayPrefs.revealMoney, DisplayPrefs.vibration)
        DisplayPrefs.hideMoney = true
        DisplayPrefs.revealMoney = false
        DisplayPrefs.vibration = false
        val account = JSONObject("""{"id":1,"kind":"main","total":250,"cash":123.45,"positions":126.55,
            "invested":80,"unrealized":46.55,"profit":46.55}""")
        var target = Offset.Zero
        var pressedAt = 0L
        try {
            interact(
                { PortfolioAggregateCard(listOf(account)) },
                { tree ->
                    val caption = tree.bounds("Свободные средства") ?: return@interact false
                    val amount = tree.cashMaskBelow(caption) ?: return@interact false
                    assertEquals(0, tree.count("\$123,45"))
                    target = amount.center
                    pressedAt = tree.now
                    tree.touch(MotionEvent.ACTION_DOWN, target, pressedAt)
                    true
                },
                { tree ->
                    if (tree.count("\$123,45") == 0 || tree.now - pressedAt < 250) return@interact false
                    assertEquals(0, tree.count("••••"))
                    tree.touch(MotionEvent.ACTION_UP, target, pressedAt)
                    true
                },
                { tree -> tree.count("\$123,45") == 0 && tree.bounds("Свободные средства")?.let(tree::cashMaskBelow) != null },
            )
        } finally {
            DisplayPrefs.hideMoney = previous.first
            DisplayPrefs.revealMoney = previous.second
            DisplayPrefs.vibration = previous.third
        }
    }

    @Test fun backgroundJobDescriptionFollowsMouseHoverAndLeave() {
        val job = "fixture-copy-job"
        val description = "Читает сделки выбранных трейдеров"
        val tooltip = NbTooltipState()
        val service = object : Api(paparazzi.context) {
            override suspend fun get(path: String): Any {
                assertEquals("/api/admin/health", path)
                return JSONObject("""{"jobs":[{"job":"$job","doc":"$description","overdue":12}]}""")
            }
        }
        var enteredAt = 0L
        var target = Rect.Zero
        interact(
            { NbTooltipHost(tooltip, Modifier.fillMaxSize()) { SettingsService(service) {} } },
            { tree ->
                val row = tree.tooltipBounds(job) ?: return@interact false
                if (tree.count(description) != 1) return@interact false
                target = row
                enteredAt = tree.now
                tree.hover(MotionEvent.ACTION_HOVER_ENTER, row.center)
                tree.hover(MotionEvent.ACTION_HOVER_MOVE, row.center)
                true
            },
            { tree ->
                if (tree.now - enteredAt >= 250) false
                else { assertEquals(null, tooltip.owner); true }
            },
            { tree ->
                if (tree.now - enteredAt > 800) {
                    assertEquals("Tooltip owner after mouse hover in $target", "settings-job-0", tooltip.owner)
                    assertEquals("Tooltip label and inline description", 2, tree.count(description))
                }
                if (tooltip.message != description || tree.count(description) != 2) return@interact false
                tree.hover(MotionEvent.ACTION_HOVER_MOVE, Offset(2f, 2f))
                tree.hover(MotionEvent.ACTION_HOVER_EXIT, Offset(-2f, -2f))
                true
            },
            { tree -> tooltip.owner == null && tree.count(description) == 1 },
        )
    }

    private fun interact(content: @Composable () -> Unit, vararg steps: (InputTree) -> Boolean) {
        val time = SettingsTestTime()
        val clock = BroadcastFrameClock()
        val runtime = CoroutineScope(time + clock)
        val recomposer = Recomposer(runtime.coroutineContext)
        runtime.launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        val owner = object : OnBackPressedDispatcherOwner {
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        }
        var child: View? = null
        val view = ComposeView(paparazzi.context).apply {
            setParentCompositionContext(recomposer)
            setContent {
                val local = LocalView.current
                SideEffect { child = local }
                CompositionLocalProvider(
                    LocalStill provides true,
                    LocalOnBackPressedDispatcherOwner provides owner,
                    LocalLifecycleOwner provides owner,
                ) {
                    NebulaTheme(content = content)
                }
            }
        }
        var frame = 0L
        var step = 0
        var labels = emptyList<String>()
        inspectFrame = {
            time.advanceTo(++frame * 50)
            Snapshot.sendApplyNotifications()
            clock.sendFrame(frame * 50_000_000L)
            child?.let { compose ->
                val owner = (compose as ViewRootForTest).semanticsOwner
                val tree = InputTree(compose, owner.rootSemanticsNode, time.now)
                labels = tree.labels
                if (step < steps.size && steps[step](tree)) step++
            }
        }
        try {
            paparazzi.gif(view, start = 0L, end = 1250L, fps = 20)
            assertEquals("Action ${step + 1} did not finish. Visible labels: $labels", steps.size, step)
        } finally {
            inspectFrame = {}
            view.disposeComposition()
            recomposer.cancel()
            runtime.cancel()
        }
    }

    private class InputTree(private val view: View, root: SemanticsNode, val now: Long) {
        private val nodes = root.flatten().filter { !it.boundsInRoot.isEmpty }.toList()
        private val SemanticsNode.words get() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        val labels get() = nodes.flatMap { it.words }
        fun count(label: String) = labels.count { it == label }
        fun bounds(label: String) = nodes.firstOrNull { label in it.words }?.boundsInRoot
        fun tooltipBounds(label: String) = nodes.firstOrNull {
            label in it.words && it.config.getOrNull(SemanticsActions.OnClick)?.label == "Подсказка"
        }?.boundsInRoot

        fun cashMaskBelow(caption: Rect) = nodes.asSequence()
            .filter { "••••" in it.words }.map { it.boundsInRoot }
            .filter { it.top >= caption.bottom && it.left in caption.left..caption.right }.minByOrNull { it.top }

        fun touch(action: Int, at: Offset, start: Long) = dispatch(action, at, start, mouse = false)
        fun hover(action: Int, at: Offset) = dispatch(action, at, now, mouse = true)

        private fun dispatch(action: Int, at: Offset, start: Long, mouse: Boolean) {
            val pointer = MotionEvent.PointerProperties().apply {
                id = 0
                toolType = if (mouse) MotionEvent.TOOL_TYPE_MOUSE else MotionEvent.TOOL_TYPE_FINGER
            }
            val coords = MotionEvent.PointerCoords().apply { x = at.x; y = at.y; pressure = if (mouse) 0f else 1f }
            val source = if (mouse) InputDevice.SOURCE_MOUSE else InputDevice.SOURCE_TOUCHSCREEN
            val event = MotionEvent.obtain(start, now, action, 1, arrayOf(pointer), arrayOf(coords), 0, 0,
                1f, 1f, 0, 0, source, 0)
            try {
                if (mouse) view.dispatchGenericMotionEvent(event) else view.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }

        private fun SemanticsNode.flatten(): Sequence<SemanticsNode> = sequence {
            yield(this@flatten)
            children.forEach { yieldAll(it.flatten()) }
        }
    }
}

@OptIn(InternalCoroutinesApi::class)
private class SettingsTestTime : CoroutineDispatcher(), Delay {
    private data class Task(val time: Long, val order: Int, val run: Runnable)
    private val queue = PriorityQueue(compareBy<Task> { it.time }.thenBy { it.order })
    private var order = 0
    var now = 0L
        private set

    override fun isDispatchNeeded(context: CoroutineContext) = false
    override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()

    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
        val task = Task(now + timeMillis, order++, Runnable { continuation.resume(Unit) })
        queue.add(task)
        continuation.invokeOnCancellation { queue.remove(task) }
    }

    override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle {
        val task = Task(now + timeMillis, order++, block)
        queue.add(task)
        return DisposableHandle { queue.remove(task) }
    }

    fun advanceTo(target: Long) {
        while (queue.peek()?.let { it.time <= target } == true) {
            val next = queue.remove()
            now = next.time
            next.run.run()
        }
        now = target
    }
}
