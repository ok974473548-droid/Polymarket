package com.kontur.market

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal const val searchCreateKey = "saved:new"
internal const val searchClearHistoryKey = "history:clear"
internal fun searchSavedKey(id: String) = "saved:$id"
internal fun searchBenchKey(wallet: String) = "bench:$wallet"

internal data class SearchWrite(val key: String, val path: String, val body: JSONObject = JSONObject())

internal fun saveSearch(request: SearchRoute, kind: String, name: String, notify: Boolean, pinned: Boolean): SearchWrite? {
    if (name.isBlank()) return null
    return SearchWrite(searchCreateKey, "/api/search/saved", JSONObject()
        .put("name", name.take(80)).put("query", request.phrase).put("kind", kind)
        .put("params", JSONObject(request.facets)).put("notify", notify).put("pinned", pinned))
}

internal fun searchSavedNotify(id: String, notify: Boolean) =
    SearchWrite(searchSavedKey(id), "/api/search/saved/update", JSONObject().put("id", id).put("notify", notify))

internal fun searchSavedDelete(id: String) =
    SearchWrite(searchSavedKey(id), "/api/search/saved/delete", JSONObject().put("id", id))

internal fun searchClearHistory() = SearchWrite(searchClearHistoryKey, "/api/search/recent/clear")

internal fun searchForget(body: JSONObject) = SearchWrite(
    "history:${body.optString("kind")}:${body.optString("value")}", "/api/search/recent/forget", body,
)

internal fun searchBench(wallet: String) =
    SearchWrite(searchBenchKey(wallet), "/api/autopilot/action", JSONObject().put("wallet", wallet).put("action", "bench"))

internal class SearchMutations(
    private val scope: CoroutineScope,
    private val api: Api,
    private val signedOut: () -> Unit,
    private val failed: (String) -> Unit,
) {
    private val pending = mutableStateListOf<String>()
    fun busy(key: String) = key in pending

    fun send(command: SearchWrite, done: () -> Unit = {}): Boolean {
        if (busy(command.key)) return false
        pending.add(command.key)
        scope.launch {
            try {
                api.post(command.path, command.body)
                done()
            } catch (error: CancellationException) {
                throw error
            } catch (_: SignedOut) {
                signedOut()
            } catch (error: Exception) {
                failed(error.message ?: "Не удалось выполнить действие")
            } finally {
                pending.remove(command.key)
            }
        }
        return true
    }
}

@Composable
internal fun rememberSearchMutations(api: Api, signedOut: () -> Unit): SearchMutations {
    val scope = rememberCoroutineScope()
    val notice = rememberSearchNotice(error = true)
    val currentSignedOut = rememberUpdatedState(signedOut)
    return remember(scope, api, notice) {
        SearchMutations(scope, api, { currentSignedOut.value() }, notice)
    }
}

/** П5: what a search action did, or why it failed, in the strip above the bottom panel (a toast only without one). */
@Composable
internal fun rememberSearchNotice(error: Boolean = false): (String) -> Unit {
    val context = LocalContext.current
    val still = LocalStill.current
    val board = LocalUndo.current
    return remember(context, still, board, error) { { message ->
        if (board != null) board.say(message, error)
        else if (!still) Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    } }
}

internal fun JSONObject.searchFlag(key: String): Boolean =
    optBoolean(key) || optInt(key, 0) == 1

internal fun searchHomeAfterWrite(home: JSONObject, command: SearchWrite): JSONObject {
    val changed = JSONObject(home.toString())
    if (command.key == searchClearHistoryKey) return changed.put("recent", JSONArray())
    val id = command.body.optString("id")
    val rows = changed.optJSONArray("saved").list()
    val next = when (command.path) {
        "/api/search/saved/delete" -> rows.filter { it.optString("id") != id }
        "/api/search/saved/update" -> rows.onEach {
            if (it.optString("id") == id) it.put("notify", command.body.getBoolean("notify"))
        }
        else -> rows
    }
    return changed.put("saved", JSONArray(next))
}
