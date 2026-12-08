package com.kontur.market

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.json.JSONObject

/**
 * 3.16: the money of the accounts as described types, checked when they arrive. A field the server did not send no longer
 * turns silently into «$0»: the whole answer is refused, and the screen keeps the last good one with «Не обновилось».
 */
@Serializable
internal data class MoneyAccount(
    val id: Int,
    val kind: String,
    val name: String = "",
    val paused: Boolean = false,
    val cash: Double,
    val reserved: Double = 0.0,
    val positions: Double,
    val invested: Double = 0.0,
    val unrealized: Double = 0.0,
    val total: Double,
    @SerialName("day_change") val dayChange: Double? = null,
    @SerialName("day_change_pct") val dayChangePct: Double? = null,
    val profit: Double? = null,
) {
    val main: Boolean get() = kind == "main"
    val autopilot: Boolean get() = kind == "autopilot"
}

@Serializable
internal data class AccountsSummary(
    val accounts: List<MoneyAccount>,
    @SerialName("autopilot_account_id") val autopilotAccountId: Int? = null,
) {
    val mainAccount: MoneyAccount? get() = accounts.firstOrNull { it.main } ?: accounts.firstOrNull()
    val total: Double get() = accounts.sumOf { it.total }
    fun account(id: Int?): MoneyAccount? = accounts.firstOrNull { it.id == id }
}

/** The typed summary together with the answer as it came — older screens still read the JSON. */
internal class Accounts(val summary: AccountsSummary, val raw: JSONObject)

internal class MoneyDataError(message: String) : ApiError(message)

private val moneyJson = Json { ignoreUnknownKeys = true; isLenient = false }

/** Reads and checks /api/accounts/summary: every account has its id, kind and finite cash, positions and total. */
internal fun decodeAccounts(raw: JSONObject): Accounts {
    val summary = try {
        moneyJson.decodeFromString(AccountsSummary.serializer(), raw.toString())
    } catch (e: Exception) {
        throw MoneyDataError("Сервер прислал неполные данные о счетах")
    }
    summary.accounts.forEach { a ->
        val figures = listOfNotNull(a.cash, a.reserved, a.positions, a.invested, a.unrealized, a.total, a.dayChange, a.profit)
        if (figures.any { !it.isFinite() }) throw MoneyDataError("Сервер прислал неверные суммы счёта «${a.name.ifBlank { a.id.toString() }}»")
    }
    if (summary.accounts.map { it.id }.toSet().size != summary.accounts.size) throw MoneyDataError("Сервер прислал счёт дважды")
    return Accounts(summary, raw)
}

/** A total that does not add up (cash + reserved + positions) is worth a note, not a refusal: prices move between reads. */
internal fun MoneyAccount.addsUp(tolerance: Double = .05): Boolean = kotlin.math.abs(cash + reserved + positions - total) <= tolerance
