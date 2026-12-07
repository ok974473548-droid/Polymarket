package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

private class StillSelectMenu(
    val anchor: () -> IntRect,
    val position: PopupPositionProvider,
    val content: @Composable () -> Unit,
)

private val LocalStillSelectMenu = staticCompositionLocalOf<MutableState<StillSelectMenu?>?> { null }

/** Layoutlib draws one window. Paint menus above the sheet's clipped scroll body. */
@Composable
internal fun SheetSnapshotFrame(content: @Composable () -> Unit) {
    val menu = remember { mutableStateOf<StillSelectMenu?>(null) }
    var origin by remember { mutableStateOf(IntOffset.Zero) }
    SubcomposeLayout(Modifier.fillMaxSize().onPlaced { origin = it.positionInRoot().round() }) { constraints ->
        // NbSelect lives in BoxWithConstraints. Measure the sheet before composing the popup,
        // so even a single-frame snapshot receives a field that was initially open.
        val sheet = subcompose("sheet") {
            CompositionLocalProvider(LocalStillSelectMenu provides menu, content = content)
        }.single().measure(constraints)
        val popup = menu.value
        val item = popup?.let { subcompose("menu", it.content).single().measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        layout(sheet.width, sheet.height) {
            sheet.place(0, 0)
            if (item != null && popup != null) {
                val at = popup.position.calculatePosition(popup.anchor().translate(-origin),
                    IntSize(sheet.width, sheet.height), layoutDirection, IntSize(item.width, item.height))
                item.place(at.x, at.y)
            }
        }
    }
}

@Composable
internal fun NbSelect(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    initiallyOpen: Boolean = false,
    label: String = "",
    fieldHeight: Dp = 48.dp,
    menuColor: Color = Nb.card,  // 2.6.3: the site's palette, not Chrome's grey native menu
    preferBelow: Boolean = false,
    searchable: Boolean = false,
) {
    var open by remember { mutableStateOf(initiallyOpen) }
    val shape = RoundedCornerShape(if (open) 6.dp else 10.dp)
    val stillLayer = LocalStillSelectMenu.current
    var anchor by remember { mutableStateOf(IntRect.Zero) }
    val measureAnchor = if (open && stillLayer != null) Modifier.onPlaced {
        anchor = IntRect(it.positionInRoot().round(), it.size)
    } else Modifier
    BoxWithConstraints(modifier.fillMaxWidth().then(measureAnchor).zIndex(if (open && preferBelow) 1f else 0f)) {
        val width = maxWidth
        val selectedLabel = options.firstOrNull { it.first == selected }?.second.orEmpty()
        Row(Modifier.fillMaxWidth().heightIn(min = maxOf(fieldHeight, 48.dp)).clip(shape).background(Color(0xFF110E17))
            .border(if (open) 2.dp else 1.dp, if (open) Color(0xFFC4A5FF) else Nb.line, shape)
            .clickable(enabled = enabled, role = Role.DropdownList) { open = true }
            .semantics { if (label.isNotBlank()) contentDescription = "$label, $selectedLabel" }
            .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(selectedLabel, Modifier.weight(1f, fill = false), color = Nb.text2, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp,
                maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text("⌄", color = Nb.muted, fontSize = 13.sp)
        }
        if (open && enabled) {
            val menu: @Composable () -> Unit = {
                NbSelectRows(options, selected, Modifier.width(width), menuColor, searchable && options.size >= 8) { key ->
                    open = false
                    onSelect(key)
                }
            }
            if (stillLayer != null) {
                val latestMenu by rememberUpdatedState(menu)
                DisposableEffect(stillLayer, preferBelow) {
                    val popup = StillSelectMenu({ anchor }, NbSelectPosition(preferBelow)) { latestMenu() }
                    stillLayer.value = popup
                    onDispose { if (stillLayer.value === popup) stillLayer.value = null }
                }
            } else if (LocalStill.current) {
                // Layoutlib renders child layouts in the frame. Keep the same menu and its field-relative position.
                Layout(modifier = Modifier.matchParentSize(), content = menu) { children, constraints ->
                    val placeable = children.single().measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = 260.dp.roundToPx()))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(0, if (preferBelow) constraints.maxHeight else -placeable.height)
                    }
                }
            } else {
                val position = remember(preferBelow) { NbSelectPosition(preferBelow) }
                Popup(position, onDismissRequest = { open = false }, properties = PopupProperties(focusable = true), content = menu)
            }
        }
    }
}

@Composable
private fun NbSelectRows(options: List<Pair<String, String>>, selected: String, modifier: Modifier, menuColor: Color,
    searchable: Boolean, choose: (String) -> Unit) {
    var search by remember { mutableStateOf("") }
    val scroll = rememberScrollState()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val still = LocalStill.current
    val query = search.trim()
    val visible = remember(options, query, searchable) { if (searchable) selectMatches(options, query) else options }
    LaunchedEffect(query) { scroll.scrollTo(0) }
    LaunchedEffect(searchable) {
        if (searchable) {
            focus.requestFocus()
            if (!still) keyboard?.show()
        }
    }
    Column(modifier.heightIn(max = 260.dp).clip(RoundedCornerShape(14.dp)).background(menuColor).border(1.dp, Nb.line, RoundedCornerShape(14.dp))) {
        if (searchable) BasicTextField(search, { search = it },
            Modifier.fillMaxWidth().focusRequester(focus).padding(7.dp).heightIn(min = 48.dp).background(Nb.bg, RoundedCornerShape(7.dp))
                .semantics { contentDescription = "Поиск в списке" }.padding(horizontal = 9.dp),
            singleLine = true, textStyle = TextStyle(color = Nb.text, fontSize = 14.sp), cursorBrush = SolidColor(Nb.brand3),
            decorationBox = { field -> Box(contentAlignment = Alignment.CenterStart) {
                if (search.isEmpty()) Text("Найти в списке…", color = Nb.muted, fontSize = 14.sp)
                field()
            } })
        Column(Modifier.verticalScroll(scroll).selectableGroup()) {
            if (visible.isEmpty() && searchable) Text("Ничего не нашлось", Modifier.padding(12.dp), color = Nb.muted, fontSize = 14.sp)
            visible.forEach { (id, caption) ->
                val current = id == selected
                val match = if (query.isEmpty()) -1 else caption.indexOf(query, ignoreCase = true)
                val text = buildAnnotatedString {
                    if (match < 0) append(caption)
                    else {
                        append(caption.substring(0, match))
                        withStyle(SpanStyle(background = Nb.brandSoft)) { append(caption.substring(match, match + query.length)) }
                        append(caption.substring(match + query.length))
                    }
                }
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .background(if (current) Nb.brandSoft else Color.Transparent)
                    .selectable(current, role = Role.RadioButton) { choose(id) }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart) {
                    Text(text, color = if (current) Nb.text else Nb.text2, fontSize = 16.sp, letterSpacing = 0.sp,
                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

internal fun selectMatches(options: List<Pair<String, String>>, query: String): List<Pair<String, String>> =
    options.asSequence().filter { (_, caption) -> caption.contains(query.trim(), ignoreCase = true) }.take(40).toList()

private class NbSelectPosition(private val preferBelow: Boolean) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val freeBelow = windowSize.height - anchorBounds.bottom
        val y = when {
            preferBelow && freeBelow >= popupContentSize.height -> anchorBounds.bottom
            popupContentSize.height <= anchorBounds.top || freeBelow < anchorBounds.top -> anchorBounds.top - popupContentSize.height
            else -> anchorBounds.bottom
        }
        return IntOffset(
            anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
        )
    }
}
