package com.aroet.arousik.data

import android.content.Context
import android.content.SharedPreferences
import com.aroet.arousik.model.Playlist
import org.json.JSONArray
import org.json.JSONObject

class PreferencesManager(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("arousik_prefs", Context.MODE_PRIVATE)

    fun isOnboardingCompleted(): Boolean {
        return prefs.getBoolean("onboarding_completed", false)
    }

    fun setOnboardingCompleted(completed: Boolean) {
        prefs.edit().putBoolean("onboarding_completed", completed).apply()
    }

    fun getFavoriteIds(): Set<String> {
        return prefs.getStringSet("favorite_ids", emptySet()) ?: emptySet()
    }

    fun saveFavoriteIds(ids: Set<String>) {
        prefs.edit().putStringSet("favorite_ids", ids).apply()
    }

    fun getTrashedSongIds(): Set<String> {
        return prefs.getStringSet("trashed_song_ids", emptySet()) ?: emptySet()
    }

    fun saveTrashedSongIds(ids: Set<String>) {
        prefs.edit().putStringSet("trashed_song_ids", ids).apply()
    }

    fun getRecentlyPlayedIds(): List<String> {
        val raw = prefs.getString("recently_played", "") ?: ""
        return if (raw.isBlank()) emptyList() else raw.split(",")
    }

    fun saveRecentlyPlayedId(id: String) {
        val current = getRecentlyPlayedIds().toMutableList()
        current.remove(id)
        current.add(0, id)
        if (current.size > 20) current.removeAt(current.size - 1)
        prefs.edit().putString("recently_played", current.joinToString(",")).apply()
    }

    fun getAppTheme(): String {
        // v10: Amethyst Midnight became the signature theme. Move users who were still on the
        // old Titanium default over once; any theme picked afterwards is respected.
        if (!prefs.getBoolean("theme_amethyst_default_v10", false)) {
            val editor = prefs.edit().putBoolean("theme_amethyst_default_v10", true)
            if (prefs.getString("app_theme", null).let { it == null || it == "graphite" }) {
                editor.putString("app_theme", "amethyst")
            }
            editor.apply()
        }
        return prefs.getString("app_theme", "amethyst") ?: "amethyst"
    }

    fun saveAppTheme(key: String) {
        prefs.edit().putString("app_theme", key).apply()
    }

    fun isShuffleEnabled(): Boolean = prefs.getBoolean("shuffle_enabled", false)

    fun saveShuffleEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("shuffle_enabled", enabled).apply()
    }

    /** 0 = off, 1 = repeat all, 2 = repeat one */
    fun getRepeatMode(): Int = prefs.getInt("repeat_mode", 0).coerceIn(0, 2)

    fun saveRepeatMode(mode: Int) {
        prefs.edit().putInt("repeat_mode", mode.coerceIn(0, 2)).apply()
    }

    fun hasAskedNotificationPermission(): Boolean = prefs.getBoolean("asked_notification_permission", false)

    fun setAskedNotificationPermission() {
        prefs.edit().putBoolean("asked_notification_permission", true).apply()
    }

    // Edited song tags are kept here so a library re-scan does not silently undo them.
    fun getSongTagOverrides(): Map<Long, Triple<String, String, String>> {
        val raw = prefs.getString("song_tag_overrides", "{}") ?: "{}"
        val result = mutableMapOf<Long, Triple<String, String, String>>()
        try {
            val obj = JSONObject(raw)
            obj.keys().forEach { key ->
                val item = obj.getJSONObject(key)
                result[key.toLong()] = Triple(
                    item.optString("title"),
                    item.optString("artist"),
                    item.optString("album")
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return result
    }

    fun saveSongTagOverride(songId: Long, title: String, artist: String, album: String) {
        val raw = prefs.getString("song_tag_overrides", "{}") ?: "{}"
        val obj = try { JSONObject(raw) } catch (e: Exception) { JSONObject() }
        obj.put(
            songId.toString(),
            JSONObject().put("title", title).put("artist", artist).put("album", album)
        )
        prefs.edit().putString("song_tag_overrides", obj.toString()).apply()
    }

    fun getLyricsOffset(trackId: Long): Long = prefs.getLong("lyrics_offset_$trackId", 0L).coerceIn(-LyricsText.MAX_USER_OFFSET_MS, LyricsText.MAX_USER_OFFSET_MS)

    fun saveLyricsOffset(trackId: Long, offsetMs: Long) {
        prefs.edit().putLong("lyrics_offset_$trackId", offsetMs.coerceIn(-LyricsText.MAX_USER_OFFSET_MS, LyricsText.MAX_USER_OFFSET_MS)).apply()
    }

    fun getPlaylists(): List<Playlist> {
        val raw = prefs.getString("custom_playlists", "[]") ?: "[]"
        val list = mutableListOf<Playlist>()
        try {
            val jsonArray = JSONArray(raw)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val id = obj.getString("id")
                val name = obj.getString("name")
                val songArray = obj.getJSONArray("songIds")
                val songIds = mutableListOf<String>()
                for (j in 0 until songArray.length()) {
                    songIds.add(songArray.getString(j))
                }
                list.add(Playlist(id, name, songIds))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    fun savePlaylists(playlists: List<Playlist>) {
        val jsonArray = JSONArray()
        for (p in playlists) {
            val obj = JSONObject()
            obj.put("id", p.id)
            obj.put("name", p.name)
            val songArray = JSONArray()
            p.songIds.forEach { songArray.put(it) }
            obj.put("songIds", songArray)
            jsonArray.put(obj)
        }
        prefs.edit().putString("custom_playlists", jsonArray.toString()).apply()
    }
}
