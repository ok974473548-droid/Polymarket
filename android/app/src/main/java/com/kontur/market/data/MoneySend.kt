package com.kontur.market

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * 3.17: the request reached the server, but its answer did not reach the phone (the connection broke or timed out after
 * the request was written). Whether it went through is not known yet — [MoneySend] finds out before saying anything.
 */
internal class SendUnknown(message: String) : ApiError(message)

/** 3.17: a money action sent and not yet answered, kept on the phone in case the app is closed meanwhile. */
@Entity(tableName = "pending_money")
internal data class PendingMoney(@PrimaryKey val id: String, val owner: String, val path: String, val body: String, val sentAt: Long)

@Dao
internal interface PendingMoneyDao {
    @Upsert
    suspend fun put(row: PendingMoney)

    @Query("DELETE FROM pending_money WHERE id = :id")
    suspend fun remove(id: String)

    @Query("SELECT * FROM pending_money WHERE owner = :owner ORDER BY sentAt")
    suspend fun of(owner: String): List<PendingMoney>

    @Query("DELETE FROM pending_money")
    suspend fun clear()
}

internal interface PendingJournal {
    suspend fun put(row: PendingMoney)
    suspend fun remove(id: String)
    suspend fun of(owner: String): List<PendingMoney>
    suspend fun clear()
}

internal class MemoryPendingJournal : PendingJournal {
    val rows = java.util.concurrent.ConcurrentHashMap<String, PendingMoney>()
    override suspend fun put(row: PendingMoney) { rows[row.id] = row }
    override suspend fun remove(id: String) { rows.remove(id) }
    override suspend fun of(owner: String) = rows.values.filter { it.owner == owner }.sortedBy { it.sentAt }
    override suspend fun clear() = rows.clear()
}

/** What a check after a broken connection found. */
internal sealed class SendCheck {
    /** It went through; [answer] stands in for the answer that was lost. */
    class Went(val answer: Any) : SendCheck()
    /** It did not reach the server: nothing changed, it can be sent again. */
    object Missing : SendCheck()
    /** The check itself could not tell. */
    object Unknown : SendCheck()
}

/**
 * 3.17: money actions — orders, cancels, deposits, withdrawals, transfers, the autopilot's budget, copying — go out one at a
 * time, in the order they were made, and live longer than the screen that made them: closing the ticket while it sends does
 * not cut the request off, and the outcome is told in the strip at the bottom. The same action tapped twice while it is
 * being sent goes out once. When the connection breaks after the request was written, the app does not guess and does not
 * send it again: it reads the orders or the account's movements to find out whether it went through, and says one of three
 * plain things — it went through, it did not reach the server, or it could not be checked (look before repeating).
 */
internal object MoneySend {
    private val guarded = listOf("/api/order", "/api/order/cancel", "/api/account/deposit", "/api/account/withdraw",
        "/api/account/transfer", "/api/autopilot/enable", "/api/copy/trade")

    fun guards(path: String) = guarded.any { path == it || path.startsWith("$it/") || path.startsWith("$it?") }

    internal var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal var journal: PendingJournal? = null
    internal var clock: () -> Long = System::currentTimeMillis
    internal var online: () -> Boolean = { NetworkWatch.online }
    /** Pauses between checks; a «did not reach the server» is believed only [settleMs] after sending. */
    internal var checkPauses = listOf(1500L, 4000L, 8000L, 15_000L)
    internal var settleMs = 15_000L

    private val queue = Mutex()
    private val inflight = HashMap<String, Deferred<Any>>()

    /** Outcomes nobody waits for any more (the screen was closed): shown in the strip at the bottom. */
    val late = MutableSharedFlow<String>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    suspend fun send(owner: String, path: String, body: JSONObject, post: suspend (String, JSONObject) -> Any,
                     read: suspend (String) -> Any): Any {
        val key = owner + "|" + path + "|" + body
        val job = synchronized(inflight) {
            inflight[key] ?: scope.async { queue.withLock { run(owner, path, body, post, read) } }.also { job ->
                inflight[key] = job
                job.invokeOnCompletion { synchronized(inflight) { if (inflight[key] === job) inflight.remove(key) } }
            }
        }
        try {
            return job.await()
        } catch (e: CancellationException) {
            // the screen left; the action goes on, and its outcome is told when it is known
            if (job.isActive) scope.launch {
                val said = try { doneText(path, job.await()) } catch (x: CancellationException) { throw x }
                catch (x: SignedOut) { null } catch (x: Exception) { x.message }
                said?.let { late.tryEmit(it) }
            }
            throw e
        }
    }

    private suspend fun run(owner: String, path: String, body: JSONObject, post: suspend (String, JSONObject) -> Any,
                            read: suspend (String) -> Any): Any {
        val sentAt = clock()
        val row = PendingMoney(java.util.UUID.randomUUID().toString(), owner, path, body.toString(), sentAt)
        runCatching { journal?.put(row) }
        try {
            return post(path, body)
        } catch (e: SendUnknown) {
            return when (val found = settle(path, body, sentAt, read)) {
                is SendCheck.Went -> found.answer
                SendCheck.Missing -> throw ApiError(missingText(path))
                SendCheck.Unknown -> throw SendUnknown(unknownText(path))
            }
        } finally {
            runCatching { journal?.remove(row.id) }
        }
    }

    /** Checks a few times, waiting for the network; «missing» counts only once the server had time to finish. */
    internal suspend fun settle(path: String, body: JSONObject, sentAt: Long, read: suspend (String) -> Any): SendCheck {
        for (pause in checkPauses) {
            delay(pause)
            var waited = 0
            while (!online() && waited < 60) { delay(1000); waited++ }
            val found = try { check(path, body, sentAt, read) } catch (e: CancellationException) { throw e }
                catch (e: SignedOut) { throw e } catch (_: Exception) { SendCheck.Unknown }
            if (found is SendCheck.Went) return found
            if (found == SendCheck.Missing && clock() - sentAt >= settleMs) return found
        }
        return SendCheck.Unknown
    }

    /** One look at the server: did this action leave a trace after [sentAt] (phone clock, two minutes of slack)? */
    internal suspend fun check(path: String, body: JSONObject, sentAt: Long, read: suspend (String) -> Any): SendCheck {
        val since = sentAt / 1000.0 - 120
        suspend fun summary(): JSONObject? = read("/api/accounts/summary") as? JSONObject
        suspend fun mainId(): Int? = summary()?.optJSONArray("accounts").rows().let { all ->
            (all.firstOrNull { it.optString("kind") == "main" } ?: all.firstOrNull())?.optInt("id")
        }
        return when (path) {
            "/api/order" -> {
                val account = body.optInt("account", 0).takeIf { it > 0 } ?: mainId() ?: return SendCheck.Unknown
                val orders = listOf("open", "done").flatMap {
                    (read("/api/account/orders?id=$account&status=$it") as? JSONArray).rows()
                }
                val byAmount = body.has("amount")
                val match = orders.filter { o ->
                    o.optString("token") == body.optString("token") && o.optString("side") == body.optString("side") &&
                        o.optString("type", "market") == body.optString("type", "market") &&
                        o.optString("source", "manual") == "manual" && o.optDouble("created", 0.0) >= since &&
                        (if (byAmount) near(o.optDouble("amount"), body.optDouble("amount"))
                         else near(o.optDouble("shares"), body.optDouble("shares")))
                }.maxByOrNull { it.optDouble("created", 0.0) }
                if (match != null) SendCheck.Went(match) else SendCheck.Missing
            }
            "/api/order/cancel" -> {
                val id = body.optInt("id")
                val accounts = summary()?.optJSONArray("accounts").rows().map { it.optInt("id") }
                if (accounts.isEmpty()) return SendCheck.Unknown
                val open = accounts.any { a ->
                    (read("/api/account/orders?id=$a&status=open") as? JSONArray).rows().any { it.optInt("id") == id }
                }
                if (open) SendCheck.Missing else SendCheck.Went(JSONObject().put("id", id).put("checked", true))
            }
            "/api/account/deposit", "/api/account/withdraw", "/api/account/transfer" -> {
                val account = body.optInt("id", 0).takeIf { it > 0 } ?: mainId() ?: return SendCheck.Unknown
                val kinds = when (path) {
                    "/api/account/deposit" -> setOf("deposit")
                    "/api/account/withdraw" -> setOf("withdraw", "transfer_out")
                    else -> setOf("transfer_in")
                }
                val moved = (read("/api/account/activity?id=$account") as? JSONArray).rows().any {
                    it.optString("kind") in kinds && near(abs(it.optDouble("amount")), body.optDouble("amount")) &&
                        it.optDouble("at", 0.0) >= since
                }
                if (moved) SendCheck.Went(JSONObject().put("checked", true)) else SendCheck.Missing
            }
            // the autopilot's switch and copying leave no trace that tells one tap from another
            else -> SendCheck.Unknown
        }
    }

    /** After the app was closed with an action on the way: find out what happened to it and say so once. */
    suspend fun recover(owner: String, read: suspend (String) -> Any): List<String> {
        val rows = runCatching { journal?.of(owner) }.getOrNull().orEmpty()
        val said = mutableListOf<String>()
        for (row in rows) {
            val body = runCatching { JSONObject(row.body) }.getOrNull()
            val found = if (body == null) SendCheck.Unknown else try { check(row.path, body, row.sentAt, read) }
                catch (e: CancellationException) { throw e } catch (e: SignedOut) { throw e } catch (_: Exception) { null }
            // the server could not be asked now: keep it for the next start, for a day
            if (found == null && clock() - row.sentAt < 86_400_000L) continue
            said += recoveredText(row.path, found ?: SendCheck.Unknown)
            runCatching { journal?.remove(row.id) }
        }
        return said
    }

    suspend fun forget() { runCatching { journal?.clear() } }

    private fun near(a: Double, b: Double) = a.isFinite() && b.isFinite() && abs(a - b) <= 1e-6 + abs(b) * 1e-6

    private fun what(path: String) = when (path) {
        "/api/order" -> "Заявка"
        "/api/order/cancel" -> "Отмена заявки"
        "/api/account/deposit" -> "Пополнение"
        "/api/account/withdraw" -> "Вывод"
        "/api/account/transfer" -> "Перевод"
        else -> "Действие"
    }

    private enum class Gender { F, N, M }

    private fun gender(path: String) = when (path) {
        "/api/order", "/api/order/cancel" -> Gender.F
        "/api/account/withdraw", "/api/account/transfer" -> Gender.M
        else -> Gender.N
    }

    /** «прошла / прошло / прошёл» from «прош», «дош». */
    private fun went(stem: String, path: String) = stem + when (gender(path)) { Gender.F -> "ла"; Gender.N -> "ло"; Gender.M -> "ёл" }
    private fun done(path: String) = "выполнен" + when (gender(path)) { Gender.F -> "а"; Gender.N -> "о"; Gender.M -> "" }
    private fun sent(path: String) = "отправленн" + when (gender(path)) { Gender.F -> "ая"; Gender.N -> "ое"; Gender.M -> "ый" }

    internal fun missingText(path: String) = what(path) + " не " + went("дош", path) + " до сервера — связь оборвалась. " +
        (if (path.startsWith("/api/account")) "Деньги на месте, можно повторить" else "Можно отправить ещё раз")

    internal fun unknownText(path: String) = "Связь оборвалась, и проверить, " + went("прош", path) + " ли " +
        what(path).lowercase() + ", не удалось. " + when {
            path.startsWith("/api/order") -> "Посмотрите «Заявки» в портфеле, прежде чем повторять"
            path.startsWith("/api/account") -> "Посмотрите движение денег в портфеле, прежде чем повторять"
            else -> "Обновите страницу, прежде чем повторять"
        }

    internal fun doneText(path: String, answer: Any?): String = when (path) {
        "/api/order" -> (answer as? JSONObject).let { order ->
            when (order?.optString("status")) {
                "filled" -> "Заявка исполнена"
                "open" -> "Заявка выставлена и ждёт цены"
                "rejected", "cancelled" -> "Заявка не исполнена" +
                    (order.optString("reason").takeIf { it.isNotBlank() && it != "null" }?.let { ": $it" } ?: "")
                else -> "Заявка отправлена"
            }
        }
        "/api/order/cancel" -> "Заявка отменена"
        else -> what(path) + " " + done(path)
    }

    internal fun recoveredText(path: String, found: SendCheck) = when (found) {
        is SendCheck.Went -> what(path) + ", " + sent(path) + " перед закрытием приложения, " + went("прош", path)
        SendCheck.Missing -> what(path) + ", " + sent(path) + " перед закрытием приложения, не " + went("дош", path) + " до сервера"
        SendCheck.Unknown -> "Не удалось проверить: " + what(path).lowercase() + ", " + sent(path) +
            " перед закрытием приложения. Посмотрите портфель"
    }

    private fun JSONArray?.rows(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
