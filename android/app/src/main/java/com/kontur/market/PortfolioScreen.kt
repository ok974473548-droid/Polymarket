package com.kontur.market

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.launch

@Composable
internal fun PositionRow(p: JSONObject, onClick: () -> Unit) {
    val pnl = p.optDouble("pnl", 0.0)
    val cost = p.optDouble("cost", 0.0)
    NbCard(onClick = onClick) {
        Text(p.optString("title"), color = Nb.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Gap(6)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(p.optString("outcome"), if (p.optString("outcome").equals("No", true)) Nb.red else Nb.green)
            Spacer(Modifier.width(8.dp))
            Text(
                "${Fmt.shares(p.optDouble("shares", 0.0))} акций · ${Fmt.cents(p.optDouble("avg", 0.0))} → ${Fmt.cents(p.optDouble("price", 0.0))}",
                color = Nb.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Gap(8)
        Row(Modifier.fillMaxWidth()) {
            Figure("Стоит сейчас", Fmt.usd(p.optDouble("value", 0.0)), Modifier.weight(1f))
            Figure("При выигрыше", Fmt.usd(p.optDouble("to_win", 0.0)), Modifier.weight(1f))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text("Итог", color = Nb.muted, fontSize = 12.sp)
                Text(Fmt.signedUsd(pnl), color = Nb.sign(pnl), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                if (cost > 0) Text(Fmt.signedPct(pnl / cost), color = Nb.sign(pnl), fontSize = 12.sp)
            }
        }
    }
}

@Composable
internal fun OrderRow(o: JSONObject, cancel: () -> Unit, onClick: () -> Unit) {
    NbCard(onClick = onClick) {
        Text(o.optString("title"), color = Nb.text, fontSize = 14.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Gap(6)
        Row(verticalAlignment = Alignment.CenterVertically) {
            val buy = o.optString("side") == "buy"
            Pill(if (buy) "покупка" else "продажа", if (buy) Nb.green else Nb.red)
            Spacer(Modifier.width(8.dp))
            Text("${Fmt.shares(o.optDouble("shares", 0.0))} акц. «${when (o.optString("outcome")) { "Yes" -> "Да"; "No" -> "Нет"; else -> o.optString("outcome") }}» по ${Fmt.cents(o.optDouble("price", 0.0))}" +
                (if (o.optDouble("filled", 0.0) > 0) " · исполнено ${Fmt.shares(o.optDouble("filled"))}" else ""),
                color = Nb.text2, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
            androidx.compose.material3.TextButton(cancel) { Text("Отменить", color = Nb.red, fontSize = 13.sp) }
        }
    }
}
