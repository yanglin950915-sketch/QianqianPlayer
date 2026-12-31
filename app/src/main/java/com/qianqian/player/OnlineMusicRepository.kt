package com.qianqian.player

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

data class OnlinePlaylist(
    val id: String,
    val title: String,
    val creator: String,
    val coverUrl: String,
    val trackCount: Int,
    val source: String
)

/** Multi-source online catalogue. Search results keep provider IDs separate from local MediaStore IDs. */
object OnlineMusicRepository {
    const val PROVIDER_BILIBILI = "哔哩哔哩"
    const val PROVIDER_NETEASE = "网易云音乐"
    const val PROVIDER_QQ = "QQ音乐"
    const val PROVIDER_KUGOU = "酷狗音乐"
    const val PROVIDER_ALL = "全部平台"

    suspend fun search(term: String, provider: String, cookies: Map<String, String> = emptyMap()): List<Track> =
        withContext(Dispatchers.IO) {
            val query = term.trim()
            if (query.isEmpty()) return@withContext emptyList()
            when (provider) {
                PROVIDER_ALL -> coroutineScope {
                    listOf(PROVIDER_NETEASE, PROVIDER_QQ, PROVIDER_KUGOU, PROVIDER_BILIBILI)
                        .map { source -> async { runCatching { search(query, source, cookies) }.getOrDefault(emptyList()) } }
                        .awaitAll().flatten().distinctBy { it.source + ":" + (it.sourceId ?: it.id.toString()) }.take(100)
                }
                PROVIDER_NETEASE -> NeteaseApi.search(query, cookies).take(50)
                PROVIDER_QQ -> searchQQ(query).take(50)
                PROVIDER_KUGOU -> searchKugou(query).take(50)
                PROVIDER_BILIBILI -> searchBilibili(query).take(50)
                else -> emptyList()
            }
        }

    suspend fun featuredPlaylists(provider: String, cookies: Map<String, String> = emptyMap()): List<OnlinePlaylist> =
        withContext(Dispatchers.IO) {
            when (provider) {
                PROVIDER_NETEASE -> runCatching { NeteaseApi.recommendedPlaylists(cookies) }.getOrDefault(emptyList())
                PROVIDER_QQ -> runCatching { qqRecommendedPlaylists() }.getOrDefault(emptyList())
                PROVIDER_KUGOU -> runCatching { kugouRecommendedPlaylists(cookies) }.getOrDefault(emptyList())
                PROVIDER_ALL -> coroutineScope {
                    listOf(
                        async { runCatching { NeteaseApi.recommendedPlaylists(cookies) }.getOrDefault(emptyList()) },
                        async { runCatching { qqRecommendedPlaylists() }.getOrDefault(emptyList()) },
                        async { runCatching { kugouRecommendedPlaylists(cookies) }.getOrDefault(emptyList()) }
                    ).awaitAll().flatten().distinctBy { it.source + ":" + it.id }.take(60)
                }
                else -> emptyList()
            }
        }

    private fun qqRecommendedPlaylists(): List<OnlinePlaylist> {
        val endpoint = "https://c.y.qq.com/splcloud/fcgi-bin/fcg_get_diss_by_tag.fcg?picmid=1&rnd=0.1&g_tk=5381&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0&categoryId=10000000&sortId=5&sin=0&ein=29"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("User-Agent", "Mozilla/5.0")
            setRequestProperty("Referer", "https://y.qq.com/")
            setRequestProperty("Accept", "application/json")
        }
        val playlists = try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("QQ 音乐推荐歌单 HTTP ${connection.responseCode}")
            }
            val root = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val data = root.optJSONObject("data") ?: throw IllegalStateException("QQ 音乐推荐歌单缺少 data")
            val list = data.optJSONArray("list") ?: throw IllegalStateException("QQ 音乐推荐歌单缺少 list")
            buildList {
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val id = item.optString("dissid").ifBlank { item.optString("tid") }
                    val title = item.optString("dissname").ifBlank { item.optString("title") }
                    if (id.isBlank() || title.isBlank()) continue
                    val creator = item.optJSONObject("creator")?.optString("name").orEmpty()
                        .ifBlank { item.optString("creator_name") }.ifBlank { "QQ音乐推荐" }
                    val cover = item.optString("imgurl").ifBlank { item.optString("cover") }
                        .ifBlank { item.optString("diss_cover") }
                        .let { if (it.startsWith("//")) "https:$it" else it }
                    val count = readQqPlaylistCount(item)
                    add(OnlinePlaylist(id, title, creator, cover, count, PROVIDER_QQ))
                }
            }
        } finally { connection.disconnect() }

        // The discovery shelf's list endpoint often omits song counts or returns a zero placeholder.
        // Resolve the authoritative count from the playlist-detail service in one batched musicu call.
        val missingCounts = playlists.filter { it.trackCount <= 0 }
        if (missingCounts.isEmpty()) return playlists
        val resolved = runCatching { qqPlaylistMetadataCounts(missingCounts) }.getOrDefault(emptyMap())
        return playlists.map { playlist ->
            val count = resolved[playlist.id]
            if (count != null && count > 0) playlist.copy(trackCount = count) else playlist
        }
    }

    private fun readQqPlaylistCount(value: JSONObject): Int {
        val keys = listOf("song_cnt", "song_count", "songnum", "song_num", "songCount", "songNum", "total_song_num", "totalNum")
        for (key in keys) {
            val count = value.optString(key).toLongOrNull()?.takeIf { it > 0L && it <= Int.MAX_VALUE }?.toInt()
            if (count != null) return count
        }
        for (key in listOf("diss", "playlist", "data", "dirinfo", "dirInfo")) {
            val nested = value.optJSONObject(key) ?: continue
            val count = readQqPlaylistCount(nested)
            if (count > 0) return count
        }
        return -1
    }

    private fun qqPlaylistMetadataCounts(playlists: List<OnlinePlaylist>): Map<String, Int> {
        val allCounts = linkedMapOf<String, Int>()
        // musicu accepts only a small number of sub-requests per POST; keep each batch bounded.
        playlists.chunked(8).forEach batchLoop@ { batch ->
            val payload = JSONObject().put("comm", JSONObject()
                .put("ct", 19).put("cv", 1845).put("uin", "0")
                .put("format", "json").put("inCharset", "utf-8")
                .put("outCharset", "utf-8").put("notice", 0))
            val requestIds = mutableListOf<Pair<String, String>>()
            batch.forEachIndexed { index, playlist ->
                val playlistId = playlist.id.filter { it.isDigit() }.toLongOrNull() ?: return@forEachIndexed
                val key = "req_$index"
                val param = JSONObject()
                    .put("disstid", playlistId)
                    .put("enc_host_uin", "")
                    .put("tag", 1)
                    .put("userinfo", 1)
                    .put("song_begin", 0)
                    .put("song_num", 1)
                    .put("onlysonglist", 0)
                    .put("orderlist", 1)
                payload.put(key, JSONObject()
                    .put("module", "music.srfDissInfo.aiDissInfo")
                    .put("method", "uniform_get_Dissinfo")
                    .put("param", param))
                requestIds += key to playlist.id
            }
            if (requestIds.isEmpty()) return@batchLoop
            val connection = (URL("https://u.y.qq.com/cgi-bin/musicu.fcg").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 12000
                readTimeout = 20000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
                setRequestProperty("Referer", "https://y.qq.com/")
                setRequestProperty("Content-Type", "application/json;charset=UTF-8")
                setRequestProperty("Accept", "application/json")
            }
            val root = try {
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                require(code in 200..299) { "QQ 歌单元数据接口 HTTP $code：${raw.take(180)}" }
                JSONObject(raw)
            } finally { connection.disconnect() }

            fun countFrom(node: JSONObject?, depth: Int = 0): Int {
                if (node == null || depth > 5) return 0
                val direct = readQqPlaylistCount(node)
                if (direct > 0) return direct
                for (key in listOf("data", "dirinfo", "dirInfo", "dissInfo", "dissinfo", "basicInfo", "playlistInfo")) {
                    val nested = node.optJSONObject(key) ?: continue
                    val count = countFrom(nested, depth + 1)
                    if (count > 0) return count
                }
                return 0
            }

            requestIds.forEach requestLoop@ { (key, playlistId) ->
                val module = root.optJSONObject(key)
                    ?: root.optJSONObject("music.srfDissInfo.aiDissInfo")
                    ?: return@requestLoop
                val count = countFrom(module.optJSONObject("data") ?: module)
                if (count > 0) allCounts[playlistId] = count
            }
        }
        return allCounts
    }

    private suspend fun kugouRecommendedPlaylists(cookies: Map<String, String>): List<OnlinePlaylist> {
        // Keep the original KuGou discovery endpoint, but resolve missing counts from the
        // documented special/song detail response (data.total), not from display placeholders.
        val now = System.currentTimeMillis() / 1000L
        val dfid = cookies.entries.firstOrNull { it.key.equals("dfid", true) }?.value?.takeIf { it.isNotBlank() } ?: "-"
        val mid = cookies.entries.firstOrNull { it.key.equals("KUGOU_API_MID", true) || it.key.equals("mid", true) }?.value
            ?.takeIf { it.isNotBlank() } ?: "334029212728177090716291959037907964874"
        val params = linkedMapOf(
            "dfid" to dfid, "mid" to mid, "uuid" to "-",
            "appid" to "1005", "clientver" to "20489", "clienttime" to now.toString()
        )
        cookies.entries.firstOrNull { it.key.equals("userid", true) }?.value?.takeIf { it.isNotBlank() }
            ?.let { params["userid"] = it }
        cookies.entries.firstOrNull { it.key.equals("token", true) }?.value?.takeIf { it.isNotBlank() }
            ?.let { params["token"] = it }
        val body = JSONObject()
            .put("appid", 1005).put("mid", mid).put("clientver", 20489)
            .put("platform", "android").put("clienttime", now)
            .put("userid", cookies.entries.firstOrNull { it.key.equals("userid", true) }?.value?.toLongOrNull() ?: 0L)
            .put("module_id", 1).put("page", 1).put("pagesize", 30)
            .put("key", MessageDigest.getInstance("MD5")
                .digest("1005OIlwieks28dk2k092lksi2UIkp20489$now".toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) })
            .put("special_recommend", JSONObject()
                .put("withtag", 1).put("withsong", 1).put("sort", 1).put("ugc", 1)
                .put("is_selected", 0).put("withrecommend", 1).put("area_code", 1).put("categoryid", 0))
            .put("req_multi", 1).put("retrun_min", 5).put("return_special_falg", 1)
            .toString()
        val signatureInput = "OIlwieks28dk2k092lksi2UIkp" +
            params.toSortedMap().entries.joinToString("") { "${it.key}=${it.value}" } +
            body + "OIlwieks28dk2k092lksi2UIkp"
        val signature = MessageDigest.getInstance("MD5")
            .digest(signatureInput.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        val query = (params + ("signature" to signature)).entries.joinToString("&") {
            enc(it.key) + "=" + enc(it.value)
        }
        val connection = (URL("https://gateway.kugou.com/v2/special_recommend?$query").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 12000
            readTimeout = 18000
            setRequestProperty("User-Agent", "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi")
            setRequestProperty("Accept", "application/json, text/plain, */*")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("x-router", "specialrec.service.kugou.com")
            setRequestProperty("dfid", dfid)
            setRequestProperty("mid", mid)
            setRequestProperty("clienttime", now.toString())
            val cookie = cookies.entries.filter { it.key.isNotBlank() && it.value.isNotBlank() }
                .joinToString("; ") { "${it.key}=${it.value}" }
            if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
        }
        val playlists: List<OnlinePlaylist>
        val missingSpecialIds = linkedMapOf<String, String>()
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            require(code in 200..299) { "酷狗推荐歌单 HTTP $code：${raw.take(180)}" }
            val root = JSONObject(raw)
            val data = root.optJSONObject("data") ?: root
            val list = data.optJSONArray("special_list") ?: data.optJSONArray("info")
                ?: data.optJSONArray("list") ?: root.optJSONArray("special_list") ?: JSONArray()
            playlists = buildList {
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val specialId = item.optString("specialid")
                        .ifBlank { item.optString("special_id") }
                        .ifBlank { item.optString("id") }
                    val id = item.optString("global_collection_id")
                        .ifBlank { specialId }
                    val title = item.optString("name").ifBlank { item.optString("specialname") }
                        .ifBlank { item.optString("special_name") }
                    if (id.isBlank() || title.isBlank()) continue
                    val rawCover = item.optString("pic").ifBlank { item.optString("imgurl") }
                        .ifBlank { item.optString("image") }
                    val cover = rawCover.replace("{size}", "400").let { if (it.startsWith("//")) "https:$it" else it }
                    val count = readKugouPlaylistCount(item)
                    if (count <= 0 && specialId.isNotBlank() && specialId.all { it.isDigit() }) {
                        missingSpecialIds[id] = specialId
                    }
                    add(OnlinePlaylist(id, title,
                        item.optString("nickname").ifBlank { item.optString("singername") }.ifBlank { "酷狗音乐推荐" },
                        cover, count, PROVIDER_KUGOU))
                }
            }.also { if (it.isEmpty()) throw IllegalStateException("酷狗推荐歌单接口未返回 special_list，响应：${raw.take(220)}") }
        } finally { connection.disconnect() }

        val missing = playlists.filter { it.trackCount <= 0 && missingSpecialIds.containsKey(it.id) }
        if (missing.isEmpty()) return playlists
        val resolved = coroutineScope {
            missing.map { playlist ->
                async {
                    val sid = missingSpecialIds[playlist.id] ?: return@async playlist.id to -1
                    playlist.id to runCatching { kugouPublicPlaylistCount(sid) }.getOrDefault(-1)
                }
            }.awaitAll().toMap()
        }
        return playlists.map { playlist ->
            val count = resolved[playlist.id] ?: -1
            if (count > 0) playlist.copy(trackCount = count) else playlist
        }
    }

    private fun readKugouPlaylistCount(item: JSONObject): Int {
        for (key in listOf("songcount", "count", "song_count", "source_count", "m_count", "total")) {
            val value = item.optString(key).toLongOrNull()
            if (value != null && value > 0L && value <= Int.MAX_VALUE) return value.toInt()
        }
        return -1
    }

    /** KuGou's public playlist detail endpoint reports the authoritative total in data.total. */
    private fun kugouPublicPlaylistCount(specialId: String): Int {
        require(specialId.isNotBlank() && specialId.all { it.isDigit() }) { "酷狗歌单 specialid 无效" }
        val endpoint = "http://mobilecdn.kugou.com/api/v3/special/song?specialid=${enc(specialId)}&page=1&pagesize=1&version=9108&area_code=1"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 10000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/122.0.0.0 Safari/537.36")
            setRequestProperty("Referer", "http://m.kugou.com/")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            require(code in 200..299) { "酷狗歌单详情 HTTP $code" }
            val root = JSONObject(raw)
            require(root.optInt("status", 0) == 1) { "酷狗歌单详情返回失败：${root.optInt("error_code", -1)}" }
            val data = root.optJSONObject("data") ?: JSONObject()
            val count = data.optInt("total", data.optInt("count", -1))
            count.takeIf { it > 0 } ?: -1
        } finally { connection.disconnect() }
    }

    suspend fun userPlaylists(provider: String, cookies: Map<String, String>): List<OnlinePlaylist> =
        withContext(Dispatchers.IO) {
            when (provider) {
                PROVIDER_NETEASE -> NeteaseApi.userPlaylists(cookies)
                PROVIDER_BILIBILI -> bilibiliFavoriteFolders(cookies)
                PROVIDER_KUGOU -> kugouUserPlaylists(cookies)
                else -> emptyList()
            }
        }

    private fun bilibiliFavoriteFolders(cookies: Map<String, String>): List<OnlinePlaylist> {
        val mid = cookies["DedeUserID"]?.toLongOrNull()
            ?: throw IllegalStateException("无法读取哔哩哔哩用户 ID，请重新登录")
        val cookieHeader = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        val headers = mapOf(
            "User-Agent" to "Mozilla/5.0",
            "Referer" to "https://www.bilibili.com/",
            "Cookie" to cookieHeader
        )
        val folders = linkedMapOf<String, OnlinePlaylist>()

        fun requestFolders(url: String, key: String) {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 15000
                headers.forEach { (name, value) -> setRequestProperty(name, value) }
            }
            try {
                val root = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                if (root.optInt("code", -1) != 0) {
                    throw IllegalStateException(root.optString("message").ifBlank { "读取哔哩哔哩收藏夹失败" })
                }
                val data = root.optJSONObject("data") ?: JSONObject()
                val list = data.optJSONArray("list") ?: JSONArray()
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val id = item.optLong("id", item.optLong("fid", 0L))
                    val title = item.optString("title").ifBlank { item.optString("name") }
                    if (id <= 0L || title.isBlank()) continue
                    folders[id.toString()] = OnlinePlaylist(
                        id = id.toString(),
                        title = title,
                        creator = item.optString("username")
                            .ifBlank { item.optJSONObject("upper")?.optString("name").orEmpty() }
                            .ifBlank { "我的收藏夹" },
                        coverUrl = item.optString("cover").ifBlank { item.optString("cover_url") }
                            .replaceFirst("http://", "https://"),
                        trackCount = item.optInt("media_count", item.optInt("mediaCount", 0)),
                        source = PROVIDER_BILIBILI
                    )
                }
            } finally {
                connection.disconnect()
            }
        }

        // Created folders and folders collected from other users are separate
        // Bilibili APIs. The old implementation fetched only the created list.
        requestFolders(
            "https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid=$mid&jsonp=jsonp",
            "created"
        )
        var page = 1
        while (page <= 50) {
            val url = "https://api.bilibili.com/x/v3/fav/folder/collected/list?up_mid=$mid&pn=$page&ps=20&jsonp=jsonp"
            val before = folders.size
            requestFolders(url, "collected")
            // Stop on the first empty page; the endpoint may omit has_more on older responses.
            if (folders.size == before) break
            page++
        }
        return folders.values.toList()
    }

    private fun bilibiliFavoriteTracks(playlist: OnlinePlaylist, cookies: Map<String, String>): List<Track> {
        val result = mutableListOf<Track>()
        var page = 1
        val pageSize = 20
        while (page <= 20) {
            val url = URL("https://api.bilibili.com/x/v3/fav/resource/list?media_id=${enc(playlist.id)}&pn=$page&ps=$pageSize&keyword=&order=mtime&type=0&tid=0&platform=web")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 15000
                setRequestProperty("User-Agent", "Mozilla/5.0")
                setRequestProperty("Referer", "https://www.bilibili.com/")
                setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            }
            val root = try { JSONObject(connection.inputStream.bufferedReader().use { it.readText() }) }
                finally { connection.disconnect() }
            if (root.optInt("code", -1) != 0) {
                throw IllegalStateException(root.optString("message").ifBlank { "读取哔哩哔哩收藏夹内容失败" })
            }
            val data = root.optJSONObject("data") ?: break
            val medias = data.optJSONArray("medias") ?: break
            for (i in 0 until medias.length()) {
                val item = medias.optJSONObject(i) ?: continue
                val bvid = item.optString("bvid")
                val title = item.optString("title")
                if (bvid.isBlank() || title.isBlank() || item.optBoolean("is_favorite", false) && item.optInt("attr", 0) == 9) continue
                val upper = item.optJSONObject("upper")
                val cover = item.optString("cover").replaceFirst("http://", "https://")
                result += Track(
                    id = -3_000_000_000_000L - bvid.hashCode().toLong().let { kotlin.math.abs(it) },
                    title = title,
                    artist = upper?.optString("name").orEmpty().ifBlank { "哔哩哔哩创作者" },
                    album = playlist.title,
                    folder = "在线歌单 · 哔哩哔哩",
                    duration = item.optLong("duration", 0L) * 1000L,
                    uri = Uri.parse("https://www.bilibili.com/video/$bvid"),
                    artworkUrl = cover,
                    source = PROVIDER_BILIBILI,
                    sourceId = bvid
                )
            }
            if (medias.length() < pageSize || data.optInt("has_more", 0) == 0) break
            page++
        }
        return result
    }

    suspend fun radarTracks(cookies: Map<String, String> = emptyMap()): List<Track> =
        withContext(Dispatchers.IO) { NeteaseApi.radarTracks(cookies) }

    suspend fun hotRankTracks(cookies: Map<String, String> = emptyMap()): List<Track> =
        withContext(Dispatchers.IO) { NeteaseApi.hotRankTracks(cookies) }

    suspend fun newRankTracks(cookies: Map<String, String> = emptyMap()): List<Track> =
        withContext(Dispatchers.IO) { NeteaseApi.newRankTracks(cookies) }

    suspend fun addTrackToPlaylist(playlist: OnlinePlaylist, track: Track, cookies: Map<String, String>) = withContext(Dispatchers.IO) {
        require(playlist.source == PROVIDER_NETEASE && track.source == PROVIDER_NETEASE) { "目前只支持将网易云音乐添加到网易云在线歌单；不同平台的音乐不能直接跨平台收藏。" }
        val songId = track.sourceId?.takeIf { it.toLongOrNull()?.let { id -> id > 0L } == true } ?: throw IllegalArgumentException("当前音乐缺少网易云音乐原始音乐 ID，无法添加到在线歌单。")
        NeteaseApi.addTrackToPlaylist(playlist.id, songId, cookies)
    }

    suspend fun playlistTracks(playlist: OnlinePlaylist, cookies: Map<String, String> = emptyMap()): List<Track> =
        withContext(Dispatchers.IO) {
            when (playlist.source) {
                PROVIDER_NETEASE -> NeteaseApi.playlistTracks(playlist.id, cookies)
                PROVIDER_BILIBILI -> bilibiliFavoriteTracks(playlist, cookies)
                PROVIDER_QQ -> qqPlaylistTracks(playlist)
                PROVIDER_KUGOU -> kugouPlaylistTracks(playlist, cookies)
                else -> emptyList()
            }
        }

    private fun qqPlaylistTracks(playlist: OnlinePlaylist): List<Track> {
        val playlistId = playlist.id.filter { it.isDigit() }
        require(playlistId.isNotBlank()) { "QQ 音乐歌单 ID 无效" }
        val result = mutableListOf<Track>()
        var begin = 0
        var total = Int.MAX_VALUE
        while (begin < total && begin < 10000) {
            val request = JSONObject().put("music.srfDissInfo.DissInfo", JSONObject()
                .put("module", "music.srfDissInfo.DissInfo")
                .put("method", "CgiGetDiss")
                .put("param", JSONObject()
                    .put("disstid", playlistId.toLong())
                    .put("dirid", 0)
                    .put("tag", true)
                    .put("song_begin", begin)
                    .put("song_num", 500)
                    .put("userinfo", true)
                    .put("orderlist", true)
                    .put("onlysonglist", false)))
            val connection = (URL("https://u.y.qq.com/cgi-bin/musicu.fcg").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 12000
                readTimeout = 20000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36")
                setRequestProperty("Referer", "https://y.qq.com/")
                setRequestProperty("Content-Type", "application/json;charset=UTF-8")
                setRequestProperty("Accept", "application/json")
            }
            val root = try {
                connection.outputStream.use { it.write(request.toString().toByteArray(Charsets.UTF_8)) }
                val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                require(connection.responseCode in 200..299) { "QQ 音乐歌单接口 HTTP ${connection.responseCode}" }
                JSONObject(body)
            } finally { connection.disconnect() }

            val envelope = root.optJSONObject("music.srfDissInfo.DissInfo")
                ?: root.optJSONObject("music.srfDissInfo.aiDissInfo")
                ?: root.optJSONObject("music.srfDissInfo.DissInfo")
                ?: root
            val data = envelope.optJSONObject("data") ?: envelope
            val dirInfo = data.optJSONObject("dirinfo") ?: data.optJSONObject("dirInfo")
            val songs = data.optJSONArray("songlist") ?: data.optJSONArray("song_list")
                ?: data.optJSONArray("list") ?: break
            val countCandidates = listOf(
                data.optInt("total_song_num", -1), data.optInt("totalNum", -1),
                dirInfo?.optInt("songnum", -1) ?: -1, dirInfo?.optInt("song_num", -1) ?: -1,
                dirInfo?.optInt("songNum", -1) ?: -1, dirInfo?.optInt("song_count", -1) ?: -1
            )
            total = countCandidates.firstOrNull { it > 0 } ?: Int.MAX_VALUE
            if (songs.length() == 0) break
            for (i in 0 until songs.length()) {
                val wrapper = songs.optJSONObject(i) ?: continue
                val item = wrapper.optJSONObject("songInfo") ?: wrapper.optJSONObject("songinfo") ?: wrapper
                val mid = item.optString("songmid").ifBlank { item.optString("mid") }
                val title = item.optString("songname").ifBlank { item.optString("name") }.ifBlank { item.optString("title") }
                if (mid.isBlank() || title.isBlank()) continue
                val singerArray = item.optJSONArray("singer") ?: item.optJSONArray("singers")
                val artist = (0 until (singerArray?.length() ?: 0)).mapNotNull { index ->
                    singerArray?.optJSONObject(index)?.optString("name")?.takeIf { it.isNotBlank() }
                }.joinToString("/").ifBlank { item.optString("singername") }
                    .ifBlank { item.optString("singer") }
                val albumObject = item.optJSONObject("album")
                val albumName = albumObject?.optString("name").orEmpty().ifBlank { item.optString("albumname") }
                val albumMid = albumObject?.optString("mid").orEmpty().ifBlank { item.optString("albummid") }
                val cover = albumMid.takeIf { it.isNotBlank() }
                    ?.let { "https://y.qq.com/music/photo_new/T002R800x800M000$it.jpg" }
                val seconds = item.optLong("interval", item.optLong("duration", 0L))
                result += Track(
                    -3_000_000_000L - (mid.hashCode().toLong() and 0x7fffffffL),
                    title, artist.ifBlank { "未知歌手" }, albumName.ifBlank { playlist.title },
                    "在线歌单 · QQ音乐", seconds * 1000L,
                    Uri.parse("https://y.qq.com/n/ryqq/song/$mid"), cover, PROVIDER_QQ, mid
                )
            }
            begin += songs.length()
            if (songs.length() < 500 || result.size >= total) break
        }
        if (result.isEmpty()) throw IllegalStateException("QQ 音乐未返回歌单曲目，请检查歌单是否公开或接口是否限流")
        return result
    }

    private fun kugouUserPlaylists(cookies: Map<String, String>): List<OnlinePlaylist> {
        val userId = cookies.entries.firstOrNull { it.key.equals("userid", true) || it.key.equals("user_id", true) }?.value
            ?.takeIf { it.isNotBlank() } ?: throw IllegalStateException("酷狗登录信息缺少 userid，请重新登录")
        val token = cookies.entries.firstOrNull { it.key.equals("token", true) || it.key.equals("access_token", true) }?.value
            ?.takeIf { it.isNotBlank() } ?: throw IllegalStateException("酷狗登录信息缺少 token，请重新登录")
        val now = System.currentTimeMillis() / 1000L
        val dfid = cookies.entries.firstOrNull { it.key.equals("dfid", true) }?.value?.takeIf { it.isNotBlank() } ?: "-"
        val mid = cookies.entries.firstOrNull { it.key.equals("KUGOU_API_MID", true) || it.key.equals("mid", true) }?.value
            ?.takeIf { it.isNotBlank() } ?: "334029212728177090716291959037907964874"
        val params = linkedMapOf(
            "appid" to "1005", "clienttime" to now.toString(), "clientver" to "20489",
            "dfid" to dfid, "mid" to mid, "plat" to "1", "token" to token,
            "userid" to userId, "uuid" to "-"
        )
        val pageSize = 100
        val playlists = linkedMapOf<String, OnlinePlaylist>()
        var page = 1
        while (page <= 50) {
            val body = JSONObject().put("userid", userId).put("token", token)
                .put("total_ver", 979).put("type", 2).put("page", page).put("pagesize", pageSize).toString()
            val salt = "OIlwieks28dk2k092lksi2UIkp"
            val signatureInput = salt + params.toSortedMap().entries.joinToString("") { "${it.key}=${it.value}" } + body + salt
            val signature = MessageDigest.getInstance("MD5")
                .digest(signatureInput.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
            val query = (params + ("signature" to signature)).entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }
            val connection = (URL("https://gateway.kugou.com/v7/get_all_list?$query").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 12000
                readTimeout = 18000
                setRequestProperty("User-Agent", "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-router", "cloudlist.service.kugou.com")
                setRequestProperty("dfid", dfid)
                setRequestProperty("mid", mid)
                setRequestProperty("clienttime", now.toString())
                val cookie = cookies.entries.filter { it.key.isNotBlank() && it.value.isNotBlank() }
                    .joinToString("; ") { "${it.key}=${it.value}" }
                if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
            }
            val list = try {
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val root = JSONObject(stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty())
                require(code in 200..299) { "酷狗个人歌单 HTTP $code" }
                val status = root.optInt("status", 1)
                require(status == 1 && root.optInt("error_code", 0) == 0) {
                    root.optString("error").ifBlank { root.optString("message") }.ifBlank { "酷狗个人歌单接口拒绝请求，请重新登录" }
                }
                val data = root.optJSONObject("data") ?: root
                data.optJSONArray("info") ?: data.optJSONArray("list") ?: JSONArray()
            } finally {
                connection.disconnect()
            }
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val listId = item.optString("listid").ifBlank { item.optString("list_id") }
                val title = item.optString("name").ifBlank { item.optString("specialname") }
                if (listId.isBlank() || title.isBlank()) continue
                val id = "kguser:$listId:$userId"
                val cover = item.optString("pic").ifBlank { item.optString("imgurl") }
                    .replace("{size}", "400").let { if (it.startsWith("//")) "https:$it" else it }
                val count = readKugouPlaylistCount(item).coerceAtLeast(0)
                playlists[id] = OnlinePlaylist(
                    id, title,
                    item.optString("list_create_username").ifBlank { item.optString("nickname") }
                        .ifBlank { "酷狗音乐用户" },
                    cover, count, PROVIDER_KUGOU
                )
            }
            if (list.length() < pageSize) break
            page++
        }
        return playlists.values.toList()
    }

    private fun kugouPublicPlaylistTracks(playlist: OnlinePlaylist, cookies: Map<String, String>): List<Track> {
        val dfid = cookies.entries.firstOrNull { it.key.equals("dfid", true) }?.value?.takeIf { it.isNotBlank() } ?: "-"
        val mid = cookies.entries.firstOrNull { it.key.equals("KUGOU_API_MID", true) || it.key.equals("mid", true) }?.value
            ?.takeIf { it.isNotBlank() } ?: "334029212728177090716291959037907964874"
        val pageSize = 300
        val result = mutableListOf<Track>()
        var begin = 0
        var page = 1
        while (page <= 40) {
            val params = linkedMapOf(
                "dfid" to dfid, "mid" to mid, "uuid" to "-",
                "appid" to "1005", "clientver" to "20489",
                "clienttime" to (System.currentTimeMillis() / 1000L).toString(),
                "area_code" to "1", "begin_idx" to begin.toString(), "plat" to "1",
                "type" to "1", "mode" to "1", "personal_switch" to "1",
                "extend_fields" to "abtags,hot_cmt,popularization",
                "pagesize" to pageSize.toString(), "global_collection_id" to playlist.id
            )
            val signatureInput = "OIlwieks28dk2k092lksi2UIkp" +
                params.toSortedMap().entries.joinToString("") { "${it.key}=${it.value}" } +
                "OIlwieks28dk2k092lksi2UIkp"
            val signature = MessageDigest.getInstance("MD5")
                .digest(signatureInput.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
            val query = (params + ("signature" to signature)).entries.joinToString("&") {
                enc(it.key) + "=" + enc(it.value)
            }
            val connection = (URL("https://gateway.kugou.com/pubsongs/v2/get_other_list_file_nofilt?$query").openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 18000
                setRequestProperty("User-Agent", "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi")
                setRequestProperty("Accept", "application/json, text/plain, */*")
                setRequestProperty("dfid", dfid)
                setRequestProperty("mid", mid)
                val cookie = cookies.entries.filter { it.key.isNotBlank() && it.value.isNotBlank() }
                    .joinToString("; ") { "${it.key}=${it.value}" }
                if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
            }
            val root = try {
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                require(code in 200..299) { "酷狗公开歌单曲目 HTTP $code：${raw.take(160)}" }
                JSONObject(raw)
            } finally { connection.disconnect() }
            val data = root.optJSONObject("data") ?: root
            val songs = root.optJSONArray("songs") ?: data.optJSONArray("songs")
                ?: data.optJSONArray("info") ?: data.optJSONArray("list") ?: break
            if (songs.length() == 0) break
            for (i in 0 until songs.length()) {
                val item = songs.optJSONObject(i) ?: continue
                val hash = item.optString("hash").ifBlank { item.optString("FileHash") }
                val title = item.optString("name").ifBlank { item.optString("song_name") }
                    .ifBlank { item.optString("SongName") }
                if (hash.isBlank() || title.isBlank()) continue
                val artist = item.optString("singer").ifBlank { item.optString("singername") }
                    .ifBlank { item.optString("SingerName") }.ifBlank { "未知歌手" }
                val album = item.optString("album_name").ifBlank { item.optString("AlbumName") }
                    .ifBlank { playlist.title }
                val duration = item.optLong("duration", item.optLong("Duration", item.optLong("timelen", 0L)))
                val image = item.optString("img").ifBlank { item.optString("Image") }
                    .ifBlank { item.optString("cover") }.replace("{size}", "400")
                    .let { if (it.startsWith("//")) "https:$it" else it }
                val albumId = item.optString("album_id").ifBlank { item.optString("AlbumID") }
                val stableId = -5_000_000_000L - (hash.hashCode().toLong() and 0x7fffffffL)
                result += Track(stableId, title, artist, album, "在线歌单 · 酷狗音乐", duration * 1000L,
                    Uri.parse("https://www.kugou.com/song/#hash=$hash"), image.takeIf { it.startsWith("http") },
                    PROVIDER_KUGOU, hash + "|" + albumId)
            }
            begin += songs.length()
            if (songs.length() < pageSize) break
            page++
        }
        return result
    }

    private fun kugouPlaylistTracks(playlist: OnlinePlaylist, cookies: Map<String, String>): List<Track> {
        if (playlist.id.startsWith("kguser:")) {
            val parts = playlist.id.split(":", limit = 3)
            require(parts.size == 3) { "酷狗个人歌单标识无效，请刷新歌单列表" }
            val listId = parts[1]
            val userId = parts[2]
            val token = cookies.entries.firstOrNull { it.key.equals("token", true) || it.key.equals("access_token", true) }?.value.orEmpty()
            require(token.isNotBlank()) { "酷狗登录凭据已失效，请重新登录" }
            val dfid = cookies.entries.firstOrNull { it.key.equals("dfid", true) }?.value?.takeIf { it.isNotBlank() } ?: "-"
            val mid = cookies.entries.firstOrNull { it.key.equals("KUGOU_API_MID", true) || it.key.equals("mid", true) }?.value
                ?.takeIf { it.isNotBlank() } ?: "334029212728177090716291959037907964874"
            val result = mutableListOf<Track>()
            var page = 1
            while (page <= 50) {
                val now = (System.currentTimeMillis() / 1000L).toString()
                val params = linkedMapOf(
                    "appid" to "1005", "clienttime" to now, "clientver" to "20489",
                    "dfid" to dfid, "mid" to mid, "token" to token, "userid" to userId, "uuid" to "-"
                )
                val body = JSONObject()
                    .put("listid", listId).put("userid", userId).put("type", 0)
                    .put("page", page).put("pagesize", 300).put("area_code", 1).put("show_relate_goods", 0)
                    .put("allplatform", 1).put("show_cover", 1).put("token", token).toString()
                val salt = "OIlwieks28dk2k092lksi2UIkp"
                val signatureInput = salt + params.toSortedMap().entries.joinToString("") { "${it.key}=${it.value}" } + body + salt
                val signature = MessageDigest.getInstance("MD5").digest(signatureInput.toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }
                val query = (params + ("signature" to signature)).entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }
                val connection = (URL("https://gateway.kugou.com/v4/get_list_all_file?$query").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 10000
                    readTimeout = 18000
                    setRequestProperty("User-Agent", "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("x-router", "cloudlist.service.kugou.com")
                    setRequestProperty("dfid", dfid)
                    setRequestProperty("mid", mid)
                    setRequestProperty("clienttime", now)
                    val cookie = cookies.entries.filter { it.key.isNotBlank() && it.value.isNotBlank() }
                        .joinToString("; ") { "${it.key}=${it.value}" }
                    if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
                }
                val root = try {
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    require(code in 200..299) { "酷狗个人歌单曲目 HTTP $code" }
                    JSONObject(stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty())
                } finally { connection.disconnect() }
                val data = root.optJSONObject("data") ?: break
                val songs = data.optJSONArray("info") ?: data.optJSONArray("list") ?: break
                if (songs.length() == 0) break
                for (i in 0 until songs.length()) {
                    val item = songs.optJSONObject(i) ?: continue
                    val hash = item.optString("hash").ifBlank { item.optString("FileHash") }
                    val titleRaw = item.optString("name").ifBlank { item.optString("SongName") }
                    if (hash.isBlank() || titleRaw.isBlank()) continue
                    val title = titleRaw.substringAfter(" - ", titleRaw).trim()
                    val artist = item.optString("singername").ifBlank { item.optString("SingerName") }
                        .ifBlank { titleRaw.substringBefore(" - ", "未知歌手") }
                    val album = item.optJSONObject("albuminfo")?.optString("name").orEmpty()
                        .ifBlank { item.optString("AlbumName") }.ifBlank { playlist.title }
                    val duration = item.optLong("timelen", item.optLong("Duration", 0L))
                    val cover = item.optString("cover").ifBlank { item.optString("Image") }
                        .replace("{size}", "400").let { if (it.startsWith("//")) "https:$it" else it }
                    val albumId = item.optString("album_id").ifBlank { item.optString("AlbumID") }
                    val stableId = -5_000_000_000L - (hash.hashCode().toLong() and 0x7fffffffL)
                    result += Track(stableId, title, artist, album, "在线歌单 · 酷狗音乐", duration * 1000L,
                        Uri.parse("https://www.kugou.com/song/#hash=$hash"), cover.takeIf { it.startsWith("http") },
                        PROVIDER_KUGOU, hash + "|" + albumId)
                }
                val totalCandidate = data.optInt("count", data.optInt("total", 0))
                val total = totalCandidate.takeIf { it > 0 } ?: Int.MAX_VALUE
                if (songs.length() < 300 || result.size >= total) break
                page++
            }
            if (result.isEmpty()) throw IllegalStateException("酷狗个人歌单没有返回音乐，请检查账号授权或歌单权限")
            return result
        }
        runCatching { kugouPublicPlaylistTracks(playlist, cookies) }
            .getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        val endpoints = listOf(
            "https://mobilecdn.kugou.com/api/v3/special/song?specialid=${enc(playlist.id)}&page=1&pagesize=300&version=9108&plat=0&with_res_tag=1",
            "https://mobilecdnbj.kugou.com/api/v3/special/song?plat=0&specialid=${enc(playlist.id)}&page=1&pagesize=300&version=9108&with_res_tag=1"
        )
        var lastError: Throwable? = null
        for (endpoint in endpoints) {
            val parsed = runCatching {
                val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 18000
                    setRequestProperty("User-Agent", "Android9-AndroidPhone-11239-18-0-playlist-wifi")
                    setRequestProperty("Referer", "https://www.kugou.com/")
                    setRequestProperty("Accept", "application/json, text/plain, */*")
                }
                try {
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val root = JSONObject(stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty())
                    require(code in 200..299) { "酷狗歌单详情 HTTP $code" }
                    val data = root.optJSONObject("data") ?: root
                    val songs = data.optJSONArray("info") ?: data.optJSONArray("list")
                        ?: data.optJSONArray("song_list") ?: JSONArray()
                    buildList {
                        for (i in 0 until songs.length()) {
                            val item = songs.optJSONObject(i) ?: continue
                            val hash = item.optString("FileHash").ifBlank { item.optString("filehash") }
                                .ifBlank { item.optString("hash") }
                            if (hash.isBlank()) continue
                            val title = item.optString("SongName").ifBlank { item.optString("songname") }
                                .ifBlank { item.optString("FileName") }.ifBlank { item.optString("filename") }
                            if (title.isBlank()) continue
                            val artist = item.optString("SingerName").ifBlank { item.optString("singername") }.ifBlank { "未知歌手" }
                            val albumId = item.optString("AlbumID").ifBlank { item.optString("album_id") }
                            val album = item.optString("AlbumName").ifBlank { playlist.title }
                            val seconds = item.optLong("Duration", item.optLong("duration", 0L))
                            val image = item.optString("Image").ifBlank { item.optString("img") }.replace("{size}", "400")
                                .let { if (it.startsWith("//")) "https:$it" else it }
                            add(Track(-5_000_000_000L - (hash.hashCode().toLong() and 0x7fffffffL), title, artist, album,
                                "在线歌单 · 酷狗音乐", seconds * 1000L, Uri.parse("https://www.kugou.com/song/#hash=$hash"),
                                image.takeIf { it.startsWith("http") }, PROVIDER_KUGOU, hash + "|" + albumId))
                        }
                    }
                } finally { connection.disconnect() }
            }
            if (parsed.isSuccess && parsed.getOrNull().orEmpty().isNotEmpty()) return parsed.getOrThrow()
            parsed.exceptionOrNull()?.let { lastError = it }
        }
        throw IllegalStateException(lastError?.message ?: "酷狗歌单没有返回曲目，可能已下架或接口暂不可用")
    }

    /** Resolve stream URLs in batches so an online search queue can play and skip without per-row requests. */
    suspend fun resolveQueue(
        queue: List<Track>,
        neteaseCookies: Map<String, String> = emptyMap(),
        bilibiliCookies: Map<String, String> = emptyMap(),
        preferredAudioQuality: String = "exhigh",
        preferredBiliQuality: String = "80"
    ): List<Track> =
        withContext(Dispatchers.IO) {
            val resolved = queue.toMutableList()
            val resolvedOnlineIds = mutableSetOf<Long>()
            val netease = queue.filter { it.source == PROVIDER_NETEASE && !it.sourceId.isNullOrBlank() }
            if (netease.isNotEmpty()) {
                val urls = runCatching { NeteaseApi.resolvePlaybackUrls(netease.mapNotNull { it.sourceId }, neteaseCookies, preferredAudioQuality) }.getOrDefault(emptyMap())
                netease.forEach { track ->
                    urls[track.sourceId]?.let { url ->
                        val index = resolved.indexOfFirst { it.id == track.id }
                        if (index >= 0) {
                            resolved[index] = track.copy(uri = Uri.parse(url))
                            resolvedOnlineIds += track.id
                        }
                    }
                }
            }
            val qq = queue.filter { it.source == PROVIDER_QQ && !it.sourceId.isNullOrBlank() }
            if (qq.isNotEmpty()) {
                val urls = runCatching { resolveQQUrls(qq.mapNotNull { it.sourceId }) }.getOrDefault(emptyMap())
                qq.forEach { track ->
                    urls[track.sourceId]?.let { url ->
                        val index = resolved.indexOfFirst { it.id == track.id }
                        if (index >= 0) {
                            resolved[index] = track.copy(uri = Uri.parse(url))
                            resolvedOnlineIds += track.id
                        }
                    }
                }
            }
            val kugou = queue.filter { it.source == PROVIDER_KUGOU && !it.sourceId.isNullOrBlank() }
            if (kugou.isNotEmpty()) {
                val urls = runCatching { resolveKugouUrls(kugou) }.getOrDefault(emptyMap())
                kugou.forEach { track ->
                    urls[track.sourceId]?.let { url ->
                        val index = resolved.indexOfFirst { it.id == track.id }
                        if (index >= 0) { resolved[index] = track.copy(uri = Uri.parse(url)); resolvedOnlineIds += track.id }
                    }
                }
            }
            val bilibili = queue.filter { it.source == PROVIDER_BILIBILI && !it.sourceId.isNullOrBlank() }
            if (bilibili.isNotEmpty()) {
                val urls = bilibili.mapNotNull { track ->
                    track.sourceId?.let { bvid -> runCatching { resolveBilibiliAudio(bvid, bilibiliCookies, preferredBiliQuality) }.getOrNull()?.let { bvid to it } }
                }.toMap()
                bilibili.forEach { track ->
                    urls[track.sourceId]?.let { url ->
                        val index = resolved.indexOfFirst { it.id == track.id }
                        if (index >= 0) {
                            resolved[index] = track.copy(uri = Uri.parse(url))
                            resolvedOnlineIds += track.id
                        }
                    }
                }
            }
            val onlineTracks = queue.filter { it.source in setOf(PROVIDER_NETEASE, PROVIDER_QQ, PROVIDER_KUGOU, PROVIDER_BILIBILI) }
            val unresolved = onlineTracks.filterNot { it.id in resolvedOnlineIds }
            unresolved.forEach { track ->
                val index = resolved.indexOfFirst { it.id == track.id }
                if (index >= 0) resolved[index] = track.copy(uri = Uri.EMPTY)
            }
            resolved
        }


    /** Search public Bilibili videos and play their DASH audio stream. */
    private fun searchBilibili(query: String): List<Track> {
        val connection = (URL("https://api.bilibili.com/x/web-interface/search/type?search_type=video&keyword=" + enc(query) + "&page=1&pagesize=30")
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("User-Agent", "Mozilla/5.0 QianqianPlayer/1.0")
            setRequestProperty("Referer", "https://www.bilibili.com/")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val root = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val results = root.optJSONObject("data")?.optJSONArray("result") ?: return emptyList()
            buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val bvid = item.optString("bvid").takeIf { it.startsWith("BV") } ?: continue
                    val title = android.text.Html.fromHtml(item.optString("title"), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
                    if (title.isBlank()) continue
                    val author = item.optString("author").ifBlank { "哔哩哔哩创作者" }
                    val durationParts = item.optString("duration").split(":").mapNotNull { it.toLongOrNull() }
                    val seconds = durationParts.fold(0L) { total, part -> total * 60L + part }
                    val stableId = -4_000_000_000L - bvid.hashCode().toLong().and(0x7fffffffL)
                    val rawCover = item.optString("pic")
                    val cover = when {
                        rawCover.startsWith("//") -> "https:$rawCover"
                        rawCover.startsWith("https://") -> rawCover
                        else -> ""
                    }.takeIf { it.isNotBlank() }
                    add(Track(
                        id = stableId, title = title, artist = author, album = "哔哩哔哩视频",
                        folder = "在线曲库 · 哔哩哔哩", duration = seconds * 1000L,
                        uri = Uri.parse("https://www.bilibili.com/video/$bvid"),
                        artworkUrl = cover, source = PROVIDER_BILIBILI, sourceId = bvid
                    ))
                }
            }
        } finally { connection.disconnect() }
    }

    @Volatile private var biliWbiMixinKey: String? = null
    @Volatile private var biliWbiKeyFetchedAt: Long = 0L

    private fun resolveBilibiliAudio(bvid: String, cookies: Map<String, String>, preferredQuality: String): String? {
        fun requestJson(url: String): JSONObject? {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 9000
                readTimeout = 12000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Mozilla/5.0 QianqianPlayer/1.0")
                setRequestProperty("Referer", "https://www.bilibili.com/")
                if (cookies.isNotEmpty()) setRequestProperty("Cookie", cookies.entries.joinToString("; ") { it.key + "=" + it.value })
            }
            return try {
                if (connection.responseCode !in 200..299) null
                else JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            } finally { connection.disconnect() }
        }

        fun mixinKey(): String {
            val now = System.currentTimeMillis()
            biliWbiMixinKey?.takeIf { now - biliWbiKeyFetchedAt < 10 * 60 * 1000L }?.let { return it }
            synchronized(this) {
                val checkedAt = System.currentTimeMillis()
                biliWbiMixinKey?.takeIf { checkedAt - biliWbiKeyFetchedAt < 10 * 60 * 1000L }?.let { return it }
                val nav = requestJson("https://api.bilibili.com/x/web-interface/nav")
                    ?: throw IllegalStateException("B站 WBI 密钥获取失败")
                if (nav.optInt("code", -1) != 0) throw IllegalStateException("B站 WBI 密钥接口返回异常")
                val wbi = nav.optJSONObject("data")?.optJSONObject("wbi_img")
                    ?: throw IllegalStateException("B站未返回 WBI 密钥")
                val img = wbi.optString("img_url").substringAfterLast('/').substringBefore('.')
                val sub = wbi.optString("sub_url").substringAfterLast('/').substringBefore('.')
                val raw = img + sub
                val order = intArrayOf(46,47,18,2,53,8,23,32,15,50,10,31,58,3,45,35,27,43,5,49,33,9,42,19,29,28,14,39,12,38,41,13,37,48,7,16,24,55,40,61,26,17,0,1,60,51,30,4,22,25,54,21,56,62,6,63,57,20,34,52,59,11,36,44)
                if (raw.length < 64) throw IllegalStateException("B站 WBI 密钥长度异常")
                val mixed = buildString { order.forEach { append(raw[it]) } }.take(32)
                biliWbiMixinKey = mixed
                biliWbiKeyFetchedAt = checkedAt
                return mixed
            }
        }

        fun signedUrl(path: String, params: Map<String, String>): String {
            val signed = params.mapValues { (_, value) -> value.replace(Regex("[!'()*]"), "") }.toMutableMap()
            signed["wts"] = (System.currentTimeMillis() / 1000L).toString()
            val sorted = signed.toSortedMap()
            val query = sorted.entries.joinToString("&") { (key, value) -> enc(key) + "=" + enc(value) }
            val digest = MessageDigest.getInstance("MD5").digest((query + mixinKey()).toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            return "https://api.bilibili.com$path?$query&w_rid=$digest"
        }

        val view = requestJson(signedUrl("/x/web-interface/wbi/view", mapOf("bvid" to bvid))) ?: return null
        if (view.optInt("code", -1) != 0) return null
        val cid = view.optJSONObject("data")?.optLong("cid", 0L) ?: 0L
        if (cid <= 0L) return null

        // Request the full DASH capability set first. Some videos expose audio only
        // after a lower quality retry; other public videos expose only progressive durl.
        fun audioFrom(play: JSONObject): String? {
            if (play.optInt("code", -1) != 0) return null
            val data = play.optJSONObject("data") ?: return null
            val audio = data.optJSONObject("dash")?.optJSONArray("audio")
            val dashUrl = (0 until (audio?.length() ?: 0))
                .mapNotNull { audio?.optJSONObject(it) }
                .mapNotNull { item ->
                    val primary = item.optString("baseUrl").ifBlank { item.optString("base_url") }
                    val backups = item.optJSONArray("backupUrl") ?: item.optJSONArray("backup_url")
                    (listOf(primary) + (0 until (backups?.length() ?: 0)).mapNotNull { backups?.optString(it) })
                        .firstOrNull { it.startsWith("https://") || it.startsWith("http://") }
                        ?.let { it to item.optLong("bandwidth", 0L) }
                }
                .maxByOrNull { it.second }?.first
            if (!dashUrl.isNullOrBlank()) return dashUrl

            // A number of videos return a progressive MP4 stream instead of DASH.
            // Media3 can play the muxed stream as audio even though it also contains video.
            val durl = data.optJSONArray("durl")
            for (i in 0 until (durl?.length() ?: 0)) {
                val item = durl?.optJSONObject(i) ?: continue
                val primary = item.optString("url")
                if (primary.startsWith("https://") || primary.startsWith("http://")) return primary
                val backups = item.optJSONArray("backup_url") ?: item.optJSONArray("backupUrl")
                for (j in 0 until (backups?.length() ?: 0)) {
                    val backup = backups?.optString(j).orEmpty()
                    if (backup.startsWith("https://") || backup.startsWith("http://")) return backup
                }
            }
            return null
        }

        val qualityOrder = listOf(80, 64, 32, 16)
        val selectedQuality = preferredQuality.toIntOrNull()?.takeIf { it in qualityOrder } ?: 80
        val qualityCandidates = qualityOrder.drop(qualityOrder.indexOf(selectedQuality))
        val endpoints = listOf("/x/player/wbi/playurl", "/x/player/playurl")
        for (quality in qualityCandidates) {
            for (endpoint in endpoints) {
                val params = mapOf(
                    "bvid" to bvid, "cid" to cid.toString(), "qn" to quality.toString(),
                    "fnval" to "4048", "fnver" to "0", "fourk" to "1",
                    "otype" to "json", "platform" to "web"
                )
                val play = requestJson(signedUrl(endpoint, params)) ?: continue
                audioFrom(play)?.let { return it }
            }
        }

        // Last-resort compatibility request: ask for progressive MP4 explicitly.
        val fallbackParams = mapOf(
            "bvid" to bvid, "cid" to cid.toString(), "qn" to "16",
            "fnval" to "0", "fnver" to "0", "fourk" to "0",
            "otype" to "json", "platform" to "html5"
        )
        for (endpoint in endpoints) {
            val play = requestJson(signedUrl(endpoint, fallbackParams)) ?: continue
            audioFrom(play)?.let { return it }
        }
        return null
    }


    /** Public mobile search endpoint; catalogue metadata is kept separate from stream resolution. */
    private fun searchKugou(query: String): List<Track> {
        val endpoint = "https://mobilecdn.kugou.com/api/v3/search/song?format=json&plat=0&keyword=" + enc(query) + "&page=1&pagesize=40&showtype=1&version=9108"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
            setRequestProperty("Referer", "https://www.kugou.com/")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val root = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val data = root.optJSONObject("data") ?: return emptyList()
            val items = data.optJSONArray("info") ?: data.optJSONArray("lists") ?: data.optJSONArray("list") ?: return emptyList()
            buildList {
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val hash = item.optString("FileHash").ifBlank { item.optString("filehash") }.ifBlank { item.optString("Hash") }
                    if (hash.isBlank()) continue
                    val title = item.optString("SongName").ifBlank { item.optString("songname") }.ifBlank { item.optString("FileName") }.trim()
                    if (title.isBlank()) continue
                    val artist = item.optString("SingerName").ifBlank { item.optString("singername") }.ifBlank { item.optString("Singer") }.ifBlank { "未知歌手" }
                    val album = item.optString("AlbumName").ifBlank { item.optString("album_name") }
                    val albumId = item.optString("AlbumID").ifBlank { item.optString("album_id") }
                    val seconds = item.optLong("Duration", item.optLong("duration", 0L)).coerceAtLeast(0L)
                    val image = item.optString("Image").ifBlank { item.optString("img") }.replace("{size}", "400").replace("{SIZE}", "400").let { if (it.startsWith("//")) "https:$it" else it }.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                    val stableId = -5_000_000_000L - (hash.hashCode().toLong() and 0x7fffffffL)
                    add(Track(stableId, title, artist, album.ifBlank { "酷狗音乐" }, "在线曲库 · 酷狗音乐", seconds * 1000L, Uri.parse("https://www.kugou.com/song/#hash=$hash"), image, PROVIDER_KUGOU, hash + "|" + albumId))
                }
            }
        } finally { connection.disconnect() }
    }

    private fun resolveKugouUrls(tracks: List<Track>): Map<String, String> {
        val resolved = linkedMapOf<String, String>()
        tracks.distinctBy { it.sourceId }.forEach { track ->
            val parts = track.sourceId.orEmpty().split("|", limit = 2)
            val hash = parts.firstOrNull().orEmpty()
            if (hash.isBlank()) return@forEach
            val albumId = parts.getOrNull(1).orEmpty()
            val endpoint = "https://wwwapi.kugou.com/yy/index.php?r=play/getdata&hash=" + enc(hash) + if (albumId.isNotBlank()) "&album_id=" + enc(albumId) else ""
            val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                connectTimeout = 9000
                readTimeout = 12000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
                setRequestProperty("Referer", "https://www.kugou.com/")
            }
            try {
                if (connection.responseCode !in 200..299) return@forEach
                val root = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                val data = root.optJSONObject("data") ?: return@forEach
                val url = data.optString("play_url").ifBlank { data.optString("play_backup_url") }
                if (url.startsWith("https://") || url.startsWith("http://")) resolved[track.sourceId.orEmpty()] = url
            } finally { connection.disconnect() }
        }
        return resolved
    }

    fun matchOtherPlatformTrack(title: String, artist: String, album: String, durationMs: Long): Track? {
        if (title.isBlank()) return null
        val query = listOf(title, artist, album).filter { it.isNotBlank() }.joinToString(" ")
        fun normalize(value: String) = value.lowercase().replace(Regex("[\\p{P}\\s·・、，。！？：；（）【】《》「」『』_-]"), "")
        val wantedTitle = normalize(title)
        val wantedArtist = normalize(artist)
        val wantedAlbum = normalize(album)
        val candidates = runCatching { searchQQ(query) }.getOrDefault(emptyList()) + runCatching { searchKugou(query) }.getOrDefault(emptyList())
        val ranked = candidates.mapNotNull { candidate ->
            val candidateTitle = normalize(candidate.title)
            val candidateArtist = normalize(candidate.artist)
            val candidateAlbum = normalize(candidate.album)
            if (candidateTitle.isBlank() || (candidateTitle != wantedTitle && !candidateTitle.contains(wantedTitle) && !wantedTitle.contains(candidateTitle))) return@mapNotNull null
            var score = if (candidateTitle == wantedTitle) 6 else 3
            if (wantedArtist.isNotBlank()) score += when { candidateArtist == wantedArtist -> 4; candidateArtist.contains(wantedArtist) || wantedArtist.contains(candidateArtist) -> 2; else -> -3 }
            if (wantedAlbum.isNotBlank()) score += when { candidateAlbum == wantedAlbum -> 3; candidateAlbum.contains(wantedAlbum) || wantedAlbum.contains(candidateAlbum) -> 1; else -> -1 }
            if (durationMs > 0L && candidate.duration > 0L) {
                val delta = kotlin.math.abs(candidate.duration - durationMs)
                score += when { delta <= 2500L -> 3; delta <= 6000L -> 2; delta <= 12000L -> 1; delta > 30000L -> -3; else -> 0 }
            }
            candidate to score
        }.sortedByDescending { it.second }
        val best = ranked.firstOrNull() ?: return null
        val second = ranked.getOrNull(1)?.second ?: Int.MIN_VALUE
        if (best.second < 8 || (second != Int.MIN_VALUE && best.second - second < 2)) return null
        return best.first
    }

    private fun searchQQ(query: String): List<Track> {
        val param = JSONObject().put("query", query).put("search_type", 0).put("num_per_page", 50).put("page_num", 1)
        val payload = JSONObject()
            .put("comm", JSONObject().put("ct", 11).put("cv", "1003006"))
            .put("req", JSONObject().put("module", "music.search.SearchCgiService").put("method", "DoSearchForQQMusicMobile").put("param", param))
        val connection = (URL("https://u.y.qq.com/cgi-bin/musicu.fcg?format=json&data=" + enc(payload.toString())).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36")
            setRequestProperty("Referer", "https://y.qq.com/")
            setRequestProperty("Origin", "https://y.qq.com")
            setRequestProperty("Accept", "application/json, text/plain, */*")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val root = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val req = root.optJSONObject("req") ?: return emptyList()
            if (req.optInt("code", -1) != 0) return emptyList()
            val body = req.optJSONObject("data")?.optJSONObject("body") ?: return emptyList()
            val songs = body.optJSONArray("item_song") ?: body.optJSONObject("song")?.optJSONArray("list") ?: return emptyList()
            buildList {
                for (i in 0 until songs.length()) {
                    val item = songs.optJSONObject(i) ?: continue
                    val mid = item.optString("mid").ifBlank { item.optString("songmid") }
                    val title = item.optString("name").ifBlank { item.optString("songname") }
                    if (mid.isBlank() || title.isBlank()) continue
                    val singers = item.optJSONArray("singer")
                    val artist = (0 until (singers?.length() ?: 0)).mapNotNull { singers?.optJSONObject(it)?.optString("name") }
                        .filter { it.isNotBlank() }.joinToString("/")
                    val album = item.optJSONObject("album")
                    val albumMid = album?.optString("mid").orEmpty().ifBlank { item.optString("albummid") }
                    val albumName = album?.optString("name").orEmpty().ifBlank { item.optString("albumname") }
                    val duration = item.optLong("interval", 0L) * 1000L
                    val stableId = -3_000_000_000L - (mid.hashCode().toLong().and(0x7fffffffL))
                    val cover = albumMid.takeIf { it.isNotBlank() }?.let { "https://y.qq.com/music/photo_new/T002R800x800M000" + it + ".jpg" }
                    add(Track(
                        id = stableId, title = title, artist = artist.ifBlank { "未知歌手" },
                        album = albumName.ifBlank { "QQ音乐" }, folder = "在线曲库 · QQ音乐",
                        duration = duration, uri = Uri.parse("https://y.qq.com/n/ryqq/song/" + mid),
                        artworkUrl = cover, source = PROVIDER_QQ, sourceId = mid
                    ))
                }
            }
        } finally { connection.disconnect() }
    }

    private fun resolveQQUrls(songMids: List<String>): Map<String, String> {
        val ids = JSONArray(songMids.distinct())
        val types = JSONArray().apply { repeat(songMids.distinct().size) { put(0) } }
        // QQ Music's vkey endpoint expects a filename for every songmid.
        // Without it, midurlinfo is commonly returned with an empty purl.
        val filenames = JSONArray().apply {
            songMids.distinct().forEach { put("M500" + it + ".mp3") }
        }
        val param = JSONObject()
            .put("guid", System.currentTimeMillis().toString().takeLast(10))
            .put("songmid", ids)
            .put("songtype", types)
            .put("filename", filenames)
            .put("uin", "0").put("loginflag", 1).put("platform", "20")
        val payload = JSONObject().put("comm", JSONObject().put("ct", 24).put("cv", 0))
            .put("req", JSONObject().put("module", "vkey.GetVkeyServer").put("method", "CgiGetVkey").put("param", param))
        val connection = (URL("https://u.y.qq.com/cgi-bin/musicu.fcg?format=json&data=" + enc(payload.toString())).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36")
            setRequestProperty("Referer", "https://y.qq.com/")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyMap()
            val root = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val req = root.optJSONObject("req") ?: root.optJSONObject("req_0") ?: return emptyMap()
            val data = req.optJSONObject("data") ?: return emptyMap()
            val info = data.optJSONArray("midurlinfo") ?: return emptyMap()
            val sip = data.optJSONArray("sip")
            buildMap {
                for (i in 0 until info.length()) {
                    val item = info.optJSONObject(i) ?: continue
                    val mid = item.optString("songmid")
                    val purl = item.optString("purl")
                    if (mid.isBlank() || purl.isBlank()) continue
                    val prefix = sip?.optString(0).orEmpty()
                    put(mid, if (purl.startsWith("http")) purl else prefix + purl)
                }
            }
        } finally { connection.disconnect() }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
