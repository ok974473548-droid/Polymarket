package com.kontur.market

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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
internal fun SiteAccountMenu(api: Api, username: String, admin: Boolean, close: () -> Unit,
                             open: (String) -> Unit, logout: () -> Unit, signedOut: () -> Unit) {
    val summary = rememberLoad(api, username, everySec = 60, onSignedOut = signedOut) { api.obj("/api/accounts/summary") }
    fun visit(path: String) { close(); open(path) }
    SiteHeaderMenu(username, wide = false, close = close) {
        Text("Виртуальные счета", color = Nb.muted, fontSize = 13.sp)
        val data = summary.data
        if (data != null) {
            val rows = siteAccountRows(data)
            NbCard {
                AccountFigure("Капитал всех счетов", rows.sumOf { it.total }, null)
                for (row in rows) AccountFigure(row.label, row.total) { visit(row.path) }
            }
        } else if (summary.error == null) Placeholder(72)
        AccountLink("Портфель", Ic.Wallet) { visit("/portfolio") }
        AccountLink("Копирование", Ic.Swap) { visit("/copy-trading") }
        AccountLink("Автопилот", Ic.Pilot) { visit("/autopilot") }
        if (admin) AccountLink("Пользователи", Ic.People) { visit("/admin") }
        AccountLink("Настройки", Ic.Sliders) { visit("/settings") }
        // 3.12 (М1): leaving takes a hold, like «На скамейку»
        HoldButton("Удерживайте, чтобы выйти", Modifier.fillMaxWidth().padding(top = 4.dp), danger = true) { close(); logout() }
    }
}

@Composable
private fun AccountLink(text: String, icon: ImageVector, danger: Boolean = false, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 38.dp).clickable(role = Role.Button, onClick = action)
        .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val tint = if (danger) Nb.red else Nb.text2
        Icon(icon, null, Modifier.size(15.dp), tint = tint)
        Text(text, color = tint, fontSize = 14.sp)
    }
}

@Composable
private fun AccountFigure(label: String, total: Double, open: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().then(if (open != null) Modifier.clickable(role = Role.Button, onClick = open) else Modifier)
        .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Nb.text2, fontSize = 13.sp)
        Text(Fmt.usd(total), Modifier.peekAmount(), color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}
