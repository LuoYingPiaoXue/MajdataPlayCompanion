package com.local.majchartimporter.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Base64
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.local.majchartimporter.R
import com.local.majchartimporter.core.AppPreferences
import com.local.majchartimporter.core.ArchiveDownloader
import com.local.majchartimporter.core.BookmarkItem
import com.local.majchartimporter.core.ChartArchiveImporter
import com.local.majchartimporter.core.ChartImportOutcomeStatus
import com.local.majchartimporter.core.ChartImportPlan
import com.local.majchartimporter.core.ConflictPolicy
import com.local.majchartimporter.core.ImportHistoryItem
import com.local.majchartimporter.core.MajSettingsStore
import com.local.majchartimporter.core.PathSanitizer
import com.local.majchartimporter.core.SettingsTarget
import com.local.majchartimporter.core.SkinRepository
import com.local.majchartimporter.core.StorageHelper
import com.local.majchartimporter.core.UserAgentHelper
import com.local.majchartimporter.core.UserAgentMode
import com.local.majchartimporter.databinding.ActivityMainBinding
import com.local.majchartimporter.databinding.DialogBookmarkBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

class MainActivity : AppCompatActivity() {

    private data class QueuedArchive(
        val file: File,
        val displayName: String,
        val deleteAfterImport: Boolean
    )

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPreferences
    private lateinit var bookmarkAdapter: BookmarkAdapter
    private lateinit var historyAdapter: HistoryAdapter

    private val importQueue = ArrayDeque<QueuedArchive>()
    private var isProcessingQueue = false
    private val pendingBlobTokens = ConcurrentHashMap<String, BlobSession>()

    private class BlobSession(
        val token: String,
        val displayName: String,
        val file: File,
        var output: FileOutputStream? = null,
        var writtenBytes: Long = 0L
    )

    private val legacyPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updatePermissionUi()
    }

    private val localFilePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            importContentUris(uris)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Ensure edge-to-edge system bars do not overlap the address bar or bottom navigation on Android 15/16.
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        prefs = AppPreferences(this)
        setupUi()
        setupWebView()
        setupBackNavigation()

        refreshBookmarks()
        refreshHistory()
        updatePermissionUi()

        val targetPath = StorageHelper.getDisplayPath()
        binding.targetPathHint.text = "下载 .zip / .adx 谱面后自动解析 maidata.txt\n导入到：\n$targetPath/<Version>/<Title>/"
        binding.settingsTargetPathText.text = targetPath

        val initialUrl = prefs.homeUrl.ifBlank { prefs.lastUrl }
        if (initialUrl.isNotBlank()) {
            loadUrl(initialUrl)
        }

        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        updatePermissionUi()
        refreshCompanionSummary()
        if (StorageHelper.hasStoragePermission(this) && importQueue.isNotEmpty() && !isProcessingQueue) {
            processImportQueue()
        }
    }

    override fun onDestroy() {
        pendingBlobTokens.values.forEach { session ->
            runCatching { session.output?.close() }
            runCatching { session.file.delete() }
        }
        pendingBlobTokens.clear()
        binding.webView.stopLoading()
        binding.webView.destroy()
        super.onDestroy()
    }

    private fun setupUi() {
        binding.btnGrantPermission.setOnClickListener {
            requestStoragePermission()
        }

        binding.bottomNav.setOnItemSelectedListener { item ->
            binding.browserTab.visibility = if (item.itemId == R.id.nav_browser) View.VISIBLE else View.GONE
            binding.bookmarksTab.visibility = if (item.itemId == R.id.nav_bookmarks) View.VISIBLE else View.GONE
            binding.historyTab.visibility = if (item.itemId == R.id.nav_history) View.VISIBLE else View.GONE
            binding.settingsTab.visibility = if (item.itemId == R.id.nav_settings) View.VISIBLE else View.GONE
            if (item.itemId == R.id.nav_settings) {
                refreshCompanionSummary()
            }
            true
        }

        binding.btnBack.setOnClickListener {
            if (binding.webView.canGoBack()) binding.webView.goBack()
        }
        binding.btnForward.setOnClickListener {
            if (binding.webView.canGoForward()) binding.webView.goForward()
        }
        binding.btnRefresh.setOnClickListener {
            val current = binding.webView.url
            if (!current.isNullOrBlank()) {
                binding.webView.reload()
            } else {
                navigateFromInput()
            }
        }
        binding.btnAddCurrentBookmark.setOnClickListener {
            val url = binding.webView.url.orEmpty()
            if (url.isBlank()) {
                Toast.makeText(this, "当前没有打开的网页", Toast.LENGTH_SHORT).show()
            } else {
                showBookmarkDialog(
                    existing = null,
                    defaultTitle = binding.webView.title.orEmpty(),
                    defaultUrl = url
                )
            }
        }
        binding.urlInput.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                navigateFromInput()
                true
            } else {
                false
            }
        }

        val launchLocalPicker = {
            localFilePickerLauncher.launch(arrayOf("*/*"))
        }
        binding.btnLocalImportTop.setOnClickListener { launchLocalPicker() }
        binding.btnLocalImportCenter.setOnClickListener { launchLocalPicker() }
        binding.btnOpenBookmarksCenter.setOnClickListener {
            binding.bottomNav.selectedItemId = R.id.nav_bookmarks
        }

        // Bookmarks tab
        bookmarkAdapter = BookmarkAdapter(
            onOpen = { item ->
                binding.bottomNav.selectedItemId = R.id.nav_browser
                loadUrl(item.url)
            },
            onManage = { item ->
                showBookmarkActionsDialog(item)
            }
        )
        binding.bookmarksRecycler.layoutManager = LinearLayoutManager(this)
        binding.bookmarksRecycler.adapter = bookmarkAdapter
        binding.btnAddBookmark.setOnClickListener {
            showBookmarkDialog(existing = null, defaultTitle = "", defaultUrl = "")
        }

        // History & Settings tab
        historyAdapter = HistoryAdapter()
        binding.historyRecycler.layoutManager = LinearLayoutManager(this)
        binding.historyRecycler.adapter = historyAdapter

        binding.switchAutoImport.isChecked = prefs.autoImportAfterDownload
        binding.switchAutoImport.setOnCheckedChangeListener { _, isChecked ->
            prefs.autoImportAfterDownload = isChecked
        }

        binding.switchDeleteTemp.isChecked = prefs.deleteTempArchiveAfterImport
        binding.switchDeleteTemp.setOnCheckedChangeListener { _, isChecked ->
            prefs.deleteTempArchiveAfterImport = isChecked
        }

        binding.switchPreferCnb.isChecked = prefs.skinSourcePreferCnb
        binding.switchPreferCnb.setOnCheckedChangeListener { _, isChecked ->
            prefs.skinSourcePreferCnb = isChecked
        }

        binding.itemUserAgent.setOnClickListener {
            showUserAgentDialog()
        }
        updateUserAgentSummary()

        binding.itemMajSkins.setOnClickListener {
            startActivity(Intent(this, SkinsActivity::class.java))
        }
        binding.itemMajOnline.setOnClickListener {
            startActivity(Intent(this, OnlineSettingsActivity::class.java))
        }
        binding.itemMajUserSettings.setOnClickListener {
            startActivity(
                Intent(this, MajSettingsEditorActivity::class.java)
                    .putExtra(MajSettingsEditorActivity.EXTRA_TARGET, SettingsTarget.USER.name)
            )
        }
        binding.itemMajSystemSettings.setOnClickListener {
            startActivity(
                Intent(this, MajSettingsEditorActivity::class.java)
                    .putExtra(MajSettingsEditorActivity.EXTRA_TARGET, SettingsTarget.SYSTEM.name)
            )
        }
        refreshCompanionSummary()

        binding.btnClearHistory.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("清空导入记录")
                .setMessage("仅清除历史记录列表，不会删除已导入的谱面文件。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空") { _, _ ->
                    prefs.clearHistory()
                    refreshHistory()
                }
                .show()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val wv = binding.webView
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(wv, true)

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        applyUserAgent()

        wv.addJavascriptInterface(BlobDownloadBridge(), "MajImporterBlob")

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                binding.webProgressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                binding.webProgressBar.progress = newProgress
            }
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase().orEmpty()
                return when (scheme) {
                    "http", "https" -> false
                    else -> {
                        // Do not navigate WebView into unknown external schemes.
                        true
                    }
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                binding.browserEmptyOverlay.visibility = View.GONE
                if (!url.isNullOrBlank()) {
                    binding.urlInput.setText(url)
                }
                updateNavButtons()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (!url.isNullOrBlank() && url != "about:blank") {
                    binding.browserEmptyOverlay.visibility = View.GONE
                    binding.urlInput.setText(url)
                    prefs.lastUrl = url
                }
                updateNavButtons()
            }
        }

        wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleWebDownload(
                url = url,
                userAgent = wv.settings.userAgentString.ifBlank { userAgent },
                contentDisposition = contentDisposition,
                mimeType = mimeType,
                referer = wv.url
            )
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.bottomNav.selectedItemId != R.id.nav_browser) {
                    binding.bottomNav.selectedItemId = R.id.nav_browser
                } else if (binding.webView.canGoBack()) {
                    binding.webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun navigateFromInput() {
        val raw = binding.urlInput.text?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) return
        val normalized = normalizeUrl(raw)
        if (normalized == null) {
            Toast.makeText(this, "请输入有效的 http:// 或 https:// 网址", Toast.LENGTH_SHORT).show()
            return
        }
        hideKeyboard()
        loadUrl(normalized)
    }

    private fun loadUrl(url: String) {
        val normalized = normalizeUrl(url) ?: return
        binding.browserEmptyOverlay.visibility = View.GONE
        binding.urlInput.setText(normalized)
        binding.webView.loadUrl(normalized)
    }

    private fun normalizeUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val scheme = runCatching { Uri.parse(candidate).scheme?.lowercase() }.getOrNull()
        return if (scheme == "http" || scheme == "https") candidate else null
    }

    private fun updateNavButtons() {
        binding.btnBack.alpha = if (binding.webView.canGoBack()) 1.0f else 0.35f
        binding.btnForward.alpha = if (binding.webView.canGoForward()) 1.0f else 0.35f
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.urlInput.windowToken, 0)
        binding.urlInput.clearFocus()
    }

    private fun updatePermissionUi() {
        val granted = StorageHelper.hasStoragePermission(this)
        binding.permissionBanner.visibility = if (granted) View.GONE else View.VISIBLE
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            binding.permissionBannerText.text = "需要存储读写权限才能写入 Documents/MajdataPlay/MaiCharts"
        }
    }

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startActivity(StorageHelper.createAllFilesAccessIntent(this))
        } else {
            legacyPermissionLauncher.launch(StorageHelper.getLegacyPermissions())
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val data = intent.data ?: return
        importContentUris(listOf(data))
    }

    private fun importContentUris(uris: List<Uri>) {
        lifecycleScope.launch {
            showTaskStatus("正在读取本地文件…", null)
            var queued = 0
            for (uri in uris) {
                try {
                    val copied = withContext(Dispatchers.IO) { copyUriToCache(uri) }
                    importQueue.addLast(
                        QueuedArchive(
                            file = copied.first,
                            displayName = copied.second,
                            deleteAfterImport = true
                        )
                    )
                    queued++
                } catch (e: Exception) {
                    Snackbar.make(binding.rootContainer, "读取文件失败：${e.message}", Snackbar.LENGTH_LONG).show()
                }
            }
            hideTaskStatus()
            if (queued > 0) {
                processImportQueue()
            }
        }
    }

    private fun copyUriToCache(uri: Uri): Pair<File, String> {
        val displayName = resolveContentDisplayName(uri)
        val downloadDir = File(cacheDir, "downloads").apply { mkdirs() }
        val tempFile = File(downloadDir, "${UUID.randomUUID()}_${PathSanitizer.sanitizeSegment(displayName, "chart.zip")}")
        val input = contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("无法打开文件流: $displayName")
        input.use { stream ->
            FileOutputStream(tempFile).use { output ->
                stream.copyTo(output, bufferSize = 16 * 1024)
            }
        }
        return tempFile to displayName
    }

    private fun resolveContentDisplayName(uri: Uri): String {
        if (uri.scheme == "content") {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "chart.zip"
    }

    private fun handleWebDownload(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        referer: String?
    ) {
        if (url.startsWith("blob:", ignoreCase = true) || url.startsWith("data:", ignoreCase = true)) {
            startBlobDownload(url, contentDisposition, mimeType)
            return
        }

        lifecycleScope.launch {
            showTaskStatus("正在准备下载…", null)
            try {
                val downloaded = withContext(Dispatchers.IO) {
                    ArchiveDownloader.download(
                        url = url,
                        userAgent = userAgent,
                        contentDisposition = contentDisposition,
                        mimeType = mimeType,
                        referer = referer,
                        cacheDir = cacheDir
                    ) { done, total ->
                        val percent = if (total > 0) ((done * 100L) / total).toInt().coerceIn(0, 100) else null
                        val label = if (total > 0) {
                            "正在下载：${formatBytes(done)} / ${formatBytes(total)} ($percent%)"
                        } else {
                            "正在下载：${formatBytes(done)}"
                        }
                        runOnUiThread {
                            showTaskStatus(label, percent)
                        }
                    }
                }
                hideTaskStatus()

                val looksLikeZip = withContext(Dispatchers.IO) {
                    ChartArchiveImporter.isSupportedArchiveName(downloaded.displayName) ||
                        hasZipMagicHeader(downloaded.file)
                }

                if (!looksLikeZip) {
                    runCatching { downloaded.file.delete() }
                    Snackbar.make(
                        binding.rootContainer,
                        "已忽略非谱面压缩包：${downloaded.displayName}",
                        Snackbar.LENGTH_LONG
                    ).show()
                    return@launch
                }

                onArchiveDownloaded(downloaded.file, downloaded.displayName)
            } catch (e: Exception) {
                hideTaskStatus()
                Snackbar.make(
                    binding.rootContainer,
                    "下载失败：${e.message ?: "未知错误"}",
                    Snackbar.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun startBlobDownload(url: String, contentDisposition: String?, mimeType: String?) {
        val guessed = ArchiveDownloader.resolveFileName(url, contentDisposition, mimeType)
        val token = UUID.randomUUID().toString()
        val downloadDir = File(cacheDir, "downloads").apply { mkdirs() }
        val tempFile = File(downloadDir, "${token}_${PathSanitizer.sanitizeSegment(guessed, "chart.zip")}")
        pendingBlobTokens[token] = BlobSession(
            token = token,
            displayName = guessed,
            file = tempFile
        )

        showTaskStatus("正在接收网页内生成的压缩包…", null)
        val safeUrl = org.json.JSONObject.quote(url)
        val safeToken = org.json.JSONObject.quote(token)
        val js = """
            (function() {
                var targetUrl = $safeUrl;
                var token = $safeToken;
                fetch(targetUrl).then(function(res) {
                    return res.blob();
                }).then(function(blob) {
                    var chunkSize = 512 * 1024;
                    var offset = 0;
                    window.MajImporterBlob.onBegin(token, blob.size || 0);
                    function readNext() {
                        if (offset >= blob.size) {
                            window.MajImporterBlob.onComplete(token);
                            return;
                        }
                        var slice = blob.slice(offset, offset + chunkSize);
                        var reader = new FileReader();
                        reader.onload = function() {
                            var result = reader.result || "";
                            var comma = result.indexOf(",");
                            var b64 = comma >= 0 ? result.substring(comma + 1) : result;
                            window.MajImporterBlob.onChunk(token, b64);
                            offset += slice.size;
                            readNext();
                        };
                        reader.onerror = function() {
                            window.MajImporterBlob.onError(token, "读取 blob 数据失败");
                        };
                        reader.readAsDataURL(slice);
                    }
                    readNext();
                }).catch(function(err) {
                    window.MajImporterBlob.onError(token, String(err));
                });
            })();
        """.trimIndent()
        binding.webView.evaluateJavascript(js, null)
    }

    inner class BlobDownloadBridge {
        private val maxBlobBytes = 256L * 1024L * 1024L

        @JavascriptInterface
        fun onBegin(token: String, sizeBytes: Long) {
            val session = pendingBlobTokens[token] ?: return
            synchronized(session) {
                if (sizeBytes > maxBlobBytes) {
                    pendingBlobTokens.remove(token)
                    runCatching { session.file.delete() }
                    runOnUiThread {
                        hideTaskStatus()
                        Snackbar.make(binding.rootContainer, "压缩包超过 256MB 上限，已取消", Snackbar.LENGTH_LONG).show()
                    }
                    return
                }
                val output = runCatching { FileOutputStream(session.file) }.getOrNull()
                if (output == null) {
                    pendingBlobTokens.remove(token)
                    runOnUiThread { hideTaskStatus() }
                    return
                }
                session.output = output
                session.writtenBytes = 0L
            }
        }

        @JavascriptInterface
        fun onChunk(token: String, base64Chunk: String) {
            val session = pendingBlobTokens[token] ?: return
            try {
                val bytes = Base64.decode(base64Chunk, Base64.DEFAULT)
                synchronized(session) {
                    val output = session.output ?: return
                    if (session.writtenBytes + bytes.size > maxBlobBytes) {
                        throw IllegalStateException("压缩包超过 256MB 上限")
                    }
                    output.write(bytes)
                    session.writtenBytes += bytes.size
                }
            } catch (e: Exception) {
                onError(token, e.message ?: "写入失败")
            }
        }

        @JavascriptInterface
        fun onComplete(token: String) {
            val session = pendingBlobTokens.remove(token) ?: return
            synchronized(session) {
                runCatching { session.output?.close() }
                session.output = null
            }
            runOnUiThread {
                hideTaskStatus()
                lifecycleScope.launch {
                    val looksLikeZip = withContext(Dispatchers.IO) {
                        ChartArchiveImporter.isSupportedArchiveName(session.displayName) ||
                            hasZipMagicHeader(session.file)
                    }
                    if (!looksLikeZip) {
                        runCatching { session.file.delete() }
                        Snackbar.make(
                            binding.rootContainer,
                            "已忽略非谱面文件：${session.displayName}",
                            Snackbar.LENGTH_LONG
                        ).show()
                        return@launch
                    }
                    onArchiveDownloaded(session.file, session.displayName)
                }
            }
        }

        @JavascriptInterface
        fun onError(token: String, message: String) {
            val session = pendingBlobTokens.remove(token) ?: return
            synchronized(session) {
                runCatching { session.output?.close() }
                session.output = null
                runCatching { session.file.delete() }
            }
            runOnUiThread {
                hideTaskStatus()
                Snackbar.make(binding.rootContainer, "Blob 下载失败：$message", Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun onArchiveDownloaded(file: File, displayName: String) {
        if (prefs.autoImportAfterDownload) {
            importQueue.addLast(
                QueuedArchive(
                    file = file,
                    displayName = displayName,
                    deleteAfterImport = prefs.deleteTempArchiveAfterImport
                )
            )
            processImportQueue()
        } else {
            MaterialAlertDialogBuilder(this)
                .setTitle("下载完成")
                .setMessage("已下载：$displayName\n是否立即解析 maidata.txt 并导入到 MaiCharts？")
                .setNegativeButton("暂不导入") { _, _ ->
                    if (prefs.deleteTempArchiveAfterImport) {
                        runCatching { file.delete() }
                    }
                }
                .setPositiveButton("立即导入") { _, _ ->
                    importQueue.addLast(
                        QueuedArchive(
                            file = file,
                            displayName = displayName,
                            deleteAfterImport = prefs.deleteTempArchiveAfterImport
                        )
                    )
                    processImportQueue()
                }
                .show()
        }
    }

    private fun processImportQueue() {
        if (isProcessingQueue || importQueue.isEmpty()) return

        if (!StorageHelper.hasStoragePermission(this)) {
            MaterialAlertDialogBuilder(this)
                .setTitle("需要存储权限")
                .setMessage("已有待导入的谱面压缩包（${importQueue.size} 个）。请先授予访问权限，返回后将自动继续导入。")
                .setNegativeButton("稍后", null)
                .setPositiveButton("去授权") { _, _ ->
                    requestStoragePermission()
                }
                .show()
            return
        }

        isProcessingQueue = true
        lifecycleScope.launch {
            while (importQueue.isNotEmpty()) {
                val item = importQueue.removeFirst()
                handleSingleImport(item)
            }
            isProcessingQueue = false
            hideTaskStatus()
        }
    }

    private suspend fun handleSingleImport(queued: QueuedArchive) {
        showTaskStatus("正在解析 ${queued.displayName} …", null)
        val maiChartsRoot = withContext(Dispatchers.IO) { StorageHelper.ensureMaiChartsDir() }

        val plans: List<ChartImportPlan> = try {
            withContext(Dispatchers.IO) {
                ChartArchiveImporter.inspectArchive(
                    archiveFile = queued.file,
                    archiveDisplayName = queued.displayName,
                    maiChartsRoot = maiChartsRoot
                )
            }
        } catch (e: Exception) {
            recordHistory(
                listOf(
                    ImportHistoryItem(
                        timestampMs = System.currentTimeMillis(),
                        archiveName = queued.displayName,
                        versionFolder = "-",
                        titleFolder = "-",
                        targetPath = maiChartsRoot.absolutePath,
                        status = ChartImportOutcomeStatus.FAILED,
                        message = e.message ?: "解析失败"
                    )
                )
            )
            Snackbar.make(
                binding.rootContainer,
                "解析失败（${queued.displayName}）：${e.message}",
                Snackbar.LENGTH_LONG
            ).show()
            return
        }

        val conflicts = plans.filter { it.alreadyExists }
        val policy = if (conflicts.isNotEmpty()) {
            askConflictPolicy(queued.displayName, conflicts)
        } else {
            ConflictPolicy.SKIP
        }

        val results = withContext(Dispatchers.IO) {
            ChartArchiveImporter.executeImport(
                archiveFile = queued.file,
                plans = plans,
                maiChartsRoot = maiChartsRoot,
                conflictPolicy = policy
            ) { progressText ->
                runOnUiThread { showTaskStatus(progressText, null) }
            }
        }

        val now = System.currentTimeMillis()
        recordHistory(
            results.map { res ->
                ImportHistoryItem(
                    timestampMs = now,
                    archiveName = queued.displayName,
                    versionFolder = res.plan.versionFolder,
                    titleFolder = res.finalDir.name,
                    targetPath = res.finalDir.absolutePath,
                    status = res.status,
                    message = res.error ?: res.warning
                )
            }
        )

        val anyFailed = results.any { it.status == ChartImportOutcomeStatus.FAILED }
        if (queued.deleteAfterImport && !anyFailed) {
            runCatching { queued.file.delete() }
        }

        val importedCount = results.count {
            it.status == ChartImportOutcomeStatus.IMPORTED ||
                it.status == ChartImportOutcomeStatus.OVERWRITTEN ||
                it.status == ChartImportOutcomeStatus.RENAMED
        }
        val skippedCount = results.count { it.status == ChartImportOutcomeStatus.SKIPPED }
        val failedCount = results.count { it.status == ChartImportOutcomeStatus.FAILED }
        val firstWarning = results.firstOrNull { it.warning != null }?.warning

        val summary = buildString {
            if (results.size == 1) {
                val r = results.first()
                when (r.status) {
                    ChartImportOutcomeStatus.IMPORTED -> append("已导入：${r.plan.versionFolder} / ${r.finalDir.name}")
                    ChartImportOutcomeStatus.OVERWRITTEN -> append("已覆盖：${r.plan.versionFolder} / ${r.finalDir.name}")
                    ChartImportOutcomeStatus.RENAMED -> append("已重命名导入：${r.plan.versionFolder} / ${r.finalDir.name}")
                    ChartImportOutcomeStatus.SKIPPED -> append("已跳过（已存在）：${r.plan.versionFolder} / ${r.finalDir.name}")
                    ChartImportOutcomeStatus.FAILED -> append("导入失败：${r.error}")
                }
            } else {
                append("共 ${results.size} 首：成功 $importedCount")
                if (skippedCount > 0) append("，跳过 $skippedCount")
                if (failedCount > 0) append("，失败 $failedCount")
            }
            if (!firstWarning.isNullOrBlank()) {
                append("\n$firstWarning")
            }
        }

        Snackbar.make(binding.rootContainer, summary, Snackbar.LENGTH_LONG).show()
    }

    private suspend fun askConflictPolicy(
        archiveName: String,
        conflicts: List<ChartImportPlan>
    ): ConflictPolicy = suspendCancellableCoroutine { cont ->
        val previewList = conflicts.take(6).joinToString("\n") {
            "• ${it.versionFolder} / ${it.titleFolder}"
        } + if (conflicts.size > 6) "\n… 等共 ${conflicts.size} 个谱面" else ""

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("检测到已存在同名谱面")
            .setMessage("来源：$archiveName\n\n以下目录已存在：\n$previewList\n\n请选择处理方式：")
            .setNegativeButton("跳过") { _, _ ->
                if (cont.isActive) cont.resume(ConflictPolicy.SKIP)
            }
            .setNeutralButton("保留两份") { _, _ ->
                if (cont.isActive) cont.resume(ConflictPolicy.RENAME_KEEP_BOTH)
            }
            .setPositiveButton("覆盖更新") { _, _ ->
                if (cont.isActive) cont.resume(ConflictPolicy.OVERWRITE)
            }
            .setOnCancelListener {
                if (cont.isActive) cont.resume(ConflictPolicy.SKIP)
            }
            .create()

        cont.invokeOnCancellation {
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun showBookmarkDialog(
        existing: BookmarkItem?,
        defaultTitle: String,
        defaultUrl: String
    ) {
        val dialogBinding = DialogBookmarkBinding.inflate(layoutInflater)
        dialogBinding.editBookmarkTitle.setText(existing?.title ?: defaultTitle)
        dialogBinding.editBookmarkUrl.setText(existing?.url ?: defaultUrl)

        MaterialAlertDialogBuilder(this)
            .setTitle(if (existing == null) "添加书签" else "编辑书签")
            .setView(dialogBinding.root)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存") { _, _ ->
                val rawUrl = dialogBinding.editBookmarkUrl.text?.toString()?.trim().orEmpty()
                val url = normalizeUrl(rawUrl)
                if (url == null) {
                    Toast.makeText(this, "网址无效", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val title = dialogBinding.editBookmarkTitle.text?.toString()?.trim().orEmpty()
                    .ifBlank { url }
                val list = prefs.getBookmarks().toMutableList()
                if (existing == null) {
                    list.add(0, BookmarkItem(UUID.randomUUID().toString(), title, url))
                } else {
                    val idx = list.indexOfFirst { it.id == existing.id }
                    if (idx >= 0) {
                        list[idx] = existing.copy(title = title, url = url)
                    }
                }
                prefs.saveBookmarks(list)
                refreshBookmarks()
                Toast.makeText(this, "书签已保存", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showBookmarkActionsDialog(item: BookmarkItem) {
        val actions = arrayOf("在浏览器中打开", "设为启动首页", "编辑", "删除")
        MaterialAlertDialogBuilder(this)
            .setTitle(item.title)
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> {
                        binding.bottomNav.selectedItemId = R.id.nav_browser
                        loadUrl(item.url)
                    }
                    1 -> {
                        prefs.homeUrl = item.url
                        refreshBookmarks()
                        Toast.makeText(this, "已设为启动首页", Toast.LENGTH_SHORT).show()
                    }
                    2 -> showBookmarkDialog(item, item.title, item.url)
                    3 -> {
                        val updated = prefs.getBookmarks().filterNot { it.id == item.id }
                        prefs.saveBookmarks(updated)
                        if (prefs.homeUrl == item.url) {
                            prefs.homeUrl = ""
                        }
                        refreshBookmarks()
                    }
                }
            }
            .show()
    }

    private fun refreshBookmarks() {
        val list = prefs.getBookmarks()
        bookmarkAdapter.submitList(list)
        binding.bookmarksEmptyText.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        binding.bookmarksRecycler.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        binding.homeUrlSummary.text = if (prefs.homeUrl.isBlank()) {
            "启动首页：未设置（默认打开上次访问的网页）"
        } else {
            "启动首页：${prefs.homeUrl}"
        }
    }

    private fun recordHistory(newItems: List<ImportHistoryItem>) {
        prefs.appendHistory(newItems)
        refreshHistory()
    }

    private fun refreshHistory() {
        val list = prefs.getHistory()
        historyAdapter.submitList(list)
        binding.historyEmptyText.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        binding.historyRecycler.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun getDefaultSystemUa(): String {
        return runCatching { WebSettings.getDefaultUserAgent(this) }
            .getOrDefault(binding.webView.settings.userAgentString.orEmpty())
    }

    private fun applyUserAgent() {
        val resolved = UserAgentHelper.resolveUserAgent(
            mode = prefs.userAgentMode,
            defaultWebViewUa = getDefaultSystemUa(),
            customUa = prefs.customUserAgent
        )
        binding.webView.settings.userAgentString = resolved
        updateUserAgentSummary(resolved)
    }

    private fun updateUserAgentSummary(currentUa: String? = null) {
        val ua = currentUa ?: UserAgentHelper.resolveUserAgent(
            mode = prefs.userAgentMode,
            defaultWebViewUa = getDefaultSystemUa(),
            customUa = prefs.customUserAgent
        )
        binding.userAgentSubtitle.text = "${prefs.userAgentMode.label}\n$ua"
    }

    private fun showUserAgentDialog() {
        val modes = UserAgentMode.entries.toTypedArray()
        val labels = modes.map { it.label }.toTypedArray()
        val currentIdx = modes.indexOf(prefs.userAgentMode).coerceAtLeast(0)

        MaterialAlertDialogBuilder(this)
            .setTitle("选择浏览器 User-Agent")
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                val selected = modes[which]
                dialog.dismiss()
                if (selected == UserAgentMode.CUSTOM) {
                    showCustomUserAgentDialog()
                } else {
                    prefs.userAgentMode = selected
                    applyUserAgent()
                    if (!binding.webView.url.isNullOrBlank()) {
                        binding.webView.reload()
                    }
                    Toast.makeText(this, "已切换为：${selected.label}", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showCustomUserAgentDialog() {
        val input = android.widget.EditText(this).apply {
            setText(prefs.customUserAgent.ifBlank { UserAgentHelper.toChromeMobileUa(getDefaultSystemUa()) })
            hint = "Mozilla/5.0 ..."
            setSelection(text.length)
        }
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("自定义 User-Agent")
            .setView(container)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存") { _, _ ->
                val value = input.text?.toString()?.trim().orEmpty()
                if (value.isEmpty()) {
                    Toast.makeText(this, "UA 不能为空", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                prefs.customUserAgent = value
                prefs.userAgentMode = UserAgentMode.CUSTOM
                applyUserAgent()
                if (!binding.webView.url.isNullOrBlank()) {
                    binding.webView.reload()
                }
                Toast.makeText(this, "已应用自定义 UA", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun refreshCompanionSummary() {
        if (!StorageHelper.hasStoragePermission(this)) {
            binding.majSkinsSubtitle.text = "授予存储权限后可安装并切换皮肤"
            binding.majOnlineSubtitle.text = "授予存储权限后可读写联网配置"
            binding.majUserSettingsSubtitle.text = "授予存储权限后可读取 settings.json"
            binding.majSystemSettingsSubtitle.text = "授予存储权限后可读取 system-settings.json"
            return
        }

        val skinsCount = SkinRepository.listInstalledSkinNames(StorageHelper.getSkinsDir()).size
        val activeSkin = MajSettingsStore.getDisplaySkin(StorageHelper.getUserSettingsFile()) ?: "未设置"
        binding.majSkinsSubtitle.text = "已安装 $skinsCount 款 · 当前：$activeSkin"

        val online = runCatching { MajSettingsStore.loadOnlineConfig(StorageHelper.getMajdataRootDir()) }.getOrNull()
        binding.majOnlineSubtitle.text = if (online == null) {
            "快捷配置在线开关、镜像地址、账号与代理"
        } else {
            val state = if (online.onlineEnabled) "已开启" else "未开启"
            "$state · ${online.endpointUrl}"
        }

        val userFile = StorageHelper.getUserSettingsFile()
        binding.majUserSettingsSubtitle.text = if (userFile.exists()) {
            "已检测到 settings.json · 显示、流速、判定、音量与触摸"
        } else {
            "未检测到 settings.json（请先启动一次 MajdataPlay）"
        }

        val sysFile = StorageHelper.getSystemSettingsFile()
        binding.majSystemSettingsSubtitle.text = if (sysFile.exists()) {
            "已检测到 system-settings.json · 渲染、音频、网络与调试"
        } else {
            "未检测到 system-settings.json（若为旧版可在用户设置中编辑）"
        }
    }

    private fun showTaskStatus(text: String, progressPercent: Int?) {
        binding.taskStatusBar.visibility = View.VISIBLE
        binding.taskStatusText.text = text
        if (progressPercent == null) {
            binding.taskProgressIndicator.isIndeterminate = true
        } else {
            binding.taskProgressIndicator.isIndeterminate = false
            binding.taskProgressIndicator.progress = progressPercent
        }
    }

    private fun hideTaskStatus() {
        binding.taskStatusBar.visibility = View.GONE
    }

    private fun hasZipMagicHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 4L) return false
        return runCatching {
            FileInputStream(file).use { input ->
                val header = ByteArray(4)
                if (input.read(header) < 4) return@runCatching false
                header[0] == 0x50.toByte() && // P
                    header[1] == 0x4B.toByte() && // K
                    (header[2] == 0x03.toByte() || header[2] == 0x05.toByte() || header[2] == 0x07.toByte()) &&
                    (header[3] == 0x04.toByte() || header[3] == 0x06.toByte() || header[3] == 0x08.toByte())
            }
        }.getOrDefault(false)
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024 -> "${bytes} B"
            bytes < 1024 * 1024 -> String.format("%.1f KB", bytes / 1024.0)
            else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }
}
