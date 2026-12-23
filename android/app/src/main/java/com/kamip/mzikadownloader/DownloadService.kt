package com.kamip.mzikadownloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager

/** Keeps the app alive while downloading, with progress in the notification bar. */
class DownloadService : Service() {
    private lateinit var manager: NotificationManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastShown = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (intent?.action == STOP) Downloader.stop()
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mzika:download").apply { acquire(6 * 60 * 60 * 1000L) }
        }
        Downloader.onChange = ::refresh
        refresh()
        return START_NOT_STICKY
    }

    @Synchronized
    private fun refresh() {
        if (!Downloader.running) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastShown < 1000) return // Android drops notifications that change too fast
        lastShown = now
        manager.notify(ID, notification())
    }

    private fun notification(): Notification {
        val (name, finished, total) = Downloader.progress()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, DownloadService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(name)
            .setContentText(if (total > 0) "$finished of $total songs" else null)
            .setProgress(total, finished, total == 0)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    /** Android 15+ allows about 6 hours a day of this kind of work. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Downloader.stop()
        stopSelf()
    }

    override fun onDestroy() {
        Downloader.onChange = {}
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object {
        const val STOP = "stop"
        private const val CHANNEL = "downloads"
        private const val ID = 1
    }
}
