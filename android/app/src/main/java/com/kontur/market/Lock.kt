package com.kontur.market

import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * 2.0: the app lock is the phone's own prompt (BiometricPrompt): a fingerprint or face, and on Android 11+ the screen
 * lock code as a fallback. Nothing leaves the phone — this guards opening the app; the server session stays as it is.
 */
object Lock {
    /** The phone's own prompt (or its screen-lock code) is open: stopping for it is not leaving the app. */
    @Volatile var prompting = false

    /** 3.12: the app itself opened something outside (share, a passkey, system settings) — the next stop does not count. */
    @Volatile var skipNextStop = false
    private val authenticators: Int
        get() = if (Build.VERSION.SDK_INT >= 30) BIOMETRIC_STRONG or DEVICE_CREDENTIAL else BIOMETRIC_WEAK

    /** null — can lock; otherwise why not (no fingerprint enrolled, no sensor). */
    fun unavailable(a: FragmentActivity): String? = when (BiometricManager.from(a).canAuthenticate(authenticators)) {
        BiometricManager.BIOMETRIC_SUCCESS -> null
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "На телефоне не добавлен отпечаток или блокировка экрана"
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE, BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> "На телефоне нет датчика отпечатка"
        else -> "Телефон сейчас не может проверить отпечаток"
    }

    fun ask(a: FragmentActivity, title: String, ok: () -> Unit, fail: (String) -> Unit) {
        val prompt = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { prompting = false; ok() }
            override fun onAuthenticationError(code: Int, text: CharSequence) { prompting = false; fail(lockErrorText(code, text.toString())) }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle("Приложите палец к датчику")
            .setAllowedAuthenticators(authenticators)
            .apply { if (Build.VERSION.SDK_INT < 30) setNegativeButtonText("Отмена") }
            .build()
        prompting = true
        prompt.authenticate(info)
    }

    internal fun request(activity: FragmentActivity, title: String, ok: () -> Unit, fail: (String) -> Unit) {
        val reason = unavailable(activity)
        if (reason == null) ask(activity, title, ok, fail) else fail(reason)
    }
}

/** The lock screen keeps the application covered until the device confirms or the session ends. */
@Composable
internal fun LockedSessionScreen(
    commands: SiteSessionCommands,
    requestUnlock: (success: () -> Unit, failure: (String) -> Unit) -> Unit,
    onUnlocked: () -> Unit,
    onPassword: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val signingOut by commands.sending.collectAsState()
    var note by remember { mutableStateOf<String?>(null) }
    var requesting by remember { mutableStateOf(true) }
    var tries by remember { mutableStateOf(0) }
    LaunchedEffect(tries) {
        requestUnlock(
            { requesting = false; onUnlocked() },
            { requesting = false; note = it },
        )
    }

    fun switchToPassword() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                if (!commands.logout()) return@launch
            } catch (_: SignedOut) {
                // The session has already ended.
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                note = error.message ?: "Не удалось завершить сеанс"
                return@launch
            }
            onPassword()
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.nebula_mark), null, Modifier.size(84.dp))
            Text("Nebula", color = Nb.text, fontFamily = Display, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Приложите палец или посмотрите в камеру, чтобы открыть приложение.", color = Nb.text2, fontSize = 15.sp, textAlign = TextAlign.Center)
            note?.let { Text(it, color = Nb.muted, fontSize = 13.sp, textAlign = TextAlign.Center) }
            BrandButton("Открыть по отпечатку", Modifier.fillMaxWidth(), enabled = !requesting && !signingOut) {
                if (!requesting && !commands.sending.value) {
                    note = null
                    requesting = true
                    tries++
                }
            }
            TextButton(::switchToPassword, enabled = !signingOut) { Text("Войти паролем", color = Nb.text2) }
        }
    }
}
