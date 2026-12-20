package com.local.majchartimporter.core

import android.net.Uri
import android.webkit.CookieManager
import android.webkit.URLUtil
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.TimeUnit

data class DownloadedArchive(
    val file: File,
    val displayName: String,
    val byteCount: Long,
    val mimeType: String?
)

/**
 * Downloads chart archives using OkHttp while sharing WebView cookies, User-Agent, and Referer.
 */
object ArchiveDownloader {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private val RFC5987_FILENAME_REGEX = Regex("filename\\*\\s*=\\s*([^']*)'[^']*'([^;\\r\\n]+)", RegexOption.IGNORE_CASE)
    private val QUOTED_FILENAME_REGEX = Regex("filename\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private val UNQUOTED_FILENAME_REGEX = Regex("filename\\s*=\\s*([^;\\r\\n]+)", RegexOption.IGNORE_CASE)

    fun download(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        referer: String?,
        cacheDir: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): DownloadedArchive {
        val downloadDir = File(cacheDir, "downloads").apply { mkdirs() }
        val requestBuilder = Request.Builder().url(url)

        if (!userAgent.isNullOrBlank()) {
            requestBuilder.header("User-Agent", userAgent)
        }
        val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
        if (!cookie.isNullOrBlank()) {
            requestBuilder.header("Cookie", cookie)
        }
        if (!referer.isNullOrBlank()) {
            requestBuilder.header("Referer", referer)
        }

        client.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("下载失败: HTTP ${response.code} ${response.message}")
            }
            val body = response.body ?: throw IllegalStateException("服务器返回空响应")
            val effectiveDisposition = response.header("Content-Disposition") ?: contentDisposition
            val effectiveMime = response.header("Content-Type")?.substringBefore(';')?.trim() ?: mimeType
            val finalUrl = response.request.url.toString()

            val displayName = resolveFileName(
                url = finalUrl,
                contentDisposition = effectiveDisposition,
                mimeType = effectiveMime
            )

            val tempFile = File(downloadDir, "${UUID.randomUUID()}_${PathSanitizer.sanitizeSegment(displayName, "chart.zip")}")
            val totalBytes = body.contentLength()
            var downloadedBytes = 0L

            try {
                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var lastReportTime = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportTime >= 100L) {
                                onProgress(downloadedBytes, totalBytes)
                                lastReportTime = now
                            }
                        }
                        onProgress(downloadedBytes, totalBytes)
                    }
                }
            } catch (e: Exception) {
                runCatching { tempFile.delete() }
                throw e
            }

            return DownloadedArchive(
                file = tempFile,
                displayName = displayName,
                byteCount = downloadedBytes,
                mimeType = effectiveMime
            )
        }
    }

    internal fun resolveFileName(
        url: String,
        contentDisposition: String?,
        mimeType: String?
    ): String {
        extractDispositionFileName(contentDisposition)?.let { return it }

        val pathSegment = runCatching { Uri.parse(url).lastPathSegment }.getOrNull()
        if (!pathSegment.isNullOrBlank()) {
            val decoded = runCatching { URLDecoder.decode(pathSegment, StandardCharsets.UTF_8.name()) }
                .getOrDefault(pathSegment)
            if (decoded.contains('.')) {
                return PathSanitizer.sanitizeSegment(decoded, "chart.zip")
            }
        }

        val guessed = runCatching { URLUtil.guessFileName(url, contentDisposition, mimeType) }.getOrNull()
        if (!guessed.isNullOrBlank()) {
            return PathSanitizer.sanitizeSegment(guessed, "chart.zip")
        }

        return "chart.zip"
    }

    internal fun extractDispositionFileName(contentDisposition: String?): String? {
        if (contentDisposition.isNullOrBlank()) return null

        RFC5987_FILENAME_REGEX.find(contentDisposition)?.let { match ->
            val charsetName = match.groupValues[1].ifBlank { "UTF-8" }
            val encodedValue = match.groupValues[2].trim().trim('"')
            val decoded = runCatching {
                URLDecoder.decode(encodedValue, charsetName)
            }.getOrElse {
                runCatching { URLDecoder.decode(encodedValue, StandardCharsets.UTF_8.name()) }
                    .getOrDefault(encodedValue)
            }
            if (decoded.isNotBlank()) {
                return PathSanitizer.sanitizeSegment(decoded, "chart.zip")
            }
        }

        QUOTED_FILENAME_REGEX.find(contentDisposition)?.let { match ->
            val raw = match.groupValues[1].trim()
            if (raw.isNotBlank()) {
                return PathSanitizer.sanitizeSegment(raw, "chart.zip")
            }
        }

        UNQUOTED_FILENAME_REGEX.find(contentDisposition)?.let { match ->
            val raw = match.groupValues[1].trim().trim('"')
            if (raw.isNotBlank()) {
                return PathSanitizer.sanitizeSegment(raw, "chart.zip")
            }
        }

        return null
    }
}
