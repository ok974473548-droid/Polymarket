package com.kontur.market

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 3.19: вход по отпечатку вместо ключей доступа (passkeys). После входа паролем имя и пароль шифруются ключом
 * Android Keystore, который открывается только сильной биометрией (отпечаток, лицо класса 3); на сервер ничего нового
 * не уходит — вход идёт тем же /api/auth/login. Новый отпечаток на телефоне делает ключ недействительным: тогда
 * сохранённое стирается и нужно войти паролем. Хранится для одного сервера.
 */
object FingerLogin {
    private const val KEY = "nebula_finger_login_v1"
    private const val FILE = "finger_login"
    private const val TRANSFORM = "AES/GCM/NoPadding"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Имя, для которого сохранён вход на этом сервере, или null. */
    fun savedUser(ctx: Context, base: String): String? = prefs(ctx).takeIf { it.getString("base", null) == base && it.contains("data") }
        ?.getString("user", null)

    fun declined(ctx: Context, base: String, user: String): Boolean = prefs(ctx).getString("declined", null) == "$base|$user"
    fun decline(ctx: Context, base: String, user: String) = prefs(ctx).edit().putString("declined", "$base|$user").apply()

    fun forget(ctx: Context) {
        prefs(ctx).edit().remove("base").remove("user").remove("data").remove("iv").apply()
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(KEY) }
    }

    /** null — можно; иначе почему нет (нет датчика, не добавлен отпечаток). */
    fun unavailable(ctx: Context): String? = when (BiometricManager.from(ctx).canAuthenticate(BIOMETRIC_STRONG)) {
        BiometricManager.BIOMETRIC_SUCCESS -> null
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "На телефоне не добавлен отпечаток"
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE, BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> "На телефоне нет датчика отпечатка"
        else -> "Телефон сейчас не может проверить отпечаток"
    }

    /** Предлагать ли после входа паролем: телефон умеет, для этого человека ещё не сохранено и он не отказался. */
    fun shouldOffer(ctx: Context, base: String, user: String): Boolean =
        unavailable(ctx) == null && savedUser(ctx, base) != user && !declined(ctx, base, user)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .apply { if (Build.VERSION.SDK_INT >= 30) setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG) }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    private fun prompt(a: FragmentActivity, title: String, subtitle: String, cipher: Cipher, ok: (Cipher) -> Unit, fail: (String) -> Unit) {
        val prompt = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                Lock.prompting = false
                val c = result.cryptoObject?.cipher
                if (c == null) fail("Телефон не подтвердил отпечаток") else ok(c)
            }
            override fun onAuthenticationError(code: Int, text: CharSequence) { Lock.prompting = false; fail(lockErrorText(code, text.toString())) }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title).setSubtitle(subtitle)
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setNegativeButtonText("Паролем")
            .build()
        Lock.prompting = true
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    /** Сохранить вход: один раз приложить палец. */
    fun enable(a: FragmentActivity, base: String, user: String, password: String, done: () -> Unit, fail: (String) -> Unit) {
        unavailable(a)?.let { fail(it); return }
        val cipher = try {
            Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        } catch (_: KeyPermanentlyInvalidatedException) {
            forget(a)
            Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        } catch (e: Exception) { fail("Телефон не дал сохранить вход: ${e.localizedMessage ?: "ошибка ключа"}"); return }
        prompt(a, "Вход по отпечатку", "Приложите палец, чтобы входить без пароля", cipher, { c ->
            try {
                val data = c.doFinal(JSONObject().put("u", user).put("p", password).toString().toByteArray())
                prefs(a).edit().putString("base", base).putString("user", user)
                    .putString("data", Base64.encodeToString(data, Base64.NO_WRAP))
                    .putString("iv", Base64.encodeToString(c.iv, Base64.NO_WRAP)).remove("declined").apply()
                done()
            } catch (e: Exception) { fail("Не получилось сохранить вход") }
        }, fail)
    }

    /** Достать имя и пароль по отпечатку. */
    fun unlock(a: FragmentActivity, base: String, ok: (String, String) -> Unit, fail: (String) -> Unit) {
        val p = prefs(a)
        val user = savedUser(a, base)
        val data = p.getString("data", null)
        val iv = p.getString("iv", null)
        if (user == null || data == null || iv == null) { fail("Вход по отпечатку не включён"); return }
        unavailable(a)?.let { fail(it); return }
        val cipher = try {
            Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP))) }
        } catch (_: KeyPermanentlyInvalidatedException) {
            forget(a); fail("На телефоне изменились отпечатки — войдите паролем и включите вход снова"); return
        } catch (e: Exception) { forget(a); fail("Сохранённый вход больше не работает — войдите паролем"); return }
        prompt(a, "Вход в Nebula", user, cipher, { c ->
            try {
                val json = JSONObject(String(c.doFinal(Base64.decode(data, Base64.NO_WRAP))))
                ok(json.getString("u"), json.getString("p"))
            } catch (e: Exception) { forget(a); fail("Сохранённый вход повреждён — войдите паролем") }
        }, fail)
    }
}

/** Отказ сервера, после которого сохранённый пароль бесполезен (пароль сменили, человека удалили). */
internal fun fingerLoginStale(e: Exception): Boolean = e is ApiError && e.message.orEmpty().let {
    it.contains("парол", ignoreCase = true) || it.contains("логин", ignoreCase = true) || it.contains("заблок", ignoreCase = true)
}

/**
 * Состояние входа по отпечатку для форм входа: кнопка «Войти по отпечатку», а после входа паролем — предложение
 * включить его (один раз на человека и сервер; «Не сейчас» больше не спрашивает).
 */
internal class FingerLoginState(
    private val activity: FragmentActivity?,
    private val base: String,
    private val commands: SiteSessionCommands,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val onSignedIn: () -> Unit,
    private val setError: (String?) -> Unit,
) {
    var savedUser by androidx.compose.runtime.mutableStateOf(activity?.let { FingerLogin.savedUser(it, base) })
    var offer by androidx.compose.runtime.mutableStateOf<Pair<String, String>?>(null)
    var asking by androidx.compose.runtime.mutableStateOf(false)

    fun signIn() {
        val a = activity ?: return
        if (asking || commands.sending.value) return
        setError(null)
        asking = true
        Lock.skipNextStop = true
        FingerLogin.unlock(a, base, { user, password ->
            asking = false
            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                try {
                    if (commands.login(user, password)) onSignedIn()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (fingerLoginStale(e)) {
                        FingerLogin.forget(a)
                        savedUser = null
                        setError("Пароль изменился — войдите паролем, и отпечаток можно будет включить снова")
                    } else setError(e.message)
                }
            }
        }, { why ->
            asking = false
            savedUser = FingerLogin.savedUser(a, base)
            if (why != "Отменено") setError(why)
        })
    }

    /** Вошли паролем: предложить отпечаток или сразу дальше. */
    fun afterPassword(user: String, password: String) {
        val a = activity
        if (a != null && FingerLogin.shouldOffer(a, base, user.trim())) offer = user.trim() to password else onSignedIn()
    }

    fun accept() {
        val a = activity ?: return onSignedIn()
        val (user, password) = offer ?: return onSignedIn()
        Lock.skipNextStop = true
        FingerLogin.enable(a, base, user, password, { offer = null; onSignedIn() }, { why ->
            offer = null
            if (why != "Отменено") android.widget.Toast.makeText(a, why, android.widget.Toast.LENGTH_LONG).show()
            onSignedIn()
        })
    }

    fun later() {
        val a = activity
        val (user, _) = offer ?: return onSignedIn()
        if (a != null) FingerLogin.decline(a, base, user)
        offer = null
        onSignedIn()
    }
}

@androidx.compose.runtime.Composable
internal fun rememberFingerLogin(api: Api, commands: SiteSessionCommands, onSignedIn: () -> Unit, setError: (String?) -> Unit): FingerLoginState {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val activity = ctx as? FragmentActivity
    return androidx.compose.runtime.remember(api.base, commands) { FingerLoginState(activity, api.base, commands, scope, onSignedIn, setError) }
}

/** «Входить по отпечатку?» после входа паролем. */
@androidx.compose.runtime.Composable
internal fun FingerLoginOffer(state: FingerLoginState) {
    val offer = state.offer ?: return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { state.later() },
        icon = { androidx.compose.material3.Icon(Ic.Shield, null, tint = Nb.brand) },
        title = { androidx.compose.material3.Text("Входить по отпечатку?") },
        text = { androidx.compose.material3.Text("В следующий раз войдёте как ${offer.first} прикосновением пальца, без пароля. " +
            "Пароль хранится зашифрованным на этом телефоне и открывается только вашим отпечатком.") },
        confirmButton = { androidx.compose.material3.TextButton({ state.accept() }) { androidx.compose.material3.Text("Включить") } },
        dismissButton = { androidx.compose.material3.TextButton({ state.later() }) { androidx.compose.material3.Text("Не сейчас") } },
        containerColor = Nb.card,
    )
}
