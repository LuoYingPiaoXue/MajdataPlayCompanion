package com.local.majchartimporter.core

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

enum class SkinSource(val displayName: String, val indexUrl: String, val rawBaseUrl: String) {
    CNB(
        displayName = "腾讯 CNB 镜像",
        indexUrl = "https://cnb.cool/TeamMajdata/MajdataPlay-Skins/-/git/raw/main/skins.txt",
        rawBaseUrl = "https://cnb.cool/TeamMajdata/MajdataPlay-Skins/-/git/raw/main/"
    ),
    GITHUB(
        displayName = "GitHub 官方",
        indexUrl = "https://raw.githubusercontent.com/TeamMajdata/MajdataPlay-Skins/main/skins.txt",
        rawBaseUrl = "https://raw.githubusercontent.com/TeamMajdata/MajdataPlay-Skins/main/"
    )
}

data class RemoteSkinEntry(
    val fileName: String,
    val skinName: String,
    val sizeBytes: Long
)

data class SkinFetchResult(
    val entries: List<RemoteSkinEntry>,
    val usedSource: SkinSource
)

/**
 * Fetches, downloads, installs, lists, and deletes skins from TeamMajdata/MajdataPlay-Skins.
 */
object SkinRepository {
    private val ZIP_FALLBACK_CHARSETS = listOf("Shift_JIS", "GB18030")

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Parses skins.txt formatted as `<filename>.zip|-|<bytes>`.
     */
    fun parseSkinsIndex(text: String): List<RemoteSkinEntry> {
        return text.removePrefix("\uFEFF")
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val parts = line.split("|-|")
                if (parts.size < 2) return@mapNotNull null
                val fileName = parts[0].trim()
                if (!fileName.lowercase().endsWith(".zip")) return@mapNotNull null
                val size = parts[1].trim().toLongOrNull() ?: -1L
                val rawSkinName = fileName.dropLast(4).trim()
                val safeSkinName = PathSanitizer.sanitizeSegment(rawSkinName, "Skin")
                RemoteSkinEntry(
                    fileName = fileName,
                    skinName = safeSkinName,
                    sizeBytes = size
                )
            }
            .toList()
    }

    fun fetchSkinsIndex(preferCnb: Boolean): SkinFetchResult {
        val sources = if (preferCnb) {
            listOf(SkinSource.CNB, SkinSource.GITHUB)
        } else {
            listOf(SkinSource.GITHUB, SkinSource.CNB)
        }
        var lastError: Exception? = null
        for (source in sources) {
            try {
                val request = Request.Builder().url(source.indexUrl).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("${source.displayName} 返回 HTTP ${response.code}")
                    }
                    val body = response.body?.string()
                        ?: throw IllegalStateException("${source.displayName} 返回空内容")
                    val parsed = parseSkinsIndex(body)
                    if (parsed.isEmpty()) {
                        throw IllegalStateException("${source.displayName} 索引为空")
                    }
                    return SkinFetchResult(parsed, source)
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("无法获取皮肤列表")
    }

    fun buildDownloadUrl(source: SkinSource, fileName: String): String {
        // Encode path segment according to RFC 3986 (spaces as %20, not +).
        val encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
        return source.rawBaseUrl + encoded
    }

    fun downloadAndInstall(
        entry: RemoteSkinEntry,
        preferCnb: Boolean,
        cacheDir: File,
        skinsRoot: File,
        onProgress: ((String) -> Unit)? = null
    ): Pair<File, SkinSource> {
        val sources = if (preferCnb) {
            listOf(SkinSource.CNB, SkinSource.GITHUB)
        } else {
            listOf(SkinSource.GITHUB, SkinSource.CNB)
        }

        val tempDir = File(cacheDir, "skins_dl").apply { mkdirs() }
        val tempZip = File(tempDir, "${UUID.randomUUID()}.zip")
        var lastError: Exception? = null

        try {
            var succeededSource: SkinSource? = null
            for (source in sources) {
                try {
                    val url = buildDownloadUrl(source, entry.fileName)
                    onProgress?.invoke("正在从 ${source.displayName} 下载 ${entry.skinName} ...")
                    val request = Request.Builder().url(url).build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            throw IllegalStateException("${source.displayName} 返回 HTTP ${response.code}")
                        }
                        val body = response.body ?: throw IllegalStateException("空响应")
                        val total = if (body.contentLength() > 0) body.contentLength() else entry.sizeBytes
                        var downloaded = 0L
                        var lastReport = 0L
                        body.byteStream().use { input ->
                            FileOutputStream(tempZip).use { output ->
                                val buffer = ByteArray(16 * 1024)
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    output.write(buffer, 0, read)
                                    downloaded += read
                                    val now = System.currentTimeMillis()
                                    if (now - lastReport >= 120L) {
                                        val pct = if (total > 0) " (${(downloaded * 100L / total).coerceIn(0, 100)}%)" else ""
                                        onProgress?.invoke("正在下载 ${entry.skinName}$pct ...")
                                        lastReport = now
                                    }
                                }
                            }
                        }
                    }
                    succeededSource = source
                    break
                } catch (e: Exception) {
                    lastError = e
                    runCatching { tempZip.delete() }
                }
            }

            if (succeededSource == null) {
                throw lastError ?: IllegalStateException("下载失败: ${entry.fileName}")
            }

            onProgress?.invoke("正在解压安装 ${entry.skinName} ...")
            val installedDir = installSkinZip(tempZip, entry.skinName, skinsRoot)
            return installedDir to succeededSource
        } finally {
            runCatching { tempZip.delete() }
        }
    }

    /**
     * Extracts a skin ZIP into <skinsRoot>/<skinName>/ safely.
     * Defensively strips a single top-level wrapper folder when the archive has no root files.
     */
    fun installSkinZip(zipFile: File, skinName: String, skinsRoot: File): File {
        if (!skinsRoot.exists() && !skinsRoot.mkdirs()) {
            throw IllegalStateException("无法创建 Skins 目录: ${skinsRoot.absolutePath}")
        }
        val safeName = PathSanitizer.sanitizeSegment(skinName, "Skin")
        val targetDir = File(skinsRoot, safeName)
        require(PathSanitizer.isStrictlyInside(skinsRoot, targetDir)) {
            "皮肤目录路径非法: $safeName"
        }

        val stagingDir = File(skinsRoot, ".skin_tmp_${UUID.randomUUID()}")
        val backupDir = File(skinsRoot, ".skin_bak_${UUID.randomUUID()}")

        try {
            if (!stagingDir.mkdirs()) {
                throw IllegalStateException("无法创建临时目录: ${stagingDir.absolutePath}")
            }

            withZipFile(zipFile) { zip ->
                val entries = collectValidEntries(zip)
                if (entries.isEmpty()) {
                    throw IllegalArgumentException("皮肤压缩包为空")
                }

                // Strip a single wrapping folder if every entry shares the same top-level directory.
                val hasRootFile = entries.any { (path, _) -> '/' !in path }
                val topSegments = entries.map { (path, _) -> path.substringBefore('/') }.toSet()
                val stripPrefix = if (!hasRootFile && topSegments.size == 1) {
                    "${topSegments.first()}/"
                } else {
                    ""
                }

                val buffer = ByteArray(16 * 1024)
                for ((normalizedPath, entry) in entries) {
                    val rel = if (stripPrefix.isNotEmpty()) {
                        normalizedPath.removePrefix(stripPrefix)
                    } else {
                        normalizedPath
                    }
                    if (rel.isEmpty()) continue
                    val outFile = File(stagingDir, rel)
                    if (!PathSanitizer.isStrictlyInside(stagingDir, outFile)) {
                        throw SecurityException("检测到不安全的皮肤包路径: $rel")
                    }
                    outFile.parentFile?.let { parent ->
                        if (!parent.exists() && !parent.mkdirs()) {
                            throw IllegalStateException("无法创建目录: ${parent.absolutePath}")
                        }
                    }
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(outFile).use { output ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                }
            }

            val movedOld = if (targetDir.exists()) {
                if (!targetDir.renameTo(backupDir)) {
                    if (!targetDir.deleteRecursively()) {
                        throw IllegalStateException("无法替换已有皮肤目录: ${targetDir.absolutePath}")
                    }
                    false
                } else {
                    true
                }
            } else {
                false
            }

            if (!stagingDir.renameTo(targetDir)) {
                stagingDir.copyRecursively(targetDir, overwrite = true)
                stagingDir.deleteRecursively()
            }

            if (movedOld && backupDir.exists()) {
                runCatching { backupDir.deleteRecursively() }
            }
            return targetDir
        } catch (e: Exception) {
            runCatching { stagingDir.deleteRecursively() }
            if (backupDir.exists() && !targetDir.exists()) {
                runCatching { backupDir.renameTo(targetDir) }
            }
            throw e
        }
    }

    fun listInstalledSkinNames(skinsRoot: File): List<String> {
        if (!skinsRoot.exists() || !skinsRoot.isDirectory) return emptyList()
        return skinsRoot.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.map { it.name }
            ?.sortedBy { it.lowercase() }
            .orEmpty()
    }

    fun deleteInstalledSkin(skinsRoot: File, skinName: String): Boolean {
        val target = File(skinsRoot, skinName)
        if (!PathSanitizer.isStrictlyInside(skinsRoot, target)) {
            throw SecurityException("非法路径: $skinName")
        }
        return if (target.exists()) target.deleteRecursively() else false
    }

    private fun collectValidEntries(zip: ZipFile): List<Pair<String, ZipEntry>> {
        val result = mutableListOf<Pair<String, ZipEntry>>()
        val enumeration = zip.entries()
        while (enumeration.hasMoreElements()) {
            val entry = enumeration.nextElement()
            if (entry.isDirectory) continue
            val normalized = PathSanitizer.normalizeZipEntryPath(entry.name) ?: continue
            result.add(normalized to entry)
        }
        return result
    }

    private fun <T> withZipFile(file: File, block: (ZipFile) -> T): T {
        val charsets = buildList {
            add(StandardCharsets.UTF_8)
            for (name in ZIP_FALLBACK_CHARSETS) {
                runCatching { Charset.forName(name) }.getOrNull()?.let(::add)
            }
        }
        var lastError: Exception? = null
        for (charset in charsets) {
            try {
                ZipFile(file, charset).use { zip ->
                    val en = zip.entries()
                    while (en.hasMoreElements()) en.nextElement()
                    return block(zip)
                }
            } catch (e: IllegalArgumentException) {
                lastError = e
            }
        }
        throw lastError ?: IllegalArgumentException("无法读取压缩包: ${file.name}")
    }
}
