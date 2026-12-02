package com.kontur.market

import android.net.Uri
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume

class EventInteractionsTest {
    private var inspectFrame: () -> Unit = {}
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 412, screenHeight = 839, density = Density.MEDIUM),
        theme = "android:Theme.Material.NoActionBar",
        snapshotHandler = discardFrames { inspectFrame() },
    )

    private fun fixture(name: String) = JSONObject(javaClass.getResource("/fixtures/$name.json")!!.readText())
    private fun event() = fixture("event")

    @Test fun ticketRepeatRunsEveryStageAndStopsWhenCancelled() {
        val time = EventTestTime()
        val scope = CoroutineScope(time)
        val ticks = mutableListOf<Pair<Long, RepeatStage>>()
        var amount = "0"
        val job = scope.launch {
            repeatWhilePressed { stage ->
                ticks += time.now to stage
                amount = ticketAmountStep(amount, stage.multiplier)
            }
        }
        time.advanceTo(379)
        assertTrue(ticks.isEmpty())
        time.advanceTo(380)
        assertEquals("1", amount)
        time.advanceTo(1570)
        assertEquals("8", amount)
        time.advanceTo(1740)
        assertEquals("13", amount)
        time.advanceTo(2950)
        assertEquals("68", amount)
        time.advanceTo(3060)
        assertEquals("93", amount)
        assertEquals(listOf(5, 10, 15, 20), ticks.mapIndexedNotNull { i, pair -> (i + 1).takeIf { pair.second.haptic } })
        job.cancel()
        time.advanceTo(4000)
        assertEquals(21, ticks.size)
        assertEquals("0", ticketAmountStep("3,12", -5))
        assertEquals("9.23", ticketAmountStep("8,225", 1))
        assertEquals("0.01", ticketPriceStep("", .01, 1))
        assertEquals("0.999", ticketPriceStep(".999", .001, 1))
        scope.cancel()
    }

    @Test fun theLiveTicketCountsBothFastClicksBeforeRecomposition() {
        val event = event()
        val ticket = eventTicket(event, null, 0)!!
        val api = EventFixtureApi(event)
        interact(
            { TicketSheet(api, ticket, {}, {}, layout = { form, _ -> form(false) }) },
            { nodes -> nodes.click("Больше на $1 (удерживайте — быстрее)", times = 2) },
            { nodes -> if (nodes.edited("2")) nodes.click("Меньше на $1 (удерживайте — быстрее)", times = 3) else false },
            { nodes -> nodes.edited("0") },
        )
    }

    @Test fun theEventHeaderDockAndUndoShareTheWatchlistState() {
        val event = event()
        val api = EventFixtureApi(event)
        interact(
            { EventScreen(api, marketRoute(event.getString("slug")), {}, {}) },
            { nodes -> nodes.click("В избранное") },
            { nodes ->
                if (nodes.countActions("Убрать из избранного") < 2) false
                else nodes.click("Убрать из избранного", bottom = true, times = 2)
            },
            { nodes -> nodes.click("Вернуть") },
            { nodes -> nodes.countActions("Убрать из избранного") == 2 && !nodes.visible("Вернуть") },
        )
        assertEquals(listOf(true, false, true), api.watchWrites.map { it.getBoolean("on") })
        assertTrue(api.watchWrites.all { it.getString("kind") == "event" && it.getString("key") == event.getString("slug") })
    }

    @Test fun thePeriodScrubberCommitsAtReleaseOrActiveCancellation() {
        val event = event()
        val api = EventFixtureApi(event)
        val route = marketRoute(event.getString("slug")) + "?w=1h"
        val lines = event.getJSONObject("view").getJSONArray("lines").length()
        interact(
            { EventScreen(api, route, {}, {}) },
            { nodes ->
                if (api.priceWindows.size < lines || !nodes.selected("1Ч")) return@interact false
                val first = nodes.bounds("1Ч") ?: return@interact false
                nodes.swipe(first.center, first.center, cancel = true, requireDown = true)
                true
            },
            { nodes ->
                assertEquals(List(lines) { "1h" }, api.priceWindows)
                assertTrue(nodes.selected("1Ч"))
                val first = nodes.bounds("1Ч") ?: return@interact false
                val middle = nodes.bounds("6Ч") ?: return@interact false
                nodes.swipe(first.center, middle.center, requireDown = true)
                true
            },
            { nodes ->
                if (!nodes.selected("6Ч") || api.priceWindows.size < lines * 2) return@interact false
                val middle = nodes.bounds("6Ч") ?: return@interact false
                val last = nodes.bounds("ВСЕ") ?: return@interact false
                nodes.swipe(middle.center, last.center, cancel = true, requireDown = true)
                true
            },
            { nodes -> nodes.selected("ВСЕ") && api.priceWindows.size >= lines * 3 },
        )
        assertEquals(listOf("1h", "6h", "max").flatMap { window -> List(lines) { window } }, api.priceWindows)
    }

    @Test fun touchingTheTabStripDoesNotStartASwipeOfThePane() {
        val e = event()
        var tab by mutableStateOf("chart")
        val chosen = mutableListOf<String>()
        interact(
            {
                EventBody(e, null, {}, null, "max", {}, { _, _, _ -> }, tab = tab, setTab = {
                    chosen += it
                    tab = it
                })
            },
            { nodes ->
                val strip = nodes.bounds("Сделки") ?: return@interact false
                nodes.swipe(Offset(strip.center.x, strip.center.y), Offset(27f, strip.center.y))
                true
            },
            { nodes ->
                assertTrue(chosen.isEmpty())
                val strip = nodes.bounds("График") ?: return@interact false
                val y = strip.bottom + 162f
                nodes.swipe(Offset(356f, y), Offset(38f, y))
                true
            },
            { nodes -> nodes.selected("Крупные держатели") },
        )
        assertEquals(listOf("holders"), chosen)
    }

    @Test fun theEventCapsuleSamplesTheChartCursorOnScroll() {
        val event = event()
        val view = event.getJSONObject("view")
        val contract = event.getJSONArray("contracts").getJSONObject(0)
        val line = view.getJSONArray("lines").getJSONObject(0)
        event.put("contracts", JSONArray().put(contract))
        view.put("kind", "single").put("lines", JSONArray().put(line))
        val prices = JSONArray(javaClass.getResource("/fixtures/lines.json")!!.readText())
            .getJSONObject(0).getJSONArray("points")
        val current = eventPercent(line.getDouble("price"))
        val hovered = eventPercent(prices.getJSONArray(0).getDouble(1))
        assertNotEquals(current, hovered)
        val api = EventFixtureApi(event, prices)
        interact(
            { EventScreen(api, marketRoute(event.getString("slug")), {}, {}) },
            { nodes -> nodes.visible("$current вероятность") && nodes.scrollTo(2) },
            { nodes ->
                val plot = nodes.bounds("График вероятности исходов") ?: return@interact false
                if (!nodes.visible(current)) return@interact false
                val nearStart = Offset(plot.left + 1, plot.center.y)
                nodes.hover(MotionEvent.ACTION_HOVER_ENTER, nearStart)
                nodes.hover(MotionEvent.ACTION_HOVER_MOVE, nearStart)
                true
            },
            { nodes ->
                if (!nodes.visible("$hovered вероятность")) return@interact false
                assertTrue(nodes.visible(current))
                assertFalse(nodes.visible(hovered))
                nodes.scrollBy(2f)
            },
            { nodes ->
                if (!nodes.visible(hovered)) return@interact false
                nodes.hover(MotionEvent.ACTION_HOVER_MOVE, Offset(5f, 80f))
                nodes.hover(MotionEvent.ACTION_HOVER_EXIT, Offset(5f, 80f))
                true
            },
            { nodes ->
                if (!nodes.visible("$current вероятность")) return@interact false
                assertTrue(nodes.visible(hovered))
                nodes.scrollBy(2f)
            },
            { nodes -> nodes.visible("$current вероятность") && nodes.visible(current) },
        )
    }

    private fun interact(content: @Composable () -> Unit, vararg steps: (EventNodes) -> Boolean) {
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
            val tree = root?.semanticsOwner?.rootSemanticsNode
            val child = localView
            val pending = gesture
            if (pending != null) {
                if (child != null && pending.dispatch(child, time.now)) gesture = null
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

    private class EventNodes(
        private val nodes: List<SemanticsNode>,
        private val view: View,
        private val time: Long,
        private val dispatch: (EventSwipe) -> Unit,
    ) {
        private fun SemanticsNode.labels(): List<String> =
            config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

        fun labels() = nodes.flatMap { it.labels() }
        fun visible(label: String) = nodes.any { label in it.labels() }
        fun edited(text: String) = nodes.any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == text }
        fun selected(label: String) = nodes.any { label in it.labels() && it.config.getOrNull(SemanticsProperties.Selected) == true }
        fun bounds(label: String): Rect? = nodes.firstOrNull { label in it.labels() }?.boundsInRoot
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

        fun swipe(from: Offset, to: Offset, cancel: Boolean = false, requireDown: Boolean = false) {
            dispatch(EventSwipe(from, to, cancel, requireDown))
        }

        fun scrollTo(index: Int): Boolean = nodes.firstNotNullOfOrNull {
            it.config.getOrNull(SemanticsActions.ScrollToIndex)?.action
        }?.invoke(index) == true

        fun scrollBy(delta: Float): Boolean = nodes.firstNotNullOfOrNull {
            it.config.getOrNull(SemanticsActions.ScrollBy)?.action
        }?.invoke(0f, delta) == true

        fun hover(action: Int, at: Offset) {
            val pointer = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
            val coords = MotionEvent.PointerCoords().apply { x = at.x; y = at.y }
            val event = MotionEvent.obtain(time, time, action, 1, arrayOf(pointer), arrayOf(coords), 0, 0, 1f, 1f, 0, 0,
                InputDevice.SOURCE_MOUSE, 0)
            try {
                view.dispatchGenericMotionEvent(event)
            } finally {
                event.recycle()
            }
        }
    }

    private class EventSwipe(
        private val from: Offset,
        private val to: Offset,
        private val cancel: Boolean,
        private val requireDown: Boolean,
    ) {
        private var index = 0
        private var start = 0L

        fun dispatch(view: View, time: Long): Boolean {
            val action = when (index) {
                0 -> MotionEvent.ACTION_DOWN.also { start = time }
                7 -> if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val at = from + (to - from) * (index.coerceAtMost(6) / 6f)
            val pointer = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
            val coords = MotionEvent.PointerCoords().apply { x = at.x; y = at.y; pressure = 1f }
            val event = MotionEvent.obtain(start, time, action, 1, arrayOf(pointer), arrayOf(coords), 0, 0, 1f, 1f, 0, 0,
                InputDevice.SOURCE_TOUCHSCREEN, 0)
            try {
                val delivered = view.dispatchTouchEvent(event)
                if (index == 0 && requireDown) assertTrue("Touch down at $at missed the gesture target", delivered)
            } finally { event.recycle() }
            return ++index == 8
        }
    }

    private inner class EventFixtureApi(private val e: JSONObject, private val prices: JSONArray = JSONArray()) : Api(paparazzi.context) {
        val watchWrites = mutableListOf<JSONObject>()
        val priceWindows = mutableListOf<String>()
        private var starred = false
        override suspend fun get(path: String): Any = when (path.substringBefore('?')) {
            "/api/watchlist" -> JSONArray().also {
                if (starred) it.put(JSONObject().put("kind", "event").put("key", e.getString("slug")))
            }
            "/api/event" -> JSONObject().put("data", e)
            "/api/prices" -> JSONObject().put("data", prices).also {
                priceWindows += requireNotNull(Uri.parse(path).getQueryParameter("window"))
            }
            "/api/news" -> JSONObject().put("data", JSONObject().put("items", JSONArray()))
            else -> JSONObject().put("data", JSONArray())
        }

        override suspend fun post(path: String, body: JSONObject): Any = when (path) {
            "/api/watchlist" -> {
                watchWrites += JSONObject(body.toString())
                delay(75)
                starred = body.getBoolean("on")
                JSONObject().put("on", starred)
            }
            "/api/quote" -> fixture("quote")
            else -> error("Unexpected fixture write: $path")
        }
    }
}

@OptIn(InternalCoroutinesApi::class)
private class EventTestTime : CoroutineDispatcher(), Delay {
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
