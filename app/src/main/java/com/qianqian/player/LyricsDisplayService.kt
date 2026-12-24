package com.qianqian.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import org.json.JSONArray

class LyricsDisplayService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var overlayView: TextView? = null
    private var windowManager: WindowManager? = null
    private val tick = object : Runnable {
        override fun run() {
            refreshDisplays()
            handler.postDelayed(this, 500L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createChannel()
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        refreshDisplays()
        return START_STICKY
    }

    private fun refreshDisplays() {
        val prefs = getSharedPreferences("qianqian_lyrics", MODE_PRIVATE)
        val lines = runCatching {
            val array = JSONArray(prefs.getString("display_lines", "[]") ?: "[]")
            (0 until array.length()).map { array.optString(it) }
        }.getOrDefault(emptyList())
        val offset = prefs.getLong("display_offset", 0L)
        val position = prefs.getLong("display_position", 0L)
        val index = lines.indexOfLast { line ->
            val time = line.substringBefore('|').toLongOrNull() ?: Long.MAX_VALUE
            time + offset <= position
        }
        val lyric = lines.getOrNull(index)?.substringAfter('|').orEmpty().ifBlank { "♪" }
        val title = prefs.getString("display_title", "千千静听") ?: "千千静听"
        val enabledNotification = prefs.getBoolean("notification_lyrics_enabled", false)
        val enabledFloating = prefs.getBoolean("floating_lyrics_enabled", false)

        if (enabledNotification) {
            val open = PendingIntent.getActivity(this, 77, Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notification = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "qianqian_lyrics")
                else Notification.Builder(this)
            notification.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title)
                .setContentText(lyric)
                .setStyle(Notification.BigTextStyle().bigText(lyric))
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setOngoing(false)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(7701, notification.build())
        } else {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(7701)
        }

        if (enabledFloating && Settings.canDrawOverlays(this)) {
            val view = overlayView ?: TextView(this).apply {
                textSize = 16f
                setTextColor(Color.WHITE)
                setShadowLayer(5f, 1f, 2f, Color.BLACK)
                setPadding(28, 14, 28, 14)
                setBackgroundColor(0x99000000.toInt())
                gravity = Gravity.CENTER
                maxLines = 2
                this@LyricsDisplayService.overlayView = this
            }
            view.text = lyric
            if (view.parent == null) {
                @Suppress("DEPRECATION")
                val overlayType = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = 90
                }
                runCatching { windowManager?.addView(view, params) }
            }
        } else {
            removeOverlay()
        }
        if (!enabledNotification && !enabledFloating) stopSelf()
    }

    private fun removeOverlay() {
        overlayView?.let { view -> runCatching { windowManager?.removeView(view) } }
        overlayView = null
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel("qianqian_lyrics", "歌词显示", NotificationManager.IMPORTANCE_LOW)
            channel.description = "显示当前歌曲的同步歌词"
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        removeOverlay()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(7701)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
