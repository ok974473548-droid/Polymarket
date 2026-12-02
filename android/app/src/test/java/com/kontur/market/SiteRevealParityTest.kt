package com.kontur.market

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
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
import app.cash.paparazzi.Paparazzi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SiteRevealParityTest {
    private var inspect: () -> Unit = {}

    @get:Rule val paparazzi = Paparazzi(snapshotHandler = discardFrames { inspect() })

    @Test fun backClosesFlipsAndDetailsInOpeningOrderThenReturnsToNavigation() {
        var navigated = 0
        val dispatcher = object : OnBackPressedDispatcherOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val onBackPressedDispatcher = OnBackPressedDispatcher(Runnable { navigated++ })
        }
        interact(dispatcher,
            { it.tap("Вторая карточка") },
            { it.has("Оборот второй") && it.tap("Раскрыть детали") },
            { it.has("Подробности") && it.tap("Первая карточка") },
            { if (!it.has("Оборот первой") || !it.has("Оборот второй") || !it.has("Подробности")) false else {
                dispatcher.onBackPressedDispatcher.onBackPressed()
                true
            } },
            { if (!it.has("Первая карточка")) false else {
                assertTrue(it.has("Оборот второй"))
                assertTrue(it.has("Подробности"))
                assertEquals(0, navigated)
                dispatcher.onBackPressedDispatcher.onBackPressed()
                true
            } },
            { if (it.has("Подробности")) false else {
                assertTrue(it.has("Оборот второй"))
                assertEquals(0, navigated)
                dispatcher.onBackPressedDispatcher.onBackPressed()
                true
            } },
            { if (!it.has("Вторая карточка")) false else {
                assertEquals(0, navigated)
                dispatcher.onBackPressedDispatcher.onBackPressed()
                true
            } },
        )
        assertEquals(1, navigated)
    }

    @Test fun backInterleavesTwoPortfolioPositionDrawersWithAnotherOpenCard() {
        val positions = JSONArray(javaClass.getResource("/fixtures/positions.json")!!.readText())
        val drawers = PortfolioPositionDrawers()
        val first = positions.getJSONObject(0).getString("token")
        val second = positions.getJSONObject(1).getString("token")
        var row by mutableStateOf(0)
        var navigated = 0
        val dispatcher = object : OnBackPressedDispatcherOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val onBackPressedDispatcher = OnBackPressedDispatcher(Runnable { navigated++ })
        }
        interact(dispatcher,
            { it.tap("Подробнее о позиции") },
            { drawers.isOpen(first) && it.tap("Карточка") },
            { if (!it.has("Оборот")) false else { row = 1; true } },
            { it.tap("Подробнее о позиции") },
            { if (!drawers.isOpen(second)) false else { dispatcher.onBackPressedDispatcher.onBackPressed(); true } },
            { if (drawers.isOpen(second)) false else {
                assertTrue(drawers.isOpen(first))
                assertTrue(it.has("Оборот"))
                dispatcher.onBackPressedDispatcher.onBackPressed()
                true
            } },
            { if (!it.has("Карточка")) false else {
                assertTrue(drawers.isOpen(first))
                dispatcher.onBackPressedDispatcher.onBackPressed()
                true
            } },
            { if (drawers.isOpen(first)) false else {
                assertEquals(0, navigated)
                dispatcher.onBackPressedDispatcher.onBackPressed()
                true
            } },
            content = {
                drawers.BackLayers()
                Column {
                    Card("Карточка", "Оборот")
                    PortfolioOpenPosition(positions.getJSONObject(row), null, {}, 100.0, 0, drawers, {}, {}, null)
                }
            },
        )
        assertEquals(1, navigated)
    }

    @Test fun backClosesTheCopyTradeDetailsBeforeTheEarlierCard() {
        val event = JSONArray(javaClass.getResource("/fixtures/ap_parity_events.json")!!.readText()).getJSONObject(0)
        val id = event.getInt("id").toString()
        var navigated = 0
        val dispatcher = object : OnBackPressedDispatcherOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val onBackPressedDispatcher = OnBackPressedDispatcher(Runnable { navigated++ })
        }
        interact(dispatcher,
            { it.tap("Карточка") },
            { it.has("Оборот") && it.tap("Подробности") },
            { if (!it.has("СДЕЛКА ТРЕЙДЕРА")) false else { dispatcher.onBackPressedDispatcher.onBackPressed(); true } },
            { if (it.has("СДЕЛКА ТРЕЙДЕРА")) false else {
                assertTrue(it.has("Оборот"))
                assertEquals(0, navigated)
                dispatcher.onBackPressedDispatcher.onBackPressed()
                true
            } },
            { if (!it.has("Карточка")) false else { dispatcher.onBackPressedDispatcher.onBackPressed(); true } },
            content = {
                var open by remember { mutableStateOf(emptyList<String>()) }
                SiteRevealRows(open) { open = open - it }
                Column {
                    Card("Карточка", "Оборот")
                    TraderCopyActivityRow(event, id in open, { open = if (id in open) open - id else open + id }, {})
                }
            },
        )
        assertEquals(1, navigated)
    }

    @Test fun teamPlayerDetailsCloseBeforeAnEarlierCardAndRestoreNavigation() {
        val state = JSONObject(javaClass.getResource("/fixtures/ap_parity_state.json")!!.readText())
        val player = state.getJSONObject("players").getJSONArray("active").getJSONObject(0)
        var navigated = 0
        val dispatcher = object : OnBackPressedDispatcherOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val onBackPressedDispatcher = OnBackPressedDispatcher(Runnable { navigated++ })
        }
        interact(dispatcher,
            { it.tap("Карточка") },
            { it.has("Оборот") && it.tap("Подробнее ▾") },
            { if (!it.has("Зафиксировано")) false else { dispatcher.onBackPressedDispatcher.onBackPressed(); true } },
            { if (it.has("Зафиксировано")) false else {
                assertTrue(it.has("Оборот"))
                dispatcher.onBackPressedDispatcher.onBackPressed()
                true
            } },
            { if (!it.has("Карточка")) false else {
                assertEquals(0, navigated)
                dispatcher.onBackPressedDispatcher.onBackPressed()
                true
            } },
            content = {
                Column {
                    Card("Карточка", "Оборот")
                    TeamActiveCard(player, state.getJSONObject("settings"), state, null, {}, {}, { _, _, _ -> })
                }
            },
        )
        assertEquals(1, navigated)
    }

    @Test fun explicitAndDisposedLayersLeaveNoEmptyBackStep() {
        val layers = SiteRevealLayers()
        val earlier = Any()
        val removed = Any()
        val later = Any()
        var result = ""
        layers.open(earlier) { result += "earlier" }
        layers.open(removed) { result += "removed" }
        layers.open(later) { result += "later" }
        layers.open(earlier) { result += "duplicate" }
        layers.remove(removed)
        assertEquals(later, layers.top)
        assertTrue(layers.closeTop())
        assertTrue(layers.closeTop())
        assertFalse(layers.closeTop())
        assertNull(layers.top)
        assertEquals("laterearlier", result)
    }

    @Composable
    private fun Card(front: String, back: String) {
        var flipped by remember { mutableStateOf(false) }
        FlipCard(flipped, { flipped = it }, front = { turn -> Text(front, Modifier.clickable(onClick = turn)) }) { turn ->
            Text(back, Modifier.clickable(onClick = turn))
        }
    }

    @Composable
    private fun Layers() {
        var expanded by remember { mutableStateOf(false) }
        val track = rememberSiteRevealLayer(expanded) { expanded = false }
        Column {
            Card("Первая карточка", "Оборот первой")
            Text(if (expanded) "Свернуть детали" else "Раскрыть детали", Modifier.clickable {
                expanded = !expanded
                track(expanded)
            })
            if (expanded) Text("Подробности")
            Card("Вторая карточка", "Оборот второй")
        }
    }

    private fun interact(
        dispatcher: OnBackPressedDispatcherOwner, vararg steps: (Labels) -> Boolean,
        content: @Composable () -> Unit = { Layers() },
    ) {
        val clock = BroadcastFrameClock()
        val runtime = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(runtime.coroutineContext)
        runtime.launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        var root: ViewRootForTest? = null
        val view = ComposeView(paparazzi.context).apply {
            setParentCompositionContext(recomposer)
            setContent {
                val owner = LocalView.current as ViewRootForTest
                SideEffect { root = owner }
                CompositionLocalProvider(LocalStill provides true, LocalLifecycleOwner provides dispatcher,
                    LocalOnBackPressedDispatcherOwner provides dispatcher) {
                    NebulaTheme { SiteRevealHost(content) }
                }
            }
        }
        var step = 0
        var frame = 0L
        var labels = Labels(emptyList())
        inspect = {
            Snapshot.sendApplyNotifications()
            clock.sendFrame(++frame * 50_000_000L)
            root?.let {
                labels = Labels(it.semanticsOwner.rootSemanticsNode.nodes().filter { node -> !node.boundsInRoot.isEmpty }.toList())
                if (step < steps.size && steps[step](labels)) step++
            }
        }
        try {
            paparazzi.gif(view, start = 0L, end = 1200L, fps = 20)
            assertEquals("Stopped before action ${step + 1}. Visible labels: ${labels.text()}", steps.size, step)
        } finally {
            inspect = {}
            view.disposeComposition()
            recomposer.cancel()
            runtime.cancel()
        }
    }

    private fun SemanticsNode.nodes(): Sequence<SemanticsNode> = sequence {
        yield(this@nodes)
        children.forEach { yieldAll(it.nodes()) }
    }

    private class Labels(private val nodes: List<SemanticsNode>) {
        fun text() = nodes.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }
        fun has(label: String) = label in text()
        fun tap(label: String) = nodes.firstNotNullOfOrNull { node ->
            if (node.config.getOrNull(SemanticsProperties.Text).orEmpty().none { it.text == label } &&
                label !in node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()) null
            else node.config.getOrNull(SemanticsActions.OnClick)?.action
        }?.invoke() == true
    }
}
