package com.local.majchartimporter.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

enum class SettingsTarget {
    USER,
    SYSTEM
}

data class OnlineMirrorPreset(
    val label: String,
    val url: String
)

data class OnlineConfigSnapshot(
    val sourceFile: File,
    val isLegacySingleFile: Boolean,
    val onlineEnabled: Boolean,
    val endpointName: String,
    val endpointUrl: String,
    val username: String,
    val password: String,
    val autoLogin: Boolean,
    val proxyEnabled: Boolean,
    val proxyUrl: String
)

/**
 * Safely reads, mutates, backs up, and writes MajdataPlay JSON settings files
 * without discarding unknown keys or keys owned by other MajdataPlay versions.
 */
object MajSettingsStore {
    val ONLINE_MIRROR_PRESETS = listOf(
        OnlineMirrorPreset("官方站 (majdata.net)", "https://majdata.net/api3/api/"),
        OnlineMirrorPreset("大陆镜像 1 (maj.moyingmoe.top)", "https://maj.moyingmoe.top/api3/api/"),
        OnlineMirrorPreset("大陆镜像 2 (maj-2.moyingmoe.top)", "https://maj-2.moyingmoe.top/api3/api/"),
        OnlineMirrorPreset("大陆镜像 3 (maj-3.moyingmoe.top)", "https://maj-3.moyingmoe.top/api3/api/")
    )

    fun readJsonObject(file: File): JSONObject {
        if (!file.exists()) {
            return JSONObject()
        }
        val raw = file.readText(StandardCharsets.UTF_8).removePrefix("\uFEFF").trim()
        if (raw.isEmpty() || raw == "null") {
            return JSONObject()
        }
        return JSONObject(raw)
    }

    /**
     * Backs up the existing file to `<name>.bak` (if it exists) and writes the updated JSON via a `.tmp` sibling.
     */
    fun writeJsonObjectSafely(file: File, json: JSONObject) {
        file.parentFile?.let { parent ->
            if (!parent.exists() && !parent.mkdirs()) {
                throw IllegalStateException("无法创建目录: ${parent.absolutePath}")
            }
        }

        if (file.exists()) {
            val backupFile = File(file.parentFile, "${file.name}.bak")
            runCatching { file.copyTo(backupFile, overwrite = true) }
        }

        val serialized = json.toString(2) + "\n"
        val tmpFile = File(file.parentFile, "${file.name}.tmp")
        try {
            tmpFile.writeText(serialized, StandardCharsets.UTF_8)
            if (file.exists() && !file.delete()) {
                // Fallback direct overwrite if rename cannot replace an existing file on this filesystem.
                file.writeText(serialized, StandardCharsets.UTF_8)
                runCatching { tmpFile.delete() }
                return
            }
            if (!tmpFile.renameTo(file)) {
                tmpFile.copyTo(file, overwrite = true)
                runCatching { tmpFile.delete() }
            }
        } catch (e: Exception) {
            runCatching { tmpFile.delete() }
            throw e
        }
    }

    fun getDisplaySkin(userSettingsFile: File): String? {
        if (!userSettingsFile.exists()) return null
        return runCatching {
            val root = readJsonObject(userSettingsFile)
            root.optJSONObject("Display")?.optString("Skin")?.ifBlank { null }
        }.getOrNull()
    }

    fun setDisplaySkin(userSettingsFile: File, skinName: String) {
        val root = readJsonObject(userSettingsFile)
        val display = root.optJSONObject("Display") ?: JSONObject().also { root.put("Display", it) }
        display.put("Skin", skinName)
        writeJsonObjectSafely(userSettingsFile, root)
    }

    /**
     * Resolves whether online settings live in system-settings.json (v2.1+) or legacy settings.json.
     */
    fun loadOnlineConfig(majdataRootDir: File): OnlineConfigSnapshot {
        val systemFile = File(majdataRootDir, StorageHelper.SYSTEM_SETTINGS_FILE)
        val userFile = File(majdataRootDir, StorageHelper.USER_SETTINGS_FILE)
        val useLegacy = !systemFile.exists() && userFile.exists()
        val targetFile = if (useLegacy) userFile else systemFile
        val root = if (targetFile.exists()) readJsonObject(targetFile) else JSONObject()

        val networkObj = root.optJSONObject("Network")
        val onlineObj = networkObj?.optJSONObject("Online") ?: root.optJSONObject("Online")
        val proxyObj = networkObj?.optJSONObject("Proxy")
        val endpoints = onlineObj?.optJSONArray("ApiEndpoints")
        val firstEndpoint = endpoints?.optJSONObject(0)

        val proxyEnabled = when {
            proxyObj != null -> proxyObj.optBoolean("Enable", false)
            onlineObj != null && onlineObj.has("UseProxy") -> onlineObj.optBoolean("UseProxy", false)
            else -> false
        }
        val proxyUrl = when {
            proxyObj != null -> proxyObj.optString("Url", "")
            onlineObj != null && onlineObj.has("Proxy") -> onlineObj.optString("Proxy", "")
            else -> ""
        }

        return OnlineConfigSnapshot(
            sourceFile = targetFile,
            isLegacySingleFile = useLegacy,
            onlineEnabled = onlineObj?.optBoolean("Enable", false) ?: false,
            endpointName = firstEndpoint?.optString("Name", "MajdataNET").orEmpty().ifBlank { "MajdataNET" },
            endpointUrl = firstEndpoint?.optString("Url", ONLINE_MIRROR_PRESETS.first().url).orEmpty()
                .ifBlank { ONLINE_MIRROR_PRESETS.first().url },
            username = firstEndpoint?.optString("Username", "").orEmpty(),
            password = firstEndpoint?.optString("Password", "").orEmpty(),
            autoLogin = firstEndpoint?.optBoolean("AutoLogin", false) ?: false,
            proxyEnabled = proxyEnabled,
            proxyUrl = proxyUrl
        )
    }

    fun saveOnlineConfig(
        majdataRootDir: File,
        onlineEnabled: Boolean,
        endpointName: String,
        endpointUrl: String,
        username: String,
        password: String,
        autoLogin: Boolean,
        proxyEnabled: Boolean,
        proxyUrl: String
    ): File {
        val systemFile = File(majdataRootDir, StorageHelper.SYSTEM_SETTINGS_FILE)
        val userFile = File(majdataRootDir, StorageHelper.USER_SETTINGS_FILE)
        val useLegacy = !systemFile.exists() && userFile.exists()
        val targetFile = if (useLegacy) userFile else systemFile
        val root = if (targetFile.exists()) readJsonObject(targetFile) else JSONObject()

        if (useLegacy && !root.has("Network") && root.has("Online")) {
            // Update legacy Online layout in-place without silently splitting/breaking old versions.
            val online = root.optJSONObject("Online") ?: JSONObject().also { root.put("Online", it) }
            online.put("Enable", onlineEnabled)
            online.put("UseProxy", proxyEnabled)
            online.put("Proxy", proxyUrl.trim())
            updateFirstEndpoint(online, endpointName, endpointUrl, username, password, autoLogin)
        } else {
            val network = root.optJSONObject("Network") ?: JSONObject().also { root.put("Network", it) }
            val online = network.optJSONObject("Online") ?: JSONObject().also { network.put("Online", it) }
            online.put("Enable", onlineEnabled)
            updateFirstEndpoint(online, endpointName, endpointUrl, username, password, autoLogin)

            val proxy = network.optJSONObject("Proxy") ?: JSONObject().also { network.put("Proxy", it) }
            proxy.put("Enable", proxyEnabled)
            proxy.put("Url", proxyUrl.trim())
        }

        writeJsonObjectSafely(targetFile, root)
        return targetFile
    }

    private fun updateFirstEndpoint(
        online: JSONObject,
        name: String,
        url: String,
        username: String,
        password: String,
        autoLogin: Boolean
    ) {
        val endpoints = online.optJSONArray("ApiEndpoints") ?: JSONArray().also { online.put("ApiEndpoints", it) }
        val first = if (endpoints.length() > 0 && endpoints.optJSONObject(0) != null) {
            endpoints.getJSONObject(0)
        } else {
            JSONObject().also {
                if (endpoints.length() == 0) endpoints.put(it) else endpoints.put(0, it)
            }
        }
        first.put("Name", name.trim().ifBlank { "MajdataNET" })
        first.put("Url", url.trim())
        first.put("Username", username.trim())
        first.put("Password", password)
        first.put("AutoLogin", autoLogin)
    }

    /**
     * Reads a nested value from [root] along [pathSegments].
     */
    fun getAtPath(root: JSONObject, pathSegments: List<String>): Any? {
        var current: Any? = root
        for (seg in pathSegments) {
            current = when (current) {
                is JSONObject -> if (current.has(seg)) current.get(seg) else return null
                else -> return null
            }
        }
        return current
    }

    /**
     * Updates a nested key in [root], preserving all sibling keys.
     */
    fun setAtPath(root: JSONObject, pathSegments: List<String>, value: Any) {
        require(pathSegments.isNotEmpty()) { "路径不能为空" }
        var obj = root
        for (i in 0 until pathSegments.size - 1) {
            val seg = pathSegments[i]
            val existing = obj.optJSONObject(seg)
            obj = if (existing != null) {
                existing
            } else {
                JSONObject().also { obj.put(seg, it) }
            }
        }
        obj.put(pathSegments.last(), value)
    }
}
