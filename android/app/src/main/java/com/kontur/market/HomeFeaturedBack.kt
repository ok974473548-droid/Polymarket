package com.kontur.market

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Ж1: the back of «Рынок дня» — why it is in the selection, money in it, when it ends and who holds the most. */
@Composable
internal fun HomeFeaturedBack(api: Api?, event: JSONObject, top: Candidate?, index: Int, count: Int, turn: () -> Unit, open: (String) -> Unit) {
    val condition = top?.contract?.optString("condition").orEmpty()
    val holders = if (api != null && condition.isNotEmpty()) rememberLoad(condition, everySec = Int.MAX_VALUE, onSignedOut = {}) {
        api.obj("/api/holders?condition=" + Uri.encode(condition)).optJSONArray("data").list()
    } else null
    NbCard(contentPadding = PaddingValues(14.dp), onClick = turn) {
        Text("Почему этот рынок", color = Nb.brandText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Gap(4)
        Text(homeFeatureReason(event, index, count), color = Nb.text, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
        Gap(12)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HomeBackFact("За сутки", event.optDouble("volume24h").takeIf(Double::isFinite)?.let(::eventDollars) ?: "—", Modifier.weight(1f))
            HomeBackFact("Ликвидность", event.optDouble("liquidity").takeIf(Double::isFinite)?.let(::eventDollars) ?: "—", Modifier.weight(1f))
            HomeBackFact("Срок", homeFeatureEnd(event.optString("end")) ?: "—", Modifier.weight(1f))
        }
        Gap(12)
        Text("Крупнейшие держатели" + (top?.label?.let { " · $it" } ?: ""), color = Nb.muted, fontSize = 12.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Gap(4)
        val rows = homeTopHolders(holders?.data, top?.index ?: 0)
        when {
            holders == null -> Text("Нет данных о держателях.", color = Nb.muted, fontSize = 13.sp)
            holders.data == null && holders.error != null -> Text(holders.error ?: "", color = Nb.muted, fontSize = 13.sp)
            holders.data == null -> Text("Загружаем…", color = Nb.muted, fontSize = 13.sp)
            rows.isEmpty() -> Text("Держателей пока нет.", color = Nb.muted, fontSize = 13.sp)
            else -> rows.forEachIndexed { i, r ->
                val wallet = r.optString("wallet")
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { open("/traders/" + marketEncode(wallet)) }
                    .padding(vertical = 7.dp, horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${i + 1}", color = Nb.muted, fontSize = 12.sp, modifier = Modifier.width(14.dp))
                    Text(Fmt.nameOf(r.optString("name"), wallet), Modifier.weight(1f), color = Nb.text, fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(r.optDouble("value").takeIf(Double::isFinite)?.let(::eventDollars) ?: Fmt.shares(r.optDouble("shares", 0.0)) + " акц.",
                        Modifier.peekAmount(), color = Nb.text2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Gap(8)
        Text("Нажмите, чтобы вернуть", color = Nb.muted, fontSize = 11.5.sp)
    }
}

@Composable
private fun HomeBackFact(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(Nb.brandSoft.copy(alpha = .5f)).padding(horizontal = 10.dp, vertical = 7.dp)) {
        Text(label, color = Nb.muted, fontSize = 11.5.sp, maxLines = 1)
        Text(value, Modifier.peekAmount(), color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

/** The selection is the five events with the most money held in open positions (open interest). */
internal fun homeFeatureReason(event: JSONObject, index: Int, count: Int): String {
    val oi = event.optDouble("oi").takeIf { it.isFinite() && it > 0 }
    val place = if (count > 1) "${index + 1}-е место из $count" else "первое место"
    return "Среди событий с наибольшими деньгами в открытых позициях — $place" +
        (oi?.let { ": " + eventDollars(it) + " держат участники." } ?: ".")
}

internal fun homeFeatureEnd(value: String): String? = runCatching {
    DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru-RU")).withZone(ZoneId.systemDefault()).format(Instant.parse(value))
}.getOrNull()?.takeIf { value.isNotBlank() }

/** The three largest holders of the shown outcome side, from /api/holders groups. */
internal fun homeTopHolders(groups: List<JSONObject>?, side: Int): List<JSONObject> {
    val all = groups.orEmpty()
    val group = all.firstOrNull { g -> g.optJSONArray("rows").list().any { it.optInt("outcome_index", -1) == side } } ?: all.getOrNull(side)
    return group?.optJSONArray("rows").list()
        .sortedByDescending { it.optDouble("value").takeIf(Double::isFinite) ?: it.optDouble("shares", 0.0) }.take(3)
}
