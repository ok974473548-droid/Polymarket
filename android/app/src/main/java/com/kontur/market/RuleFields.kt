package com.kontur.market

import android.os.Build
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

internal val rulesMuted = Color(0xFF5F5676)
internal val rulesEdge = Nb.wellLine
internal val rulesWell = Nb.well
internal val rulesDirty = Color(0xFF9C6B1B)
internal val rulesError = Color(0xFFA12017)

internal data class RuleChoice(val key: String, val label: String, val hint: String)

internal class RuleField(json: JSONObject) {
    val key = json.getString("key")
    val label = json.getString("label")
    val hint = json.getString("hint")
    val unit = json.getString("unit")
    val primary = json.getBoolean("primary")
    val integer = json.optBoolean("integer")
    private val dependency = json.getString("dependency")
    val range = json.optJSONArray("range")?.let { it.getDouble(0)..it.getDouble(1) }
    val choices = json.optJSONArray("choices")?.let { array ->
        (0 until array.length()).map { i -> array.getJSONArray(i).let { RuleChoice(it.getString(0), it.getString(1), it.getString(2)) } }
    }.orEmpty()
    val search = normalizeRuleText("$label $hint $key")
    val legacyDiagnostic = key == "loss_streak" || key == "recent_min_wr"

    fun value(raw: String): Any? = when (unit) {
        "bool" -> raw.toBooleanStrictOrNull()
        "select" -> raw.takeIf { it.isNotEmpty() }
        else -> raw.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    fun problem(raw: String): String? {
        val value = value(raw)
        return when (unit) {
            "bool" -> if (value == null) "Нужно выбрать состояние переключателя." else null
            "select" -> when {
                value == null -> "Нужно выбрать вариант."
                choices.none { it.key == value } -> "Выберите доступный вариант."
                else -> null
            }
            else -> when {
                value !is Double -> "Введите число."
                integer && value % 1 != 0.0 -> "Введите целое число."
                range != null && value !in range -> "Допустимо от ${ruleString(range.start)} до ${ruleString(range.endInclusive)}."
                else -> null
            }
        }
    }

    fun applies(draft: (String) -> String): Boolean {
        if (legacyDiagnostic && draft("retention_mode") != "legacy") return false
        return when (dependency) {
            "skill", "winrate" -> draft("selection") == dependency
            "limit", "market" -> draft("copy_mode") == dependency
            "early" -> draft("allow_early") == "true"
            "rotation" -> draft("rotation") == "true"
            "category" -> draft("cat_mode") != "off"
            else -> true
        }
    }

    fun display(raw: String): String = when (unit) {
        "bool" -> if (raw == "true") "вкл" else "выкл"
        "select" -> choices.firstOrNull { it.key == raw }?.label ?: raw
        else -> ruleString(value(raw) ?: "NaN").replace('.', ',')
    }

    fun summary(raw: String): String? {
        val name = label.split(',', '(', '—').first().trim()
        val displayed = when (unit) {
            "bool" -> if (raw == "true") "да" else "нет"
            "select" -> display(raw)
            else -> value(raw)?.let { display(raw) + when (unit) { "%" -> "%"; "$" -> " $"; else -> "" } }
        }
        return displayed?.let { "$name: $it" }
    }
}

internal class RuleGroup(json: JSONObject) {
    val title = json.getString("title")
    val label = json.getString("label")
    val icon = json.getString("icon")
    val note = json.getString("note")
    val description = json.getString("description")
    val fields = json.getJSONArray("fields").list().map(::RuleField)
}

internal fun normalizeRuleText(text: String) = text.lowercase(Locale.forLanguageTag("ru")).replace('ё', 'е').trim()

internal fun ruleString(value: Any?): String = when (value) {
    null, JSONObject.NULL -> ""
    is Number -> BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
    else -> value.toString()
}

internal fun ruleNumber(value: Double, digits: Int = 3, minimumDigits: Int = 0): String =
    NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU")).apply {
        maximumFractionDigits = digits
        minimumFractionDigits = minimumDigits
        roundingMode = RoundingMode.HALF_UP
    }.format(value)

internal fun ruleMoney(value: Double?): String = when {
    value == null || !value.isFinite() -> "—"
    value < 0 -> "−$" + ruleNumber(-value, 2, 2)
    else -> "$" + ruleNumber(value, 2, 2)
}

internal fun maxPriceForRulePayout(times: Double): Double {
    var low = 0.0
    var high = 1.0
    repeat(40) {
        val middle = (low + high) / 2
        val fee = 0.05 * middle * (1 - middle)
        if (1 / (middle + fee) >= times) low = middle else high = middle
    }
    return low
}

private fun RuleField.moneyHint(number: Double?, total: Double?, share: Double?): String? {
    if (number == null) return null
    return when (key) {
        "copy_pct" -> "Сейчас одна копия — ${ruleMoney(share?.times(number)?.div(100))} (доля игрока ${ruleMoney(share)})"
        "event_cap_pct" -> "Не больше ${ruleMoney((total ?: 0.0) * number / 100)} на одно событие"
        "trial_budget_pct" -> "Для всех игроков на испытании вместе — до ${ruleMoney((total ?: 0.0) * number / 100)}"
        "min_payout" -> if (number > 1) {
            val price = kotlin.math.round(maxPriceForRulePayout(number) * 1000) / 1000
            val digits = if ((price < .04 || price > .96) && kotlin.math.round(price * 1000).toInt() % 10 != 0) 3 else 2
            "Для копии $10 целевая полная выплата при успехе — ${ruleMoney(10 * number)}: порог входа $${ruleNumber(price, digits, digits)} за акцию с оценочной комиссией"
        } else null
        else -> null
    }
}

@Composable
internal fun RuleFieldCard(
    field: RuleField,
    draft: String,
    dirty: Boolean,
    applicable: Boolean,
    enabled: Boolean,
    problem: String?,
    total: Double?,
    share: Double?,
    focusRequester: FocusRequester,
    sliderStartsFocused: Boolean,
    dropdownStartsOpen: Boolean,
    change: (String) -> Unit,
) {
    val shape = RoundedCornerShape(11.dp)
    val active = applicable && enabled
    val number = field.value(draft) as? Double
    var focused by remember { mutableStateOf(false) }
    var sliderFocused by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().alpha(if (applicable) 1f else .65f)
        .background(Brush.linearGradient(listOf(Color(0x85FFFFFF), Color(0x94FFFFFF))), shape)
        .border(1.dp, if (focused || sliderFocused || dropdownStartsOpen) Nb.brand3.copy(alpha = .52f) else Color(0x161C1726), shape)
        .drawBehind {
            if (dirty) {
                val outline = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(11.dp.toPx()))) }
                clipPath(outline) { drawRect(rulesDirty, size = Size(3.dp.toPx(), size.height)) }
            }
        }
        .heightIn(min = 115.dp).padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(field.label, Modifier.weight(1f), color = Nb.text, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
            if (dirty) Text("Изменено", color = rulesDirty, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
        when (field.unit) {
            "bool" -> RuleSwitch(draft == "true", active) { change(it.toString()) }
            "select" -> if (field.choices.size <= 3) RuleChoices(field.choices, draft, active, change)
            else NbSelect(field.choices.map { it.key to it.label }, draft, change, enabled = active,
                initiallyOpen = dropdownStartsOpen, label = field.label, fieldHeight = 44.dp, menuColor = rulesWell)
            else -> {
                RuleInput(draft, change, active, modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    description = field.label, keyboard = if ((field.range?.start ?: 0.0) < 0) KeyboardType.Text else KeyboardType.Decimal, numeric = true,
                    prefix = when (field.unit) { "$" -> "$"; "x" -> "×"; else -> null },
                    suffix = field.unit.takeIf { it == "%" }, invalid = problem != null, onFocus = { focused = it })
                if (field.primary && field.range != null) {
                    val limits = field.range.start.toFloat()..field.range.endInclusive.toFloat()
                    val span = field.range.endInclusive - field.range.start
                    val digits = when {
                        field.integer || span >= 50 -> 0
                        span >= 5 -> 1
                        else -> 2
                    }
                    var previous by remember { mutableStateOf(number?.toFloat() ?: limits.start) }
                    SideEffect { if (number != null) previous = number.toFloat() }
                    val sliderFocus = remember { FocusRequester() }
                    LaunchedEffect(sliderStartsFocused, active) {
                        if (sliderStartsFocused && active) sliderFocus.requestFocus()
                    }
                    NbSlider(number?.toFloat() ?: previous, limits, field.label,
                        { value -> change(ruleString(BigDecimal(value.toString()).setScale(digits, RoundingMode.HALF_UP))) },
                        modifier = Modifier.focusRequester(sliderFocus), enabled = active,
                        step = if (field.integer) 1f else span.toFloat() / 100f,
                        onFocus = { sliderFocused = it })
                }
            }
        }
        Text(field.hint, color = rulesMuted, fontSize = 11.sp, lineHeight = 16.sp)
        if (field.legacyDiagnostic) Text("Применяется только в прежней политике удержания", color = Color(0xFF8D6C2B), fontSize = 10.sp)
        field.choices.firstOrNull { it.key == draft }?.let { Text(it.hint, color = Color(0xFF5F5676), fontSize = 11.sp, lineHeight = 16.sp) }
        field.moneyHint(number, total, share)?.let {
            val masked = DisplayPrefs.masked
            val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            val effect = if (masked && canBlur) Modifier.blur(6.dp) else Modifier
            Text(if (masked && !canBlur) "••••" else it, Modifier.peekAmount().then(effect),
                color = Color(0xFF1D949A), fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        field.range?.let { limits ->
            val suffix = when (field.unit) { "%" -> "%"; "$" -> " $"; "x" -> "×"; else -> "" }
            Text("Допустимо: ${ruleNumber(limits.start)}–${ruleNumber(limits.endInclusive)}$suffix",
                Modifier.padding(top = 4.dp), color = Color(0xFF5F5676), fontSize = 10.sp)
        }
        if (dirty && problem != null) Text(problem, color = rulesError, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun RuleInput(
    value: String, change: (String) -> Unit, enabled: Boolean, modifier: Modifier = Modifier,
    description: String, placeholder: String? = null, keyboard: KeyboardType = KeyboardType.Text,
    numeric: Boolean = false, prefix: String? = null, suffix: String? = null, invalid: Boolean = false,
    onFocus: (Boolean) -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (numeric) 12.dp else 14.dp)
    val color = if (invalid) Color(0xFFA11D17) else Nb.text
    BasicTextField(value, change,
        modifier.height(if (numeric) 40.dp else 44.dp).clip(shape).background(rulesWell)
            .border(if (focused) 1.5.dp else 1.dp, if (focused) Nb.brand else rulesEdge, shape)
            .semantics { contentDescription = description }
            .onFocusChanged { focused = it.hasFocus; onFocus(it.hasFocus) },
        enabled = enabled, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        textStyle = MaterialTheme.typography.bodySmall.copy(color = color, fontSize = if (numeric) 18.sp else 16.sp,
            fontWeight = if (numeric) FontWeight.Bold else FontWeight.Normal, letterSpacing = 0.sp),
        cursorBrush = SolidColor(Nb.brand3),
        decorationBox = { inner ->
            Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (numeric) prefix?.let { Text(it, color = rulesMuted, fontSize = 13.sp) }
                else Icon(Ic.Search, null, Modifier.size(17.dp), tint = rulesMuted)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty() && placeholder != null) Text(placeholder, color = Color(0xFF5F5676), fontSize = 16.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    inner()
                }
                if (!numeric && enabled && value.isNotEmpty()) {
                    Box(Modifier.size(20.dp).clickable(role = Role.Button) { change("") }
                        .semantics { contentDescription = "Очистить поиск" }, contentAlignment = Alignment.Center) {
                        Text("×", color = Nb.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
                suffix?.let { Text(it, color = rulesMuted, fontSize = 13.sp) }
            }
        },
    )
}

@Composable
private fun RuleSwitch(checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val still = LocalStill.current
    val offset by animateDpAsState(if (checked) (if (pressed) 15 else 20).dp else 3.dp,
        tween(if (still) 0 else 500, easing = siteEnter), label = "rule switch offset")
    val thumbWidth by animateDpAsState(if (pressed) 24.dp else 19.dp,
        tween(if (still) 0 else 210, easing = siteEnter), label = "rule switch thumb")
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).toggleable(checked, interactionSource = interaction, indication = null,
            enabled = enabled, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(42.dp, 25.dp).then(
            if (checked) Modifier.drawBehind {
                val halo = 3.dp.toPx()
                drawRoundRect(Color(0x247048E0), topLeft = Offset(-halo, -halo),
                    size = Size(size.width + 2 * halo, size.height + 2 * halo), cornerRadius = CornerRadius((size.height + 2 * halo) / 2))
            }.background(Nb.grad, CircleShape)
            else Modifier.background(Color(0x1A1C1726), CircleShape).border(1.dp, Color(0x2E7048E0), CircleShape),
        )) {
            Box(Modifier.offset(x = offset, y = 3.dp).size(thumbWidth, 19.dp).background(Color.White, CircleShape))
        }
        Text(if (checked) "Включено" else "Выключено", color = Color(0xFF5F5676), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleChoices(choices: List<RuleChoice>, current: String, enabled: Boolean, change: (String) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        choices.forEach { choice ->
            val selected = current == choice.key
            val shape = RoundedCornerShape(11.dp)
            val outer = RoundedCornerShape(15.dp)
            Box(Modifier.widthIn(min = 120.dp).weight(1f).fillMaxRowHeight().clip(outer)
                .background(Color(0x061C1726)).border(1.dp, Nb.line, outer)
                .selectable(selected, enabled = enabled, role = Role.RadioButton) { change(choice.key) }.padding(10.dp)) {
                Text(choice.label, Modifier.fillMaxWidth().clip(shape)
                    .background(if (selected) Nb.brandSoft else Color(0x081C1726))
                    .border(1.dp, if (selected) Nb.brand else Color(0x2E7048E0), shape).padding(11.dp, 9.dp),
                    color = Nb.text2, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
