package com.local.majchartimporter.core

import java.io.File
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

enum class ConflictPolicy {
    SKIP,
    OVERWRITE,
    RENAME_KEEP_BOTH
}

data class ChartImportPlan(
    val sourcePrefix: String,
    val metadata: MaidataMetadata,
    val versionFolder: String,
    val titleFolder: String,
    val targetDir: File,
    val alreadyExists: Boolean,
    val hasTrackAudio: Boolean,
    val fileCount: Int,
    val totalUncompressedBytes: Long
)

enum class ChartImportOutcomeStatus {
    IMPORTED,
    OVERWRITTEN,
    RENAMED,
    SKIPPED,
    FAILED
}

data class ChartImportItemResult(
    val plan: ChartImportPlan,
    val finalDir: File,
    val status: ChartImportOutcomeStatus,
    val warning: String? = null,
    val error: String? = null
)

/**
 * Inspects and extracts .zip / .adx chart archives into:
 * <maiChartsRoot>/<Version>/<Title>/...
 */
object ChartArchiveImporter {
    const val DEFAULT_VERSION_FOLDER = "Import"

    private val SUPPORTED_TRACK_NAMES = setOf(
        "track.mp3", "track.opus", "track.ogg", "track.aac", "track.wav"
    )
    private val SUPPORTED_EXTENSIONS = setOf("zip", "adx")
    private val ZIP_FALLBACK_CHARSETS = listOf("Shift_JIS", "GB18030")

    fun isSupportedArchiveName(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in SUPPORTED_EXTENSIONS
    }

    /**
     * Scans a .zip or .adx archive and returns an import plan for each discovered chart directory.
     */
    fun inspectArchive(
        archiveFile: File,
        archiveDisplayName: String,
        maiChartsRoot: File
    ): List<ChartImportPlan> {
        require(archiveFile.exists() && archiveFile.isFile) {
            "压缩包不存在: ${archiveFile.name}"
        }
        val archiveBaseName = stripArchiveExtension(archiveDisplayName.ifBlank { archiveFile.name })

        return withZipFile(archiveFile) { zip ->
            val entries = collectValidEntries(zip)
            if (entries.isEmpty()) {
                throw IllegalArgumentException("压缩包为空或不包含有效文件")
            }

            // Locate every directory containing maidata.txt (case-insensitive).
            val maidataEntries = entries.filter { (normalizedPath, _) ->
                fileNameOf(normalizedPath).equals("maidata.txt", ignoreCase = true)
            }.sortedBy { it.first.count { c -> c == '/' } }

            if (maidataEntries.isEmpty()) {
                throw IllegalArgumentException("压缩包内未找到 maidata.txt")
            }

            // Keep only top-most chart directories (avoid treating nested sub-folders inside a chart as separate charts).
            val chartRoots = mutableListOf<Pair<String, ZipEntry>>()
            for ((normalizedPath, entry) in maidataEntries) {
                val parentPrefix = parentDirOf(normalizedPath)
                val nestedInsideExisting = chartRoots.any { (existingPrefix, _) ->
                    existingPrefix.isEmpty() ||
                        parentPrefix == existingPrefix ||
                        parentPrefix.startsWith("$existingPrefix/")
                }
                if (!nestedInsideExisting) {
                    chartRoots.add(parentPrefix to entry)
                }
            }

            chartRoots.map { (prefix, maidataEntry) ->
                val metadataBytes = zip.getInputStream(maidataEntry).use { it.readBytes() }
                val metadata = MaidataParser.parse(metadataBytes)

                val fallbackTitle = if (prefix.isNotEmpty()) {
                    prefix.substringAfterLast('/')
                } else {
                    archiveBaseName
                }

                val versionFolder = PathSanitizer.sanitizeSegment(
                    metadata.version,
                    DEFAULT_VERSION_FOLDER
                )
                val titleFolder = PathSanitizer.sanitizeSegment(
                    metadata.title,
                    fallbackTitle
                )

                val versionDir = File(maiChartsRoot, versionFolder)
                val targetDir = File(versionDir, titleFolder)
                require(PathSanitizer.isStrictlyInside(maiChartsRoot, targetDir)) {
                    "目标路径非法: $versionFolder/$titleFolder"
                }

                val chartEntries = entries.filter { (path, _) ->
                    if (prefix.isEmpty()) true else path.startsWith("$prefix/")
                }
                val directFileNames = chartEntries.mapNotNull { (path, _) ->
                    val rel = if (prefix.isEmpty()) path else path.removePrefix("$prefix/")
                    if ('/' in rel) null else rel.lowercase()
                }.toSet()

                val hasTrackAudio = directFileNames.any { it in SUPPORTED_TRACK_NAMES }
                val totalBytes = chartEntries.sumOf { (_, entry) -> entry.size.coerceAtLeast(0L) }

                ChartImportPlan(
                    sourcePrefix = prefix,
                    metadata = metadata,
                    versionFolder = versionFolder,
                    titleFolder = titleFolder,
                    targetDir = targetDir,
                    alreadyExists = targetDir.exists(),
                    hasTrackAudio = hasTrackAudio,
                    fileCount = chartEntries.size,
                    totalUncompressedBytes = totalBytes
                )
            }
        }
    }

    /**
     * Executes the planned imports using the specified [conflictPolicy].
     */
    fun executeImport(
        archiveFile: File,
        plans: List<ChartImportPlan>,
        maiChartsRoot: File,
        conflictPolicy: ConflictPolicy,
        onProgress: ((String) -> Unit)? = null
    ): List<ChartImportItemResult> {
        if (!maiChartsRoot.exists() && !maiChartsRoot.mkdirs()) {
            throw IllegalStateException("无法创建目标目录: ${maiChartsRoot.absolutePath}")
        }
        ensureNoMediaInParent(maiChartsRoot)

        return withZipFile(archiveFile) { zip ->
            val entries = collectValidEntries(zip)
            val results = mutableListOf<ChartImportItemResult>()

            for (plan in plans) {
                try {
                    val result = importSinglePlan(
                        zip = zip,
                        allEntries = entries,
                        plan = plan,
                        maiChartsRoot = maiChartsRoot,
                        conflictPolicy = conflictPolicy,
                        onProgress = onProgress
                    )
                    results.add(result)
                } catch (e: Exception) {
                    results.add(
                        ChartImportItemResult(
                            plan = plan,
                            finalDir = plan.targetDir,
                            status = ChartImportOutcomeStatus.FAILED,
                            error = e.message ?: e.javaClass.simpleName
                        )
                    )
                }
            }
            results
        }
    }

    private fun importSinglePlan(
        zip: ZipFile,
        allEntries: List<Pair<String, ZipEntry>>,
        plan: ChartImportPlan,
        maiChartsRoot: File,
        conflictPolicy: ConflictPolicy,
        onProgress: ((String) -> Unit)?
    ): ChartImportItemResult {
        val versionDir = File(maiChartsRoot, plan.versionFolder)
        require(PathSanitizer.isStrictlyInside(maiChartsRoot, versionDir)) {
            "分类目录路径非法: ${plan.versionFolder}"
        }
        if (!versionDir.exists() && !versionDir.mkdirs()) {
            throw IllegalStateException("无法创建分类目录: ${versionDir.absolutePath}")
        }

        val existsNow = plan.targetDir.exists()
        val (finalDir, status) = when {
            !existsNow -> plan.targetDir to ChartImportOutcomeStatus.IMPORTED
            conflictPolicy == ConflictPolicy.SKIP -> {
                return ChartImportItemResult(
                    plan = plan,
                    finalDir = plan.targetDir,
                    status = ChartImportOutcomeStatus.SKIPPED,
                    warning = if (!plan.hasTrackAudio) "未检测到 track.* 音频文件" else null
                )
            }
            conflictPolicy == ConflictPolicy.OVERWRITE -> {
                plan.targetDir to ChartImportOutcomeStatus.OVERWRITTEN
            }
            else -> {
                val uniqueDir = findUniqueDirectory(versionDir, plan.titleFolder)
                uniqueDir to ChartImportOutcomeStatus.RENAMED
            }
        }

        require(PathSanitizer.isStrictlyInside(maiChartsRoot, finalDir)) {
            "目标目录路径非法: ${finalDir.absolutePath}"
        }

        val stagingDir = File(versionDir, ".importing_${UUID.randomUUID()}")
        val backupDir = if (status == ChartImportOutcomeStatus.OVERWRITTEN) {
            File(versionDir, ".backup_${UUID.randomUUID()}")
        } else {
            null
        }

        try {
            if (!stagingDir.mkdirs()) {
                throw IllegalStateException("无法创建临时解压目录: ${stagingDir.absolutePath}")
            }

            val chartEntries = allEntries.filter { (path, _) ->
                if (plan.sourcePrefix.isEmpty()) true else path.startsWith("${plan.sourcePrefix}/")
            }

            onProgress?.invoke("正在导入 ${plan.versionFolder} / ${finalDir.name} ...")
            val buffer = ByteArray(16 * 1024)
            for ((normalizedPath, entry) in chartEntries) {
                val relativePath = if (plan.sourcePrefix.isEmpty()) {
                    normalizedPath
                } else {
                    normalizedPath.removePrefix("${plan.sourcePrefix}/")
                }
                if (relativePath.isEmpty()) continue

                val outFile = File(stagingDir, relativePath)
                if (!PathSanitizer.isStrictlyInside(stagingDir, outFile)) {
                    throw SecurityException("检测到不安全的压缩包路径: $relativePath")
                }

                outFile.parentFile?.let { parent ->
                    if (!parent.exists() && !parent.mkdirs()) {
                        throw IllegalStateException("无法创建子目录: ${parent.absolutePath}")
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
                if (entry.time > 0L) {
                    runCatching { outFile.setLastModified(entry.time) }
                }
            }

            if (backupDir != null && finalDir.exists()) {
                if (!finalDir.renameTo(backupDir)) {
                    // Fallback: recursive delete old directory if rename fails on certain filesystems.
                    if (!finalDir.deleteRecursively()) {
                        throw IllegalStateException("无法替换已存在的谱面目录: ${finalDir.absolutePath}")
                    }
                }
            }

            if (!stagingDir.renameTo(finalDir)) {
                stagingDir.copyRecursively(finalDir, overwrite = true)
                stagingDir.deleteRecursively()
            }

            if (backupDir != null && backupDir.exists()) {
                runCatching { backupDir.deleteRecursively() }
            }

            return ChartImportItemResult(
                plan = plan,
                finalDir = finalDir,
                status = status,
                warning = if (!plan.hasTrackAudio) "已导入，但未检测到 track.* 音频文件（MajdataPlay 可能无法识别）" else null
            )
        } catch (e: Exception) {
            runCatching { stagingDir.deleteRecursively() }
            // Roll back original folder if overwrite failed after moving it aside.
            if (backupDir != null && backupDir.exists() && !finalDir.exists()) {
                runCatching { backupDir.renameTo(finalDir) }
            }
            throw e
        }
    }

    private fun findUniqueDirectory(parentDir: File, baseName: String): File {
        var index = 1
        while (index < 10_000) {
            val suffix = " ($index)"
            val candidateName = PathSanitizer.sanitizeSegmentWithSuffix(baseName, suffix, "${DEFAULT_VERSION_FOLDER}_$index")
            val candidate = File(parentDir, candidateName)
            if (!candidate.exists()) {
                return candidate
            }
            index++
        }
        return File(parentDir, "${DEFAULT_VERSION_FOLDER}_${UUID.randomUUID().toString().take(8)}")
    }

    private fun ensureNoMediaInParent(maiChartsRoot: File) {
        val majdataRoot = maiChartsRoot.parentFile ?: return
        if (majdataRoot.name.equals("MajdataPlay", ignoreCase = true) && majdataRoot.exists()) {
            val noMedia = File(majdataRoot, ".nomedia")
            if (!noMedia.exists()) {
                runCatching { noMedia.createNewFile() }
            }
        }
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
                    // Touch entry enumeration immediately to catch MALFORMED filename encoding errors.
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        entries.nextElement()
                    }
                    return block(zip)
                }
            } catch (e: IllegalArgumentException) {
                lastError = e
            }
        }
        throw lastError ?: IllegalArgumentException("无法打开压缩包: ${file.name}")
    }

    private fun stripArchiveExtension(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".zip") || lower.endsWith(".adx") -> name.dropLast(4)
            else -> name
        }.ifBlank { "Untitled" }
    }

    private fun fileNameOf(normalizedPath: String): String {
        return normalizedPath.substringAfterLast('/')
    }

    private fun parentDirOf(normalizedPath: String): String {
        val idx = normalizedPath.lastIndexOf('/')
        return if (idx < 0) "" else normalizedPath.substring(0, idx)
    }
}
