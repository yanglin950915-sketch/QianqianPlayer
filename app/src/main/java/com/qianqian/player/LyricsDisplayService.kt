package com.qianqian.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray

class LyricsDisplayService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var overlayRoot: LinearLayout? = null
    private var lyricCard: LinearLayout? = null
    private var currentLineView: TextView? = null
    private var nextLineView: TextView? = null
    private var toolbar: View? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var lastStyleSignature: String? = null
    private var windowManager: WindowManager? = null
    private var controlsVisible = false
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
    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

    private fun refreshDisplays() {
        val prefs = getSharedPreferences("qianqian_lyrics", MODE_PRIVATE)
        val lines = runCatching {
            val array = JSONArray(prefs.getString("display_lines", "[]") ?: "[]")
            (0 until array.length()).map { array.optString(it) }
                .mapNotNull { raw ->
                    val separator = raw.indexOf('|')
                    if (separator < 0) null else {
                        val time = raw.substring(0, separator).toLongOrNull() ?: return@mapNotNull null
                        time to raw.substring(separator + 1)
                    }
                }
        }.getOrDefault(emptyList())
        val offset = prefs.getLong("display_offset", 0L)
        val position = prefs.getLong("display_position", 0L)
        val activeIndex = lines.indexOfLast { it.first + offset <= position }
        val visibleIndex = activeIndex.coerceAtLeast(0)
        val currentLyric = lines.getOrNull(visibleIndex)?.second.orEmpty().ifBlank { "♪" }
        val nextLyric = lines.getOrNull(visibleIndex + 1)?.second.orEmpty()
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
                .setContentText(currentLyric)
                .setStyle(Notification.BigTextStyle().bigText(currentLyric))
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setOngoing(false)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(7701, notification.build())
        } else {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(7701)
        }

        if (enabledFloating && Settings.canDrawOverlays(this)) {
            ensureOverlay()
            updateOverlay(currentLyric, nextLyric, prefs)
        } else {
            removeOverlay()
        }
        if (!enabledNotification && !enabledFloating) stopSelf()
    }

    private fun ensureOverlay() {
        if (overlayRoot != null) return
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(2), dp(2), dp(2), dp(2))
            elevation = dp(10).toFloat()
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(9), dp(16), dp(9))
            isClickable = true
            setOnClickListener { toggleToolbar() }
            setOnTouchListener { view, event ->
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
                        if (!dragMoved && (kotlin.math.abs(dx) > dp(5) || kotlin.math.abs(dy) > dp(5))) dragMoved = true
                        if (dragMoved) {
                            params.x = (dragStartX + dx).toInt().coerceAtLeast(0)
                            params.y = (dragStartY + dy).toInt().coerceAtLeast(0)
                            runCatching { windowManager?.updateViewLayout(overlayRoot, params) }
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
                            view.performClick()
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> true
                    else -> true
                }
            }
        }
        val current = TextView(this).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            includeFontPadding = false
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val next = TextView(this).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            includeFontPadding = false
            visibility = View.GONE
        }
        card.addView(current, LinearLayout.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT
        ))
        card.addView(next, LinearLayout.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(3) })
        val toolsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            setPadding(0, dp(5), 0, 0)
        }
        val tools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun tool(label: String, action: () -> Unit) {
            val button = TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(9), dp(6), dp(9), dp(6))
                background = GradientDrawable().apply {
                    setColor(0xCC20242B.toInt())
                    cornerRadius = dp(9).toFloat()
                }
                setOnClickListener { action() }
            }
            tools.addView(button, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)
            ).apply { marginEnd = dp(5) })
        }
        val prefs = getSharedPreferences("qianqian_lyrics", MODE_PRIVATE)
        tool("色彩") {
            val colors = listOf(Color.WHITE, 0xFFFFD54F.toInt(), 0xFF80DEEA.toInt(), 0xFFFF80AB.toInt(), 0xFFB9F6CA.toInt())
            val currentColor = prefs.getInt("floating_lyrics_text_color", Color.WHITE)
            val index = colors.indexOf(currentColor)
            prefs.edit().putInt("floating_lyrics_text_color", colors[(index + 1).mod(colors.size)]).apply()
            refreshDisplays()
        }
        tool("A−") {
            prefs.edit().putInt("floating_lyrics_font_size", (prefs.getInt("floating_lyrics_font_size", 18) - 1).coerceAtLeast(12)).apply()
            refreshDisplays()
        }
        tool("A+") {
            prefs.edit().putInt("floating_lyrics_font_size", (prefs.getInt("floating_lyrics_font_size", 18) + 1).coerceAtMost(32)).apply()
            refreshDisplays()
        }
        tool("单/双行") {
            prefs.edit().putBoolean("floating_lyrics_single_line", !prefs.getBoolean("floating_lyrics_single_line", false)).apply()
            refreshDisplays()
        }
        tool("更透明") {
            prefs.edit().putInt("floating_lyrics_background_alpha", (prefs.getInt("floating_lyrics_background_alpha", 82) - 10).coerceAtLeast(10)).apply()
            refreshDisplays()
        }
        tool("更实") {
            prefs.edit().putInt("floating_lyrics_background_alpha", (prefs.getInt("floating_lyrics_background_alpha", 82) + 10).coerceAtMost(100)).apply()
            refreshDisplays()
        }
        tool("底色") {
            val colors = listOf(0xFF111318.toInt(), Color.BLACK, 0xFF17324D.toInt(), 0xFF35263E.toInt())
            val currentColor = prefs.getInt("floating_lyrics_background_color", 0xFF111318.toInt())
            val index = colors.indexOf(currentColor)
            prefs.edit().putInt("floating_lyrics_background_color", colors[(index + 1).mod(colors.size)]).apply()
            refreshDisplays()
        }
        tool("描边") {
            prefs.edit().putBoolean("floating_lyrics_outline_enabled", !prefs.getBoolean("floating_lyrics_outline_enabled", true)).apply()
            refreshDisplays()
        }
        toolsScroll.addView(tools, android.widget.FrameLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        root.addView(card, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        root.addView(toolsScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        overlayRoot = root
        lyricCard = card
        currentLineView = current
        nextLineView = next
        toolbar = toolsScroll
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
        runCatching { windowManager?.addView(root, params) }.onFailure {
            overlayRoot = null
            lyricCard = null
            currentLineView = null
            nextLineView = null
            toolbar = null
            overlayParams = null
        }
    }

    private fun updateOverlay(currentLyric: String, nextLyric: String, prefs: android.content.SharedPreferences) {
        val current = currentLineView ?: return
        val next = nextLineView ?: return
        val card = lyricCard ?: return
        val root = overlayRoot ?: return
        val textColor = prefs.getInt("floating_lyrics_text_color", Color.WHITE)
        val nextColor = prefs.getInt("floating_lyrics_next_color", 0xFFD7DEE8.toInt())
        val backgroundRgb = prefs.getInt("floating_lyrics_background_color", 0xFF111318.toInt())
        val alpha = prefs.getInt("floating_lyrics_background_alpha", 82).coerceIn(10, 100)
        val backgroundColor = Color.argb(alpha * 255 / 100, Color.red(backgroundRgb), Color.green(backgroundRgb), Color.blue(backgroundRgb))
        val textSize = prefs.getInt("floating_lyrics_font_size", 18).coerceIn(12, 32)
        val singleLine = prefs.getBoolean("floating_lyrics_single_line", false)
        val outline = prefs.getBoolean("floating_lyrics_outline_enabled", true)
        val borderColor = if (outline) 0x99FFFFFF.toInt() else Color.TRANSPARENT
        val signature = "$textColor|$nextColor|$backgroundColor|$textSize|$singleLine|$outline"
        current.text = currentLyric
        next.text = nextLyric
        next.visibility = if (!singleLine && nextLyric.isNotBlank()) View.VISIBLE else View.GONE
        toolbar?.visibility = if (controlsVisible) View.VISIBLE else View.GONE
        if (lastStyleSignature != signature) {
            current.textSize = textSize.toFloat()
            current.setTextColor(textColor)
            current.setShadowLayer(if (outline) dp(1.5f).toFloat() else 0f, 0f, 0f, Color.BLACK)
            next.textSize = (textSize - 3).coerceAtLeast(10).toFloat()
            next.setTextColor(nextColor)
            next.setShadowLayer(if (outline) dp(1f).toFloat() else 0f, 0f, 0f, Color.BLACK)
            current.maxWidth = (resources.displayMetrics.widthPixels - dp(32)).coerceAtLeast(dp(180))
            next.maxWidth = current.maxWidth
            card.background = GradientDrawable().apply {
                setColor(backgroundColor)
                cornerRadius = dp(15).toFloat()
                setStroke(dp(1), borderColor)
            }
            lastStyleSignature = signature
            root.requestLayout()
        }
    }

    private fun toggleToolbar() {
        controlsVisible = !controlsVisible
        toolbar?.visibility = if (controlsVisible) View.VISIBLE else View.GONE
        overlayRoot?.requestLayout()
    }

    private fun removeOverlay() {
        overlayRoot?.let { view -> runCatching { windowManager?.removeView(view) } }
        overlayRoot = null
        lyricCard = null
        currentLineView = null
        nextLineView = null
        toolbar = null
        overlayParams = null
        lastStyleSignature = null
        controlsVisible = false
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
