package com.kontur.market

import android.widget.Toast
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.floor

@Composable
internal fun PilotIntro(
    api: Api, state: JSONObject, main: JSONObject?, onDone: () -> Unit, signedOut: () -> Unit,
) {
    var show by rememberSaveable { mutableStateOf(false) }
    val count = state.optJSONObject("defaults")?.optInt("active_count") ?: 0
    PilotIntroBody(count) { show = true }
    if (show) PilotEnableSheet(api, state, main, { show = false }, onDone, signedOut)
}

@Composable
internal fun PilotIntroBody(count: Int, onStart: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = 36.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(60.dp).clip(CircleShape).background(Color(0x268B5CF6)), contentAlignment = Alignment.Center) {
            Icon(Ic.Pilot, null, Modifier.size(28.dp), Color(0xFFC4B5FD))
        }
        Text("Автопилот копирования", color = Nb.text, fontSize = 20.sp, lineHeight = 24.sp,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("Nebula оценивает трейдеров Polymarket, формирует команду и копирует сделки на виртуальный счёт. Отбор учитывает модельную доходность и качество данных, удержание — результат ваших копий. Риск ограничивает новые покупки независимо от рейтинга.",
            color = Nb.text2, fontSize = 14.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(
                "Отбор по истории" to "Модель оценивает доходность копирования после издержек и достаточность завершённых событий. Учитываются и разрешённые убыточные позиции, которые источник оставляет «открытыми».",
                "Испытание на скамейке" to "Новые игроки две недели проверяются без денег на своих свежих ставках.",
                "Состав и замены" to "$count игроков делят общий бюджет. Серия проигрышей, падение доли выигрышей или убыток — и место занимает лучший со скамейки.",
            ).forEachIndexed { i, (title, details) ->
                val shape = RoundedCornerShape(12.dp)
                Column(Modifier.fillMaxWidth().clip(shape).background(Nb.card).border(1.dp, Nb.line, shape).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(26.dp).clip(CircleShape).background(Nb.brand), contentAlignment = Alignment.Center) {
                        Text((i + 1).toString(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(title, color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, lineHeight = 21.sp)
                    Text(details, color = Nb.muted, fontSize = 13.sp, lineHeight = 19.5.sp)
                }
            }
        }
        NbSheetButton("Включить автопилот", icon = Ic.Bolt, onClick = onStart)
        Text("Деньги виртуальные. Поиск проверяет кошельки из рейтингов Polymarket в фоне. Состав заполняется по мере появления кандидатов, проходящих ваши правила; недостаток данных виден в их оценке.",
            color = Nb.text2, fontSize = 12.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun PilotEnableSheet(
    api: Api, state: JSONObject, main: JSONObject?, close: () -> Unit, onDone: () -> Unit, signedOut: () -> Unit,
    initialCount: Int? = null, showCountOptions: Boolean = false,
) {
    val cash = main?.optDouble("cash", 0.0) ?: 0.0
    val settings = state.optJSONObject("settings") ?: state.optJSONObject("defaults") ?: JSONObject()
    val choices = listOf("3", "5", "8", "10", "12", "15", "20")
    var count by rememberSaveable { mutableStateOf((initialCount ?: settings.optInt("active_count", 3)).toString().takeIf { it in choices } ?: "3") }
    var budget by rememberSaveable { mutableStateOf(floor(cash / 2).toLong().toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current

    fun amount() = if (budget.isBlank()) 0.0 else budget.moneyAmount(minimum = 0.0)
    fun enable() {
        if (sending) return
        val value = amount() ?: return
        val players = count.toInt()
        sending = true
        error = null
        scope.launch {
            var completed = false
            try {
                enablePilotWithBudget(players, value, api::post)
                completed = true
                Toast.makeText(ctx, "Автопилот включён. Идёт поиск игроков", Toast.LENGTH_SHORT).show()
                onDone()
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                error = e.message ?: "Не удалось включить автопилот"
            } finally {
                if (!completed) sending = false
            }
        }
    }

    fun changeBudget(value: String) {
        if (sending) return
        budget = value
        error = null
    }

    NbSheet("Включить автопилот", close, canDismiss = { !sending }, footer = {
        MoneySheetAction("Включить", !sending && amount() != null, submit = ::enable)
    }) {
        Text("Автопилот работает на отдельном бюджете. Переведите на него деньги с основного счёта (свободно ${Fmt.usd(cash)}).",
            color = Nb.muted, fontSize = 14.sp, lineHeight = 21.sp)
        PilotAmountInput("Бюджет, $", budget, !sending, ::changeBudget)
        PilotAmountChips(cash, !sending, selected = null, change = ::changeBudget)
        if (amount() == null) MoneyAmountHint(budget, "Введите бюджет или оставьте поле пустым.")
        Column(Modifier.zIndex(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Игроков в составе", color = Nb.text2, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            NbSelect(choices.map { it to it }, count, { if (!sending) count = it }, enabled = !sending,
                initiallyOpen = showCountOptions, label = "Игроков в составе")
        }
        Text("Остальные параметры можно поменять в настройках. Копия ставки — ${Fmt.shares(settings.optDouble("copy_pct", 0.0))}% доли игрока.",
            color = Nb.muted, fontSize = 12.sp, lineHeight = 18.sp)
        error?.let { Text(it, color = Nb.red, fontSize = 13.sp) }
    }

}

@Composable
internal fun PilotMoneySheet(
    api: Api, account: JSONObject, main: JSONObject?, initialMode: String, close: () -> Unit, onDone: () -> Unit, signedOut: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val apFree = account.optDouble("cash", 0.0)
    val total = account.optDouble("total", 0.0)
    var mainFree by remember(main) { mutableDoubleStateOf(main?.optDouble("cash", 0.0) ?: 0.0) }
    LaunchedEffect(api.base) {
        try {
            api.obj("/api/session").optJSONObject("account")?.optDouble("cash", 0.0)?.let { mainFree = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: SignedOut) {
            signedOut()
        } catch (_: ApiError) {
            // The session snapshot is already available when the sheet opens.
        }
    }
    var mode by rememberSaveable(initialMode) { mutableStateOf(if (initialMode == "out") "out" else "in") }
    var newMoney by rememberSaveable(initialMode) { mutableStateOf(initialMode == "deposit") }
    var amountText by rememberSaveable(account.optInt("id"), initialMode) { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun send() {
        if (busy) return
        val value = amountText.moneyAmount(minimum = .01) ?: return
        val withdraw = mode == "out"
        val deposit = newMoney
        busy = true
        error = null
        scope.launch {
            var completed = false
            try {
                movePilotMoney(account.optInt("id"), value, withdraw, deposit, api::post)
                completed = true
                val result = if (withdraw) "Выведено на основной счёт: ${Fmt.usd(value)}" else "Автопилот пополнен на ${Fmt.usd(value)}"
                Toast.makeText(ctx, result, Toast.LENGTH_SHORT).show()
                onDone()
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                error = e.message ?: "Не удалось выполнить операцию"
            } finally {
                if (!completed) busy = false
            }
        }
    }

    PilotMoneyBody(PilotMoneyForm(mode, newMoney, amountText, apFree, mainFree, total, busy, error), close,
        selectMode = { mode = it; error = null },
        selectSource = { newMoney = it; error = null },
        changeAmount = { amountText = it; error = null },
        onSubmit = ::send, canDismiss = { !busy })
}

internal data class PilotMoneyForm(
    val mode: String,
    val newMoney: Boolean,
    val amountText: String,
    val apFree: Double,
    val mainFree: Double,
    val total: Double,
    val busy: Boolean = false,
    val error: String? = null,
)

@Composable
internal fun PilotMoneyBody(
    form: PilotMoneyForm,
    close: () -> Unit,
    selectMode: (String) -> Unit,
    selectSource: (Boolean) -> Unit,
    changeAmount: (String) -> Unit,
    onSubmit: () -> Unit,
    holdProgress: Float? = null,
    canDismiss: () -> Boolean = { !form.busy },
) {
    val withdraw = form.mode == "out"
    val amount = form.amountText.moneyAmount(minimum = .01)
    val available = !form.busy
    val label = when {
        withdraw -> "Удерживайте: вывести на основной счёт"
        form.newMoney -> "Пополнить автопилот"
        else -> "Перевести в автопилот"
    }
    NbSheet("Деньги автопилота", close, canDismiss = canDismiss, footer = {
        MoneySheetAction(label, available && amount != null, hold = withdraw, holdProgress = holdProgress, submit = onSubmit)
    }) {
        PilotMoneyTabs(form.mode, available, selectMode)
        if (withdraw) Text("Свободные деньги автопилота вернутся на основной счёт. Свободно ${Fmt.usd(form.apFree)}; деньги в открытых ставках остаются в ставках.",
            color = Nb.muted, fontSize = 13.sp, lineHeight = 19.5.sp)
        else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PilotMoneySource("С основного счёта", "свободно ${Fmt.usd(form.mainFree)}", !form.newMoney, available, Modifier.weight(1f)) { selectSource(false) }
            PilotMoneySource("Новые виртуальные", "добавить на счёт автопилота", form.newMoney, available, Modifier.weight(1f)) { selectSource(true) }
        }
        PilotAmountInput("Сумма, $", form.amountText, available, changeAmount)
        PilotAmountChips(if (withdraw) form.apFree else if (form.newMoney) null else form.mainFree, available,
            selected = amount, change = changeAmount)
        if (amount == null) MoneyAmountHint(form.amountText, "Введите сумму от 0,01 $.")
        else {
            val preview = buildAnnotatedString {
                val next = (form.total + if (withdraw) -amount else amount).coerceAtLeast(0.0)
                append("Капитал автопилота: ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(Fmt.usd(form.total)) }
                append(" → ")
                withStyle(SpanStyle(color = if (withdraw) Nb.text2 else Nb.green, fontWeight = FontWeight.Bold)) { append(Fmt.usd(next)) }
            }
            Text(preview, color = Nb.text2, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.peekAmount())
        }
        form.error?.let { Text(it, color = Nb.red, fontSize = 13.sp) }
    }
}

@Composable
private fun PilotMoneyTabs(mode: String, enabled: Boolean, select: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().clip(CircleShape).background(Color(0xFF100E17))
        .border(1.dp, Nb.line, CircleShape).padding(2.dp)) {
        val width = maxWidth / 2
        val offset by animateDpAsState(if (mode == "in") 0.dp else width,
            tween(if (LocalStill.current) 0 else 340, easing = siteEnter), label = "money tab")
        Box(Modifier.matchParentSize()) {
            Box(Modifier.offset(x = offset).width(width).fillMaxHeight().clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(Color(0x664F3BB2), Color(0x553F1840))))
                .border(1.dp, Color(0x60C4A5FF), CircleShape))
        }
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            listOf(Triple("in", "Пополнить", Ic.Plus), Triple("out", "Вывести", Ic.Bank)).forEach { (key, label, icon) ->
                val tint = if (key == mode) Nb.text else Nb.muted
                Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape)
                    .selectable(key == mode, enabled = enabled, role = Role.Tab) { select(key) },
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, Modifier.size(14.dp), tint)
                    Text(label, color = tint, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PilotMoneySource(label: String, detail: String, selected: Boolean, enabled: Boolean, modifier: Modifier, select: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.fillMaxHeight().clip(shape).background(if (selected) Color(0x29A78BFA) else Color(0x09FFFFFF))
        .border(if (selected) 1.5.dp else 1.dp, if (selected) Color(0x8CC4A5FF) else Nb.line, shape)
        .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = select).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = Nb.text, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 21.sp)
        Text(detail, color = Nb.muted, fontSize = 12.sp, lineHeight = 18.sp)
    }
}

@Composable
internal fun PilotAmountInput(
    label: String,
    text: String,
    enabled: Boolean,
    change: (String) -> Unit,
    autoFocus: Boolean = false,
) {
    val still = LocalStill.current
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(autoFocus, still) {
        if (autoFocus && !still) {
            withFrameNanos { }
            focus.requestFocus()
            keyboard?.show()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, color = Nb.text2, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        val shape = RoundedCornerShape(if (autoFocus) 8.dp else 14.dp)
        val ring = if (autoFocus && (focused || still)) {
            Modifier.border(2.dp, Color(0xFFC4B5FD), RoundedCornerShape(9.dp)).padding(3.dp)
        } else Modifier
        BasicTextField(text, { if (decimalInput.matches(it)) change(it) },
            Modifier.fillMaxWidth().then(ring).heightIn(min = 48.dp).clip(shape).background(Color(0xFF100E17))
                .border(1.dp, if (autoFocus && (focused || still)) Nb.brand else Nb.line, shape)
                .semantics { contentDescription = label }
                .focusRequester(focus).onFocusChanged { focused = it.isFocused },
            enabled = enabled, singleLine = true, cursorBrush = SolidColor(Nb.brand),
            textStyle = LocalTextStyle.current.copy(color = Nb.text2, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Start),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                focusManager.clearFocus()
                keyboard?.hide()
            }),
            decorationBox = { field -> Box(Modifier.fillMaxSize().padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) { field() } })
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun PilotAmountChips(free: Double?, enabled: Boolean, selected: Double?, change: (String) -> Unit) {
    val options = if (free == null) listOf(100, 500, 1000, 5000).map { "$" + Fmt.shares(it.toDouble()) to it.toDouble() }
    else listOf(25, 50, 100).map { (if (it == 100) "Всё" else "$it%") to floor(free * it) / 100 }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (label, amount) ->
            Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clip(CircleShape).background(if (amount == selected) Color(0x15FFFFFF) else Color(0x66100E17))
                .border(1.dp, Nb.line, CircleShape).clickable(enabled = enabled, role = Role.Button) {
                    change(if (amount % 1.0 == 0.0) amount.toLong().toString() else amount.toString())
                }.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                Text(label, color = Nb.text2, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

private val decimalInput = Regex("[0-9]*[.,]?[0-9]{0,2}")
