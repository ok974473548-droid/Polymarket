package com.kontur.market

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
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
    require(amount.isFinite() && amount >= 1.0)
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
        val value = amount.pilotDecimal()?.takeIf { it >= 1.0 } ?: return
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
) = NbSheet(action.title, close, canDismiss = { !sending }) {
    val available = !sending
    val withdraw = action == AccountMoneyAction.Withdraw
    Text(action.explanation, color = Nb.muted, fontSize = 14.sp, lineHeight = 21.sp, letterSpacing = 0.sp)
    PilotAmountInput("Сумма, $", amount, available, onAmount, submit, autoFocus = true)
    PilotAmountChips(free = null, enabled = available, selected = null, change = onAmount)
    error?.let { Text(it, color = Nb.red, fontSize = 13.sp, lineHeight = 18.sp) }

    if (withdraw && holdProgress != null) {
        SheetButtonSurface(action.button, Modifier.fillMaxWidth(), available, primary = true, danger = false, progress = holdProgress)
    } else if (withdraw) {
        HoldButton(action.button, Modifier.fillMaxWidth(), available, onConfirm = submit)
    } else {
        NbSheetButton(action.button, Modifier.fillMaxWidth(), enabled = available, onClick = submit)
    }
}
