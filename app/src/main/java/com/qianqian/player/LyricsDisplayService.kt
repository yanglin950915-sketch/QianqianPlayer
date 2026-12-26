package com.qianqian.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import org.json.JSONArray

class LyricsDisplayService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var overlayView: TextView? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var lastStyleSignature: String? = null
    private var windowManager: WindowManager? = null
    private var dragStartX = 0
    private var dragStartY = 0
    private var dragDownRawX = 0f
    private var dragDownRawY = 0f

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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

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
            val textColor = prefs.getInt("floating_lyrics_text_color", Color.WHITE)
            val backgroundRgb = prefs.getInt("floating_lyrics_background_color", 0xFF111318.toInt())
            val backgroundAlpha = prefs.getInt("floating_lyrics_background_alpha", 82).coerceIn(10, 100)
            val backgroundColor = Color.argb(
                (backgroundAlpha * 255 / 100).coerceIn(0, 255),
                Color.red(backgroundRgb), Color.green(backgroundRgb), Color.blue(backgroundRgb)
            )
            val textSize = prefs.getInt("floating_lyrics_font_size", 18).coerceIn(12, 32)
            val view = overlayView ?: TextView(this).apply {
                gravity = Gravity.CENTER
                maxLines = 2
                setPadding(dp(16), dp(10), dp(16), dp(10))
                elevation = dp(8).toFloat()
                val overlayTextView = this
                setOnTouchListener { _, event ->
                    val params = overlayParams ?: return@setOnTouchListener false
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            dragStartX = params.x
                            dragStartY = params.y
                            dragDownRawX = event.rawX
                            dragDownRawY = event.rawY
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            params.x = (dragStartX + event.rawX - dragDownRawX).toInt().coerceAtLeast(0)
                            params.y = (dragStartY + event.rawY - dragDownRawY).toInt().coerceAtLeast(0)
                            runCatching { windowManager?.updateViewLayout(overlayTextView, params) }
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            getSharedPreferences("qianqian_lyrics", MODE_PRIVATE).edit()
                                .putInt("floating_lyrics_x", params.x)
                                .putInt("floating_lyrics_y", params.y)
                                .apply()
                            true
                        }
                        else -> true
                    }
                }
                this@LyricsDisplayService.overlayView = this
            }
            if (view.text?.toString() != lyric) view.text = lyric
            val styleSignature = "$textColor|$backgroundColor|$textSize|$backgroundAlpha"
            if (lastStyleSignature != styleSignature) {
                view.textSize = textSize.toFloat()
                view.setTextColor(textColor)
                view.setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), Color.BLACK)
                view.background = GradientDrawable().apply {
                    setColor(backgroundColor)
                    cornerRadius = dp(16).toFloat()
                }
                view.maxWidth = (resources.displayMetrics.widthPixels - dp(24)).coerceAtLeast(dp(160))
                view.requestLayout()
                lastStyleSignature = styleSignature
            }

            if (view.parent == null) {
                @Suppress("DEPRECATION")
                val overlayType = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = prefs.getInt("floating_lyrics_x", dp(16)).coerceAtLeast(0)
                    y = prefs.getInt("floating_lyrics_y", dp(120)).coerceAtLeast(0)
                }
                overlayParams = params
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
        overlayParams = null
        lastStyleSignature = null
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
