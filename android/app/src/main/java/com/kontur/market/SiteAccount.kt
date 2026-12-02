package com.kontur.market

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

internal data class SiteAccountRow(val label: String, val path: String, val total: Double)

internal fun siteAccountRows(summary: JSONObject): List<SiteAccountRow> =
    summary.optJSONArray("accounts").list().map { account ->
        val main = account.optString("kind") == "main"
        val id = account.optInt("id")
        val label = when {
            main -> "Собственные ставки"
            id == summary.optInt("autopilot_account_id", -1) -> "Автопилот"
            else -> account.optString("name").takeUnless { it.isBlank() || it == "null" } ?: "Копирование"
        }
        SiteAccountRow(label, if (main) "/portfolio" else "/portfolio?acc=$id", account.optDouble("total", 0.0))
    }

@Composable
internal fun SiteAccountSheet(api: Api, username: String, admin: Boolean, close: () -> Unit,
                             open: (String) -> Unit, logout: () -> Unit, signedOut: () -> Unit) {
    val summary = rememberLoad(api, username, everySec = 60, onSignedOut = signedOut) { api.obj("/api/accounts/summary") }
    fun visit(path: String) { close(); open(path) }
    NbSheet(username, close, bodySpacing = 6.dp) {
        Text("Виртуальные счета", color = Nb.muted, fontSize = 13.sp)
        val data = summary.data
        if (data != null) {
            val rows = siteAccountRows(data)
            NbCard {
                AccountFigure("Капитал всех счетов", rows.sumOf { it.total }, null)
                for (row in rows) AccountFigure(row.label, row.total) { visit(row.path) }
            }
        } else if (summary.error == null) Placeholder(72)
        PilotButton("Портфель", icon = Ic.Wallet) { visit("/portfolio") }
        PilotButton("Копирование", icon = Ic.Swap) { visit("/copy-trading") }
        PilotButton("Автопилот", icon = Ic.Pilot) { visit("/autopilot") }
        if (admin) PilotButton("Пользователи", icon = Ic.People) { visit("/admin") }
        PilotButton("Настройки", icon = Ic.Sliders) { visit("/settings") }
        NbSheetButton("Выйти", Modifier.fillMaxWidth(), danger = true) { close(); logout() }
    }
}

@Composable
private fun AccountFigure(label: String, total: Double, open: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().then(if (open != null) Modifier.clickable(role = Role.Button, onClick = open) else Modifier)
        .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Nb.text2, fontSize = 13.sp)
        Text(Fmt.usd(total), color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}
