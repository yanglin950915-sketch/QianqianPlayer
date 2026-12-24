package com.qianqian.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
            val notification = buildNotification("正在下载 ${active.size} 首歌曲", "$text · 已完成 $complete 首")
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
        startForeground(7702, buildNotification("千千静听下载", "正在准备下载任务"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        DownloadQueueManager.startPending(applicationContext)
        handler.removeCallbacks(refresh)
        handler.post(refresh)
        return START_STICKY
    }

    private fun buildNotification(title: String, text: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "qianqian_downloads") else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title).setContentText(text).setOnlyAlertOnce(true).setOngoing(true).build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(refresh)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
