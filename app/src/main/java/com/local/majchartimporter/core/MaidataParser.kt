package com.local.majchartimporter.core

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

data class MaidataMetadata(
    val title: String? = null,
    val version: String? = null,
    val versionId: String? = null,
    val genre: String? = null,
    val artist: String? = null,
    val shortId: String? = null,
    val detectedCharset: String = "UTF-8"
)

/**
 * Parses Simai maidata.txt metadata headers (&title, &version, etc.).
 */
object MaidataParser {
    private val FALLBACK_CHARSETS = listOf("Shift_JIS", "GB18030", "ISO-8859-1")

    fun parse(bytes: ByteArray): MaidataMetadata {
        val (text, charsetName) = decodeBytes(bytes)
        return parseText(text, charsetName)
    }

    fun parseText(text: String, detectedCharset: String = "UTF-8"): MaidataMetadata {
        var title: String? = null
        var version: String? = null
        var versionId: String? = null
        var genre: String? = null
        var artist: String? = null
        var shortId: String? = null

        var inNoteBlock = false
        val normalized = text.removePrefix("\uFEFF")

        for (rawLine in normalized.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            val trimmed = line.trimStart()

            if (!trimmed.startsWith("&")) {
                continue
            }

            val eqIndex = trimmed.indexOf('=')
            if (eqIndex <= 1) {
                continue
            }

            val key = trimmed.substring(1, eqIndex).trim().lowercase()
            val value = trimmed.substring(eqIndex + 1).trim()

            // Note blocks (&inote_1..7) hold chart syntax across multiple lines.
            // Metadata keys should never be polluted by note lines, though standard headers
            // precede &inote_*. Still check explicit metadata keys even after an empty note
            // block in case a custom chart places metadata at the end.
            if (key.startsWith("inote_")) {
                inNoteBlock = true
                continue
            }
            if (inNoteBlock && !isKnownMetadataKey(key)) {
                continue
            }
            inNoteBlock = false

            when (key) {
                "title" -> if (value.isNotEmpty() && title == null) title = value
                "version" -> if (value.isNotEmpty() && version == null) version = value
                "versionid" -> if (value.isNotEmpty() && versionId == null) versionId = value
                "genre" -> if (value.isNotEmpty() && genre == null) genre = value
                "artist" -> if (value.isNotEmpty() && artist == null) artist = value
                "shortid" -> if (value.isNotEmpty() && shortId == null) shortId = value
            }
        }

        return MaidataMetadata(
            title = title,
            version = version,
            versionId = versionId,
            genre = genre,
            artist = artist,
            shortId = shortId,
            detectedCharset = detectedCharset
        )
    }

    private fun isKnownMetadataKey(key: String): Boolean {
        return key == "title" ||
            key == "version" ||
            key == "versionid" ||
            key == "genre" ||
            key == "artist" ||
            key == "shortid" ||
            key == "des" ||
            key.startsWith("des_") ||
            key.startsWith("lv_") ||
            key == "first" ||
            key == "wholebpm" ||
            key == "demo_seek" ||
            key == "demo_len" ||
            key == "clock_count" ||
            key == "genreid" ||
            key == "smsg" ||
            key == "freemsg" ||
            key == "cabinet"
    }

    internal fun decodeBytes(bytes: ByteArray): Pair<String, String> {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8) to "UTF-8-BOM"
        }
        if (bytes.size >= 2 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xFE.toByte()
        ) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE) to "UTF-16LE"
        }
        if (bytes.size >= 2 &&
            bytes[0] == 0xFE.toByte() &&
            bytes[1] == 0xFF.toByte()
        ) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE) to "UTF-16BE"
        }

        // Strict UTF-8 check first so mojibake doesn't silently pass.
        tryDecodeStrict(bytes, StandardCharsets.UTF_8)?.let {
            return it to "UTF-8"
        }

        for (charsetName in FALLBACK_CHARSETS) {
            val charset = runCatching { Charset.forName(charsetName) }.getOrNull() ?: continue
            tryDecodeStrict(bytes, charset)?.let {
                return it to charsetName
            }
        }

        return String(bytes, StandardCharsets.UTF_8) to "UTF-8"
    }

    private fun tryDecodeStrict(bytes: ByteArray, charset: Charset): String? {
        return try {
            val decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            null
        }
    }
}
