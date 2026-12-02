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

@Composable
internal fun NbSelect(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    initiallyOpen: Boolean = false,
    label: String = "",
    fieldHeight: Dp = 38.dp,
    menuColor: Color = Color(0xFF393640),
    preferBelow: Boolean = false,
    searchable: Boolean = false,
) {
    var open by remember { mutableStateOf(initiallyOpen) }
    val shape = RoundedCornerShape(if (open) 6.dp else 10.dp)
    BoxWithConstraints(modifier.fillMaxWidth().zIndex(if (open && preferBelow) 1f else 0f)) {
        val width = maxWidth
        val selectedLabel = options.firstOrNull { it.first == selected }?.second.orEmpty()
        Row(Modifier.fillMaxWidth().heightIn(min = fieldHeight).clip(shape).background(Color(0xFF110E17))
            .border(if (open) 2.dp else 1.dp, if (open) Color(0xFFC4A5FF) else Nb.line, shape)
            .clickable(enabled = enabled, role = Role.DropdownList) { open = true }
            .semantics { if (label.isNotBlank()) contentDescription = "$label, $selectedLabel" }
            .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(selectedLabel, Modifier.weight(1f), color = Nb.text2, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
            Text("⌄", color = Nb.muted, fontSize = 13.sp)
        }
        if (open && enabled) {
            val menu: @Composable () -> Unit = {
                NbSelectRows(options, selected, Modifier.width(width), menuColor, searchable && options.size >= 8) { key ->
                    open = false
                    onSelect(key)
                }
            }
            if (LocalStill.current) {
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
    Column(modifier.heightIn(max = 260.dp).background(menuColor).border(1.dp, Color(0xFF88848D))) {
        if (searchable) BasicTextField(search, { search = it },
            Modifier.fillMaxWidth().focusRequester(focus).padding(7.dp).heightIn(min = 37.dp).background(Nb.bg, RoundedCornerShape(7.dp))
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
                Box(Modifier.fillMaxWidth().heightIn(min = 29.dp)
                    .background(if (current) Color(0xFF9AC9FA) else Color.Transparent)
                    .selectable(current, role = Role.RadioButton) { choose(id) }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart) {
                    Text(text, color = if (current) Color(0xFF1D2532) else Nb.text2, fontSize = 16.sp, letterSpacing = 0.sp)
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
