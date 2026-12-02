package com.kontur.market

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

internal fun eventAlertPayload(title: String, up: Boolean, cents: Int) =
    JSONObject()
        .put("name", ((if (up) "Дороже" else "Дешевле") + " $cents¢ · " + title).take(80))
        .put("query", title + " цена " + (if (up) "от" else "до") + " $cents¢")
        .put("kind", "events")
        .put("notify", true)

@Composable
internal fun PriceAlertSheet(api: Api, t: TicketFor, close: () -> Unit, signedOut: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    EventAlertBody(t, close, sending, error) { up, cents ->
        if (!sending) {
            sending = true
            scope.launch {
                try {
                    api.post(
                        "/api/search/saved",
                        eventAlertPayload(t.event.optString("title"), up, cents),
                    )
                    Toast.makeText(ctx, "Оповещение создано", Toast.LENGTH_SHORT).show()
                    close()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SignedOut) {
                    signedOut()
                } catch (e: Exception) {
                    error = e.message
                } finally {
                    sending = false
                }
            }
        }
    }
}

@Composable
internal fun EventAlertBody(
    t: TicketFor,
    close: () -> Unit,
    sending: Boolean = false,
    error: String? = null,
    submit: (Boolean, Int) -> Unit,
) {
    val out = t.contract.optJSONArray("outcomes")?.optJSONObject(t.outcome)
    val now = ((out?.portfolioValue("price") ?: .5) * 100).roundToInt()
    var up by rememberSaveable { mutableStateOf(true) }
    var cents by rememberSaveable { mutableStateOf((now + 10).coerceIn(1, 99).toString()) }
    NbSheet("Оповестить о цене", close, canDismiss = { !sending }) {
        Text(
            "Сообщи, когда «" +
                eventOutcome(out?.optString("name").orEmpty()) +
                "» в «" +
                t.contract.optString("label").ifBlank { t.event.optString("title") } +
                "» станет",
            color = Nb.text,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NbSelect(
                listOf("up" to "дороже", "down" to "дешевле"),
                if (up) "up" else "down",
                { up = it == "up" },
                Modifier.weight(1f),
                enabled = !sending,
                label = "Выше или ниже",
            )
            RuleInput(
                cents,
                { if (it.length <= 2 && it.all(Char::isDigit)) cents = it },
                !sending,
                Modifier.weight(.7f),
                "Цена в центах",
                keyboard = KeyboardType.Number,
                suffix = "¢",
            )
        }
        Text(
            "Сейчас $now¢. Уведомление придёт в колокольчик, когда рынок подойдёт под условие.",
            color = Nb.muted,
            fontSize = 13.sp,
        )
        error?.let { Text(it, color = Nb.red) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NbSheetButton(
                "Отмена",
                Modifier.weight(1f),
                enabled = !sending,
                primary = false,
                onClick = close,
            )
            NbSheetButton(
                "Создать",
                Modifier.weight(1f),
                enabled = !sending && cents.toIntOrNull() in 1..99,
            ) {
                cents.toIntOrNull()?.let { submit(up, it) }
            }
        }
    }
}
