package com.kontur.market

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/** 3.18: what the widget says — kept apart from the drawing so a test can read it. */
internal data class WidgetFace(val total: String, val change: String, val note: String)

/**
 * The widget's face from the last copy of the accounts kept on the phone ([body] — /api/accounts/summary as it came,
 * [savedAt] — when). With the app's lock on, the money is not shown on the home screen.
 */
internal fun widgetFace(body: String?, savedAt: Long, locked: Boolean, signedIn: Boolean, now: Long): WidgetFace {
    if (!signedIn) return WidgetFace("—", "", "Войдите в приложении")
    if (locked) return WidgetFace("••••", "", "Скрыто: в приложении включён замок")
    val accounts = body?.let { runCatching { decodeAccounts(JSONObject(it)) }.getOrNull() }
        ?: return WidgetFace("—", "", "Откройте приложение, чтобы загрузить счета")
    val summary = accounts.summary
    val day = summary.accounts.mapNotNull { it.dayChange }
    val change = if (day.isEmpty()) "" else Fmt.signedUsd(day.sum()) + " за день"
    val pilot = summary.account(summary.autopilotAccountId)
    val parts = listOfNotNull(
        pilot?.let { if (it.paused) "Автопилот на паузе" else "Автопилот: " + Fmt.usd(it.total) },
        "данные " + Fmt.ago(savedAt / 1000, now / 1000),
    )
    return WidgetFace(Fmt.usd(summary.total), change, parts.joinToString(" · "))
}

class CapitalWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val done = goAsync()
        Thread({ try { draw(context, manager, ids) } finally { done.finish() } }, "nebula-widget").start()
    }

    companion object {
        /** Redraws every placed widget; called after the accounts are saved and by the quarter-hour check. Not on the main thread. */
        fun refresh(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(app, CapitalWidget::class.java)) }.getOrNull() ?: return
            if (ids.isNotEmpty()) draw(app, manager, ids)
        }

        private fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val base = Prefs.server(context) ?: Prefs.DEFAULT_SERVER
            val user = Prefs.lastUser(context)
            val saved = if (user == null) null else runBlocking {
                RoomSnapshotStore(context).read("$base|$user|/api/accounts/summary")
            }
            val face = widgetFace(saved?.body, saved?.savedAt ?: 0L, Prefs.lockOn(context), user != null, System.currentTimeMillis())
            val open = PendingIntent.getActivity(context, 0x71d6, Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_LINK, "/portfolio")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val views = RemoteViews(context.packageName, R.layout.widget_capital).apply {
                setTextViewText(R.id.widget_total, face.total)
                setTextViewText(R.id.widget_change, face.change)
                setTextViewText(R.id.widget_note, face.note)
                setOnClickPendingIntent(R.id.widget_root, open)
            }
            ids.forEach { runCatching { manager.updateAppWidget(it, views) } }
        }
    }
}
