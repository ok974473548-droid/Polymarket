package com.kontur.market

import android.view.KeyEvent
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
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.*
import kotlin.math.abs

internal class BrowseSearchTestDriver {
    private var inspectFrame: () -> Unit = {}

    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 1100, screenHeight = 850, density = Density.MEDIUM,
            orientation = ScreenOrientation.LANDSCAPE),
        theme = "android:Theme.Material.NoActionBar",
        snapshotHandler = discardFrames { inspectFrame() },
    )

    fun interact(content: @Composable () -> Unit, vararg steps: (Nodes) -> Boolean) {
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        scope.launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        var owner: View? = null
        val view = ComposeView(paparazzi.context).apply {
            setParentCompositionContext(recomposer)
            setContent {
                val root = LocalView.current
                SideEffect { owner = root }
                CompositionLocalProvider(LocalStill provides true) { NebulaTheme(content = content) }
            }
        }
        var frame = 0L
        var step = 0
        var labels = emptyList<String>()
        inspectFrame = {
            Snapshot.sendApplyNotifications()
            clock.sendFrame(++frame * 50_000_000L)
            owner?.let { androidView ->
                val tree = (androidView as ViewRootForTest).semanticsOwner.rootSemanticsNode
                val nodes = Nodes(tree, androidView)
                labels = nodes.labels()
                if (step < steps.size && steps[step](nodes)) step++
            }
        }
        try {
            paparazzi.gif(view, start = 0L, end = 2000L, fps = 20)
            assertEquals("Stopped at action ${step + 1}. Visible labels: $labels", steps.size, step)
        } finally {
            inspectFrame = {}
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
        }
    }

    class Nodes(root: SemanticsNode, private val view: View) {
        private val nodes = buildList { addTree(root) }
        private fun MutableList<SemanticsNode>.addTree(node: SemanticsNode) {
            add(node)
            for (child in node.children) addTree(child)
        }
        private fun SemanticsNode.labels() = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            config.getOrNull(SemanticsProperties.Text).orEmpty().map(AnnotatedString::text)
        fun labels() = nodes.flatMap { it.labels() }
        fun visible(label: String) = count(label) > 0
        fun count(label: String) = nodes.count { label in it.labels() }
        fun disabled(label: String) = nodes.any { label in it.labels() && it.config.contains(SemanticsProperties.Disabled) }
        fun editable(label: String) = nodes.firstNotNullOfOrNull { node ->
            if (label in node.labels()) node.config.getOrNull(SemanticsProperties.EditableText)?.text else null
        }
        fun write(label: String, text: String) = nodes.firstNotNullOfOrNull { node ->
            if (label in node.labels()) node.config.getOrNull(SemanticsActions.SetText)?.action else null
        }?.invoke(AnnotatedString(text)) == true
        private fun clickAction(label: String, role: Role? = null) = nodes.firstNotNullOfOrNull { node ->
            if (label in node.labels() && (role == null || node.config.getOrNull(SemanticsProperties.Role) == role) &&
                !node.config.contains(SemanticsProperties.Disabled)) node.config.getOrNull(SemanticsActions.OnClick)?.action else null
        }
        fun click(label: String, role: Role? = null) = clickAction(label, role)?.invoke() == true
        fun clickTwice(label: String): Boolean {
            val action = clickAction(label) ?: return false
            val used = action()
            action()
            return used
        }
        fun key(code: Int, modifiers: Int) = view.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, modifiers))
        fun scrollTo(index: Int) = nodes.firstNotNullOfOrNull { it.config.getOrNull(SemanticsActions.ScrollToIndex)?.action }?.invoke(index) == true

        fun onSameRow(left: String, right: String): Boolean {
            val a = nodes.firstOrNull { left in it.labels() }?.boundsInRoot ?: return false
            val b = nodes.firstOrNull { right in it.labels() }?.boundsInRoot ?: return false
            return !a.isEmpty && !b.isEmpty && a.left < b.left && abs(a.top - b.top) < 4f
        }

        fun swipe(label: String, rightward: Boolean): Boolean {
            val bounds = nodes.firstOrNull { label in it.labels() }?.boundsInRoot ?: return false
            if (bounds.isEmpty || view.width <= 0) return false
            val start = (if (rightward) .12f else .88f) * view.width
            val end = (if (rightward) .82f else .18f) * view.width
            return stroke(start, bounds.center.y, end, bounds.center.y, 145)
        }

        fun drag(label: String, xDelta: Float = 0f, yDelta: Float = 0f, millis: Long = 500): Boolean {
            val bounds = nodes.firstOrNull { label in it.labels() }?.boundsInRoot ?: return false
            if (bounds.isEmpty) return false
            val start = bounds.center
            val end = start + androidx.compose.ui.geometry.Offset(xDelta, yDelta)
            if (end.x !in 0f..<view.width.toFloat() || end.y !in 0f..<view.height.toFloat()) return false
            return stroke(start.x, start.y, end.x, end.y, millis)
        }

        private fun stroke(startX: Float, startY: Float, endX: Float, endY: Float, millis: Long): Boolean {
            val now = android.os.SystemClock.uptimeMillis()
            fun touch(action: Int, progress: Float, elapsed: Long) {
                val x = startX + (endX - startX) * progress
                val y = startY + (endY - startY) * progress
                val event = MotionEvent.obtain(now, now + elapsed, action, x, y, 0)
                try { view.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            touch(MotionEvent.ACTION_DOWN, 0f, 0)
            for (point in 1..8) touch(MotionEvent.ACTION_MOVE, point / 8f, point * (millis - 17) / 8)
            touch(MotionEvent.ACTION_UP, 1f, millis)
            return true
        }
    }

}
