package com.kontur.market

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*

@Composable
internal fun ServiceStatus(api: Api, signedOut: () -> Unit) {
    val health = rememberLoad("health", everySec = 60, onSignedOut = signedOut) { api.obj("/api/admin/health") }
    val rum = rememberLoad("rum", everySec = 120, onSignedOut = signedOut) { api.obj("/api/admin/rum") }
    SectionTitle("Состояние сервиса")
    NbCard {
        val h = health.data
        if (h == null) { if (health.error == null) Placeholder(90) else ErrorCard(health.error!!, health::refresh) }
        else {
            Figure("Версия", h.optString("version")); Figure("Поток сделок", if (h.optJSONObject("stream")?.optBoolean("connected") == true) "Подключён" else "Нет связи")
            h.optJSONArray("jobs").list().forEach { row -> Figure(row.optString("job"), if (row.isNull("failing")) "Запусков: " + row.optInt("runs") else row.optString("failing")) }
        }
    }
    SectionTitle("Скорость у людей")
    NbCard {
        val r = rum.data
        if (r == null) { if (rum.error == null) Placeholder(90) else ErrorCard(rum.error!!, rum::refresh) }
        else if (r.optJSONArray("overall").list().isEmpty()) Text("Замеров пока нет.")
        else for ((key, title) in listOf("overall" to "Все страницы", "before" to "Неделей раньше", "pages" to "По страницам")) {
            SectionTitle(title)
            r.optJSONArray(key).list().forEach { m ->
                val metric = mapOf("inp" to "Ответ на нажатие", "lcp" to "Первая страница", "nav" to "Переход", "cls" to "Сдвиг вёрстки", "loaf" to "Долгие кадры")[m.optString("metric")] ?: m.optString("metric")
                val device = if (m.optString("device") == "mobile") "телефон" else "компьютер"
                Figure(listOf(m.optString("page"), metric, device).filter(String::isNotBlank).joinToString(" · "), if (m.optBoolean("over")) "дольше 12 с" else m.optString("p75") + if (m.optString("metric") == "cls") "" else " мс")
            }
        }
    }
}
