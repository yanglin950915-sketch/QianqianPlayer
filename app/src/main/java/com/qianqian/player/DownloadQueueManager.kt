package com.qianqian.player

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class DownloadTask(
    val id: String,
    val title: String,
    val artist: String,
    val source: String,
    val sourceId: String,
    val status: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val error: String = ""
) {
    val progress: Int get() = if (totalBytes > 0) ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0
}

/**
 * Persistent download queue. Each task downloads into an app-private .part file and only
 * publishes the final document after the transfer has completed. HTTP Range is used to resume.
 */
object DownloadQueueManager {
    private const val PREFS = "qianqian_download_queue"
    private const val KEY = "tasks"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    private val cancelled = ConcurrentHashMap.newKeySet<String>()
    private val paused = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var activeCount = 0

    fun tasks(context: Context): List<DownloadTask> = load(context)
    fun startPending(context: Context) { start(context.applicationContext) }
    fun restoreAfterAppLaunch(context: Context) {
        val recovered = load(context).map { task ->
            if (task.status == "downloading" || task.status == "resolving") task.copy(status = "queued") else task
        }
        save(context, recovered)
        if (recovered.any { it.status == "queued" }) {
            runCatching { androidx.core.content.ContextCompat.startForegroundService(context, android.content.Intent(context, DownloadQueueService::class.java)) }
            start(context.applicationContext)
        }
    }

    fun enqueue(context: Context, tracks: List<Track>) {
        val existing = load(context).associateBy { it.id }.toMutableMap()
        tracks.filter { it.sourceId != null && it.source in setOf(
            OnlineMusicRepository.PROVIDER_NETEASE,
            OnlineMusicRepository.PROVIDER_QQ,
            OnlineMusicRepository.PROVIDER_BILIBILI
        ) }.forEach { track ->
            val id = "${track.source}:${track.sourceId}"
            if (existing[id]?.status !in setOf("queued", "downloading", "completed")) {
                existing[id] = DownloadTask(id, track.title, track.artist, track.source, track.sourceId!!, "queued", 0, 0)
            }
        }
        save(context, existing.values.toList())
        runCatching { androidx.core.content.ContextCompat.startForegroundService(context, android.content.Intent(context, DownloadQueueService::class.java)) }
        start(context.applicationContext)
    }

    fun pause(id: String) { paused.add(id) }
    fun resume(context: Context, id: String) {
        paused.remove(id)
        update(context, id) { it.copy(status = "queued", error = "") }
        runCatching { androidx.core.content.ContextCompat.startForegroundService(context, android.content.Intent(context, DownloadQueueService::class.java)) }
        start(context.applicationContext)
    }
    fun cancel(context: Context, id: String) {
        cancelled.add(id)
        paused.remove(id)
        update(context, id) { it.copy(status = "cancelled") }
        File(context.filesDir, "downloads/${safeId(id)}.part").delete()
    }
    fun retry(context: Context, id: String) {
        cancelled.remove(id)
        paused.remove(id)
        update(context, id) { it.copy(status = "queued", error = "") }
        runCatching { androidx.core.content.ContextCompat.startForegroundService(context, android.content.Intent(context, DownloadQueueService::class.java)) }
        start(context.applicationContext)
    }

    @Synchronized private fun start(context: Context) {
        if (!running.compareAndSet(false, true)) return
        scope.launch {
            try {
                synchronized(DownloadQueueManager) {
                    save(context, load(context).map { task ->
                        if (task.status == "downloading" || task.status == "resolving") task.copy(status = "queued") else task
                    })
                }
                val prefs = context.getSharedPreferences("qianqian_player", Context.MODE_PRIVATE)
                val concurrency = prefs.getInt("download_concurrency", 2).coerceIn(1, 4)
                val semaphore = Semaphore(concurrency)
                while (true) {
                    val pending = load(context).filter { it.status == "queued" }.take(concurrency)
                    if (pending.isEmpty()) break
                    coroutineScope {
                        pending.map { task -> async {
                            semaphore.withPermit { downloadOne(context, task) }
                        } }.awaitAll()
                    }
                }
            } finally {
                running.set(false)
                if (load(context).any { it.status == "queued" }) start(context)
            }
        }
    }

    private suspend fun downloadOne(context: Context, task: DownloadTask) = withContext(Dispatchers.IO) {
        update(context, task.id) { it.copy(status = "resolving", error = "") }
        try {
            if (context.getSharedPreferences("qianqian_player", 0).getBoolean("download_only_wifi", false)) {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
                val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
                if (caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) != true) {
                    error("已开启仅 Wi-Fi 下载，请连接 Wi-Fi 后重试")
                }
            }
            val sourceTrack = Track(
                id = task.id.hashCode().toLong(),
                title = task.title, artist = task.artist, album = "", folder = "",
                duration = 0L, uri = Uri.EMPTY, source = task.source, sourceId = task.sourceId
            )
            val resolved = OnlineMusicRepository.resolveQueue(
                listOf(sourceTrack),
                PlatformAuthStore.cookies(context, "netease"),
                PlatformAuthStore.cookies(context, "bilibili"),
                preferredAudioQuality = context.getSharedPreferences("qianqian_player", 0).getString("download_audio_quality", "higher") ?: "higher",
                preferredBiliQuality = context.getSharedPreferences("qianqian_player", 0).getString("download_bili_quality", "80") ?: "80"
            ).firstOrNull()?.uri ?: error("无法获取下载地址，请检查平台登录状态")
            if (resolved.scheme !in listOf("http", "https")) error("音源地址无效")
            val dir = File(context.filesDir, "downloads").apply { mkdirs() }
            val partial = File(dir, "${safeId(task.id)}.part")
            val connection = (URL(resolved.toString()).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 QianqianPlayer Android")
                setRequestProperty("Accept-Encoding", "identity")
                when (task.source) {
                    OnlineMusicRepository.PROVIDER_BILIBILI -> {
                        setRequestProperty("Referer", "https://www.bilibili.com/")
                        val cookie = PlatformAuthStore.cookies(context, "bilibili").entries.joinToString("; ") { it.key + "=" + it.value }
                        if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
                    }
                    OnlineMusicRepository.PROVIDER_NETEASE -> {
                        setRequestProperty("Referer", "https://music.163.com/")
                        val cookie = PlatformAuthStore.cookies(context, "netease").entries.joinToString("; ") { it.key + "=" + it.value }
                        if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
                    }
                    OnlineMusicRepository.PROVIDER_QQ -> setRequestProperty("Referer", "https://y.qq.com/")
                }
                if (partial.exists() && partial.length() > 0L) setRequestProperty("Range", "bytes=${partial.length()}-")
            }
            try {
                val code = connection.responseCode
                val append = code == HttpURLConnection.HTTP_PARTIAL
                if (code !in 200..299) error("HTTP $code")
                if (append) {
                    val rangeStart = connection.getHeaderField("Content-Range")?.substringAfter("bytes ")?.substringBefore('-')?.toLongOrNull()
                    if (rangeStart != null && rangeStart != partial.length()) error("服务器续传位置不匹配，已保留临时文件，请重试")
                }
                if (!append) partial.outputStream().use { } // server ignored Range: safely restart from byte zero
                val totalFromRange = connection.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                val total = totalFromRange ?: connection.getHeaderFieldLong("Content-Length", -1L).let { if (it > 0) it + if (append) partial.length() else 0 else -1L }
                update(context, task.id) { it.copy(status = "downloading", totalBytes = total, downloadedBytes = partial.length()) }
                connection.inputStream.use { input ->
                    java.io.FileOutputStream(partial, append).use { sink ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (task.id in cancelled) throw CancellationException("已取消")
                            while (task.id in paused) {
                                update(context, task.id) { it.copy(status = "paused") }
                                delay(300)
                            }
                            val count = input.read(buffer)
                            if (count < 0) break
                            sink.write(buffer, 0, count)
                            val current = partial.length()
                            update(context, task.id) { it.copy(status = "downloading", downloadedBytes = current, totalBytes = total) }
                        }
                    }
                }
                if (total > 0 && partial.length() < total) error("文件未完整下载：${partial.length()}/$total")
                val completedBytes = partial.length()
                publish(context, task, partial, resolved)
                partial.delete()
                update(context, task.id) { it.copy(status = "completed", downloadedBytes = completedBytes, totalBytes = completedBytes, error = "") }
            } finally {
                connection.disconnect()
            }
        } catch (cancel: CancellationException) {
            update(context, task.id) { it.copy(status = if (task.id in cancelled) "cancelled" else "paused") }
        } catch (error: Exception) {
            update(context, task.id) { it.copy(status = "failed", error = error.message ?: "下载失败") }
        } finally {
            cancelled.remove(task.id)
            paused.remove(task.id)
        }
    }

    private fun publish(context: Context, task: DownloadTask, partial: File, mediaUri: Uri) {
        val treeText = context.getSharedPreferences("qianqian_player", 0).getString("download_tree_uri", null)
            ?: error("请先选择下载目录")
        val tree = Uri.parse(treeText)
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val safe = (task.title + " - " + task.artist).replace(Regex("[\\\\/:*?\"<>|]"), "_").take(100)
        val extension = mediaUri.lastPathSegment?.substringAfterLast('.', "")?.takeIf { it.matches(Regex("[A-Za-z0-9]{2,5}")) } ?: "mp3"
        val mime = if (extension.equals("m4a", true) || extension.equals("mp4", true)) "audio/mp4" else "audio/mpeg"
        val target = DocumentsContract.createDocument(context.contentResolver, root, mime, "$safe.$extension")
            ?: error("无法创建目标文件")
        try {
            context.contentResolver.openOutputStream(target, "w")?.use { output -> partial.inputStream().use { it.copyTo(output) } }
                ?: error("无法写入目标文件")
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
            throw e
        }
    }

    private fun safeId(id: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(id.toByteArray(Charsets.UTF_8)).take(12).joinToString("") { "%02x".format(it) }
    private fun load(context: Context): List<DownloadTask> = runCatching {
        val array = JSONArray(context.getSharedPreferences(PREFS, 0).getString(KEY, "[]") ?: "[]")
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            DownloadTask(o.getString("id"), o.getString("title"), o.getString("artist"), o.getString("source"),
                o.getString("sourceId"), o.getString("status"), o.optLong("downloaded"), o.optLong("total"), o.optString("error"))
        }
    }.getOrDefault(emptyList())
    private fun save(context: Context, tasks: List<DownloadTask>) {
        val array = JSONArray()
        tasks.forEach { t -> array.put(JSONObject().put("id", t.id).put("title", t.title).put("artist", t.artist)
            .put("source", t.source).put("sourceId", t.sourceId).put("status", t.status)
            .put("downloaded", t.downloadedBytes).put("total", t.totalBytes).put("error", t.error)) }
        context.getSharedPreferences(PREFS, 0).edit().putString(KEY, array.toString()).apply()
    }
    private fun update(context: Context, id: String, transform: (DownloadTask) -> DownloadTask) {
        synchronized(this) {
            save(context, load(context).map { if (it.id == id) transform(it) else it })
        }
    }
}
