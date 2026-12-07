package com.kontur.market

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** 2.3: the autopilot's journal — every decision and event in time order, newest first. */
/**
 * 2.3: money of the autopilot — put in from the main account or as new virtual money, or take out. The server's own
 * rules (/api/account/transfer, /deposit, /withdraw); a withdrawal cannot take money that is in open bets.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoneySheet(api: Api, account: JSONObject, onClose: () -> Unit, onDone: () -> Unit, onSignedOut: () -> Unit, title: String = "Деньги автопилота", initialMode: String = "in") {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var mode by remember { mutableStateOf(initialMode) }
    var confirm by remember { mutableStateOf(false) }
    val main = account.optString("kind") == "main"
    var src by remember { mutableStateOf(if (main) "new" else "main") }
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val amount = text.replace(',', '.').toDoubleOrNull()
    fun send() {
        if (busy || amount == null || !amount.isFinite() || amount <= 0) return
                busy = true
                error = null
                scope.launch {
                    try {
                        val body = JSONObject().put("id", account.optInt("id")).put("amount", amount)
                        api.post(if (mode == "out") "/api/account/withdraw" else if (src == "main") "/api/account/transfer" else "/api/account/deposit", body)
                        Toast.makeText(ctx, if (mode == "out") "Выведено ${Fmt.usd(amount)}" else "Пополнено на ${Fmt.usd(amount)}", Toast.LENGTH_SHORT).show()
                        sheet.hide(); onDone(); onClose()
                    } catch (e: SignedOut) { onSignedOut() } catch (e: Exception) { error = e.message } finally { busy = false }
                }
    }
    if (confirm) androidx.compose.material3.AlertDialog({ confirm = false },
        title = { Text("Вывести " + Fmt.usd(amount ?: 0.0) + "?") },
        text = { Text("Счёт: " + account.optString("name")) },
        confirmButton = { TextButton({ confirm = false; send() }) { Text("Вывести") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Отмена") } })
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = Nb.card) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, color = Nb.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("Свободно ${Fmt.usd(account.optDouble("cash", 0.0))} · всего ${Fmt.usd(account.optDouble("total", 0.0))}", color = Nb.text2, fontSize = 13.5.sp)
            SiteOptions(listOf("in" to "Пополнить", "out" to "Вывести"), mode) { choice -> mode = choice; error = null }
            if (mode == "in" && !main) SiteOptions(listOf("main" to "С основного счёта", "new" to "Новые деньги"), src) { choice -> src = choice }
            OutlinedTextField(
                text, { s -> text = s.filter { it.isDigit() || it == ',' || it == '.' }.take(10) }, Modifier.fillMaxWidth(), label = { Text("Сумма, $") },
                singleLine = true, colors = nbFieldColors(), shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = { Text(if (mode == "out") "Вывести можно только свободные деньги, не вложенные в ставки" else "Пополнение не входит в торговый результат") },
            )
            error?.let { Text(it, color = Nb.red, fontSize = 13.5.sp) }
            if (mode == "out") HoldWithdraw(!busy && (amount ?: 0.0) > 0) { confirm = true }
            else BrandButton(if (busy) "Переводим…" else "Пополнить", Modifier.fillMaxWidth(), enabled = !busy && (amount ?: 0.0) > 0) { send() }
        }
    }
}
