package com.kontur.market

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import org.json.JSONObject

internal class PortfolioSaleDraft {
    internal data class Target(val accountId: Int, val token: String, val condition: String)

    var target by mutableStateOf<Target?>(null)
        private set
    var submitting by mutableStateOf(false)
        private set

    fun open(accountId: Int, row: JSONObject) {
        val token = row.optString("token")
        val condition = row.optString("condition")
        if (!submitting && accountId > 0 && token.isNotBlank() && condition.isNotBlank()) {
            target = Target(accountId, token, condition)
        }
    }

    fun setPending(pending: Boolean) { submitting = pending }

    fun close() {
        target = null
        submitting = false
    }

    companion object {
        val Saver = listSaver<PortfolioSaleDraft, Any>(
            save = { draft ->
                draft.target?.takeUnless { draft.submitting }?.let { listOf(it.accountId, it.token, it.condition) }.orEmpty()
            },
            restore = { saved -> PortfolioSaleDraft().apply { target = Target(saved[0] as Int, saved[1] as String, saved[2] as String) } },
        )
    }
}

@Composable
internal fun PortfolioSaleDraftSheet(
    draft: PortfolioSaleDraft,
    api: Api,
    accountId: Int?,
    accountLoaded: Boolean,
    positions: List<JSONObject>?,
    onDone: () -> Unit,
    signedOut: () -> Unit,
    open: ((String) -> Unit)? = null,
) {
    val target = draft.target ?: return
    val available = if (accountLoaded && accountId == target.accountId) positions?.firstOrNull { row ->
        row.optString("token") == target.token && row.optString("condition") == target.condition &&
            (row.portfolioValue("shares") ?: 0.0) > 0.0
    } else null
    // A refresh can remove a fully sold position before the order response returns.
    var submittedRow by remember(target) { mutableStateOf<JSONObject?>(null) }
    val row = submittedRow ?: available
    LaunchedEffect(target, accountId, accountLoaded, positions, row) {
        if (row == null && accountLoaded && (accountId != target.accountId || positions != null)) draft.close()
    }
    if (row != null) key(target) {
        PortfolioSale(api, target.accountId, row, draft::close, onDone, signedOut, onSubmissionChanged = { pending ->
            draft.setPending(pending)
            submittedRow = row.takeIf { pending }
        }, open = open)
    }
}
