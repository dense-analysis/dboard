// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.models

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.dboard.DBoardApp
import org.dboard.R
import org.dboard.Settings

/** Keep only a confirmed transfer alive. Intents never supply a model or URL. */
class DownloadService : Service() {
    private val jobs get() = (application as DBoardApp).jobs
    private val notifications by lazy { getSystemService(NotificationManager::class.java)!! }
    private val main = Handler(Looper.getMainLooper())
    private var activeId: Long? = null
    private val refresh = Runnable {
        val id = activeId ?: return@Runnable
        if (Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            notifications.notify(NOTICE, notice(id))
        }
    }
    private val observer: () -> Unit = {
        if (jobs.downloadId != activeId) {
            finish()
        } else if (!main.hasMessages(UPDATE)) {
            // Avoid flooding the notification manager on fast connections.
            main.sendMessageDelayed(android.os.Message.obtain(main, refresh).apply { what = UPDATE }, 500)
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getLongExtra(TRANSFER, 0L)
        when {
            id == null || id != jobs.downloadId -> if (activeId == null) stopSelf(startId)
            intent.action == PAUSE -> jobs.pause()
            activeId == null -> promote(id)
        }
        return START_NOT_STICKY
    }

    private fun promote(id: Long) {
        try {
            val channel = NotificationChannel(CHANNEL, "Model downloads", NotificationManager.IMPORTANCE_LOW)
            channel.setShowBadge(false)
            channel.setSound(null, null)
            notifications.createNotificationChannel(channel)
            val notification = notice(id)
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTICE, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else startForeground(NOTICE, notification)
        } catch (_: RuntimeException) {
            jobs.foregroundUnavailable()
            stopSelf()
            return
        }
        activeId = id
        jobs.observe(observer)
        jobs.foregroundReady()
    }

    private fun notice(id: Long): Notification = notification(
        this, id, jobs.message, jobs.percent, jobs.canPause
    )

    private fun finish() {
        jobs.removeObserver(observer)
        main.removeCallbacks(refresh)
        activeId = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        if (activeId == jobs.downloadId) jobs.pause()
        finish()
    }

    override fun onDestroy() {
        jobs.removeObserver(observer)
        main.removeCallbacks(refresh)
        if (activeId != null && activeId == jobs.downloadId) jobs.pause()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "model_downloads"
        private const val NOTICE = 1
        private const val UPDATE = 1
        private const val TRANSFER = "transfer"
        private const val PAUSE = "org.dboard.PAUSE_DOWNLOAD"

        internal fun notificationsEnabled(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return false
            return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }

        internal fun request(context: Context, id: Long) =
            Intent(context, DownloadService::class.java).putExtra(TRANSFER, id)

        internal fun notification(
            context: Context, id: Long, message: String, percent: Int?, canPause: Boolean,
        ): Notification {
            val models = Intent(context, Settings::class.java).putExtra("section", "models")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val open = PendingIntent.getActivity(context, 0, models, PendingIntent.FLAG_IMMUTABLE)
            val builder = Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_model_download)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setContentIntent(open)
                .setContentTitle(message.substringBefore('\n'))
                .setContentText(percent?.let { "$it%" })
                .setProgress(100, percent ?: 0, percent == null)
            if (Build.VERSION.SDK_INT >= 31) {
                builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }
            if (canPause) {
                val pause = PendingIntent.getService(context, id.toInt(), request(context, id).setAction(PAUSE),
                    PendingIntent.FLAG_IMMUTABLE)
                val icon = Icon.createWithResource(context, android.R.drawable.ic_media_pause)
                builder.addAction(Notification.Action.Builder(icon, "Pause", pause).build())
            }
            return builder.build()
        }
    }
}
