package com.qianqian.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

class DownloadQueueService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            val tasks = DownloadQueueManager.tasks(this@DownloadQueueService)
            val active = tasks.filter { it.status in setOf("queued", "resolving", "downloading") }
            val complete = tasks.count { it.status == "completed" }
            if (active.isEmpty()) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            val current = active.firstOrNull { it.status == "downloading" }
            val text = current?.let { "${it.title} · ${it.progress}%" } ?: "正在准备下载任务"
            val notification = buildNotification(
                "正在下载 ${active.size} 首歌曲",
                "$text · 已完成 $complete 首",
                current?.progress,
                current == null || current.totalBytes <= 0L
            )
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(7702, notification)
            handler.postDelayed(this, 900L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel("qianqian_downloads", "音乐下载", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(7702, buildNotification("千千静听下载", "正在准备下载任务", null, true))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        DownloadQueueManager.startPending(applicationContext)
        handler.removeCallbacks(refresh)
        handler.post(refresh)
        return START_STICKY
    }

    private fun buildNotification(title: String, text: String, progress: Int?, indeterminate: Boolean): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "qianqian_downloads") else Notification.Builder(this)
        val openDownloads = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_downloads_page", true)
        }
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        val contentIntent = PendingIntent.getActivity(this, 7702, openDownloads, pendingFlags)
        return builder.setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title).setContentText(text)
            .setContentIntent(contentIntent)
            .setProgress(100, (progress ?: 0).coerceIn(0, 100), indeterminate)
            .setOnlyAlertOnce(true).setOngoing(true).build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(refresh)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
