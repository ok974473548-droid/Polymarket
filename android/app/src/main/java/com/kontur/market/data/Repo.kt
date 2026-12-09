package com.kontur.market

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** 3.16: what a store holds now — the data, when it was read, whether it came from the disk, the last error. */
internal data class RepoState<T>(
    val data: T? = null,
    val savedAt: Long = 0L,
    val fromDisk: Boolean = false,
    val error: String? = null,
    val busy: Boolean = false,
)

/**
 * 3.16: one store for one read of the server (all accounts, the autopilot…). Every screen that shows it reads the same
 * copy: the store answers from memory, then from the disk, then from the network; a read asked by several screens within
 * [freshMs] goes out once. A write (an order, a transfer) or a live event marks it stale and every screen gets the new one.
 */
internal class Repo<T : Any>(
    val path: String,
    private val decode: (Any) -> T,
    private val encode: (T) -> String,
    private val freshMs: Long = 4000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(RepoState<T>())
    val state: StateFlow<RepoState<T>> = _state.asStateFlow()
    /** Grows on each «this is stale now» — the screens watching the store read again at once. */
    private val _stale = MutableStateFlow(0)
    val stale: StateFlow<Int> = _stale.asStateFlow()
    private val lock = Mutex()
    private var fetchedAt = 0L
    private var staleAt = 0L
    private var warmed = false

    fun invalidate() {
        staleAt = clock()
        _stale.update { it + 1 }
    }

    /** The disk copy, once, when the store has nothing yet. */
    suspend fun warm(store: SnapshotStore?, key: String) {
        if (warmed) return
        lock.withLock {
            if (warmed) return
            warmed = true
            if (_state.value.data != null || store == null) return
            val saved = store.read(key) ?: return
            val parsed = runCatching { decode(org.json.JSONTokener(saved.body).nextValue()) }.getOrNull() ?: return
            if (_state.value.data == null) _state.value = RepoState(parsed, saved.savedAt, fromDisk = true)
        }
    }

    /**
     * Reads from the network unless a read finished after this one was asked ([force]) or within [freshMs] (otherwise).
     * [SignedOut] goes up to the caller; any other failure stays in the state with the last good data kept.
     */
    suspend fun refresh(read: suspend (String) -> Any, store: SnapshotStore?, key: String, force: Boolean = false) {
        val asked = clock()
        lock.withLock {
            // never read yet — never fresh, whatever the clock says
            val fresh = fetchedAt > 0 && if (force) fetchedAt >= asked else fetchedAt >= staleAt && asked - fetchedAt < freshMs
            if (fresh) return
            _state.update { it.copy(busy = true) }
            try {
                val value = decode(read(path))
                val now = clock()
                fetchedAt = now
                _state.value = RepoState(value, now, fromDisk = false)
                store?.write(key, encode(value), now)
                if (store != null) Repos.saved(path)
            } catch (e: CancellationException) {
                _state.update { it.copy(busy = false) }
                throw e
            } catch (e: SignedOut) {
                _state.update { it.copy(busy = false) }
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = e.message ?: "Ошибка") }
            }
        }
    }

    fun clear() {
        _state.value = RepoState()
        fetchedAt = 0L
        warmed = false
    }
}

/** The stores of one person on one server. */
internal class RepoSession(val base: String, val user: String, val store: SnapshotStore?) {
    val accounts = Repo("/api/accounts/summary", { decodeAccounts(it as? JSONObject ?: throw MoneyDataError("Сервер прислал неполные данные о счетах")) },
        { it.raw.toString() })
    // no autopilot: the server answers null — the home screen shows «Включить автопилот» instead of a loading tile
    val autopilotSummary = Repo("/api/autopilot/summary", { it as? JSONObject ?: JSONObject().put(HOME_NO_PILOT, true) }, { it.toString() })
    val autopilotState = Repo("/api/autopilot", { it as? JSONObject ?: JSONObject() }, { it.toString() })
    val marketsTop = Repo("/api/markets?order=oi&tag=&offset=0", ::marketsPage, { JSONObject().put("data", JSONArray(it)).toString() })
    private val fixed = listOf<Repo<*>>(accounts, autopilotSummary, autopilotState)
    /** 3.17: reads of one account (its positions, orders, movements, value history) — money too, one store per address. */
    private val accountReads = java.util.concurrent.ConcurrentHashMap<String, Repo<Any>>()
    private val money get() = fixed + accountReads.values
    private val all get() = money + marketsTop

    fun account(path: String): Repo<Any> = accountReads.getOrPut(path) { Repo(path, { it }, { it.toString() }) }

    fun key(repo: Repo<*>) = "$base|$user|${repo.path}"

    /** Money changed — after our own write or a live event: every money store reads again. */
    fun moneyChanged() = money.forEach { it.invalidate() }

    private var pricesAt = 0L

    /** 3.17: an event of the live channel: the autopilot's own news, prices of held outcomes (at most every 10 s). */
    fun onLive(kind: String, now: Long = System.currentTimeMillis()) {
        when (kind) {
            "autopilot" -> { autopilotSummary.invalidate(); autopilotState.invalidate() }
            "prices" -> if (now - pricesAt >= 10_000) { pricesAt = now; accounts.invalidate(); autopilotSummary.invalidate() }
        }
    }

    suspend fun forget() {
        all.forEach { it.clear() }
        store?.clear()
    }
}

private fun marketsPage(payload: Any): List<JSONObject> = browseMarketPage(payload)

internal object Repos {
    @Volatile
    var current: RepoSession? = null
        private set
    @Volatile
    private var store: SnapshotStore? = null

    /** 3.18: a copy was saved on the phone — the home-screen widget redraws from the accounts. */
    @Volatile
    internal var onSaved: (String) -> Unit = {}

    fun saved(path: String) = onSaved(path)

    fun init(context: android.content.Context) {
        val app = context.applicationContext
        onSaved = { path -> if (path == "/api/accounts/summary") Thread({ CapitalWidget.refresh(app) }, "nebula-widget").start() }
        if (store == null) store = RoomSnapshotStore(context)
        if (MoneySend.journal == null) MoneySend.journal = RoomPendingJournal(context)
    }

    internal fun useStore(test: SnapshotStore?) { store = test }

    /** The session for this person on this server; a new person or server starts with empty stores. */
    fun session(base: String, user: String): RepoSession {
        val now = current
        if (now != null && now.base == base && now.user == user) return now
        return RepoSession(base, user, store).also { current = it }
    }

    /** After a write that went through: an order, a sale, a transfer, an autopilot setting — the money is stale. */
    fun afterWrite(path: String) {
        if (moneyNeutral.any { path.startsWith(it) }) return
        current?.moneyChanged()
    }

    fun onLive(kind: String) { current?.onLive(kind) }

    private val moneyNeutral = listOf("/api/search", "/api/watch", "/api/notif", "/api/auth", "/api/rum", "/api/push", "/api/passkey",
        "/api/csp", "/api/alerts", "/api/tour")

    /** Signed out: the stores and the copies on the phone are forgotten. */
    suspend fun forget() {
        current?.forget() ?: store?.clear()
        current = null
        MoneySend.forget()
        saved("/api/accounts/summary")
    }
}

internal val LocalRepos = staticCompositionLocalOf<RepoSession?> { null }

/**
 * 3.16: a screen's view of a store as the familiar [Loaded] — the disk copy first, then the network every [everySec]
 * seconds while the screen is in front; a pull, a write or a live event reads again at once. [map] turns the store's value
 * into what the screen draws.
 */
@Composable
internal fun <T : Any, R> rememberRepo(api: Api, pick: (RepoSession) -> Repo<T>, everySec: Int = 30, onSignedOut: () -> Unit,
    enabled: Boolean = true, key: Any? = null, map: (T) -> R): Loaded<R> {
    val local = LocalRepos.current
    val session = remember(api.base, local) { local ?: RepoSession(api.base, "", null) }
    val repo = remember(session, key) { pick(session) }
    val key = remember(session, repo) { session.key(repo) }
    val mapper by rememberUpdatedState(map)
    val loaded = remember(repo, enabled) { Loaded<R>().also { if (enabled) mirror(it, repo.state.value, map) } }
    val current by repo.state.collectAsState()
    LaunchedEffect(current, enabled) { if (enabled) mirror(loaded, current, mapper) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val started = enabled && lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    val signedOut by rememberUpdatedState(onSignedOut)
    val stale by repo.stale.collectAsState()
    val back = NetworkWatch.returns
    val pull = loaded.nonce
    LaunchedEffect(repo, started) { repo.warm(session.store, key) }
    // what this screen has already answered: a pull or a «stale» that came before it opened is not a reason to read again
    val seen = remember(repo) { intArrayOf(pull, stale) }
    LaunchedEffect(repo, started, stale, back, pull) {
        if (!started) return@LaunchedEffect
        var force = pull != seen[0] || stale != seen[1]
        seen[0] = pull; seen[1] = stale
        while (true) {
            try {
                repo.refresh(api::get, session.store, key, force)
            } catch (_: SignedOut) {
                signedOut(); return@LaunchedEffect
            }
            force = false
            delay(everySec * 1000L)
        }
    }
    return loaded
}

private fun <T : Any, R> mirror(target: Loaded<R>, state: RepoState<T>, map: (T) -> R) {
    target.data = state.data?.let(map)
    target.error = state.error
    target.busy = state.busy
    target.loadedAt = state.savedAt
}
