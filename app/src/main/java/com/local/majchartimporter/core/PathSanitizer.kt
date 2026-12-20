package com.local.majchartimporter.core

import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Sanitizes metadata strings into safe Android/FAT32/exFAT directory names.
 */
object PathSanitizer {
    private const val MAX_UTF8_BYTES = 200
    private val ILLEGAL_CHAR_REGEX = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val RESERVED_NAMES = setOf(
        ".", "..",
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    )

    fun sanitizeSegment(raw: String?, fallback: String): String {
        val strippedCheck = raw
            ?.replace('\uFEFF', ' ')
            ?.let { ILLEGAL_CHAR_REGEX.replace(it, "") }
            ?.trim()
            ?.trimEnd('.', ' ')
            .orEmpty()
        if (strippedCheck.isEmpty()) {
            return sanitizeFallback(fallback)
        }

        val cleaned = raw
            ?.replace('\uFEFF', ' ')
            ?.let { ILLEGAL_CHAR_REGEX.replace(it, "_") }
            ?.let { MULTI_SPACE_REGEX.replace(it, " ") }
            ?.trim()
            ?.trimEnd('.', ' ')
            .orEmpty()

        if (cleaned.isEmpty()) {
            return sanitizeFallback(fallback)
        }

        val safeReserved = if (RESERVED_NAMES.contains(cleaned.uppercase())) {
            "${cleaned}_"
        } else {
            cleaned
        }

        val truncated = truncateToUtf8Bytes(safeReserved, MAX_UTF8_BYTES)
            .trimEnd('.', ' ')

        return if (truncated.isEmpty() || truncated == "." || truncated == "..") {
            sanitizeFallback(fallback)
        } else {
            truncated
        }
    }

    fun sanitizeSegmentWithSuffix(rawBase: String, suffix: String, fallback: String): String {
        val base = sanitizeSegment(rawBase, fallback)
        val suffixBytes = suffix.toByteArray(StandardCharsets.UTF_8).size
        val maxBaseBytes = (MAX_UTF8_BYTES - suffixBytes).coerceAtLeast(16)
        val truncatedBase = truncateToUtf8Bytes(base, maxBaseBytes).trimEnd('.', ' ')
        return if (truncatedBase.isEmpty()) sanitizeFallback(fallback) else "$truncatedBase$suffix"
    }

    private fun sanitizeFallback(fallback: String): String {
        val cleaned = ILLEGAL_CHAR_REGEX.replace(fallback, "_")
            .let { MULTI_SPACE_REGEX.replace(it, " ") }
            .trim()
            .trimEnd('.', ' ')
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") {
            "Import"
        } else {
            truncateToUtf8Bytes(cleaned, MAX_UTF8_BYTES).trimEnd('.', ' ').ifEmpty { "Import" }
        }
    }

    private fun truncateToUtf8Bytes(value: String, maxBytes: Int): String {
        if (value.toByteArray(StandardCharsets.UTF_8).size <= maxBytes) {
            return value
        }
        val sb = StringBuilder()
        var currentBytes = 0
        var i = 0
        while (i < value.length) {
            val codePoint = value.codePointAt(i)
            val charCount = Character.charCount(codePoint)
            val chunk = value.substring(i, i + charCount)
            val chunkBytes = chunk.toByteArray(StandardCharsets.UTF_8).size
            if (currentBytes + chunkBytes > maxBytes) break
            sb.append(chunk)
            currentBytes += chunkBytes
            i += charCount
        }
        return sb.toString()
    }

    /**
     * Verifies that [child] resolves strictly inside [parentDir] after canonicalization.
     */
    fun isStrictlyInside(parentDir: File, child: File): Boolean {
        val parentCanonical = parentDir.canonicalPath.trimEnd(File.separatorChar) + File.separator
        val childCanonical = child.canonicalPath
        return childCanonical.startsWith(parentCanonical)
    }

    /**
     * Normalizes a ZIP entry path to forward slashes and rejects traversal / rooted paths.
     * Returns null if the entry is unsafe, empty, or OS metadata junk.
     */
    fun normalizeZipEntryPath(rawEntryName: String): String? {
        val replaced = rawEntryName.replace('\\', '/')
        if (replaced.startsWith("/") || Regex("^[A-Za-z]:/").containsMatchIn(replaced)) {
            return null
        }
        val parts = replaced.split('/')
            .filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        if (parts.any { it == "." || it == ".." || it.contains('\u0000') }) {
            return null
        }
        if (parts.first().equals("__MACOSX", ignoreCase = true)) {
            return null
        }
        val fileName = parts.last()
        if (fileName.equals(".DS_Store", ignoreCase = true) ||
            fileName.equals("Thumbs.db", ignoreCase = true)
        ) {
            return null
        }
        return parts.joinToString("/")
    }
}
