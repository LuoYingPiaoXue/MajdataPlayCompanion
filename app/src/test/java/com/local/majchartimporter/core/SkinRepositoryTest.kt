package com.local.majchartimporter.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SkinRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parsesSkinsTxtAndBuildsEncodedDownloadUrls() {
        val sample = """
            Ex Lite-星鹿.zip|-|5739662
            Gamble-classic-Omeanga.zip|-|3199212
            Light2-星鹿.zip|-|3172917
            ignored-line
        """.trimIndent()

        val entries = SkinRepository.parseSkinsIndex(sample)
        assertEquals(3, entries.size)
        assertEquals("Ex Lite-星鹿", entries[0].skinName)
        assertEquals(5739662L, entries[0].sizeBytes)

        val url = SkinRepository.buildDownloadUrl(SkinSource.CNB, entries[0].fileName)
        assertTrue(url.startsWith("https://cnb.cool/TeamMajdata/MajdataPlay-Skins/-/git/raw/main/"))
        assertTrue(url.contains("Ex%20Lite-"))
        assertFalse(url.contains("+"))
    }

    @Test
    fun installsFlatAndWrappedSkinZipsAndBlocksTraversal() {
        val skinsRoot = tempFolder.newFolder("Skins")

        val flatZip = tempFolder.newFile("Light2-星鹿.zip")
        ZipOutputStream(FileOutputStream(flatZip)).use { zos ->
            zos.putNextEntry(ZipEntry("outline.png"))
            zos.write(byteArrayOf(1, 2, 3))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("../escape.png"))
            zos.write(byteArrayOf(9))
            zos.closeEntry()
        }

        val installedFlat = SkinRepository.installSkinZip(flatZip, "Light2-星鹿", skinsRoot)
        assertTrue(File(installedFlat, "outline.png").isFile)
        assertFalse(File(skinsRoot, "escape.png").exists())

        val wrappedZip = tempFolder.newFile("Wrapped.zip")
        ZipOutputStream(FileOutputStream(wrappedZip)).use { zos ->
            zos.putNextEntry(ZipEntry("MySkin/outline.png"))
            zos.write(byteArrayOf(4, 5, 6))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("MySkin/SubBackgourd.png"))
            zos.write(byteArrayOf(7, 8))
            zos.closeEntry()
        }

        val installedWrapped = SkinRepository.installSkinZip(wrappedZip, "Wrapped", skinsRoot)
        assertTrue(File(installedWrapped, "outline.png").isFile)
        assertTrue(File(installedWrapped, "SubBackgourd.png").isFile)
        assertFalse(File(installedWrapped, "MySkin").exists())

        val names = SkinRepository.listInstalledSkinNames(skinsRoot)
        assertEquals(listOf("Light2-星鹿", "Wrapped"), names)

        assertTrue(SkinRepository.deleteInstalledSkin(skinsRoot, "Wrapped"))
        assertEquals(listOf("Light2-星鹿"), SkinRepository.listInstalledSkinNames(skinsRoot))
    }
}
