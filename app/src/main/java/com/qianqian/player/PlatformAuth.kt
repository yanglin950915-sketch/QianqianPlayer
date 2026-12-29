package com.qianqian.player

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class PlatformAccountState(
    val providerId: String,
    val accountName: String?,
    val loggedIn: Boolean,
    val detail: String
)

/** Platform cookies are encrypted with an Android Keystore AES-GCM key. */
object PlatformAuthStore {
    private const val PREFS = "platform_auth_secure"
    private const val KEY_ALIAS = "qianqian_platform_cookie_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun save(context: Context, provider: String, cookies: Map<String, String>, accountName: String) {
        val json = JSONObject()
        cookies.forEach { (key, value) -> if (key.isNotBlank() && value.isNotBlank()) json.put(key, value) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("cookie_$provider", encrypt(json.toString()))
            .putString("name_$provider", accountName)
            .putLong("saved_$provider", System.currentTimeMillis())
            .apply()
    }

    fun cookies(context: Context, provider: String): Map<String, String> {
        val encrypted = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("cookie_$provider", null)
            ?: return emptyMap()
        return runCatching {
            val json = JSONObject(decrypt(encrypted))
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    put(key, json.optString(key))
                }
            }
        }.getOrElse { emptyMap() }
    }

    fun state(context: Context, provider: String): PlatformAccountState {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cookies = cookies(context, provider)
        val name = prefs.getString("name_$provider", null)
        val validKeys = when (provider) {
            "netease" -> !cookies["MUSIC_U"].isNullOrBlank() || !cookies["MUSIC_A"].isNullOrBlank()
            "bilibili" -> !cookies["SESSDATA"].isNullOrBlank() && !cookies["DedeUserID"].isNullOrBlank()
            "qq" -> (!cookies["uin"].isNullOrBlank() || !cookies["wxuin"].isNullOrBlank()) &&
                (!cookies["qm_keyst"].isNullOrBlank() || !cookies["qqmusic_key"].isNullOrBlank() || !cookies["music_key"].isNullOrBlank())
            "kugou" -> !cookies["token"].isNullOrBlank() && !cookies["userid"].isNullOrBlank()
            else -> false
        }
        return PlatformAccountState(provider, name, validKeys && !name.isNullOrBlank(), if (validKeys) "凭据已保存" else "未登录")
    }

    fun logout(context: Context, provider: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("cookie_$provider").remove("name_$provider").remove("saved_$provider").apply()
    }

    fun parseCookieHeader(raw: String): Map<String, String> = raw
        .lineSequence().flatMap { it.split(';').asSequence() }
        .mapNotNull { part ->
            val index = part.indexOf('=')
            if (index <= 0) null else {
                val key = part.substring(0, index).trim()
                val value = part.substring(index + 1).trim()
                if (key.isBlank() || value.isBlank()) null else key to value
            }
        }.toMap(LinkedHashMap())

    fun validate(provider: String, cookies: Map<String, String>): String {
        if (provider == "qq") {
            val uin = cookies["uin"]?.takeIf { it.isNotBlank() } ?: cookies["wxuin"].orEmpty()
            require(uin.isNotBlank() && (!cookies["qm_keyst"].isNullOrBlank() ||
                !cookies["qqmusic_key"].isNullOrBlank() || !cookies["music_key"].isNullOrBlank())) {
                "QQ 音乐登录凭据不完整，需要账号标识和音乐授权 Key。"
            }
            return cookies.entries.firstOrNull { it.key.startsWith("ptnick", true) }?.value?.takeIf { it.isNotBlank() }
                ?: "QQ 音乐用户 $uin"
        }
        if (provider == "kugou") {
            require(!cookies["token"].isNullOrBlank() && !cookies["userid"].isNullOrBlank()) {
                "酷狗音乐登录凭据不完整，需要 token 和 userid。"
            }
            return cookies["nickname"]?.takeIf { it.isNotBlank() } ?: "酷狗音乐用户 ${cookies["userid"]}"
        }
        val required = when (provider) {
            "netease" -> !cookies["MUSIC_U"].isNullOrBlank() || !cookies["MUSIC_A"].isNullOrBlank()
            "bilibili" -> !cookies["SESSDATA"].isNullOrBlank() && !cookies["DedeUserID"].isNullOrBlank()
            else -> false
        }
        require(required) { "Cookie 不完整，请确认已在对应平台登录。" }
        val endpoint = when (provider) {
            "netease" -> "https://music.163.com/api/nuser/account/get"
            "bilibili" -> "https://api.bilibili.com/x/web-interface/nav"
            else -> error("不支持的平台")
        }
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 12000
            setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
            setRequestProperty("Referer", if (provider == "bilibili") "https://www.bilibili.com/" else "https://music.163.com/")
        }
        return try {
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            if (provider == "bilibili") {
                val data = root.optJSONObject("data") ?: JSONObject()
                require(root.optInt("code", -1) == 0 && data.optBoolean("isLogin")) { "哔哩哔哩登录校验失败，Cookie 可能已过期。" }
                data.optString("uname").ifBlank { "哔哩哔哩用户" }
            } else {
                require(root.optInt("code", -1) == 200) { "网易云音乐登录校验失败，Cookie 可能已过期。" }
                val profile = root.optJSONObject("profile")
                profile?.optString("nickname")?.takeIf { it.isNotBlank() }
                    ?: root.optJSONObject("account")?.optString("id")?.let { "网易云用户 $it" }
                    ?: "网易云音乐用户"
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val parts = value.split(':', limit = 2)
        require(parts.size == 2)
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val encrypted = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }
}
