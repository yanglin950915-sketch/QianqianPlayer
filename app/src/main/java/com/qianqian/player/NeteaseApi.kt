package com.qianqian.player

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** NetEase WebAPI adapter. Passwords are used in memory only and are never persisted. */
object NeteaseApi {
    private const val ORIGIN = "https://music.163.com"
    private const val PRESET_KEY = "0CoJUm6Qyw8W8jud"
    private const val IV = "0102030405060708"
    private const val EAPI_KEY = "e82ckenh8dichen8"
    private const val EAPI_MARK = "36cd479b6b5"
    private const val DEVICE_COOKIE = "deviceId"
    private const val PC_APP_VERSION = "3.1.17.204416"
    private const val PC_OS_VERSION = "Microsoft-Windows-10-Professional-build-19045-64bit"
    private const val PUBLIC_KEY = "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDgtQn2JZ34ZC28NWYpAUd98iZ37BUrX/aKzmFbt7clFSs6sXqHauqKWqdtLkF2KexO40H1YTX8z2lSgBBOAxLsvaklV8k4cBFK9snQXE9/DDaFt6Rr7iVZMldczhC0JNgTz+SHXT6CBHuX3e9SdB1Ua44oncaTWz7OBGLbCiK45wIDAQAB"
    private val random = SecureRandom()
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36"

    data class LoginResult(val cookies: Map<String, String>, val accountName: String)
    data class QrSession(val key: String, val cookies: Map<String, String>, val deviceId: String)

    fun createQrSession(): QrSession {
        val deviceId = buildString(52) {
            val alphabet = "0123456789ABCDEF"
            repeat(52) { append(alphabet[random.nextInt(alphabet.length)]) }
        }
        val deviceCookies = mapOf(
            "os" to "pc", "appver" to PC_APP_VERSION, "osver" to PC_OS_VERSION,
            "channel" to "netease", DEVICE_COOKIE to deviceId, "versioncode" to "140",
            "resolution" to "1920x1080"
        )
        val now = System.currentTimeMillis()
        val header = JSONObject(deviceCookies).put("mobilename", "").put("buildver", (now / 1000L).toString())
            .put("__csrf", "").put("requestId", now.toString() + "_" + (now % 1000L).toString().padStart(4, '0'))
        val response = postEApi("/eapi/login/qrcode/unikey", JSONObject().put("type", 3).put("header", header), deviceCookies)
        val key = response.body.optString("unikey").ifBlank { throw IllegalStateException("网易云客户端二维码生成失败") }
        return QrSession(key, deviceCookies + response.cookies, deviceId)
    }

    fun exportQrLoginCookies(session: QrSession): Map<String, String> {
        val deviceNames = setOf("os", "appver", "osver", "channel", DEVICE_COOKIE, "versioncode", "resolution")
        return session.cookies.filterKeys { it !in deviceNames }
    }

    fun checkQrSession(session: QrSession): Pair<QrSession, Int> {
        val now = System.currentTimeMillis()
        val header = JSONObject(session.cookies.filterKeys { it != "MUSIC_U" && it != "MUSIC_A" })
            .put("mobilename", "").put("buildver", (now / 1000L).toString())
            .put("__csrf", "").put("requestId", now.toString() + "_" + (now % 1000L).toString().padStart(4, '0'))
        val response = postEApi(
            "/eapi/login/qrcode/client/login",
            JSONObject().put("key", session.key).put("type", 3).put("header", header),
            session.cookies
        )
        val cookies = session.cookies.toMutableMap().apply { putAll(response.cookies) }
        response.body.optJSONObject("cookie")?.let { obj ->
            val keys = obj.keys()
            while (keys.hasNext()) { val key = keys.next(); cookies[key] = obj.optString(key) }
        }
        val cleanCookies = cookies.filterKeys { it !in setOf("os", "appver", "osver", "channel", DEVICE_COOKIE, "versioncode", "resolution") }
        return QrSession(session.key, cleanCookies + session.cookies.filterKeys { it in setOf("os", "appver", "osver", "channel", DEVICE_COOKIE, "versioncode", "resolution") }, session.deviceId) to response.body.optInt("code", -1)
    }

    fun loginWithPhonePassword(
        phone: String,
        password: String,
        countryCode: String = "86",
        checkToken: String = "",
        deviceCookies: Map<String, String> = emptyMap()
    ): LoginResult {
        val digits = phone.filter(Char::isDigit)
        val countryDigits = countryCode.filter(Char::isDigit).ifBlank { "86" }
        require(countryDigits.length in 1..4 && digits.length in 4..15) { "请输入有效的国家区号和手机号" }
        if (countryDigits == "86") require(digits.length == 11 && digits.startsWith("1")) { "中国大陆手机号应为 11 位" }
        require(password.isNotBlank()) { "请输入密码" }
        val payload = JSONObject().put("phone", digits).put("password", md5(password)).put("rememberLogin", "true")
            .put("checkToken", checkToken.ifBlank { UUID.randomUUID().toString().replace("-", "") })
        if (countryDigits != "86") payload.put("countrycode", countryDigits)
        val response = postWeApi("/weapi/w/login/cellphone", payload, deviceCookies)
        val statusCode = response.body.optInt("code", -1)
        if (statusCode != 200) {
            val message = response.body.optString("message").ifBlank { response.body.optString("msg") }
            throw IllegalStateException("网易云登录失败（" + statusCode + "）" + if (message.isBlank()) "；如提示风控/验证，请改用扫码登录" else "：" + message)
        }
        val cookies = response.cookies.toMutableMap()
        if (cookies["MUSIC_U"].isNullOrBlank() && cookies["MUSIC_A"].isNullOrBlank()) {
            throw IllegalStateException("网易云未返回有效登录凭据，请改用扫码登录")
        }
        val name = response.body.optJSONObject("profile")?.optString("nickname").orEmpty()
            .ifBlank { response.body.optJSONObject("account")?.optString("id").orEmpty() }
            .ifBlank { "网易云用户 · " + digits.takeLast(4) }
        return LoginResult(cookies, name)
    }

    fun recommendedPlaylists(cookieMap: Map<String, String> = emptyMap()): List<OnlinePlaylist> {
        val response = postWeApi("/weapi/personalized/playlist", JSONObject().put("limit", 30).put("n", 100).put("total", true), cookieMap).body
        val items = response.optJSONArray("result") ?: response.optJSONArray("recommend") ?: return emptyList()
        return buildList {
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val id = item.optLong("id", 0L)
                val title = item.optString("name")
                if (id <= 0L || title.isBlank()) continue
                add(OnlinePlaylist(
                    id = id.toString(), title = title,
                    creator = item.optJSONObject("creator")?.optString("nickname").orEmpty(),
                    coverUrl = item.optString("picUrl").ifBlank { item.optString("coverImgUrl") }.replaceFirst("http://", "https://"),
                    trackCount = item.optInt("trackCount", item.optInt("trackNumber", 0)),
                    source = OnlineMusicRepository.PROVIDER_NETEASE
                ))
            }
        }
    }

    /** Logged-in user's own and collected playlists for the playback sidebar. */
    fun userPlaylists(cookieMap: Map<String, String>): List<OnlinePlaylist> {
        val musicU = cookieMap.entries.firstOrNull { it.key.equals("MUSIC_U", true) }?.value
        val musicA = cookieMap.entries.firstOrNull { it.key.equals("MUSIC_A", true) }?.value
        require(!musicU.isNullOrBlank() || !musicA.isNullOrBlank()) {
            "网易云登录凭据中缺少 MUSIC_U/MUSIC_A，请重新登录"
        }
        val cookieHeader = cookieMap.entries
            .filter { it.key.isNotBlank() && it.value.isNotBlank() }
            .joinToString("; ") { "${it.key}=${it.value}" }

        // Use the same account endpoint as login validation first. Some account
        // sessions no longer return profile from the encrypted /weapi endpoint.
        fun readAccount(url: String, post: Boolean): JSONObject {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = if (post) "POST" else "GET"
                connectTimeout = 10000
                readTimeout = 15000
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Referer", ORIGIN + "/")
                setRequestProperty("Accept", "application/json, text/plain, */*")
                setRequestProperty("Cookie", cookieHeader)
                if (post) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                }
            }
            return try {
                if (post) {
                    val payload = JSONObject()
                    val encrypted = encryptWeApi(payload.toString())
                    val body = "params=" + enc(encrypted.first) + "&encSecKey=" + enc(encrypted.second)
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                require(status in 200..299) { "网易云账号接口 HTTP $status" }
                JSONObject(raw)
            } finally {
                connection.disconnect()
            }
        }

        val account = runCatching {
            readAccount("https://music.163.com/api/nuser/account/get", false)
        }.recoverCatching {
            readAccount(ORIGIN + "/weapi/nuser/account/get", true)
        }.getOrElse { throw IllegalStateException("读取网易云账号信息失败：${it.message ?: "账号接口异常"}") }
        val accountCode = account.optInt("code", 200)
        require(accountCode == 200) {
            "网易云账号校验失败（${accountCode}）：${account.optString("message").ifBlank { account.optString("msg") }.ifBlank { "Cookie 可能已失效" }}"
        }
        val uid = account.optJSONObject("profile")?.optLong("userId", 0L)?.takeIf { it > 0L }
            ?: account.optJSONObject("account")?.optLong("id", 0L)?.takeIf { it > 0L }
            ?: throw IllegalStateException("网易云已登录，但账号接口没有返回用户 ID")

        val items = linkedMapOf<Long, JSONObject>()
        val pageSize = 100
        var offset = 0
        while (offset < 10000) {
            val response = postWeApi(
                "/weapi/user/playlist",
                JSONObject().put("uid", uid).put("limit", pageSize).put("offset", offset).put("includeVideo", true),
                cookieMap
            ).body
            val responseCode = response.optInt("code", 200)
            require(responseCode == 200) {
                "读取网易云个人歌单失败（${responseCode}）：${response.optString("message").ifBlank { response.optString("msg") }.ifBlank { "接口拒绝请求" }}"
            }
            val page = response.optJSONArray("playlist")
                ?: throw IllegalStateException("网易云歌单接口未返回 playlist 字段")
            for (i in 0 until page.length()) {
                val item = page.optJSONObject(i) ?: continue
                val id = item.optLong("id", 0L)
                if (id > 0L) items[id] = item
            }
            if (page.length() < pageSize) break
            offset += page.length()
        }
        return buildList {
            for (item in items.values) {
                val id = item.optLong("id", 0L)
                val title = item.optString("name")
                if (id <= 0L || title.isBlank()) continue
                add(OnlinePlaylist(
                    id = id.toString(),
                    title = title,
                    creator = item.optJSONObject("creator")?.optString("nickname").orEmpty(),
                    coverUrl = item.optString("coverImgUrl").ifBlank { item.optString("picUrl") }.replaceFirst("http://", "https://"),
                    trackCount = item.optInt("trackCount", 0),
                    source = OnlineMusicRepository.PROVIDER_NETEASE
                ))
            }
        }
    }

    fun addTrackToPlaylist(playlistId: String, songId: String, cookieMap: Map<String, String>) {
        require(cookieMap["MUSIC_U"].isNullOrBlank().not() || cookieMap["MUSIC_A"].isNullOrBlank().not()) { "请先登录网易云音乐账号" }
        require(playlistId.toLongOrNull()?.let { it > 0L } == true && songId.toLongOrNull()?.let { it > 0L } == true) { "在线歌单或音乐 ID 无效" }
        val payload = JSONObject().put("op", "add").put("pid", playlistId).put("trackIds", JSONArray().put(songId).toString())
        val response = postWeApi("/weapi/playlist/manipulate/tracks", payload, cookieMap).body
        require(response.optInt("code", -1) == 200) { response.optString("message").ifBlank { "网易云音乐添加音乐失败" } }
    }

    // 首页榜单与雷达使用网易云公开歌单 ID，保留平台原始音乐 ID 供后续音频解析。
    fun radarTracks(cookieMap: Map<String, String> = emptyMap()): List<Track> =
        playlistTracks("3136952023", cookieMap).map { it.copy(folder = "网易云音乐 · 雷达") }

    fun hotRankTracks(cookieMap: Map<String, String> = emptyMap()): List<Track> =
        playlistTracks("3778678", cookieMap).map { it.copy(folder = "网易云音乐 · 热歌榜") }

    fun newRankTracks(cookieMap: Map<String, String> = emptyMap()): List<Track> =
        playlistTracks("3779629", cookieMap).map { it.copy(folder = "网易云音乐 · 新歌榜") }

    fun playlistTracks(playlistId: String, cookieMap: Map<String, String> = emptyMap()): List<Track> {
        val response = postWeApi("/weapi/v6/playlist/detail", JSONObject().put("id", playlistId).put("n", 100).put("s", 8), cookieMap).body
        val playlist = response.optJSONObject("playlist") ?: return emptyList()
        val initialSongs = playlist.optJSONArray("tracks") ?: JSONArray()
        val trackIds = playlist.optJSONArray("trackIds")
        // Playlist detail deliberately returns only a short preview in "tracks";
        // trackIds contains the complete ordered playlist. Fetch song metadata in
        // bounded batches, then restore the playlist's original order.
        val songs = if (trackIds != null && trackIds.length() > initialSongs.length()) {
            val ids = (0 until trackIds.length()).mapNotNull { index ->
                trackIds.optJSONObject(index)?.optLong("id")?.takeIf { it > 0L }
            }
            val detailsById = mutableMapOf<Long, JSONObject>()
            for (batch in ids.chunked(100)) {
                val idArray = JSONArray().apply { batch.forEach { put(it) } }
                val songObjects = JSONArray().apply {
                    batch.forEach { put(JSONObject().put("id", it)) }
                }
                val payload = JSONObject().put("c", songObjects.toString()).put("ids", idArray.toString())
                val details = runCatching {
                    postWeApi("/weapi/v3/song/detail", payload, cookieMap).body.optJSONArray("songs")
                }.getOrNull()?.takeIf { it.length() > 0 }
                    ?: requestSongDetails(ids = batch, cookieMap = cookieMap)
                    ?: continue
                for (i in 0 until details.length()) {
                    val song = details.optJSONObject(i) ?: continue
                    val id = song.optLong("id", 0L)
                    if (id > 0L) detailsById[id] = song
                }
            }
            JSONArray().apply {
                ids.forEach { id -> detailsById[id]?.let { put(it) } }
                // Preserve any preview-only records if an upstream detail batch failed.
                for (i in 0 until initialSongs.length()) {
                    val song = initialSongs.optJSONObject(i) ?: continue
                    val id = song.optLong("id", 0L)
                    if (id > 0L && !detailsById.containsKey(id)) put(song)
                }
            }
        } else initialSongs
        return buildList {
            for (i in 0 until songs.length()) {
                val song = songs.optJSONObject(i) ?: continue
                val id = song.optLong("id", 0L)
                val title = song.optString("name").takeIf { it.isNotBlank() } ?: continue
                val artists = song.optJSONArray("ar") ?: song.optJSONArray("artists")
                val artist = (0 until (artists?.length() ?: 0)).mapNotNull { artists?.optJSONObject(it)?.optString("name") }
                    .filter { it.isNotBlank() }.joinToString("/")
                val album = song.optJSONObject("al") ?: song.optJSONObject("album")
                val rawDuration = song.optLong("dt", song.optLong("duration", 0L))
                val duration = if (rawDuration in 1L..9999L) rawDuration * 1000L else rawDuration
                add(Track(
                    id = -2_000_000_000_000L - id, title = title,
                    artist = artist.ifBlank { "未知歌手" },
                    album = album?.optString("name").orEmpty().ifBlank { "网易云音乐" },
                    folder = "在线歌单 · 网易云音乐", duration = duration,
                    uri = Uri.parse(ORIGIN + "/song/media/outer/url?id=" + id + ".mp3"),
                    artworkUrl = album?.optString("picUrl")?.replaceFirst("http://", "https://"),
                    source = OnlineMusicRepository.PROVIDER_NETEASE, sourceId = id.toString()
                ))
            }
        }
    }

    private fun requestSongDetails(ids: List<Long>, cookieMap: Map<String, String>): JSONArray? {
        if (ids.isEmpty()) return JSONArray()
        val encodedIds = URLEncoder.encode(JSONArray().apply { ids.forEach { put(it) } }.toString(), "UTF-8")
        val connection = (URL("$ORIGIN/api/song/detail?ids=$encodedIds").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Referer", "$ORIGIN/")
            if (cookieMap.isNotEmpty()) {
                setRequestProperty("Cookie", cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" })
            }
        }
        return try {
            if (connection.responseCode !in 200..299) null
            else JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }).optJSONArray("songs")
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    fun search(query: String, cookieMap: Map<String, String> = emptyMap()): List<Track> {
        if (query.isBlank()) return emptyList()
        val payload = JSONObject().put("s", query).put("type", 1).put("limit", 50).put("offset", 0).put("total", true)
        val response = postWeApi("/weapi/cloudsearch/get/web", payload, cookieMap).body
        val songs = response.optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        return buildList {
            for (i in 0 until songs.length()) {
                val song = songs.optJSONObject(i) ?: continue
                val id = song.optLong("id", 0L)
                val title = song.optString("name").takeIf { it.isNotBlank() } ?: continue
                val artists = song.optJSONArray("ar") ?: song.optJSONArray("artists")
                val artist = (0 until (artists?.length() ?: 0)).mapNotNull { artists?.optJSONObject(it)?.optString("name") }
                    .filter { it.isNotBlank() }.joinToString("/")
                val album = song.optJSONObject("al") ?: song.optJSONObject("album")
                val albumName = album?.optString("name").orEmpty()
                val cover = album?.optString("picUrl")?.replaceFirst("http://", "https://")
                val rawDuration = song.optLong("dt", song.optLong("duration", 0L))
                val duration = if (rawDuration in 1L..9999L) rawDuration * 1000L else rawDuration
                add(Track(
                    id = -2_000_000_000_000L - id,
                    title = title,
                    artist = artist.ifBlank { "未知歌手" },
                    album = albumName.ifBlank { "网易云音乐" },
                    folder = "在线曲库 · 网易云音乐",
                    duration = duration,
                    uri = Uri.parse(ORIGIN + "/song/media/outer/url?id=" + id + ".mp3"),
                    artworkUrl = cover,
                    source = "网易云音乐",
                    sourceId = id.toString()
                ))
            }
        }
    }

    /**
     * Match a local file against NetEase Cloud Music's song catalog.
     *
     * NetEase's documented /search/match route belongs to the separate
     * NeteaseCloudMusicApi Node service and requires title/album/artist/duration/md5.
     * This Android client talks to NetEase's encrypted web API directly, so it performs
     * the same metadata-and-duration validation against cloudsearch results locally.
     */
    fun matchLocalTrack(
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        cookieMap: Map<String, String> = emptyMap()
    ): Track? {
        if (title.isBlank()) return null
        val query = listOf(title, artist, album).filter { it.isNotBlank() }.joinToString(" ")
        val wantedTitle = normalizeMatchText(title)
        val wantedArtist = normalizeMatchText(artist)
        val wantedAlbum = normalizeMatchText(album)
        val candidates = search(query, cookieMap)
        val ranked = candidates.mapNotNull { candidate ->
            val candidateTitle = normalizeMatchText(candidate.title)
            val candidateArtist = normalizeMatchText(candidate.artist)
            val candidateAlbum = normalizeMatchText(candidate.album)
            if (candidateTitle.isBlank() || candidateTitle != wantedTitle &&
                !candidateTitle.contains(wantedTitle) && !wantedTitle.contains(candidateTitle)) return@mapNotNull null
            var score = when {
                candidateTitle == wantedTitle -> 6
                candidateTitle.contains(wantedTitle) || wantedTitle.contains(candidateTitle) -> 3
                else -> 0
            }
            if (wantedArtist.isNotBlank()) {
                score += when {
                    candidateArtist == wantedArtist -> 4
                    candidateArtist.contains(wantedArtist) || wantedArtist.contains(candidateArtist) -> 2
                    else -> -3
                }
            }
            if (wantedAlbum.isNotBlank()) {
                score += when {
                    candidateAlbum == wantedAlbum -> 3
                    candidateAlbum.contains(wantedAlbum) || wantedAlbum.contains(candidateAlbum) -> 1
                    else -> -1
                }
            }
            if (durationMs > 0L && candidate.duration > 0L) {
                val delta = kotlin.math.abs(candidate.duration - durationMs)
                score += when {
                    delta <= 2500L -> 3
                    delta <= 6000L -> 2
                    delta <= 12000L -> 1
                    delta > 30000L -> -3
                    else -> 0
                }
            }
            candidate to score
        }.sortedByDescending { it.second }
        val best = ranked.firstOrNull() ?: return null
        val secondScore = ranked.getOrNull(1)?.second ?: Int.MIN_VALUE
        // Require a strong title match and either a clear score or a close second place
        // with matching duration/artist. Never fill fields from a weak guess.
        if (best.second < 8 || (secondScore != Int.MIN_VALUE && best.second - secondScore < 2)) return null
        return best.first
    }

    private fun normalizeMatchText(value: String): String =
        value.lowercase().replace(Regex("[\\p{P}\\s·・、，。！？：；（）【】《》「」『』_-]"), "")

    fun resolvePlaybackUrls(
        ids: List<String>,
        cookieMap: Map<String, String>,
        preferredQuality: String = "exhigh"
    ): Map<String, String> {
        if (ids.isEmpty()) return emptyMap()

        // Start at the user's preferred quality and fall back only when a track/account
        // cannot provide it. This keeps the choice meaningful without breaking queues.
        val distinctIds = ids.distinct()
        val resolved = linkedMapOf<String, String>()
        val qualityOrder = listOf("exhigh", "higher", "standard", "lower")
        val selectedQuality = preferredQuality.takeIf { it in qualityOrder } ?: "exhigh"
        val qualityFallbackOrder = qualityOrder.drop(qualityOrder.indexOf(selectedQuality))

        for (quality in qualityFallbackOrder) {
            val pendingIds = distinctIds.filterNot { it in resolved }
            if (pendingIds.isEmpty()) break

            val payload = JSONObject()
                .put("ids", JSONArray(pendingIds).toString())
                .put("level", quality)
                .put("encodeType", "mp3")
            val response = postWeApi("/weapi/song/enhance/player/url/v1", payload, cookieMap).body
            val data = response.optJSONArray("data") ?: continue

            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val id = item.optLong("id", 0L).toString()
                val rawUrl = item.opt("url")
                val url = rawUrl?.takeIf { it != JSONObject.NULL }?.toString()?.trim()
                // A preview URL is not a successful full-track resolution. Do not
                // silently queue it as the final result.
                val preview = item.opt("freeTrialInfo")?.let { it != JSONObject.NULL } == true
                if (id in pendingIds && !preview &&
                    (url?.startsWith("https://", true) == true || url?.startsWith("http://", true) == true)
                ) {
                    resolved[id] = url!!
                }
            }
        }
        return resolved
    }

    private data class HttpResult(val body: JSONObject, val cookies: Map<String, String>)

    private fun postEApi(path: String, payload: JSONObject, cookies: Map<String, String>): HttpResult {
        val json = payload.toString()
        val apiPath = path.replaceFirst("/eapi", "/api")
        val digest = md5("nobody" + apiPath + "use" + json + "md5forencrypt")
        val message = apiPath + "-" + EAPI_MARK + "-" + json + "-" + EAPI_MARK + "-" + digest
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(EAPI_KEY.toByteArray(Charsets.UTF_8), "AES"))
        val encrypted = cipher.doFinal(message.toByteArray(Charsets.UTF_8)).joinToString("") { "%02X".format(it) }
        val body = "params=" + enc(encrypted)
        val connection = (URL("https://interface.music.163.com" + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 Chrome/91.0.4472.164 Safari/537.36 NeteaseMusicDesktop/" + PC_APP_VERSION)
            setRequestProperty("Referer", ORIGIN + "/")
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("Accept", "*/*")
            if (cookies.isNotEmpty()) setRequestProperty("Cookie", cookies.entries.joinToString("; ") { it.key + "=" + it.value })
        }
        return try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IllegalStateException("网易云客户端登录接口 HTTP " + status)
            val parsed = runCatching { JSONObject(raw) }.getOrElse { throw IllegalStateException("网易云客户端登录响应无法解析") }
            val responseCookies = linkedMapOf<String, String>()
            connection.headerFields.entries.filter { it.key.equals("Set-Cookie", true) }.flatMap { it.value.orEmpty() }.forEach { item ->
                val pair = item.substringBefore(';')
                val split = pair.indexOf('=')
                if (split > 0) responseCookies[pair.substring(0, split)] = pair.substring(split + 1)
            }
            HttpResult(parsed, responseCookies)
        } finally { connection.disconnect() }
    }

    private fun postWeApi(path: String, payload: JSONObject, cookies: Map<String, String>): HttpResult {
        val encrypted = encryptWeApi(payload.toString())
        val body = "params=" + enc(encrypted.first) + "&encSecKey=" + enc(encrypted.second)
        val connection = (URL(ORIGIN + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Referer", ORIGIN + "/")
            setRequestProperty("Origin", ORIGIN)
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("Accept", "*/*")
            if (cookies.isNotEmpty()) setRequestProperty("Cookie", cookies.entries.joinToString("; ") { it.key + "=" + it.value })
        }
        return try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IllegalStateException("网易云接口 HTTP " + status)
            val parsed = runCatching { JSONObject(raw) }.getOrElse { throw IllegalStateException("网易云接口返回内容无法解析") }
            val responseCookies = linkedMapOf<String, String>()
            connection.headerFields.entries.filter { it.key.equals("Set-Cookie", true) }.flatMap { it.value.orEmpty() }.forEach { item ->
                val pair = item.substringBefore(';')
                val split = pair.indexOf('=')
                if (split > 0) responseCookies[pair.substring(0, split)] = pair.substring(split + 1)
            }
            HttpResult(parsed, responseCookies)
        } finally {
            connection.disconnect()
        }
    }

    private fun encryptWeApi(json: String): Pair<String, String> {
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val secret = buildString { repeat(16) { append(alphabet[random.nextInt(alphabet.length)]) } }
        val first = aesCbc(json, PRESET_KEY)
        val params = aesCbc(first, secret)
        val keyBytes = Base64.getDecoder().decode(PUBLIC_KEY)
        val key = java.security.KeyFactory.getInstance("RSA").generatePublic(java.security.spec.X509EncodedKeySpec(keyBytes)) as java.security.interfaces.RSAPublicKey
        val number = BigInteger(1, secret.reversed().toByteArray(Charsets.UTF_8))
        val encrypted = number.modPow(key.publicExponent, key.modulus)
        val encSecKey = encrypted.toString(16).padStart(256, '0').takeLast(256)
        return params to encSecKey
    }

    private fun aesCbc(value: String, key: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"), IvParameterSpec(IV.toByteArray(Charsets.UTF_8)))
        return Base64.getEncoder().encodeToString(cipher.doFinal(value.toByteArray(Charsets.UTF_8)))
    }

    private fun md5(value: String): String = MessageDigest.getInstance("MD5")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
