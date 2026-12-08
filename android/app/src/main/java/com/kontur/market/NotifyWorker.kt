package com.kontur.market

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.CookieManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Фоновая проверка уведомлений Контура (Android запускает её примерно раз в 15 минут, когда есть сеть):
 * GET /api/notifications — скопированные сделки, заявки, замены в автопилоте. Вход — тот же, что в приложении
 * (cookie из WebView). Первый запуск только запоминает старые уведомления, чтобы не показать их пачкой.
 */
class NotifyWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {

    override fun doWork(): Result {
        val base = Prefs.server(applicationContext) ?: return Result.success()
        // 3.18: the home-screen widget follows the same quarter-hour rhythm
        CapitalWidget.refresh(applicationContext)
        return when (val got = fetchNotifications(base, CookieManager.getInstance().getCookie(base))) {
            NotificationFetch.Failed -> Result.retry()
            NotificationFetch.SignedOut -> {
                // 3.18: once per sign-out, not every quarter of an hour
                if (Prefs.lastUser(applicationContext) != null && !Prefs.signedOutTold(applicationContext)) {
                    signInAgain(applicationContext)
                    Prefs.setSignedOutTold(applicationContext, true)
                }
                Result.success()
            }
            is NotificationFetch.Rows -> {
                Prefs.setSignedOutTold(applicationContext, false)
                val delivery = notificationDelivery(got.items, Prefs.seen(applicationContext), Prefs.seenReady(applicationContext),
                    MainActivity.foreground, notificationsAllowed(applicationContext))
                showAll(applicationContext, base, delivery.alerts)
                Prefs.saveSeen(applicationContext, delivery.seen)
                Result.success()
            }
        }
    }

    companion object {
        const val CHANNEL = "kontur"
        private const val WORK = "kontur-notify"
        internal const val ACTION_READ = "com.kontur.market.NOTIFY_READ"
        internal const val ACTION_HIDE = "com.kontur.market.NOTIFY_HIDE"
        internal const val EXTRA_ID = "id"
        private const val SIGN_IN_ID = 0x5e55

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<NotifyWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        /** 3.18: one channel per kind of news, so each can be silenced in the phone's settings without the others. */
        fun createChannel(ctx: Context) {
            val manager = ctx.getSystemService(NotificationManager::class.java)
            for (c in NotifyChannel.entries) {
                val importance = if (c == NotifyChannel.SESSION) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_HIGH
                manager.createNotificationChannel(NotificationChannel(c.id, c.title, importance).apply { description = c.about })
            }
        }

        private fun notificationsAllowed(ctx: Context): Boolean {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return false
            return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        }

        private fun channelOn(ctx: Context, channel: NotifyChannel): Boolean =
            ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(channel.id)?.importance != NotificationManager.IMPORTANCE_NONE

        private fun opener(ctx: Context, base: String, link: String, code: Int): PendingIntent {
            val open = Intent(ctx, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_LINK, siteNotificationRoute(base, link) ?: "/")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            return PendingIntent.getActivity(ctx, code, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun action(ctx: Context, what: String, id: String, code: Int): PendingIntent =
            PendingIntent.getBroadcast(ctx, code, Intent(ctx, NotifyActions::class.java).setAction(what).putExtra(EXTRA_ID, id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        /** 3.18: grouped by channel, with «Прочитано» and «Скрыть» on each and a summary when a group holds several. */
        @android.annotation.SuppressLint("MissingPermission")
        private fun showAll(ctx: Context, base: String, alerts: List<SiteNotification>) {
            if (MainActivity.foreground || !notificationsAllowed(ctx) || alerts.isEmpty()) return
            val manager = NotificationManagerCompat.from(ctx)
            for ((channel, items) in alerts.groupBy { notifyChannelOf(it.kind) }) {
                if (!channelOn(ctx, channel)) continue
                val group = "nebula." + channel.id
                for (it in items) {
                    val code = it.id.hashCode()
                    val n = NotificationCompat.Builder(ctx, channel.id)
                        .setSmallIcon(R.drawable.ic_notify)
                        .setColor(ContextCompat.getColor(ctx, R.color.brand))
                        .setContentTitle(it.title)
                        .setContentText(it.body)
                        .setStyle(NotificationCompat.BigTextStyle().bigText(it.body))
                        .setAutoCancel(true)
                        .setGroup(group)
                        .setContentIntent(opener(ctx, base, it.link, code))
                        .addAction(0, "Прочитано", action(ctx, ACTION_READ, it.id, code * 31 + 1))
                        .addAction(0, "Скрыть", action(ctx, ACTION_HIDE, it.id, code * 31 + 2))
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .build()
                    manager.notify(code, n)
                }
                if (items.size > 1) {
                    val style = NotificationCompat.InboxStyle().setSummaryText(groupSummaryText(items))
                    items.take(5).forEach { style.addLine(it.title) }
                    manager.notify(group.hashCode(), NotificationCompat.Builder(ctx, channel.id)
                        .setSmallIcon(R.drawable.ic_notify)
                        .setColor(ContextCompat.getColor(ctx, R.color.brand))
                        .setContentTitle(channel.title)
                        .setContentText(groupSummaryText(items))
                        .setStyle(style)
                        .setGroup(group)
                        .setGroupSummary(true)
                        .setAutoCancel(true)
                        .setContentIntent(opener(ctx, base, "/notify", group.hashCode()))
                        .build())
                }
            }
        }

        @android.annotation.SuppressLint("MissingPermission")
        private fun signInAgain(ctx: Context) {
            if (MainActivity.foreground || !notificationsAllowed(ctx) || !channelOn(ctx, NotifyChannel.SESSION)) return
            val open = PendingIntent.getActivity(ctx, SIGN_IN_ID, Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            NotificationManagerCompat.from(ctx).notify(SIGN_IN_ID, NotificationCompat.Builder(ctx, NotifyChannel.SESSION.id)
                .setSmallIcon(R.drawable.ic_notify)
                .setColor(ContextCompat.getColor(ctx, R.color.brand))
                .setContentTitle("Войдите снова")
                .setContentText("Вход на сервере закончился — уведомления о сделках и автопилоте не приходят, пока вы не войдёте")
                .setStyle(NotificationCompat.BigTextStyle()
                    .bigText("Вход на сервере закончился — уведомления о сделках и автопилоте не приходят, пока вы не войдёте"))
                .setAutoCancel(true)
                .setContentIntent(open)
                .build())
        }

        /** The person signed in again: the «войдите снова» note is no longer true. */
        fun signedIn(ctx: Context) {
            Prefs.setSignedOutTold(ctx, false)
            NotificationManagerCompat.from(ctx).cancel(SIGN_IN_ID)
        }
    }
}

/**
 * 3.18: «Прочитано» and «Скрыть» right in the notification: the request goes out in the background (the same session as
 * the app) and the notification leaves at once.
 */
class NotifyActions : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(NotifyWorker.EXTRA_ID) ?: return
        val base = Prefs.server(context) ?: return
        val app = context.applicationContext
        NotificationManagerCompat.from(app).cancel(id.hashCode())
        val done = goAsync()
        Thread({
            try {
                val cookie = CookieManager.getInstance().getCookie(base)
                when (intent.action) {
                    NotifyWorker.ACTION_READ -> postNotificationAction(base, cookie, "/api/notifications/read", "{}")
                    NotifyWorker.ACTION_HIDE -> postNotificationAction(base, cookie, "/api/notifications/hide",
                        org.json.JSONObject().put("id", id.toLongOrNull() ?: id).toString())
                }
            } catch (_: Exception) {
            } finally {
                done.finish()
            }
        }, "nebula-notify-action").start()
    }
}

internal fun postNotificationAction(base: String, cookie: String?, path: String, body: String): Int {
    if (!Prefs.plainHttpAllowed(base)) return 0
    val c = java.net.URL(base + path).openConnection() as java.net.HttpURLConnection
    return try {
        c.requestMethod = "POST"
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", Api.USER_AGENT)
        cookie?.let { c.setRequestProperty("Cookie", it) }
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        c.responseCode
    } finally {
        c.disconnect()
    }
}
