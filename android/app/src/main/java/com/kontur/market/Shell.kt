package com.kontur.market

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 3.12 (З4): what the lock screen says when the phone's prompt ends without a fingerprint. */
internal fun lockErrorText(code: Int, text: String): String = when (code) {
    BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_CANCELED ->
        "Проверка отменена. Нажмите «Открыть по отпечатку», когда будете готовы."
    BiometricPrompt.ERROR_LOCKOUT -> "Слишком много попыток. Подождите полминуты или войдите паролем."
    BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> "Отпечаток заблокирован телефоном. Разблокируйте экран кодом или войдите паролем."
    BiometricPrompt.ERROR_TIMEOUT -> "Время вышло. Нажмите «Открыть по отпечатку» ещё раз."
    else -> text.ifBlank { "Телефон не смог проверить отпечаток" }
}

/** 3.12 (З2): the choices for how soon the lock asks again. */
internal fun lockDelayLabel(minutes: Int): String = if (minutes == 0) "Сразу" else "Через $minutes мин"

internal fun lockDelayNote(minutes: Int): String =
    if (minutes == 0) "Приложение открывается только после отпечатка и просит его снова каждый раз, когда вы из него выходите."
    else "Приложение открывается только после отпечатка и снова просит его, если было свёрнуто дольше $minutes мин."

/** Whether to lock on return: [awayMs] in the background against the chosen delay; a stop the app itself caused is skipped. */
internal fun lockDue(awayMs: Long, minutes: Int): Boolean = awayMs >= 0 && awayMs >= minutes * 60_000L

/** 3.12 (М2): the menu lists what the dock does not — markets, traders, autopilot and portfolio are already there. */
internal fun siteMenuLinks(admin: Boolean, guest: Boolean): List<Pair<String, String>> =
    listOf("Уведомления" to "/notify", "Копирование" to "/copy-trading", "Поиск" to "/search",
        "Избранное" to "/watchlist", "Теги" to "/tags",
        "Обзор" to "/analytics", "Календарь" to "/calendar", "Вилки" to "/arbitrage", "Мои кошельки" to "/wallets", "API" to "/api")
        .filterNot { guest && it.second in setOf("/notify", "/wallets") } +
        (if (admin) listOf("Пользователи" to "/admin") else emptyList()) +
        (if (guest) emptyList() else listOf("Настройки" to "/settings"))

/** 3.12 (Б1): the people list filters by name once it is long. */
internal const val ADMIN_SEARCH_FROM = 8

internal fun adminUserFilter(users: List<JSONObject>, query: String): List<JSONObject> {
    val q = query.trim().lowercase()
    return if (q.isEmpty()) users else users.filter { it.optString("username").lowercase().contains(q) }
}

/** 3.12 (О2 / Н2): what a server answered to /api/health. */
internal sealed class ServerProbe {
    data class Ok(val version: String) : ServerProbe()
    data class Fail(val reason: String) : ServerProbe()
}

internal fun serverProbeText(probe: ServerProbe): String = when (probe) {
    is ServerProbe.Ok -> "Сервер отвечает" + if (probe.version.isNotBlank()) " · версия ${probe.version}" else ""
    is ServerProbe.Fail -> "Сервер не отвечает: ${probe.reason}"
}

internal fun serverProbeOf(code: Int, body: String): ServerProbe {
    if (code !in 200..299) return ServerProbe.Fail("ответ $code")
    val json = runCatching { JSONObject(body) }.getOrNull() ?: return ServerProbe.Fail("это не сервер Nebula")
    if (!json.has("version")) return ServerProbe.Fail("это не сервер Nebula")
    return ServerProbe.Ok(json.optString("version"))
}

/** Asks a server — possibly not the saved one — whether it is a Nebula server. Sends nothing about the person. */
internal suspend fun probeServer(base: String): ServerProbe = withContext(Dispatchers.IO) {
    try {
        val c = URL(base.trimEnd('/') + "/api/health").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("Accept", "application/json")
            val code = c.responseCode
            val body = (if (code >= 400) c.errorStream else c.inputStream)?.reader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            serverProbeOf(code, body)
        } finally { c.disconnect() }
    } catch (e: java.net.UnknownHostException) {
        ServerProbe.Fail("адрес не найден")
    } catch (e: java.net.SocketTimeoutException) {
        ServerProbe.Fail("не дождались ответа")
    } catch (e: java.io.IOException) {
        ServerProbe.Fail(e.message ?: "нет связи")
    } catch (e: IllegalArgumentException) {
        ServerProbe.Fail("неверный адрес")
    }
}

/** 3.12 (О1): the eye at the end of a password field. */
@Composable
internal fun PasswordEye(shown: Boolean, toggle: () -> Unit) {
    IconButton(toggle) {
        Icon(if (shown) Ic.EyeOff else Ic.Eye, if (shown) "Скрыть пароль" else "Показать пароль",
            Modifier.size(20.dp), tint = Nb.muted)
    }
}

/** 3.12 (Б1): hand text to the phone's «Поделиться» menu; the lock does not count it as leaving the app. */
internal fun shareText(context: Context, text: String, title: String) {
    Lock.skipNextStop = true
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** 3.12 (О4): the first screen while the saved session is checked. */
@Composable
internal fun CheckingScreen(changeServer: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.nebula_mark), null, Modifier.size(72.dp))
        Gap(14)
        Text("Nebula", color = Nb.text, fontFamily = Display, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Gap(18)
        LinearProgressIndicator(Modifier.width(140.dp), color = Nb.brand, trackColor = Nb.brandSoft)
        Gap(10)
        Text("Проверяем сессию…", color = Nb.muted, fontSize = 14.sp)
        Gap(18)
        TextButton(changeServer) { Text("Сменить сервер", color = Nb.text2) }
    }
}

internal const val OFFLINE_RETRY_SEC = 15

/** 3.12 (О3): no connection — try again by itself every [OFFLINE_RETRY_SEC] seconds and as soon as the phone is back online. */
@Composable
internal fun OfflineScreen(message: String, retry: () -> Unit, changeServer: () -> Unit, watchNetwork: Boolean = true) {
    val again by rememberUpdatedState(retry)
    var left by remember { mutableIntStateOf(OFFLINE_RETRY_SEC) }
    LaunchedEffect(Unit) {
        while (left > 0) { delay(1000); left-- }
        again()
    }
    val context = LocalContext.current
    if (watchNetwork) DisposableEffect(context) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        var first = true
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // the callback reports the current network right away; only a network that appears later is news
                main.post { if (first) first = false else again() }
            }
        }
        val registered = runCatching { manager?.registerDefaultNetworkCallback(callback) }.isSuccess && manager != null
        main.post { first = false }
        onDispose { if (registered) runCatching { manager?.unregisterNetworkCallback(callback) } }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.Center) {
        ErrorCard(message, retry)
        Gap(8)
        Text("Повторим сами через $left с или сразу, как появится сеть.", Modifier.fillMaxWidth(),
            color = Nb.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        Gap()
        TextButton(changeServer, Modifier.fillMaxWidth()) { Text("Сменить сервер", color = Nb.text2) }
    }
}
