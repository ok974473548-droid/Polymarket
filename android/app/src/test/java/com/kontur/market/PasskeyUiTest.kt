package com.kontur.market

import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PasskeyUiTest {
    private var inspectFrame: () -> Unit = {}

    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 412, screenHeight = 950, density = Density.MEDIUM),
        theme = "android:Theme.Material.NoActionBar",
        snapshotHandler = discardFrames { inspectFrame() },
    )

    @Test fun guestPasskeyButtonOpensCredentialFlowAndPasswordFallback() {
        val api = FixtureApi()
        api.reply = { path, _ ->
            when (path) {
                "/api/passkey/login/options" -> JSONObject("""{"challenge":"login-fixture"}""")
                "/api/passkey/login" -> JSONObject()
                else -> error("Unexpected command $path")
            }
        }
        var usingKey by mutableStateOf(false)
        var signedIn by mutableStateOf(false)
        var attempts = 0
        interact(
            {
                when {
                    signedIn -> Text("Тестовая сессия открыта")
                    usingKey -> PasskeyLogin({ usingKey = false }, { signedIn = true }) {
                        passkeyAuthenticate(api::post) { options ->
                            assertEquals("login-fixture", options.getString("challenge"))
                            if (++attempts == 1) throw NoCredentialException("fixture")
                            JSONObject("""{"id":"demo-key","response":{"clientDataJSON":"client","authenticatorData":"auth","signature":"signature"}}""")
                        }
                    }
                    else -> PilotLoginSheet(api, {}, { signedIn = true }, { usingKey = true })
                }
            },
            { it.click("Войти по отпечатку или лицу") },
            { it.has("На устройстве нет ключа для этого сервера.") && it.click("Войти паролем") },
            { it.has("Вход в Nebula") && it.click("Войти по отпечатку или лицу") },
            { it.has("Тестовая сессия открыта") },
        )
        assertEquals(listOf("/api/passkey/login/options", "/api/passkey/login/options", "/api/passkey/login"), api.paths)
        assertEquals("demo-key", api.writes.last().second.getString("id"))
    }

    @Test fun lockedScreenRequestsLocalAuthorizationAndAllowsOneManualRetry() {
        val api = FixtureApi()
        val commands = SiteSessionCommands(api)
        val requests = mutableListOf<Pair<() -> Unit, (String) -> Unit>>()
        var unlocked by mutableStateOf(false)
        interact(
            {
                if (unlocked) Text("Приложение открыто")
                else LockedSessionScreen(commands, { ok, fail -> requests += ok to fail },
                    onUnlocked = { unlocked = true }, onPassword = { error("Unexpected password route") })
            },
            {
                if (requests.size != 1 || !it.disabled("Открыть по отпечатку")) false
                else { requests.single().second("Отменено"); true }
            },
            { it.has("Отменено") && it.click("Открыть по отпечатку", twice = true) },
            {
                if (requests.size != 2 || !it.disabled("Открыть по отпечатку")) false
                else { requests.last().first(); true }
            },
            { it.has("Приложение открыто") },
        )
        assertEquals(2, requests.size)
        assertTrue(api.paths.isEmpty())
    }

    @Test fun lockedPasswordButtonFinishesTheSessionBeforePasswordLogin() {
        val api = FixtureApi()
        val commands = SiteSessionCommands(api)
        val releaseLogout = CompletableDeferred<Unit>()
        var logoutAttempts = 0
        api.reply = { path, _ ->
            when (path) {
                "/api/auth/logout" -> {
                    if (++logoutAttempts == 1) {
                        releaseLogout.await()
                        throw ApiError("Сервер недоступен")
                    }
                    JSONObject()
                }
                "/api/auth/login" -> JSONObject()
                else -> error("Unexpected command $path")
            }
        }
        val guest = AppState().apply { stage = Stage.LOGIN }
        var signedOut by mutableStateOf(false)
        var signedIn by mutableStateOf(false)
        interact(
            {
                when {
                    signedIn -> Text("Тестовая сессия открыта")
                    signedOut -> GuestRoutes(api, guest, signedIn = { signedIn = true }, passkey = {})
                    else -> LockedSessionScreen(
                        commands, { _, fail -> fail("Отменено") },
                        onUnlocked = { error("Unexpected unlock") }, onPassword = { signedOut = true },
                    )
                }
            },
            { it.click("Войти паролем", twice = true) },
            {
                if (!it.disabled("Войти паролем")) false
                else {
                    assertEquals(listOf("/api/auth/logout"), api.paths)
                    assertFalse(signedOut)
                    releaseLogout.complete(Unit)
                    true
                }
            },
            { it.has("Сервер недоступен") && it.click("Войти паролем") },
            { !it.has("Открыть по отпечатку") && it.click("Войти") },
            { it.write("Логин", "fixture-user") && it.write("Пароль", "fixture-password") },
            { it.click("Войти", bottom = true) },
            { it.has("Тестовая сессия открыта") },
        )
        assertEquals(listOf("/api/auth/logout", "/api/auth/logout", "/api/auth/login"), api.paths)
        assertTrue(api.writes.take(2).all { it.second.length() == 0 })
        assertEquals(setOf("username", "password"), api.writes.last().second.keys().asSequence().toSet())
    }

    @Test fun settingsRegistersAndRemovesItsOwnKeyWithoutTheLegacySheet() {
        val api = FixtureApi()
        api.reply = { path, _ ->
            when (path) {
                "/api/passkey/register/options" -> JSONObject("""{"challenge":"register-fixture"}""")
                "/api/passkey/register" -> JSONObject("""{"keys":[{"id":"demo-key","name":"Android фикстура","created":10}]}""")
                "/api/passkey/delete" -> JSONObject("""{"keys":[]}""")
                else -> error("Unexpected command $path")
            }
        }
        val lockStates = mutableListOf<Boolean>()
        val device = SettingsPasskeyDevice(false, { lockStates += it }, { true },
            { _, _ -> error("Unexpected lock request") }, register = {
                passkeyRegister(api::post) {
                    assertEquals("register-fixture", it.getString("challenge"))
                    JSONObject("""{"response":{"clientDataJSON":"client","attestationObject":"attestation"}}""")
                }
            })
        interact(
            { Column(Modifier.fillMaxSize()) { SettingsPasskeys(api, device) { error("Unexpected sign out") } } },
            {
                if (it.has("Включить вход по отпечатку")) {
                    assertFalse(it.has("Ключи доступа"))
                    assertFalse(it.has("Добавить ключ этого устройства"))
                }
                it.click("Включить вход по отпечатку")
            },
            { it.has("Добавить ещё одно устройство") && it.click("Удалить ключ Android фикстура") },
            { it.has("Включить вход по отпечатку") && !it.has("Android фикстура") },
        )
        assertEquals(listOf("/api/passkeys"), api.reads)
        assertEquals(listOf("/api/passkey/register/options", "/api/passkey/register", "/api/passkey/delete"), api.paths)
        assertEquals("demo-key", api.writes.last().second.getString("id"))
        // 3.12 (З1): the lock no longer depends on a server key, so removing the last key leaves it on
        assertEquals(listOf(true), lockStates)
    }

    private inner class FixtureApi : Api(paparazzi.context) {
        val reads = mutableListOf<String>()
        val writes = mutableListOf<Pair<String, JSONObject>>()
        val paths get() = writes.map { it.first }
        var reply: suspend (String, JSONObject) -> JSONObject = { path, _ -> error("Unexpected command $path") }

        override suspend fun get(path: String): Any {
            reads += path
            return when (path.substringBefore('?')) {
                "/api/passkeys", "/api/hot" -> JSONArray()
                "/api/home", "/api/markets" -> JSONObject()
                else -> error("Unexpected fixture read $path")
            }
        }

        override suspend fun post(path: String, body: JSONObject): Any {
            writes += path to JSONObject(body.toString())
            return reply(path, body)
        }
    }

    private fun interact(content: @Composable () -> Unit, vararg steps: (FormTree) -> Boolean) {
        val clock = BroadcastFrameClock()
        val runtime = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(runtime.coroutineContext)
        runtime.launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        val owner = object : OnBackPressedDispatcherOwner {
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        }
        var root: ViewRootForTest? = null
        val view = ComposeView(paparazzi.context).apply {
            setParentCompositionContext(recomposer)
            setContent {
                val child: View = LocalView.current
                SideEffect { root = child as ViewRootForTest }
                CompositionLocalProvider(LocalStill provides true, LocalOnBackPressedDispatcherOwner provides owner,
                    LocalLifecycleOwner provides owner) { NebulaTheme(content = content) }
            }
        }
        var frame = 0L
        var step = 0
        var labels = emptyList<String>()
        inspectFrame = {
            Snapshot.sendApplyNotifications()
            clock.sendFrame(++frame * 50_000_000L)
            root?.let {
                val tree = FormTree(it.semanticsOwner.rootSemanticsNode)
                labels = tree.labels
                if (step < steps.size && steps[step](tree)) step++
            }
        }
        try {
            paparazzi.gif(view, start = 0L, end = 1800L, fps = 20)
            assertEquals("Stopped before action ${step + 1}. Visible labels: $labels", steps.size, step)
        } finally {
            inspectFrame = {}
            view.disposeComposition()
            recomposer.cancel()
            runtime.cancel()
        }
    }

    private class FormTree(root: SemanticsNode) {
        private val nodes = root.flatten().toList()
        private val SemanticsNode.words get() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        val labels get() = nodes.flatMap { it.words }

        fun has(text: String) = nodes.any { text in it.words }
        fun disabled(text: String) = nodes.any { text in it.words && it.config.contains(SemanticsProperties.Disabled) }

        fun click(text: String, twice: Boolean = false, bottom: Boolean = false): Boolean {
            val candidates = nodes.filter { text in it.words && !it.config.contains(SemanticsProperties.Disabled) &&
                it.config.contains(SemanticsActions.OnClick) }
            val node = if (bottom) candidates.maxByOrNull { it.boundsInRoot.top } else candidates.firstOrNull()
            val action = node?.config?.getOrNull(SemanticsActions.OnClick)?.action ?: return false
            val used = action()
            if (twice) action()
            return used
        }

        fun write(label: String, text: String): Boolean = nodes.firstNotNullOfOrNull {
            if (label in it.words) it.config.getOrNull(SemanticsActions.SetText)?.action else null
        }?.invoke(AnnotatedString(text)) == true

        private fun SemanticsNode.flatten(): Sequence<SemanticsNode> = sequence {
            yield(this@flatten)
            children.forEach { yieldAll(it.flatten()) }
        }
    }
}
