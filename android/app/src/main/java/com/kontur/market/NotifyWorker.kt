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
        return try {
            val items = fetchSiteNotifications(base, CookieManager.getInstance().getCookie(base)) ?: return Result.success()
            val delivery = notificationDelivery(items, Prefs.seen(applicationContext), Prefs.seenReady(applicationContext),
                MainActivity.foreground, notificationsAllowed(applicationContext))
            delivery.alerts.forEach { show(applicationContext, base, it) }
            Prefs.saveSeen(applicationContext, delivery.seen)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val CHANNEL = "kontur"
        private const val WORK = "kontur-notify"

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<NotifyWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun createChannel(ctx: Context) {
            val ch = NotificationChannel(CHANNEL, ctx.getString(R.string.channel_name), NotificationManager.IMPORTANCE_HIGH)
            ch.description = ctx.getString(R.string.channel_desc)
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }

        private fun notificationsAllowed(ctx: Context): Boolean {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return false
            val channel = ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)
            return NotificationManagerCompat.from(ctx).areNotificationsEnabled() &&
                channel?.importance != NotificationManager.IMPORTANCE_NONE
        }

        private fun show(ctx: Context, base: String, it: SiteNotification) {
            if (MainActivity.foreground || !notificationsAllowed(ctx)) return
            val open = Intent(ctx, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_LINK, siteNotificationRoute(base, it.link) ?: "/")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pi = PendingIntent.getActivity(
                ctx, it.id.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setColor(ContextCompat.getColor(ctx, R.color.brand))
                .setContentTitle(it.title)
                .setContentText(it.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(it.body))
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            NotificationManagerCompat.from(ctx).notify(it.id.hashCode(), n)
        }
    }
}
