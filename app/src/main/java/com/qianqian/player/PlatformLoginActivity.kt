package com.qianqian.player

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Bitmap
import android.widget.ImageView
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.content.res.ColorStateList
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.math.BigInteger
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import android.util.Base64
import java.util.UUID

class PlatformLoginActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PROVIDER = "provider_id"
        const val EXTRA_MODE = "login_mode"
        const val EXTRA_COOKIES = "login_cookies_json"
        private const val MODE_QR = "qr"
    }

    private lateinit var webView: WebView
    private val popupWebViews = mutableListOf<WebView>()
    private val interceptedKugouAuthPayloads = java.util.concurrent.CopyOnWriteArrayList<String>()
    inner class KugouAuthBridge {
        @JavascriptInterface
        fun onAuthPayload(payload: String) {
            if (payload.length in 2..250000 &&
                (payload.contains("token", true) || payload.contains("userid", true) || payload.contains("user_id", true)) &&
                interceptedKugouAuthPayloads.size < 64 && !interceptedKugouAuthPayloads.contains(payload)) {
                interceptedKugouAuthPayloads.add(payload)
            }
        }
    }
    private val kugouAuthBridge = KugouAuthBridge()
    private lateinit var status: TextView
    private var provider = "netease"
    private var mode = MODE_QR
    private var returned = false
    private var qrJob: Job? = null
    private val handler = Handler(Looper.getMainLooper())
    private val poll = object : Runnable {
        override fun run() {
            if (isFinishing || returned) return
            CookieManager.getInstance().flush()
            captureCookies { cookies ->
                if (!isFinishing && !returned) {
                    if (hasLoginCookies(cookies)) {
                        status.text = "已检测到登录凭据，正在读取账号信息…"
                        returnCookies(cookies)
                    } else {
                        handler.postDelayed(this, 1500L)
                    }
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        val savedTheme = getSharedPreferences("qianqian_player", MODE_PRIVATE).getString("theme_mode", "system") ?: "system"
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val dark = when (savedTheme) { "light" -> false; "dark" -> true; else -> systemDark }
        val pageColor = if (dark) Color.rgb(16, 19, 24) else Color.WHITE
        val panelColor = if (dark) Color.rgb(27, 32, 40) else Color.rgb(247, 249, 252)
        val primaryText = if (dark) Color.rgb(243, 246, 250) else Color.rgb(32, 40, 50)
        val secondaryText = if (dark) Color.rgb(205, 214, 224) else Color.rgb(70, 85, 101)
        val accentColor = if (dark) Color.rgb(198, 163, 116) else Color.rgb(139, 96, 48)
        window.navigationBarColor = pageColor
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        provider = intent.getStringExtra(EXTRA_PROVIDER) ?: "netease"
        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_QR
        if (provider !in setOf("netease", "bilibili", "qq", "kugou")) {
            finish()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageColor)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 12, 16, 12)
            setBackgroundColor(panelColor)
        }
        val back = Button(this).apply {
            text = "返回"
            setTextColor(primaryText)
            backgroundTintList = ColorStateList.valueOf(panelColor)
            setOnClickListener { finish() }
        }
        val heading = TextView(this).apply {
            text = (when (provider) { "netease" -> "网易云音乐"; "bilibili" -> "哔哩哔哩"; "qq" -> "QQ音乐"; else -> "酷狗音乐" }) +
                if (mode == MODE_QR) " · 扫码登录" else " · 网页登录"
            textSize = 18f
            setTextColor(primaryText)
            setPadding(12, 0, 0, 0)
        }
        toolbar.addView(back)
        toolbar.addView(heading)
        root.addView(toolbar)

        status = TextView(this).apply {
            text = if (mode == MODE_QR) "请使用平台官方客户端扫描页面中的二维码" else "请在下方网页完成登录，成功后自动读取 Cookie"
            textSize = 13f
            setTextColor(secondaryText)
            setPadding(16, 8, 16, 8)
        }
        if (mode == MODE_QR) {
            val qrPanel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(20, 12, 20, 12)
            }
            status.gravity = Gravity.CENTER
            status.textAlignment = TextView.TEXT_ALIGNMENT_CENTER
            qrPanel.addView(status, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * resources.displayMetrics.density).toInt() })
            val qrImage = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(8, 8, 8, 8)
            }
            val density = resources.displayMetrics.density
            val size = (minOf(260f, (resources.displayMetrics.widthPixels / density - 72f).coerceAtLeast(180f)) * density).toInt()
            qrPanel.addView(qrImage, LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER
                bottomMargin = (14 * density).toInt()
            })
            val refresh = Button(this).apply {
                text = "刷新二维码"
                setOnClickListener {
                    when (provider) {
                        "netease" -> startNeteaseQr(qrImage)
                        "bilibili" -> startBilibiliQr(qrImage)
                        "kugou" -> startKugouQr(qrImage)
                    }
                }
            }
            qrPanel.addView(refresh, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER })
            root.addView(qrPanel, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ))
            setContentView(root)
            ViewCompat.requestApplyInsets(root)
            when (provider) {
                "netease" -> startNeteaseQr(qrImage)
                "bilibili" -> startBilibiliQr(qrImage)
                "kugou" -> startKugouQr(qrImage)
            }
            return
        }

        root.addView(status)
        webView = WebView(this)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            if (provider == "qq" || provider == "kugou") {
                userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
            }
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        if (provider == "kugou") webView.addJavascriptInterface(kugouAuthBridge, "QianqianKugouAuth")
        webView.webChromeClient = createLoginWebChromeClient(root)
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val host = uri.host.orEmpty().lowercase()
                return uri.scheme != "https" || !isAllowedHost(host)
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                if (provider == "kugou") installKugouAuthHook(view)
                status.text = if (mode == MODE_QR) "等待扫码确认…登录成功后会自动返回" else "请完成网页登录；也可以点击下方按钮读取登录状态"
                handler.removeCallbacks(poll)
                handler.post(poll)
            }

            override fun onReceivedSslError(view: WebView, errorHandler: SslErrorHandler, error: SslError) {
                errorHandler.cancel()
                status.text = "网页证书校验失败，请检查网络后重试"
            }
        }
        root.addView(webView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        val finishButton = Button(this).apply {
            text = "我已登录，读取 Cookie"
            backgroundTintList = ColorStateList.valueOf(accentColor)
            setTextColor(if (dark) Color.BLACK else Color.WHITE)
            setOnClickListener {
                CookieManager.getInstance().flush()
                captureCookies { cookies ->
                    if (hasLoginCookies(cookies)) returnCookies(cookies)
                    else if (provider == "kugou") {
                        val missing = buildList {
                            if (cookies["token"].isNullOrBlank()) add("token")
                            if (cookies["userid"].isNullOrBlank()) add("userid")
                        }.joinToString("、")
                        status.text = "酷狗网页验证码登录没有取得音乐接口所需的 token/userid（缺少：$missing）。请返回并选择“扫码登录”，使用酷狗 App 官方扫码流程。"
                    } else status.text = "尚未检测到完整登录状态，请确认网页已登录后重试"
                }
            }
        }
        root.addView(finishButton)
        setContentView(root)
        ViewCompat.requestApplyInsets(root)
        webView.loadUrl(loginUrl())
    }

    private fun startNeteaseQr(image: ImageView) {
        qrJob?.cancel()
        qrJob = lifecycleScope.launch {
            status.text = "正在生成网易云登录二维码…"
            try {
                var session = withContext(Dispatchers.IO) { NeteaseApi.createQrSession() }
                image.setImageBitmap(makeQrBitmap("https://music.163.com/login?codekey=" + session.key))
                status.text = "请使用网易云音乐 App 扫描二维码"
                while (isActive && !isFinishing && !returned) {
                    delay(1800L)
                    val result = withContext(Dispatchers.IO) { NeteaseApi.checkQrSession(session) }
                    session = result.first
                    when (result.second) {
                        801 -> status.text = "等待扫码…"
                        802 -> status.text = "已扫码，请在网易云音乐 App 确认登录"
                        803 -> {
                            val accountCookies = NeteaseApi.exportQrLoginCookies(session)
                            if (!accountCookies["MUSIC_U"].isNullOrBlank() || !accountCookies["MUSIC_A"].isNullOrBlank()) {
                                status.text = "登录成功，正在返回账号信息…"
                                returnCookies(accountCookies)
                                return@launch
                            } else {
                                status.text = "已确认登录，但平台未返回完整凭据，请刷新二维码重试"
                            }
                        }
                        800 -> {
                            session = withContext(Dispatchers.IO) { NeteaseApi.createQrSession() }
                            image.setImageBitmap(makeQrBitmap("https://music.163.com/login?codekey=" + session.key))
                            status.text = "二维码已过期，已自动刷新"
                        }
                        else -> status.text = "二维码状态异常（" + result.second + "），请稍后重试"
                    }
                }
            } catch (error: Exception) {
                if (!isFinishing) status.text = error.message ?: "二维码登录失败，请使用手机号密码登录"
            }
        }
    }

    private data class KugouQrSession(val key: String, val cookies: Map<String, String>)

    private data class KugouDevice(val guid: String, val mid: String, val dfid: String)

    private fun md5Hex(value: String): String =
        java.security.MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun getOrRegisterKugouDevice(): KugouDevice {
        val prefs = getSharedPreferences("qianqian_player", MODE_PRIVATE)
        val guid = prefs.getString("kugou_device_guid", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("kugou_device_guid", it).apply()
        }
        val mid = prefs.getString("kugou_device_mid", null) ?: BigInteger(1, java.security.MessageDigest
            .getInstance("MD5").digest(guid.toByteArray(Charsets.UTF_8))).toString().also {
            prefs.edit().putString("kugou_device_mid", it).apply()
        }
        val cachedDfid = prefs.getString("kugou_registered_dfid", null)?.takeIf { it.isNotBlank() }
        if (cachedDfid != null) return KugouDevice(guid, mid, cachedDfid)

        // r_register_dev returns the real device-bound dfid. A random placeholder is used only
        // as the registration request's initial identity, never as the final login dfid.
        val provisionalDfid = md5Hex(guid + System.currentTimeMillis()).uppercase().take(24)
        val dfid = registerKugouDevice(guid, mid, provisionalDfid)
        prefs.edit().putString("kugou_registered_dfid", dfid).apply()
        return KugouDevice(guid, mid, dfid)
    }

    private fun registerKugouDevice(guid: String, mid: String, dfid: String): String {
        val seedChars = "abcdefghijklmnopqrstuvwxyz0123456789"
        val seed = buildString { repeat(6) { append(seedChars[SecureRandom().nextInt(seedChars.length)]) } }
        val digest = md5Hex(seed)
        val aesKey = digest.substring(0, 16).toByteArray(Charsets.UTF_8)
        val aesIv = digest.substring(16, 32).toByteArray(Charsets.UTF_8)
        val devicePayload = JSONObject()
            .put("availableRamSize", 4983533568L).put("availableRomSize", 48114719)
            .put("availableSDSize", 48114717).put("basebandVer", "")
            .put("batteryLevel", 100).put("batteryStatus", 3)
            .put("brand", android.os.Build.BRAND ?: "Android").put("buildSerial", "unknown")
            .put("device", android.os.Build.DEVICE ?: "android").put("imei", guid).put("imsi", "")
            .put("manufacturer", android.os.Build.MANUFACTURER ?: "Android").put("uuid", guid)
            .put("accelerometer", false).put("accelerometerValue", "")
            .put("gravity", false).put("gravityValue", "")
            .put("gyroscope", false).put("gyroscopeValue", "")
            .put("light", false).put("lightValue", "")
            .put("magnetic", false).put("magneticValue", "")
            .put("orientation", false).put("orientationValue", "")
            .put("pressure", false).put("pressureValue", "")
            .put("step_counter", false).put("step_counterValue", "")
            .put("temperature", false).put("temperatureValue", "")
            .toString()
        val aesCipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        aesCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(aesIv))
        val sealedBody = Base64.encodeToString(aesCipher.doFinal(devicePayload.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)

        val publicKeyText = "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDIAG7QOELSYoIJvTFJhMpe1s/gbjDJX51HBNnEl5HXqTW6lQ7LC8jr9fWZTwusknp+sVGzwd40MwP6U5yDE27M/X1+UR4tvOGOqp94TJtQ1EPnWGWXngpeIW5GxoQGao1rmYWAu6oi1z9XkChrsUdC6DJE5E221wf/4WLFxwAtRQIDAQAB"
        val publicKey = KeyFactory.getInstance("RSA").generatePublic(
            X509EncodedKeySpec(Base64.decode(publicKeyText, Base64.DEFAULT))
        )
        val rsaCipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        rsaCipher.init(Cipher.ENCRYPT_MODE, publicKey)
        val rsaPayload = JSONObject().put("aes", seed).put("uid", "").put("token", "").toString()
        val encryptedSeed = rsaCipher.doFinal(rsaPayload.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it) }

        val now = System.currentTimeMillis() / 1000L
        val params = linkedMapOf(
            "dfid" to dfid, "mid" to mid, "uuid" to "-", "appid" to "1005",
            "clientver" to "20489", "clienttime" to now.toString(),
            "part" to "1", "platid" to "1", "p" to encryptedSeed
        )
        val signatureInput = "OIlwieks28dk2k092lksi2UIkp" +
            params.toSortedMap().entries.joinToString("") { "${it.key}=${it.value}" } +
            sealedBody + "OIlwieks28dk2k092lksi2UIkp"
        val signature = md5Hex(signatureInput)
        val query = (params + ("signature" to signature)).entries.joinToString("&") {
            URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
        }
        val endpoint = "https://userservice.kugou.com/risk/v2/r_register_dev?$query"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 12000
            readTimeout = 15000
            setRequestProperty("User-Agent", "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi")
            setRequestProperty("Content-Type", "text/plain")
            setRequestProperty("dfid", dfid)
            setRequestProperty("mid", mid)
            setRequestProperty("clienttime", now.toString())
            setRequestProperty("kg-rc", "1")
            setRequestProperty("kg-thash", "5d816a0")
            setRequestProperty("kg-rec", "1")
            setRequestProperty("kg-rf", "B9EDA08A64250DEFFBCADDEE00F8F25F")
        }
        val encryptedResponse = try {
            connection.outputStream.use { it.write(sealedBody.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { it.readBytes() } ?: byteArrayOf()
            check(code in 200..299 && bytes.isNotEmpty()) {
                "酷狗设备注册失败（HTTP $code）：${bytes.toString(Charsets.UTF_8).take(120)}"
            }
            bytes
        } finally { connection.disconnect() }
        val decrypt = Cipher.getInstance("AES/CBC/PKCS5Padding")
        decrypt.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(aesIv))
        val response = JSONObject(String(decrypt.doFinal(encryptedResponse), Charsets.UTF_8))
        val registered = response.optJSONObject("data")?.optString("dfid").orEmpty()
        check(response.optInt("status", 0) == 1 && registered.isNotBlank()) {
            "酷狗设备注册未成功：${response.optString("error").ifBlank { response.optString("error_message") }.ifBlank { response.toString().take(120) }}"
        }
        return registered
    }

    private fun startKugouQr(image: ImageView) {
        qrJob?.cancel()
        qrJob = lifecycleScope.launch {
            status.text = "正在注册酷狗设备并生成登录二维码…"
            try {
                var session = withContext(Dispatchers.IO) { createKugouQrSession() }
                image.setImageBitmap(makeQrBitmap(
                    "https://h5.kugou.com/apps/loginQRCode/html/index.html?qrcode=" +
                        URLEncoder.encode(session.key, "UTF-8")
                ))
                status.text = "请使用酷狗音乐 App 扫描二维码"
                while (isActive && !isFinishing && !returned) {
                    delay(1600L)
                    val result = withContext(Dispatchers.IO) { pollKugouQrSession(session) }
                    when (result.first) {
                        1 -> status.text = "等待酷狗 App 扫码…"
                        2 -> status.text = "已扫码，请在酷狗音乐 App 确认登录"
                        4 -> {
                            val cookies = result.second
                            if (!cookies["token"].isNullOrBlank() && !cookies["userid"].isNullOrBlank()) {
                                status.text = "酷狗登录成功，正在保存账号凭据…"
                                returnCookies(cookies)
                                return@launch
                            }
                            status.text = "酷狗已确认扫码，但没有返回完整 token/userid，请刷新二维码"
                        }
                        0 -> {
                            session = withContext(Dispatchers.IO) { createKugouQrSession() }
                            image.setImageBitmap(makeQrBitmap(
                                "https://h5.kugou.com/apps/loginQRCode/html/index.html?qrcode=" +
                                    URLEncoder.encode(session.key, "UTF-8")
                            ))
                            status.text = "二维码已过期，已自动刷新"
                        }
                        else -> status.text = "酷狗二维码状态异常（${result.first}），请稍后重试"
                    }
                }
            } catch (error: Exception) {
                if (!isFinishing) status.text = error.message ?: "酷狗二维码登录失败，请重试"
            }
        }
    }

    private fun createKugouQrSession(): KugouQrSession {
        val device = getOrRegisterKugouDevice()
        val now = System.currentTimeMillis() / 1000L
        // appid=1001 is the Android-type QR issuer; 1014 issues web-scoped sessions.
        val params = linkedMapOf(
            "appid" to "1001",
            "type" to "1",
            "plat" to "4",
            "qrcode_txt" to "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=1005&",
            "srcappid" to "2919",
            "dfid" to device.dfid,
            "mid" to device.mid,
            "uuid" to "-",
            "clienttime" to now.toString(),
            "clientver" to "20489"
        )
        val endpoint = kugouWebSignedUrl("https://login-user.kugou.com/v2/qrcode", params)
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 12000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/122.0.0.0 Safari/537.36")
            setRequestProperty("Referer", "https://h5.kugou.com/")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = connection.responseCode
            val raw = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            check(code in 200..299) { "酷狗二维码接口 HTTP $code：${raw.take(160)}" }
            val root = JSONObject(raw)
            val data = root.optJSONObject("data") ?: throw IllegalStateException(
                "酷狗二维码接口未返回数据（error_code=${root.optInt("error_code", -1)}）：${raw.take(180)}"
            )
            val key = data.optString("qrcode").ifBlank { data.optString("key") }
            check(key.isNotBlank()) { "酷狗二维码 key 为空：${raw.take(160)}" }
            val cookies = readSetCookies(connection).toMutableMap().apply {
                put("dfid", device.dfid)
                put("mid", device.mid)
                put("KUGOU_API_MID", device.mid)
                put("KUGOU_API_GUID", device.guid)
            }
            KugouQrSession(key, cookies)
        } finally { connection.disconnect() }
    }

    private fun pollKugouQrSession(session: KugouQrSession): Pair<Int, Map<String, String>> {
        val now = System.currentTimeMillis() / 1000L
        val params = linkedMapOf(
            "plat" to "4",
            "appid" to "1005",
            "srcappid" to "2919",
            "qrcode" to session.key,
            "dev" to "",
            "dfid" to session.cookies["dfid"].orEmpty(),
            "mid" to session.cookies["KUGOU_API_MID"].orEmpty(),
            "uuid" to "-",
            "clienttime" to now.toString(),
            "clientver" to "20489"
        )
        val endpoint = kugouWebSignedUrl("https://login-user.kugou.com/v2/get_userinfo_qrcode", params)
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 12000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/122.0.0.0 Safari/537.36")
            setRequestProperty("Referer", "https://h5.kugou.com/")
            setRequestProperty("Accept", "application/json")
            if (session.cookies.isNotEmpty()) {
                setRequestProperty("Cookie", session.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            }
        }
        return try {
            val code = connection.responseCode
            val raw = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            check(code in 200..299) { "酷狗二维码状态 HTTP $code：${raw.take(160)}" }
            val root = JSONObject(raw)
            val data = root.optJSONObject("data") ?: JSONObject()
            val merged = session.cookies.toMutableMap()
            merged.putAll(readSetCookies(connection))
            val token = data.optString("token")
            val userId = data.optString("userid")
            if (token.isNotBlank()) merged["token"] = token
            if (userId.isNotBlank()) merged["userid"] = userId
            data.optString("dfid").takeIf { it.isNotBlank() }?.let { merged["dfid"] = it }
            data.optString("mid").takeIf { it.isNotBlank() }?.let { merged["KUGOU_API_MID"] = it }
            data.optString("nickname").takeIf { it.isNotBlank() }?.let { merged["nickname"] = it }
            data.optString("vip_token").takeIf { it.isNotBlank() }?.let { merged["vip_token"] = it }
            data.optString("vip_type").takeIf { it.isNotBlank() }?.let { merged["vip_type"] = it }
            data.optInt("status", root.optInt("status", -1)) to merged
        } finally {
            connection.disconnect()
        }
    }

    private fun kugouWebSignedUrl(base: String, params: Map<String, String>): String {
        val salt = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt"
        val canonical = params.entries.map { "${it.key}=${it.value}" }.sorted().joinToString("")
        val signature = md5Hex(salt + canonical + salt)
        val query = (params + ("signature" to signature)).entries.joinToString("&") {
            URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
        }
        return "$base?$query"
    }

    private fun readSetCookies(connection: HttpURLConnection): Map<String, String> {
        val result = linkedMapOf<String, String>()
        connection.headerFields.entries.filter { it.key.equals("Set-Cookie", true) }
            .flatMap { it.value.orEmpty() }.forEach { header ->
                val pair = header.substringBefore(';')
                val index = pair.indexOf('=')
                if (index > 0) result[pair.substring(0, index)] = pair.substring(index + 1)
            }
        return result
    }

    private data class BiliQrSession(val key: String, val url: String)

    private fun startBilibiliQr(image: ImageView) {
        qrJob?.cancel()
        qrJob = lifecycleScope.launch {
            status.text = "正在生成哔哩哔哩登录二维码…"
            try {
                var session = withContext(Dispatchers.IO) { createBiliQrSession() }
                image.setImageBitmap(makeQrBitmap(session.url))
                status.text = "请使用哔哩哔哩 App 扫描二维码"
                while (isActive && !isFinishing && !returned) {
                    delay(1800L)
                    val result = withContext(Dispatchers.IO) { pollBiliQrSession(session.key) }
                    when (result.first) {
                        0 -> {
                            val cookies = result.second
                            if (!cookies["SESSDATA"].isNullOrBlank() && !cookies["DedeUserID"].isNullOrBlank()) {
                                status.text = "登录成功，正在返回账号信息…"
                                returnCookies(cookies)
                                return@launch
                            } else status.text = "扫码成功但未取得完整登录凭据，请刷新二维码"
                        }
                        86038 -> {
                            session = withContext(Dispatchers.IO) { createBiliQrSession() }
                            image.setImageBitmap(makeQrBitmap(session.url))
                            status.text = "二维码已过期，已自动刷新"
                        }
                        86090 -> status.text = "已扫码，请在哔哩哔哩 App 确认登录"
                        86101 -> status.text = "等待扫码…"
                        else -> status.text = "二维码状态异常（" + result.first + "），请稍后重试"
                    }
                }
            } catch (error: Exception) {
                if (!isFinishing) status.text = error.message ?: "哔哩哔哩二维码登录失败"
            }
        }
    }

    private fun createBiliQrSession(): BiliQrSession {
        val connection = (URL("https://passport.bilibili.com/x/passport-login/web/qrcode/generate").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 12000
            setRequestProperty("User-Agent", "Mozilla/5.0 Chrome/124.0.0.0 Safari/537.36")
            setRequestProperty("Referer", "https://www.bilibili.com/")
        }
        return try {
            val root = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val data = root.optJSONObject("data") ?: throw IllegalStateException("哔哩哔哩未返回二维码数据")
            val key = data.optString("qrcode_key")
            val url = data.optString("url")
            if (key.isBlank() || url.isBlank()) throw IllegalStateException("哔哩哔哩二维码参数无效")
            BiliQrSession(key, url)
        } finally { connection.disconnect() }
    }

    private fun pollBiliQrSession(key: String): Pair<Int, Map<String, String>> {
        val endpoint = "https://passport.bilibili.com/x/passport-login/web/qrcode/poll?qrcode_key=" + URLEncoder.encode(key, "UTF-8")
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 12000
            setRequestProperty("User-Agent", "Mozilla/5.0 Chrome/124.0.0.0 Safari/537.36")
            setRequestProperty("Referer", "https://www.bilibili.com/")
        }
        return try {
            val root = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val code = root.optJSONObject("data")?.optInt("code", -1) ?: -1
            val cookies = linkedMapOf<String, String>()
            connection.headerFields.entries.filter { it.key.equals("Set-Cookie", true) }
                .flatMap { it.value.orEmpty() }.forEach { header ->
                    val pair = header.substringBefore(';')
                    val index = pair.indexOf('=')
                    if (index > 0) cookies[pair.substring(0, index)] = pair.substring(index + 1)
                }
            code to cookies
        } finally { connection.disconnect() }
    }

    private fun makeQrBitmap(content: String): Bitmap {
        val hints = mapOf(EncodeHintType.MARGIN to 1)
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 640, 640, hints)
        val bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
        for (x in 0 until 640) for (y in 0 until 640) {
            bitmap.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
        }
        return bitmap
    }

    private fun createLoginWebChromeClient(root: LinearLayout): WebChromeClient =
        object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message
            ): Boolean {
                val popup = WebView(this@PlatformLoginActivity)
                popup.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    javaScriptCanOpenWindowsAutomatically = true
                    setSupportMultipleWindows(true)
                    userAgentString = webView.settings.userAgentString
                }
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true)
                popup.webViewClient = webView.webViewClient
                if (provider == "kugou") popup.addJavascriptInterface(kugouAuthBridge, "QianqianKugouAuth")
                popup.webChromeClient = createLoginWebChromeClient(root)
                popupWebViews += popup
                root.addView(popup, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
                ))
                webView.visibility = android.view.View.GONE
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = popup
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView) {
                runCatching { root.removeView(window) }
                window.stopLoading()
                if (window !== webView && popupWebViews.none { it === window }) popupWebViews += window
                webView.visibility = android.view.View.VISIBLE
                CookieManager.getInstance().flush()
            }
        }

    private fun installKugouAuthHook(target: WebView) {
        val hook = """
            (function() {
              if (window.__qianqianKugouAuthHooked) return;
              window.__qianqianKugouAuthHooked = true;
              function report(text) {
                try {
                  if (typeof text === 'string' && text.length < 250000 &&
                      (/token/i.test(text) || /(userid|user_id)/i.test(text)) &&
                      window.QianqianKugouAuth) {
                    window.QianqianKugouAuth.onAuthPayload(text);
                  }
                } catch (e) {}
              }
              try {
                if (window.fetch) {
                  var oldFetch = window.fetch;
                  window.fetch = function() {
                    return oldFetch.apply(this, arguments).then(function(response) {
                      try { response.clone().text().then(report); } catch (e) {}
                      return response;
                    });
                  };
                }
              } catch (e) {}
              try {
                window.addEventListener('message', function(event) {
                  try {
                    var data = typeof event.data === 'string' ? event.data : JSON.stringify(event.data);
                    report(data);
                  } catch (e) {}
                });
              } catch (e) {}
              try {
                var XHR = window.XMLHttpRequest;
                var oldOpen = XHR.prototype.open;
                var oldSend = XHR.prototype.send;
                XHR.prototype.open = function() {
                  this.__qianqianUrl = arguments[1];
                  return oldOpen.apply(this, arguments);
                };
                XHR.prototype.send = function() {
                  this.addEventListener('load', function() {
                    try { report(this.responseText); } catch (e) {}
                  });
                  return oldSend.apply(this, arguments);
                };
              } catch (e) {}
            })();
        """.trimIndent()
        target.evaluateJavascript(hook, null)
    }

    private fun loginUrl(): String = when (provider) {
        "bilibili" -> "https://passport.bilibili.com/login"
        "qq" -> "https://y.qq.com/n/ryqq/profile"
        "kugou" -> "https://www.kugou.com/"
        else -> "https://music.163.com/#/login"
    }

    private fun isAllowedHost(host: String): Boolean {
        val allowed = when (provider) {
            "bilibili" -> listOf("bilibili.com", "biliapi.net", "hdslb.com", "biliimg.com")
            "qq" -> listOf("qq.com", "gtimg.cn", "qpic.cn", "qlogo.cn", "tenpay.com")
            "kugou" -> listOf("kugou.com", "kugou.net", "kgimg.com", "kugoucdn.com")
            else -> listOf("163.com", "126.net", "163yun.com")
        }
        return allowed.any { host == it || host.endsWith(".$it") }
    }

    private fun readCookies(): Map<String, String> {
        val urls = when (provider) {
            "bilibili" -> listOf("https://www.bilibili.com", "https://passport.bilibili.com", "https://api.bilibili.com")
            "qq" -> listOf("https://y.qq.com", "https://u.y.qq.com", "https://graph.qq.com", "https://ssl.ptlogin2.qq.com")
            "kugou" -> listOf("https://www.kugou.com", "https://kugou.com", "https://login.kugou.com", "https://passport.kugou.com", "https://login-user.kugou.com", "http://login-user.kugou.com", "https://login.user.kugou.com", "http://login.user.kugou.com", "https://loginserviceretry.kugou.com", "https://user.kugou.com", "https://fanxing.kugou.com", "https://h5.kugou.com", "https://gateway.kugou.com", "https://m.kugou.com", "https://web.kugou.com")
            else -> listOf("https://music.163.com", "https://st.music.163.com", "https://interface.music.163.com")
        }
        val result = linkedMapOf<String, String>()
        urls.forEach { url ->
            CookieManager.getInstance().getCookie(url)?.split(';')?.forEach { part ->
                val index = part.indexOf('=')
                if (index > 0) {
                    val key = part.substring(0, index).trim()
                    val value = part.substring(index + 1).trim()
                    if (key.isNotBlank() && value.isNotBlank()) result[key] = value
                }
            }
        }
        if (provider == "kugou") {
            fun findCookie(vararg names: String): String? {
                for (name in names) {
                    result.entries.firstOrNull { it.key.equals(name, true) && it.value.isNotBlank() }
                        ?.value?.let { return it }
                }
                return null
            }
            findCookie("token", "access_token", "accessToken", "KUGOU_API_TOKEN", "kg_token", "kgToken")
                ?.let { result["token"] = it }
            findCookie("userid", "user_id", "userId", "userID", "uid", "KUGOU_API_USERID", "kg_userid")
                ?.let { result["userid"] = it }
            findCookie("dfid", "DFID")?.let { result["dfid"] = it }
            findCookie("mid", "KUGOU_API_MID")?.let { result["KUGOU_API_MID"] = it }
        }
        return result
    }

    private fun captureCookies(callback: (Map<String, String>) -> Unit) {
        val merged = readCookies().toMutableMap()
        if (provider != "kugou") {
            callback(merged)
            return
        }
        val views = (listOf(webView) + popupWebViews.filter { it.url != null }).distinct()
        val script = """
            (function() {
              var out = {};
              function collect(w, depth) {
                if (!w || depth > 4) return;
                ['localStorage','sessionStorage'].forEach(function(storeName) {
                  try {
                    var store = w[storeName];
                    for (var i = 0; i < store.length; i++) {
                      var key = store.key(i);
                      if (!key) continue;
                      var value = store.getItem(key);
                      if (value) out[key] = value;
                    }
                  } catch (e) {}
                });
                try {
                  (w.document.cookie || '').split(';').forEach(function(part) {
                    var p = part.trim(), n = p.indexOf('=');
                    if (n > 0) out[p.substring(0,n)] = p.substring(n+1);
                  });
                } catch (e) {}
                ['__INITIAL_STATE__','__NUXT__','__NEXT_DATA__','userInfo','userData'].forEach(function(key) {
                  try { if (w[key]) out[key] = JSON.stringify(w[key]); } catch (e) {}
                });
                try {
                  for (var j = 0; j < w.frames.length; j++) collect(w.frames[j], depth + 1);
                } catch (e) {}
              }
              collect(window, 0);
              return JSON.stringify(out);
            })();
        """.trimIndent()

        fun mergeStorage(encoded: String?) {
            runCatching {
                val decoded = org.json.JSONTokener(encoded ?: "null").nextValue() as? String
                val storage = decoded?.let { JSONObject(it) } ?: JSONObject()
                fun flatten(value: Any?, key: String) {
                    when (value) {
                        is JSONObject -> {
                            val iterator = value.keys()
                            while (iterator.hasNext()) {
                                val child = iterator.next()
                                flatten(value.opt(child), child)
                            }
                        }
                        is org.json.JSONArray -> {
                            for (index in 0 until value.length()) flatten(value.opt(index), key)
                        }
                        is String -> {
                            val trimmed = value.trim()
                            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                                val nested = runCatching { org.json.JSONTokener(trimmed).nextValue() }.getOrNull()
                                if (nested is JSONObject || nested is org.json.JSONArray) {
                                    flatten(nested, key)
                                    return
                                }
                            }
                            if (key.isNotBlank() && trimmed.isNotBlank()) merged[key] = trimmed
                        }
                        else -> if (value != null && key.isNotBlank()) merged[key] = value.toString()
                    }
                }
                flatten(storage, "storage")
            }
        }

        fun finishCapture() {
            interceptedKugouAuthPayloads.forEachIndexed { index, payload ->
                mergeStorage(JSONObject.quote(JSONObject().put("login_response_$index", payload).toString()))
            }
            fun find(vararg names: String): String? {
                for (name in names) {
                    merged.entries.firstOrNull { it.key.equals(name, true) }?.value
                        ?.takeIf { it.isNotBlank() }?.let { return it }
                }
                return null
            }
            find("token", "access_token", "accessToken", "KUGOU_API_TOKEN", "kg_token", "kgToken")?.let { merged["token"] = it }
            find("userid", "user_id", "userId", "userID", "uid", "KUGOU_API_USERID", "kg_userid")?.let { merged["userid"] = it }
            find("dfid", "DFID")?.let { merged["dfid"] = it }
            find("mid", "KUGOU_API_MID")?.let { merged["KUGOU_API_MID"] = it }
            callback(merged)
        }

        fun readView(index: Int) {
            if (index >= views.size) {
                finishCapture()
                return
            }
            views[index].evaluateJavascript(script) { encoded ->
                mergeStorage(encoded)
                readView(index + 1)
            }
        }
        readView(0)
    }

    private fun hasLoginCookies(cookies: Map<String, String>): Boolean = when (provider) {
        "bilibili" -> !cookies["SESSDATA"].isNullOrBlank() && !cookies["DedeUserID"].isNullOrBlank()
        "qq" -> (!cookies["uin"].isNullOrBlank() || !cookies["wxuin"].isNullOrBlank()) &&
            (!cookies["qm_keyst"].isNullOrBlank() || !cookies["qqmusic_key"].isNullOrBlank() || !cookies["music_key"].isNullOrBlank())
        "kugou" -> !cookies["token"].isNullOrBlank() && !cookies["userid"].isNullOrBlank()
        else -> !cookies["MUSIC_U"].isNullOrBlank() || !cookies["MUSIC_A"].isNullOrBlank()
    }

    private fun returnCookies(cookies: Map<String, String>) {
        if (returned) return
        returned = true
        handler.removeCallbacks(poll)
        val json = JSONObject().apply { cookies.forEach { (key, value) -> put(key, value) } }
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_PROVIDER, provider).putExtra(EXTRA_COOKIES, json.toString()))
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        qrJob?.cancel()
        popupWebViews.toList().forEach { popup ->
            (popup.parent as? ViewGroup)?.removeView(popup)
            popup.stopLoading()
            popup.destroy()
        }
        popupWebViews.clear()
        if (::webView.isInitialized) {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }
}
