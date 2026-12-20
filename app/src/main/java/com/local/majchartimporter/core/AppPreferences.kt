package com.local.majchartimporter.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class BookmarkItem(
    val id: String,
    val title: String,
    val url: String
)

data class ImportHistoryItem(
    val timestampMs: Long,
    val archiveName: String,
    val versionFolder: String,
    val titleFolder: String,
    val targetPath: String,
    val status: ChartImportOutcomeStatus,
    val message: String? = null
)

/**
 * Persists user bookmarks, preferences, and import history locally in SharedPreferences.
 */
class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var homeUrl: String
        get() = prefs.getString(KEY_HOME_URL, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_HOME_URL, value.trim()).apply()

    var lastUrl: String
        get() = prefs.getString(KEY_LAST_URL, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_LAST_URL, value.trim()).apply()

    var autoImportAfterDownload: Boolean
        get() = prefs.getBoolean(KEY_AUTO_IMPORT, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_IMPORT, value).apply()

    var deleteTempArchiveAfterImport: Boolean
        get() = prefs.getBoolean(KEY_DELETE_TEMP, true)
        set(value) = prefs.edit().putBoolean(KEY_DELETE_TEMP, value).apply()

    var skinSourcePreferCnb: Boolean
        get() = prefs.getBoolean(KEY_SKIN_PREFER_CNB, true)
        set(value) = prefs.edit().putBoolean(KEY_SKIN_PREFER_CNB, value).apply()

    var userAgentMode: UserAgentMode
        get() {
            val raw = prefs.getString(KEY_UA_MODE, UserAgentMode.CHROME_MOBILE.name)
            return runCatching { UserAgentMode.valueOf(raw ?: UserAgentMode.CHROME_MOBILE.name) }
                .getOrDefault(UserAgentMode.CHROME_MOBILE)
        }
        set(value) = prefs.edit().putString(KEY_UA_MODE, value.name).apply()

    var customUserAgent: String
        get() = prefs.getString(KEY_CUSTOM_UA, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_CUSTOM_UA, value.trim()).apply()

    fun getInstalledSkinSizes(): Map<String, Long> {
        val raw = prefs.getString(KEY_INSTALLED_SKIN_SIZES, "{}") ?: "{}"
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        return buildMap {
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key, obj.optLong(key, -1L))
            }
        }
    }

    fun recordInstalledSkinSize(skinName: String, zipSizeBytes: Long) {
        val map = getInstalledSkinSizes().toMutableMap()
        map[skinName] = zipSizeBytes
        saveInstalledSkinSizes(map)
    }

    fun removeInstalledSkinSize(skinName: String) {
        val map = getInstalledSkinSizes().toMutableMap()
        map.remove(skinName)
        saveInstalledSkinSizes(map)
    }

    private fun saveInstalledSkinSizes(map: Map<String, Long>) {
        val obj = JSONObject()
        for ((k, v) in map) {
            obj.put(k, v)
        }
        prefs.edit().putString(KEY_INSTALLED_SKIN_SIZES, obj.toString()).apply()
    }

    fun getBookmarks(): List<BookmarkItem> {
        val raw = prefs.getString(KEY_BOOKMARKS, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val title = obj.optString("title")
                val url = obj.optString("url")
                if (id.isNotBlank() && url.isNotBlank()) {
                    add(BookmarkItem(id, title.ifBlank { url }, url))
                }
            }
        }
    }

    fun saveBookmarks(items: List<BookmarkItem>) {
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("url", item.url)
                }
            )
        }
        prefs.edit().putString(KEY_BOOKMARKS, arr.toString()).apply()
    }

    fun getHistory(): List<ImportHistoryItem> {
        val raw = prefs.getString(KEY_HISTORY, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val statusName = obj.optString("status", ChartImportOutcomeStatus.IMPORTED.name)
                val status = runCatching { ChartImportOutcomeStatus.valueOf(statusName) }
                    .getOrDefault(ChartImportOutcomeStatus.IMPORTED)
                add(
                    ImportHistoryItem(
                        timestampMs = obj.optLong("ts", 0L),
                        archiveName = obj.optString("archive"),
                        versionFolder = obj.optString("version"),
                        titleFolder = obj.optString("title"),
                        targetPath = obj.optString("path"),
                        status = status,
                        message = obj.optString("msg").ifBlank { null }
                    )
                )
            }
        }
    }

    fun appendHistory(newItems: List<ImportHistoryItem>) {
        val merged = (newItems + getHistory()).take(MAX_HISTORY)
        val arr = JSONArray()
        for (item in merged) {
            arr.put(
                JSONObject().apply {
                    put("ts", item.timestampMs)
                    put("archive", item.archiveName)
                    put("version", item.versionFolder)
                    put("title", item.titleFolder)
                    put("path", item.targetPath)
                    put("status", item.status.name)
                    put("msg", item.message.orEmpty())
                }
            )
        }
        prefs.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun clearHistory() {
        prefs.edit().putString(KEY_HISTORY, "[]").apply()
    }

    companion object {
        private const val PREFS_NAME = "majdata_chart_importer_prefs"
        private const val KEY_HOME_URL = "home_url"
        private const val KEY_LAST_URL = "last_url"
        private const val KEY_AUTO_IMPORT = "auto_import"
        private const val KEY_DELETE_TEMP = "delete_temp"
        private const val KEY_SKIN_PREFER_CNB = "skin_prefer_cnb"
        private const val KEY_UA_MODE = "user_agent_mode"
        private const val KEY_CUSTOM_UA = "custom_user_agent"
        private const val KEY_INSTALLED_SKIN_SIZES = "installed_skin_sizes"
        private const val KEY_BOOKMARKS = "bookmarks"
        private const val KEY_HISTORY = "history"
        private const val MAX_HISTORY = 200
    }
}
