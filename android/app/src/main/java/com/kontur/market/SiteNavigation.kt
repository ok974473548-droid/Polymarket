package com.kontur.market

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Shape
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

internal val siteEnter = CubicBezierEasing(.05f, .7f, .1f, 1f)
internal val siteExit = CubicBezierEasing(.3f, 0f, .8f, .15f)

internal enum class Tab(val label: String, val path: String, val icon: ImageVector) {
    HOME("Главная", "/", Ic.Home),
    MARKETS("Рынки", "/markets", Ic.Chart),
    TRADERS("Трейдеры", "/traders", Ic.People),
    AUTOPILOT("Автопилот", "/autopilot", Ic.Pilot),
    PORTFOLIO("Портфель", "/portfolio", Ic.Wallet)
}

internal fun siteDockSection(route: String): Tab? {
    val path = route.substringBefore('?').substringBefore('#')
    return when {
        path.startsWith("/event/") || path.startsWith("/tags/") -> Tab.MARKETS
        path.startsWith("/traders/") -> Tab.TRADERS
        else -> Tab.entries.firstOrNull { it.path == path }
    }
}

@Composable
private fun dockIsLandscape(): Boolean = with(LocalConfiguration.current) {
    screenWidthDp <= 760 && screenHeightDp <= 500 && screenWidthDp > screenHeightDp
}

@Composable
internal fun SiteDockHost(
    tab: Tab?, select: (Tab) -> Unit, menu: () -> Unit, modifier: Modifier = Modifier,
    accessory: @Composable () -> Unit = {}, hold: ((Tab) -> Unit)? = null, content: @Composable () -> Unit,
) {
    val undo = LocalUndo.current
    FloatingPanelLayout(modifier, panel = {
        // И2 / И8: «Вернуть» and the running-now capsule sit above the dock; the dock itself does not change.
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            OfflineStrip()
            undo?.let { UndoStrip(it) }
            accessory()
            SiteDock(tab, select, menu, hold = hold)
        }
    }, glass = true, content = content)
}

/** 3.21: the page under the dock, for the frosted glass of the dock and the capsule (null — no glass here). */
internal val LocalDockHaze = staticCompositionLocalOf<HazeState?> { null }

/**
 * 3.21 (Haze): frosted glass — the page scrolling under the dock shows through blurred and lightened.
 * Phones without the blur (Android 11 and older) and screenshots get the old see-through [fallback] fill.
 */
@Composable
internal fun Modifier.dockGlass(shape: Shape, fallback: Color): Modifier {
    val haze = LocalDockHaze.current ?: return clip(shape).background(fallback)
    return clip(shape).hazeEffect(haze, HazeStyle(
        backgroundColor = Nb.bg,
        tints = listOf(HazeTint(Color.White.copy(alpha = .58f))),
        blurRadius = 22.dp,
        noiseFactor = .04f,
        fallbackTint = HazeTint(fallback),
    ))
}

internal val LocalPanelInset = compositionLocalOf { 0.dp }

@Composable
internal fun PaddingValues.withPanelInset(): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction), end = calculateEndPadding(direction),
        top = calculateTopPadding(), bottom = calculateBottomPadding() + LocalPanelInset.current,
    )
}

/** Reserve the measured capsule at the end of the list while the viewport extends behind it. */
@Composable
internal fun FloatingPanelLayout(
    modifier: Modifier = Modifier, panel: @Composable () -> Unit, glass: Boolean = false, content: @Composable () -> Unit,
) {
    val outerInset = LocalPanelInset.current
    val density = LocalDensity.current
    val panelHeight = remember { mutableIntStateOf(0) }
    // 3.21: with [glass] the content is the source of the panel's frosted glass (no blur in screenshots)
    val haze = if (glass) rememberHazeState(blurEnabled = !LocalStill.current && android.os.Build.VERSION.SDK_INT >= 31) else null
    Box(modifier.fillMaxSize()) {
        val inset = outerInset + with(density) { panelHeight.intValue.toDp() }
        Box(if (haze != null) Modifier.fillMaxSize().hazeSource(haze) else Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalPanelInset provides inset, content = content)
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = outerInset)
            .onSizeChanged { panelHeight.intValue = it.height }) {
            CompositionLocalProvider(LocalDockHaze provides haze, content = panel)
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun SiteDock(tab: Tab?, select: (Tab) -> Unit, menu: () -> Unit, modifier: Modifier = Modifier, hold: ((Tab) -> Unit)? = null) {
    val landscape = dockIsLandscape()
    BoxWithConstraints(modifier.fillMaxWidth().navigationBarsPadding()) {
        // Leave a little rounding room when fitting six 48 dp touch targets across a narrow window.
        val sideBudget = ((maxWidth - 290.dp) / 2).coerceAtLeast(0.dp)
        val margin = minOf(if (landscape) 12.dp else 10.dp, sideBudget * .6f)
        val innerMargin = minOf(if (landscape) 4.dp else 6.dp, sideBudget - margin)
        Row(
            Modifier.fillMaxWidth()
                .padding(start = margin, end = margin, bottom = if (landscape) 6.dp else 10.dp)
                .height(if (landscape) 50.dp else 62.dp)
                .dockGlass(CircleShape, Color(0xF2FFFFFF)).border(1.dp, Nb.line, CircleShape)
                .padding(horizontal = innerMargin).selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (item in Tab.entries) {
                val selected = item == tab
                Box(
                    Modifier.weight(1f).height(48.dp).clip(CircleShape)
                        .background(if (selected) Nb.brandSoft else Color.Transparent)
                        .then(if (hold != null && item == Tab.PORTFOLIO) Modifier
                            .semantics { this.selected = selected; role = Role.Tab }
                            .combinedClickable(onLongClickLabel = "Итог дня вибрацией", onLongClick = { hold(item) }) { select(item) }
                        else Modifier.selectable(selected, role = Role.Tab) { select(item) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(item.icon, item.label, Modifier.size(20.dp), tint = if (selected) Nb.text else Nb.muted)
                }
            }
            IconButton(menu, Modifier.weight(1f).height(48.dp)) {
                Icon(Ic.Menu, "Меню", Modifier.size(20.dp), tint = Nb.muted)
            }
        }
    }
}
