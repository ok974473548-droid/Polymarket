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
import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TraderInteractionsTest {
    private var inspectFrame: () -> Unit = {}

    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 412, screenHeight = 1400, density = Density.MEDIUM),
        theme = "android:Theme.Material.NoActionBar",
        snapshotHandler = discardFrames { inspectFrame() },
    )

    @Test fun heldRatingRowChoosesOnlyTheCommandUnderTheReleasedFinger() {
        val api = FixtureApi()
        val routes = mutableListOf<String>()
        var down = 0L
        var target = Offset.Zero
        interact({ rating(api, routes) },
            {
                val row = it.bounds("Орион", bottom = true) ?: return@interact false
                down = it.now
                it.finger(MotionEvent.ACTION_DOWN, row.center, down)
                true
            },
            {
                val option = it.bounds("Открыть профиль") ?: return@interact false
                assertTrue(routes.isEmpty())
                target = option.center
                it.finger(MotionEvent.ACTION_MOVE, target, down)
                true
            },
            { it.finger(MotionEvent.ACTION_UP, target, down); true },
            { routes.isNotEmpty() && !it.has("Открыть профиль") },
        )
        assertEquals(listOf("/traders/${api.wallet}"), routes)
        assertTrue(api.writes.isEmpty())
    }

    @Test fun ratingsDotOpensTheFourthPassportAndDragDismissesTheUnappliedFilter() {
        val api = FixtureApi()
        val routes = mutableListOf<String>()
        interact(
            { rating(api, routes) },
            { it.selected("Трейдер 1") && it.tap("Трейдер 4") },
            { it.selected("Трейдер 4") && it.has("Паспорт 4") && it.tap("Фильтры") },
            { it.tap("Только с открытыми ставками") },
            {
                if (!it.has("Только с открытыми ставками")) false
                else {
                    val header = it.bounds("Фильтры", bottom = true) ?: return@interact false
                    it.swipe(Offset(206f, header.center.y), Offset(206f, header.center.y + 230f))
                    true
                }
            },
            { !it.has("Только с открытыми ставками") && it.has("Фильтры") },
        )
        assertTrue(api.reads.none { Uri.parse(it).getQueryParameter("active") != null })
        assertTrue(routes.isEmpty())
    }

    @Test fun ratingSwipesToggleTheSameWalletAndLaunchCopyWithoutOpeningTheProfile() {
        val api = FixtureApi()
        val routes = mutableListOf<String>()
        interact(
            { rating(api, routes) },
            { it.swipeRow("Орион", 73f, 170f) },
            { it.tap("★ Избранное") },
            { api.writes.size == 1 && it.swipeRow("Орион", 73f, 170f) },
            { it.tap("★ Избранное") },
            { api.writes.size == 2 && it.swipeRow("Орион", 348f, 63f) },
            { routes.isNotEmpty() },
        )
        assertEquals(listOf(true, false), api.writes.map { it.getBoolean("on") })
        assertTrue(api.writes.all { it.getString("key") == api.wallet && it.getString("kind") == "trader" })
        assertEquals(listOf("/copy-trading/new?leader=${api.wallet}"), routes)
    }

    @Test fun ratingFullProfitOpensFromMouseAndClosesWhenThePointerLeaves() {
        val api = FixtureApi()
        val full = ratingFull(26000.0)
        interact(
            { rating(api, mutableListOf()) },
            { it.has("Орион") && it.hover("+$26K", bottom = true) },
            { it.has(full) && it.leavePointer() },
            { !it.has(full) },
        )
        assertTrue(api.writes.isEmpty())
    }

    @Test fun profileHistogramShowsTheCountFromMouseAndClosesOnExit() {
        val api = FixtureApi()
        interact(
            { profile(api, "?tab=positions") },
            { it.hover("70–80¢") || it.scrollDown() },
            { it.has("70–80¢: 4") && it.leavePointer() },
            { !it.has("70–80¢: 4") },
        )
        assertEquals(api.wallet, Uri.parse(api.reads.first { it.startsWith("/api/trader/positions?") }).getQueryParameter("wallet"))
        assertTrue(api.writes.isEmpty())
    }

    @Test fun whyButtonOpensRealPlayerSheetAndLoadsBothReadsForTheCurrentWallet() {
        val api = FixtureApi()
        interact(
            { profile(api, "") },
            { it.tap("Почему так") || it.scrollDown() },
            { it.has("Оценка игрока") && it.has("Оценка Ориона") &&
                api.reads.any { path -> path.startsWith("/api/autopilot/decisions?") } && it.tap("Закрыть") },
            { !it.has("Оценка игрока") && it.has("Почему так") },
        )
        assertEquals(2, api.reads.count { it == "/api/autopilot/player?wallet=${api.wallet}" })
        assertEquals(listOf("/api/autopilot/decisions?wallet=${api.wallet}&limit=10"), api.reads.filter { it.startsWith("/api/autopilot/decisions?") })
        assertTrue(api.writes.isEmpty())
    }

    @Composable private fun rating(api: FixtureApi, routes: MutableList<String>) {
        TradersScreen(api, { error("Unexpected sign out") }, { routes += it }, "/traders")
    }

    @Composable private fun profile(api: FixtureApi, query: String) {
        TraderScreen(api, "/traders/${api.wallet}$query", "Тест", false, { error("Unexpected sign out") }, {}, {})
    }

    private fun interact(content: @Composable () -> Unit, vararg steps: (Nodes) -> Boolean) {
        val timer = InteractionTime()
        val clock = BroadcastFrameClock()
        val runtime = CoroutineScope(timer + clock)
        val recomposer = Recomposer(runtime.coroutineContext)
        runtime.launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        val lifecycle = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        }
        var localView: View? = null
        val view = ComposeView(paparazzi.context).apply {
            setParentCompositionContext(recomposer)
            setContent {
                val child = LocalView.current
                SideEffect { localView = child }
                CompositionLocalProvider(LocalStill provides true, LocalLifecycleOwner provides lifecycle) {
                    NebulaTheme(content = content)
                }
            }
        }
        var step = 0
        var frame = 0L
        var gesture: Drag? = null
        var visible = emptyList<String>()
        inspectFrame = {
            timer.advanceTo(++frame * 50)
            Snapshot.sendApplyNotifications()
            clock.sendFrame(frame * 50_000_000L)
            localView?.let { child ->
                val drag = gesture
                if (drag != null) {
                    if (drag.dispatch(child, timer.now)) gesture = null
                } else if (step < steps.size) {
                    val root = (child as ViewRootForTest).semanticsOwner.rootSemanticsNode
                    val nodes = Nodes(child, root.descendants().filter { !it.boundsInRoot.isEmpty }.toList(), timer.now) { gesture = it }
                    visible = nodes.labels()
                    if (steps[step](nodes)) step++
                }
            }
        }
        try {
            paparazzi.gif(view, start = 0L, end = 4300L, fps = 20)
            assertEquals("Stopped before action ${step + 1}. Visible labels: $visible", steps.size, step)
        } finally {
            inspectFrame = {}
            view.disposeComposition()
            recomposer.cancel()
            runtime.cancel()
        }
    }

    private fun fixture(name: String) = javaClass.getResource("/fixtures/$name.json")!!.readText()

    private inner class FixtureApi : Api(paparazzi.context) {
        private val profile = JSONObject(fixture("trader")).apply { getJSONObject("stats").put("image", "") }
        val wallet: String = profile.getString("wallet")
        private val player = JSONObject(fixture("ap_parity_player")).put("wallet", wallet).put("image", "").put("name", "Оценка Ориона")
        private val positions = JSONArray(fixture("trader_positions")).also { rows ->
            listOf(.72, .75, .76, .71, .22, .60).forEachIndexed { i, price -> rows.getJSONObject(i).put("avg_price", price).put("icon", "") }
        }
        private val one = JSONArray(fixture("traders")).getJSONObject(0).put("wallet", wallet).put("name", "Орион").put("pnl", 26000).put("image", "")
        private val passports = JSONArray().apply {
            repeat(6) { index -> put(JSONObject(one.toString()).put("wallet", "passport-${index + 1}").put("name", "Паспорт ${index + 1}")) }
        }
        val reads = mutableListOf<String>()
        val writes = mutableListOf<JSONObject>()
        private var favorite = false

        override suspend fun get(path: String): Any {
            reads += path
            val uri = Uri.parse(path)
            return when (uri.path) {
                "/api/traders" -> JSONObject().put("rows", when {
                    uri.getQueryParameter("period") == "week" -> passports
                    uri.getQueryParameter("sort") != "pnl" -> JSONArray()
                    else -> JSONArray().put(one)
                }).put("total", 1).put("ready", 1)
                "/api/trader" -> profile
                "/api/trader/pnl" -> JSONObject().put("data", JSONArray())
                "/api/trader/positions" -> JSONObject().put("data", JSONObject().put("rows", positions))
                "/api/autopilot/player" -> player
                "/api/autopilot/decisions" -> JSONArray().put(JSONObject().put("reason", "Причина фикстуры").put("at", 1796000000).put("policy_version", 1))
                "/api/watchlist" -> JSONArray().apply { if (favorite) put(JSONObject().put("kind", "trader").put("key", wallet)) }
                else -> JSONArray()
            }
        }

        override suspend fun post(path: String, body: JSONObject): Any {
            assertEquals("/api/watchlist", path)
            writes += JSONObject(body.toString())
            favorite = body.getBoolean("on")
            return JSONObject().put("on", favorite)
        }
    }

    private class Nodes(private val view: View, private val nodes: List<SemanticsNode>, private val time: Long, private val drag: (Drag) -> Unit) {
        private fun SemanticsNode.labels() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

        val now get() = time
        fun finger(action: Int, point: Offset, down: Long) = motion(view, down, time, action, point, false)
        fun labels() = nodes.flatMap { it.labels() }
        fun has(label: String) = nodes.any { label in it.labels() }
        fun selected(label: String) = nodes.any { label in it.labels() && it.config.getOrNull(SemanticsProperties.Selected) == true }
        fun tap(label: String) = nodes.firstNotNullOfOrNull {
            if (label in it.labels()) it.config.getOrNull(SemanticsActions.OnClick)?.action else null
        }?.invoke() == true
        fun bounds(label: String, bottom: Boolean = false): Rect? {
            val matches = nodes.filter { label in it.labels() }.map { it.boundsInRoot }
            return if (bottom) matches.maxByOrNull { it.top } else matches.minByOrNull { it.top }
        }
        fun swipe(from: Offset, to: Offset) = drag(Drag(from, to))
        fun swipeRow(label: String, from: Float, to: Float): Boolean {
            val center = bounds(label)?.center ?: return false
            swipe(Offset(from, center.y), Offset(to, center.y))
            return true
        }
        fun scrollDown(): Boolean {
            swipe(Offset(200f, view.height * .72f), Offset(200f, view.height * .42f))
            return false
        }
        fun hover(label: String, bottom: Boolean = false): Boolean {
            val center = bounds(label, bottom)?.center ?: return false
            motion(view, time, time, MotionEvent.ACTION_HOVER_ENTER, center, mouse = true)
            motion(view, time, time, MotionEvent.ACTION_HOVER_MOVE, center, mouse = true)
            return true
        }
        fun leavePointer(): Boolean {
            motion(view, time, time, MotionEvent.ACTION_HOVER_MOVE, Offset(2f, 2f), mouse = true)
            motion(view, time, time, MotionEvent.ACTION_HOVER_EXIT, Offset(-2f, -2f), mouse = true)
            return true
        }
    }

    private class Drag(private val from: Offset, private val to: Offset) {
        private var index = 0
        private var start = 0L

        fun dispatch(view: View, time: Long): Boolean {
            val action = when (index) {
                0 -> MotionEvent.ACTION_DOWN.also { start = time }
                7 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            motion(view, start, time, action, from + (to - from) * (index.coerceAtMost(6) / 6f), mouse = false)
            return ++index == 8
        }
    }

    private companion object {
        private fun SemanticsNode.descendants(): Sequence<SemanticsNode> = sequence {
            yield(this@descendants)
            children.forEach { yieldAll(it.descendants()) }
        }

        private fun motion(view: View, down: Long, time: Long, action: Int, point: Offset, mouse: Boolean) {
            val properties = MotionEvent.PointerProperties().apply {
                id = 0
                toolType = if (mouse) MotionEvent.TOOL_TYPE_MOUSE else MotionEvent.TOOL_TYPE_FINGER
            }
            val position = MotionEvent.PointerCoords().apply { x = point.x; y = point.y; pressure = if (mouse) 0f else 1f }
            val source = if (mouse) InputDevice.SOURCE_MOUSE else InputDevice.SOURCE_TOUCHSCREEN
            val event = MotionEvent.obtain(down, time, action, 1, arrayOf(properties), arrayOf(position), 0, 0, 1f, 1f, 0, 0, source, 0)
            try {
                if (mouse) view.dispatchGenericMotionEvent(event) else view.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
    }
}

@OptIn(InternalCoroutinesApi::class)
private class InteractionTime : CoroutineDispatcher(), Delay {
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
