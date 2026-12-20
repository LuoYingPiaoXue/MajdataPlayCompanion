package com.local.majchartimporter.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ChartArchiveImporterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createZip(name: String, entries: Map<String, ByteArray>): File {
        val file = tempFolder.newFile(name)
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            for ((entryName, bytes) in entries) {
                zos.putNextEntry(ZipEntry(entryName))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return file
    }

    @Test
    fun importsFlatZipAndAdxUsingVersionAndTitle() {
        val chartsRoot = tempFolder.newFolder("MaiCharts")
        val adx = createZip(
            "[DX]_電脳眠眠猫.adx",
            mapOf(
                "maidata.txt" to "&title=[DX] 電脳眠眠猫\n&version=CiRCLE PLUS\n".toByteArray(StandardCharsets.UTF_8),
                "track.mp3" to byteArrayOf(1, 2, 3, 4),
                "bg.png" to byteArrayOf(5, 6, 7)
            )
        )

        val plans = ChartArchiveImporter.inspectArchive(adx, adx.name, chartsRoot)
        assertEquals(1, plans.size)
        assertEquals("CiRCLE PLUS", plans[0].versionFolder)
        assertEquals("[DX] 電脳眠眠猫", plans[0].titleFolder)
        assertTrue(plans[0].hasTrackAudio)
        assertFalse(plans[0].alreadyExists)

        val results = ChartArchiveImporter.executeImport(adx, plans, chartsRoot, ConflictPolicy.SKIP)
        assertEquals(1, results.size)
        assertEquals(ChartImportOutcomeStatus.IMPORTED, results[0].status)

        val importedDir = File(chartsRoot, "CiRCLE PLUS/[DX] 電脳眠眠猫")
        assertTrue(File(importedDir, "maidata.txt").isFile)
        assertTrue(File(importedDir, "track.mp3").isFile)
        assertTrue(File(importedDir, "bg.png").isFile)
    }

    @Test
    fun stripsWrapperFolderAndHandlesMissingVersionFallbackToImport() {
        val chartsRoot = tempFolder.newFolder("MaiCharts")
        val zip = createZip(
            "wrapped_song.zip",
            mapOf(
                "WrapperDir/maidata.txt" to "&title=Test: Song/Name\n".toByteArray(StandardCharsets.UTF_8),
                "WrapperDir/track.ogg" to byteArrayOf(9, 8, 7),
                "__MACOSX/._WrapperDir" to byteArrayOf(0),
                "../escape.txt" to "bad".toByteArray(StandardCharsets.UTF_8)
            )
        )

        val plans = ChartArchiveImporter.inspectArchive(zip, zip.name, chartsRoot)
        assertEquals(1, plans.size)
        assertEquals("Import", plans[0].versionFolder)
        assertEquals("Test_ Song_Name", plans[0].titleFolder)

        val results = ChartArchiveImporter.executeImport(zip, plans, chartsRoot, ConflictPolicy.SKIP)
        assertEquals(ChartImportOutcomeStatus.IMPORTED, results[0].status)
        assertTrue(File(chartsRoot, "Import/Test_ Song_Name/maidata.txt").isFile)
        assertTrue(File(chartsRoot, "Import/Test_ Song_Name/track.ogg").isFile)
        assertFalse(File(chartsRoot.parentFile, "escape.txt").exists())
    }

    @Test
    fun handlesConflictPoliciesSkipOverwriteAndRename() {
        val chartsRoot = tempFolder.newFolder("MaiCharts")
        val existingDir = File(chartsRoot, "FESTiVAL/Sample").apply { mkdirs() }
        File(existingDir, "marker.txt").writeText("old")

        val zip = createZip(
            "sample.zip",
            mapOf(
                "maidata.txt" to "&title=Sample\n&version=FESTiVAL\n".toByteArray(StandardCharsets.UTF_8),
                "track.mp3" to byteArrayOf(42)
            )
        )

        val plans1 = ChartArchiveImporter.inspectArchive(zip, zip.name, chartsRoot)
        assertTrue(plans1[0].alreadyExists)

        // SKIP leaves old folder untouched
        val skipRes = ChartArchiveImporter.executeImport(zip, plans1, chartsRoot, ConflictPolicy.SKIP)
        assertEquals(ChartImportOutcomeStatus.SKIPPED, skipRes[0].status)
        assertEquals("old", File(existingDir, "marker.txt").readText())

        // RENAME_KEEP_BOTH keeps old folder and creates "Sample (1)"
        val renameRes = ChartArchiveImporter.executeImport(zip, plans1, chartsRoot, ConflictPolicy.RENAME_KEEP_BOTH)
        assertEquals(ChartImportOutcomeStatus.RENAMED, renameRes[0].status)
        assertEquals("Sample (1)", renameRes[0].finalDir.name)
        assertTrue(File(renameRes[0].finalDir, "maidata.txt").isFile)
        assertEquals("old", File(existingDir, "marker.txt").readText())

        // OVERWRITE replaces old folder completely
        val overwriteRes = ChartArchiveImporter.executeImport(zip, plans1, chartsRoot, ConflictPolicy.OVERWRITE)
        assertEquals(ChartImportOutcomeStatus.OVERWRITTEN, overwriteRes[0].status)
        assertFalse(File(existingDir, "marker.txt").exists())
        assertTrue(File(existingDir, "maidata.txt").isFile)
    }

    @Test
    fun warnsWhenTrackFileIsMissingAndImportsMultiChartPack() {
        val chartsRoot = tempFolder.newFolder("MaiCharts")
        val zip = createZip(
            "pack.zip",
            mapOf(
                "pack/a/maidata.txt" to "&title=SongA\n&version=Ver1\n".toByteArray(StandardCharsets.UTF_8),
                "pack/a/track.wav" to byteArrayOf(1),
                "pack/b/maidata.txt" to "&title=SongB\n&version=Ver2\n".toByteArray(StandardCharsets.UTF_8)
            )
        )

        val plans = ChartArchiveImporter.inspectArchive(zip, zip.name, chartsRoot)
        assertEquals(2, plans.size)

        val results = ChartArchiveImporter.executeImport(zip, plans, chartsRoot, ConflictPolicy.SKIP)
        assertEquals(2, results.size)
        val resB = results.first { it.plan.titleFolder == "SongB" }
        assertNotNull(resB.warning)
        assertTrue(File(chartsRoot, "Ver1/SongA/track.wav").isFile)
        assertTrue(File(chartsRoot, "Ver2/SongB/maidata.txt").isFile)
    }
}
