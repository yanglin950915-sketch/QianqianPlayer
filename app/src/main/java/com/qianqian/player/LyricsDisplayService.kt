package com.qianqian.player

import android.app.AlertDialog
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
    private var dragMoved = false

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
                setOnClickListener { showFloatingLyricsControls() }
                setOnTouchListener { _, event ->
                    val params = overlayParams ?: return@setOnTouchListener false
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            dragStartX = params.x
                            dragStartY = params.y
                            dragDownRawX = event.rawX
                            dragDownRawY = event.rawY
                            dragMoved = false
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = event.rawX - dragDownRawX
                            val dy = event.rawY - dragDownRawY
                            if (!dragMoved && (kotlin.math.abs(dx) > dp(6) || kotlin.math.abs(dy) > dp(6))) {
                                dragMoved = true
                            }
                            if (dragMoved) {
                                params.x = (dragStartX + dx).toInt().coerceAtLeast(0)
                                params.y = (dragStartY + dy).toInt().coerceAtLeast(0)
                                runCatching { windowManager?.updateViewLayout(overlayTextView, params) }
                            }
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            if (dragMoved) {
                                getSharedPreferences("qianqian_lyrics", MODE_PRIVATE).edit()
                                    .putInt("floating_lyrics_x", params.x)
                                    .putInt("floating_lyrics_y", params.y)
                                    .apply()
                            } else {
                                overlayTextView.performClick()
                            }
                            true
                        }
                        MotionEvent.ACTION_CANCEL -> true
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

    private fun showFloatingLyricsControls() {
        val prefs = getSharedPreferences("qianqian_lyrics", MODE_PRIVATE)
        val options = arrayOf(
            "文字颜色：白色", "文字颜色：黄色", "文字颜色：青色", "文字颜色：粉色",
            "背景颜色：深灰", "背景颜色：纯黑", "背景颜色：蓝色",
            "字号放大", "字号缩小", "背景更透明", "背景更不透明"
        )
        val dialog = AlertDialog.Builder(this)
            .setTitle("悬浮歌词外观")
            .setItems(options) { _, index ->
                val edit = prefs.edit()
                when (index) {
                    0 -> edit.putInt("floating_lyrics_text_color", Color.WHITE)
                    1 -> edit.putInt("floating_lyrics_text_color", 0xFFFFD54F.toInt())
                    2 -> edit.putInt("floating_lyrics_text_color", 0xFF80DEEA.toInt())
                    3 -> edit.putInt("floating_lyrics_text_color", 0xFFFF80AB.toInt())
                    4 -> edit.putInt("floating_lyrics_background_color", 0xFF111318.toInt())
                    5 -> edit.putInt("floating_lyrics_background_color", Color.BLACK)
                    6 -> edit.putInt("floating_lyrics_background_color", 0xFF17324D.toInt())
                    7 -> edit.putInt("floating_lyrics_font_size", (prefs.getInt("floating_lyrics_font_size", 18) + 2).coerceAtMost(32))
                    8 -> edit.putInt("floating_lyrics_font_size", (prefs.getInt("floating_lyrics_font_size", 18) - 2).coerceAtLeast(12))
                    9 -> edit.putInt("floating_lyrics_background_alpha", (prefs.getInt("floating_lyrics_background_alpha", 82) - 10).coerceAtLeast(10))
                    10 -> edit.putInt("floating_lyrics_background_alpha", (prefs.getInt("floating_lyrics_background_alpha", 82) + 10).coerceAtMost(100))
                }
                edit.apply()
                refreshDisplays()
            }
            .setNegativeButton("关闭", null)
            .create()
        @Suppress("DEPRECATION")
        dialog.window?.setType(
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE
        )
        runCatching { dialog.show() }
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
