package com.qianqian.player

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Persistent local playlist metadata. Removing a track never deletes the source audio file. */
data class PlaylistSnapshot(
    val favorites: Set<Long> = emptySet(),
    val hiddenLocalIds: Set<Long> = emptySet(),
    val playlists: Map<String, List<Long>> = emptyMap()
)

object PlaylistStore {
    private const val PREFS = "qianqian_playlists"
    private const val KEY = "snapshot"

    fun load(context: Context): PlaylistSnapshot = runCatching {
        val root = JSONObject(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "{}") ?: "{}")
        fun ids(name: String): Set<Long> {
            val a = root.optJSONArray(name) ?: JSONArray()
            return (0 until a.length()).mapNotNull { a.optLong(it).takeIf { id -> id != 0L } }.toSet()
        }
        val source = root.optJSONObject("playlists") ?: JSONObject()
        val lists = linkedMapOf<String, List<Long>>()
        source.keys().forEach { name ->
            val a = source.optJSONArray(name) ?: JSONArray()
            lists[name] = (0 until a.length()).mapNotNull { a.optLong(it).takeIf { id -> id != 0L } }
        }
        PlaylistSnapshot(ids("favorites"), ids("hidden"), lists)
    }.getOrDefault(PlaylistSnapshot())

    fun export(snapshot: PlaylistSnapshot): String {
        val root = JSONObject()
        fun array(values: Collection<Long>) = JSONArray().also { a -> values.forEach(a::put) }
        root.put("favorites", array(snapshot.favorites))
        root.put("hidden", array(snapshot.hiddenLocalIds))
        val lists = JSONObject()
        snapshot.playlists.forEach { (name, ids) -> lists.put(name, array(ids.distinct())) }
        root.put("playlists", lists)
        return root.toString()
    }

    fun restore(raw: String): PlaylistSnapshot = runCatching {
        val root = JSONObject(raw)
        fun ids(name: String): Set<Long> {
            val a = root.optJSONArray(name) ?: JSONArray()
            return (0 until a.length()).mapNotNull { a.optLong(it).takeIf { id -> id != 0L } }.toSet()
        }
        val source = root.optJSONObject("playlists") ?: JSONObject()
        val lists = linkedMapOf<String, List<Long>>()
        source.keys().forEach { name ->
            val a = source.optJSONArray(name) ?: JSONArray()
            lists[name] = (0 until a.length()).mapNotNull { a.optLong(it).takeIf { id -> id != 0L } }
        }
        PlaylistSnapshot(ids("favorites"), ids("hidden"), lists)
    }.getOrDefault(PlaylistSnapshot())

    fun save(context: Context, snapshot: PlaylistSnapshot) {
        val root = JSONObject()
        fun array(values: Collection<Long>) = JSONArray().also { a -> values.forEach(a::put) }
        root.put("favorites", array(snapshot.favorites))
        root.put("hidden", array(snapshot.hiddenLocalIds))
        val lists = JSONObject()
        snapshot.playlists.forEach { (name, ids) -> lists.put(name, array(ids.distinct())) }
        root.put("playlists", lists)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, root.toString()).apply()
    }
}
