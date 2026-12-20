package com.local.majchartimporter.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

class MaidataParserTest {

    @Test
    fun parsesSampleHeaderWithVersionAndTitle() {
        val sample = "\uFEFF" +
            "&title=[DX] 電脳眠眠猫\r\n" +
            "&artist=桃寝ちのい\r\n" +
            "&first=0\r\n" +
            "&wholebpm=160\r\n" +
            "&shortid=12018\r\n" +
            "&genreid=102\r\n" +
            "&genre=niconico＆ボーカロイド\r\n" +
            "&versionid=26\r\n" +
            "&version=CiRCLE PLUS\r\n" +
            "&inote_2=(160){1},,\r\n" +
            "1,2,3,\r\n" +
            "E\r\n"

        val meta = MaidataParser.parse(sample.toByteArray(StandardCharsets.UTF_8))
        assertEquals("[DX] 電脳眠眠猫", meta.title)
        assertEquals("CiRCLE PLUS", meta.version)
        assertEquals("26", meta.versionId)
        assertEquals("桃寝ちのい", meta.artist)
        assertEquals("12018", meta.shortId)
        assertEquals("UTF-8-BOM", meta.detectedCharset)
    }

    @Test
    fun parsesCaseInsensitiveKeysAndMissingVersion() {
        val text = "&TITLE=Test Song: A/B\n&VERSION=   \n&inote_5=1,2,\nE\n"
        val meta = MaidataParser.parseText(text)
        assertEquals("Test Song: A/B", meta.title)
        assertNull(meta.version)
    }

    @Test
    fun supportsShiftJisEncodedMaidata() {
        val text = "&title=電脳眠眠猫\n&version=PRiSM PLUS\n"
        val bytes = text.toByteArray(Charset.forName("Shift_JIS"))
        val meta = MaidataParser.parse(bytes)
        assertEquals("電脳眠眠猫", meta.title)
        assertEquals("PRiSM PLUS", meta.version)
        assertEquals("Shift_JIS", meta.detectedCharset)
    }

    @Test
    fun sanitizerHandlesIllegalCharsDotsAndUtf8Limit() {
        assertEquals("A_B_C_D_E_F_G_H_I", PathSanitizer.sanitizeSegment("A\\B/C:D*E?F\"G<H>I", "Import"))
        assertEquals("SongName", PathSanitizer.sanitizeSegment("  SongName...  ", "Fallback"))
        assertEquals("Import", PathSanitizer.sanitizeSegment("///", "Import"))
        assertEquals("CON_", PathSanitizer.sanitizeSegment("CON", "Import"))

        val longCjk = "電".repeat(120) // 360 bytes in UTF-8
        val truncated = PathSanitizer.sanitizeSegment(longCjk, "Fallback")
        assertTrue(truncated.toByteArray(StandardCharsets.UTF_8).size <= 200)

        val withSuffix = PathSanitizer.sanitizeSegmentWithSuffix(longCjk, " (1)", "Fallback")
        assertTrue(withSuffix.endsWith(" (1)"))
        assertTrue(withSuffix.toByteArray(StandardCharsets.UTF_8).size <= 200)
    }

    @Test
    fun normalizeZipEntryPathBlocksTraversalAndJunk() {
        assertNull(PathSanitizer.normalizeZipEntryPath("../evil.txt"))
        assertNull(PathSanitizer.normalizeZipEntryPath("a/../../evil.txt"))
        assertNull(PathSanitizer.normalizeZipEntryPath("/etc/passwd"))
        assertNull(PathSanitizer.normalizeZipEntryPath("__MACOSX/._maidata.txt"))
        assertNull(PathSanitizer.normalizeZipEntryPath("folder/.DS_Store"))
        assertEquals("song/maidata.txt", PathSanitizer.normalizeZipEntryPath("song\\maidata.txt"))
    }
}
