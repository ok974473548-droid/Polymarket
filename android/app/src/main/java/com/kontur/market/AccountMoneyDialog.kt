package com.kontur.market

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

internal enum class AccountMoneyAction(
    val route: String,
    val title: String,
    val explanation: String,
    val button: String,
    val success: String,
) {
    Deposit("/api/account/deposit", "Пополнить виртуальный счёт",
        "Добавьте виртуальные доллары на счёт. Реальные деньги не используются.", "Пополнить", "Счёт пополнен"),
    Withdraw("/api/account/withdraw", "Вывести с виртуального счёта",
        "Свободные средства будут списаны с виртуального счёта.", "Удерживайте: вывести", "Средства выведены"),
}

/** Short-lived input, scoped by action and account and retained when the sheet is pulled away. */
internal class AccountMoneyDrafts {
    private data class Draft(val amount: String, val time: Long)
    private val values = mutableMapOf<String, Draft>()

    fun amount(action: AccountMoneyAction, accountId: Int?, now: Long = System.currentTimeMillis()): String {
        val key = key(action, accountId)
        val draft = values[key] ?: return ""
        if (now - draft.time in 0L until 600_000L) return draft.amount
        values.remove(key)
        return ""
    }

    fun update(action: AccountMoneyAction, accountId: Int?, amount: String, now: Long = System.currentTimeMillis()) {
        val key = key(action, accountId)
        if (amount.isEmpty()) values.remove(key) else values[key] = Draft(amount, now)
    }

    private fun key(action: AccountMoneyAction, accountId: Int?) = "${action.name}:${accountId ?: "main"}"

    companion object {
        val Saver = listSaver<AccountMoneyDrafts, String>(
            save = { drafts -> drafts.values.flatMap { (key, value) -> listOf(key, value.amount, value.time.toString()) } },
            restore = { items -> AccountMoneyDrafts().apply {
                for ((key, amount, time) in items.chunked(3)) values[key] = Draft(amount, time.toLong())
            } },
        )
    }
}

internal suspend fun Api.sendAccountMoney(action: AccountMoneyAction, accountId: Int?, amount: Double) {
    require(amount in 1.0..maxMoneyAmount)
    val body = JSONObject().put("amount", amount)
    if (accountId != null) body.put("id", accountId)
    post(action.route, body)
}

@Composable
internal fun AccountMoneyDialog(
    api: Api,
    action: AccountMoneyAction,
    accountId: Int?,
    drafts: AccountMoneyDrafts,
    close: () -> Unit,
    onDone: () -> Unit,
    signedOut: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var amount by remember(action, accountId) { mutableStateOf(drafts.amount(action, accountId)) }
    var error by remember(action, accountId) { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }

    fun send() {
        val value = amount.moneyAmount(minimum = 1.0) ?: return
        if (sending) return
        sending = true
        error = null
        scope.launch {
            try {
                api.sendAccountMoney(action, accountId, value)
                drafts.update(action, accountId, "")
                Toast.makeText(context, action.success, Toast.LENGTH_SHORT).show()
                onDone()
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SignedOut) {
                signedOut()
            } catch (e: Exception) {
                error = e.message
            } finally {
                sending = false
            }
        }
    }

    AccountMoneyDialogBody(action, amount, error, sending, close, onAmount = { value ->
        amount = value
        error = null
        drafts.update(action, accountId, value)
    }, submit = ::send)
}

@Composable
internal fun AccountMoneyDialogBody(
    action: AccountMoneyAction,
    amount: String,
    error: String?,
    sending: Boolean,
    close: () -> Unit,
    onAmount: (String) -> Unit,
    holdProgress: Float? = null,
    submit: () -> Unit,
) {
    val valid = amount.moneyAmount(minimum = 1.0) != null
    NbSheet(action.title, close, canDismiss = { !sending }, footer = {
        MoneySheetAction(action.button, !sending && valid, hold = action == AccountMoneyAction.Withdraw,
            holdProgress = holdProgress, submit = submit)
    }) {
        Text(action.explanation, color = Nb.muted, fontSize = 14.sp, lineHeight = 21.sp, letterSpacing = 0.sp)
        PilotAmountInput("Сумма, $", amount, !sending, onAmount, autoFocus = true)
        PilotAmountChips(free = null, enabled = !sending, selected = null, change = onAmount)
        if (!valid) MoneyAmountHint(amount, "Введите сумму от 1 $.")
        error?.let { Text(it, color = Nb.red, fontSize = 13.sp, lineHeight = 18.sp) }
    }
}

@Composable
internal fun MoneySheetAction(
    label: String,
    enabled: Boolean,
    hold: Boolean = false,
    holdProgress: Float? = null,
    submit: () -> Unit,
) {
    SheetActionFooter {
        val button = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        when {
            hold && holdProgress != null -> SheetButtonSurface(label, button, enabled, primary = true, danger = false, progress = holdProgress)
            hold -> HoldButton(label, button.semantics(mergeDescendants = true) {}, enabled, onConfirm = submit)
            else -> NbSheetButton(label, button, enabled = enabled, onClick = submit)
        }
    }
}

// The server accepts positive amounts up to one billion virtual dollars.
private const val maxMoneyAmount = 1_000_000_000.0

private fun String.moneyDecimal() = replace(',', '.').toDoubleOrNull()

internal fun String.moneyAmount(minimum: Double): Double? = moneyDecimal()?.takeIf { it in minimum..maxMoneyAmount }

@Composable
internal fun MoneyAmountHint(amount: String, minimumHint: String) {
    val message = if ((amount.moneyDecimal() ?: 0.0) > maxMoneyAmount) "Максимальная сумма — 1 млрд $." else minimumHint
    Text(message, color = Nb.muted, fontSize = 13.sp, lineHeight = 18.sp)
}
