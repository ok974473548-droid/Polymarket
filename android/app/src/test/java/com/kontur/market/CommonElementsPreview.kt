package com.kontur.market

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 3.15: the shared pieces of «Общие элементы» on one screen — badges, «×», a sending key, errors, stale data, letters. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CommonElementsPreview() {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NbBadge("обычная"); NbBadge("новое", BadgeTone.BRAND); NbBadge("Активна", BadgeTone.SUCCESS)
            NbBadge("Пауза", BadgeTone.WARNING); NbBadge("Заблокирован", BadgeTone.ERROR)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RemoteImage("", 44.dp, 10.dp, label = "Bitcoin above 120K?")
            RemoteImage(null, 44.dp, 10.dp, label = "Выборы в Чили")
            NbClose({})
            NbClose({}, label = "Очистить", size = 44.dp, glyph = 18.dp, soft = true)
        }
        NbKey("Купить", Modifier.fillMaxWidth(), busy = true, busyText = "Отправляем…") {}
        NbSoftKey("Сохранить", Modifier.fillMaxWidth(), busy = true) {}
        ErrorCard(networkErrorText(NetworkFailure.TIMEOUT, true)) {}
        StaleNote(System.currentTimeMillis() - 12 * 60_000, false) {}
    }
}
