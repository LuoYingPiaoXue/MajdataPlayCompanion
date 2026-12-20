package com.local.majchartimporter.ui

import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.local.majchartimporter.core.MajSettingsSchema
import com.local.majchartimporter.core.MajSettingsStore
import com.local.majchartimporter.core.SettingsTarget
import com.local.majchartimporter.core.SkinRepository
import com.local.majchartimporter.core.StorageHelper
import com.local.majchartimporter.databinding.ActivityMajSettingsEditorBinding
import com.local.majchartimporter.databinding.ItemSettingEntryBinding
import com.local.majchartimporter.databinding.ItemSettingHeaderBinding
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MajSettingsEditorActivity : AppCompatActivity() {

    sealed class ListRow {
        data class Header(val title: String) : ListRow()
        data class Entry(
            val path: List<String>,
            val dotPath: String,
            val label: String,
            val description: String?,
            val value: Any?
        ) : ListRow()
    }

    private lateinit var binding: ActivityMajSettingsEditorBinding
    private lateinit var adapter: SettingsEditorAdapter
    private lateinit var targetFile: File
    private lateinit var target: SettingsTarget

    private var rootJson: JSONObject = JSONObject()
    private var allRows: List<ListRow> = emptyList()
    private var currentQuery: String = ""
    private var hasUnsavedChanges = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMajSettingsEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.editorRoot) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val modeName = intent.getStringExtra(EXTRA_TARGET) ?: SettingsTarget.USER.name
        target = runCatching { SettingsTarget.valueOf(modeName) }.getOrDefault(SettingsTarget.USER)
        targetFile = if (target == SettingsTarget.USER) {
            StorageHelper.getUserSettingsFile()
        } else {
            StorageHelper.getSystemSettingsFile()
        }

        binding.toolbar.title = if (target == SettingsTarget.USER) {
            "用户设置 (settings.json)"
        } else {
            "系统设置 (system-settings.json)"
        }
        binding.toolbar.setNavigationOnClickListener { confirmLeaveIfDirty() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                confirmLeaveIfDirty()
            }
        })

        adapter = SettingsEditorAdapter(
            onToggleBool = { row, newValue ->
                MajSettingsStore.setAtPath(rootJson, row.path, newValue)
                markDirtyAndRefresh()
            },
            onClickEntry = { row ->
                showValueEditor(row)
            }
        )
        binding.settingsRecycler.layoutManager = LinearLayoutManager(this)
        binding.settingsRecycler.adapter = adapter

        binding.searchSettingsInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                currentQuery = s?.toString()?.trim().orEmpty()
                applyFilter()
            }
        })

        binding.btnSaveSettings.setOnClickListener { saveFile() }

        loadFile()
    }

    private fun loadFile() {
        if (!StorageHelper.hasStoragePermission(this)) {
            binding.editorBanner.text = "未授予存储权限，请先返回授予“所有文件访问权限”。"
            binding.editorEmptyText.visibility = View.VISIBLE
            binding.editorEmptyText.text = "没有读取权限"
            return
        }

        if (!targetFile.exists()) {
            binding.editorBanner.text = "未找到 ${targetFile.name}（请先启动一次 MajdataPlay 自动生成）。"
            binding.editorEmptyText.visibility = View.VISIBLE
            binding.editorEmptyText.text = "${targetFile.absolutePath}\n文件不存在"
            return
        }

        try {
            rootJson = MajSettingsStore.readJsonObject(targetFile)
            binding.editorBanner.text = "编辑：${targetFile.absolutePath}\n修改前请先关闭 MajdataPlay 后台，保存时自动备份为 ${targetFile.name}.bak。"
            rebuildRows()
        } catch (e: Exception) {
            binding.editorBanner.text = "解析 JSON 失败：${e.message}"
            binding.editorEmptyText.visibility = View.VISIBLE
            binding.editorEmptyText.text = "配置文件格式无法解析，已拒绝覆盖以保护原文件。"
        }
    }

    private fun rebuildRows() {
        val preferredOrder = if (target == SettingsTarget.USER) {
            MajSettingsSchema.USER_SECTION_ORDER
        } else {
            MajSettingsSchema.SYSTEM_SECTION_ORDER
        }

        val topKeys = buildList {
            val keys = rootJson.keys()
            while (keys.hasNext()) add(keys.next())
        }
        val orderedSections = preferredOrder.filter { it in topKeys } +
            topKeys.filterNot { it in preferredOrder }.sorted()

        val rows = mutableListOf<ListRow>()
        val rootPrimitives = mutableListOf<ListRow.Entry>()

        for (topKey in orderedSections) {
            val topVal = rootJson.opt(topKey)
            if (topVal is JSONObject) {
                val sectionEntries = mutableListOf<ListRow.Entry>()
                flattenJsonObject(topVal, listOf(topKey), sectionEntries)
                if (sectionEntries.isNotEmpty()) {
                    rows.add(ListRow.Header(MajSettingsSchema.sectionLabel(topKey)))
                    rows.addAll(sectionEntries)
                }
            } else {
                val meta = MajSettingsSchema.fieldMeta(topKey)
                rootPrimitives.add(
                    ListRow.Entry(
                        path = listOf(topKey),
                        dotPath = topKey,
                        label = meta?.label ?: topKey,
                        description = meta?.description,
                        value = normalizeValue(topVal)
                    )
                )
            }
        }

        if (rootPrimitives.isNotEmpty()) {
            rows.add(0, ListRow.Header("顶层字段"))
            rows.addAll(1, rootPrimitives)
        }

        allRows = rows
        applyFilter()
    }

    private fun flattenJsonObject(obj: JSONObject, prefix: List<String>, out: MutableList<ListRow.Entry>) {
        val keys = buildList {
            val it = obj.keys()
            while (it.hasNext()) add(it.next())
        }
        for (key in keys) {
            val path = prefix + key
            val raw = obj.opt(key)
            if (raw is JSONObject) {
                flattenJsonObject(raw, path, out)
            } else {
                val dotPath = path.joinToString(".")
                val meta = MajSettingsSchema.fieldMeta(dotPath)
                out.add(
                    ListRow.Entry(
                        path = path,
                        dotPath = dotPath,
                        label = meta?.label ?: key,
                        description = meta?.description,
                        value = normalizeValue(raw)
                    )
                )
            }
        }
    }

    private fun normalizeValue(raw: Any?): Any? {
        return if (raw === JSONObject.NULL) null else raw
    }

    private fun applyFilter() {
        val q = currentQuery.lowercase()
        val filtered = if (q.isEmpty()) {
            allRows
        } else {
            val result = mutableListOf<ListRow>()
            var pendingHeader: ListRow.Header? = null
            for (row in allRows) {
                when (row) {
                    is ListRow.Header -> pendingHeader = row
                    is ListRow.Entry -> {
                        val matches = row.label.lowercase().contains(q) ||
                            row.dotPath.lowercase().contains(q) ||
                            (row.description?.lowercase()?.contains(q) == true)
                        if (matches) {
                            if (pendingHeader != null) {
                                result.add(pendingHeader)
                                pendingHeader = null
                            }
                            result.add(row)
                        }
                    }
                }
            }
            result
        }

        adapter.submitList(filtered)
        val empty = filtered.isEmpty()
        binding.editorEmptyText.visibility = if (empty) View.VISIBLE else View.GONE
        binding.settingsRecycler.visibility = if (empty) View.GONE else View.VISIBLE
        if (empty && allRows.isNotEmpty()) {
            binding.editorEmptyText.text = "没有匹配「$currentQuery」的配置项"
        }
    }

    private fun showValueEditor(row: ListRow.Entry) {
        val meta = MajSettingsSchema.fieldMeta(row.dotPath)

        // Special case: Display.Skin offers installed folders in Skins/.
        if (meta?.isSkinField == true) {
            val installedSkins = SkinRepository.listInstalledSkinNames(StorageHelper.getSkinsDir())
            val options = (installedSkins + listOfNotNull(row.value?.toString()))
                .distinct()
                .ifEmpty { listOf("default") }
            val currentIdx = options.indexOfFirst { it.equals(row.value?.toString(), ignoreCase = true) }
                .coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("${row.label} (${row.dotPath})")
                .setSingleChoiceItems(options.toTypedArray(), currentIdx) { dialog, which ->
                    MajSettingsStore.setAtPath(rootJson, row.path, options[which])
                    markDirtyAndRefresh()
                    dialog.dismiss()
                }
                .setNegativeButton("取消", null)
                .show()
            return
        }

        // Known enum string choices.
        val enumOptions = meta?.enumOptions
        if (enumOptions != null && (row.value is String || row.value == null)) {
            val merged = (enumOptions + listOfNotNull(row.value?.toString())).distinct()
            val currentIdx = merged.indexOf(row.value?.toString()).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("${row.label} (${row.dotPath})")
                .setSingleChoiceItems(merged.toTypedArray(), currentIdx) { dialog, which ->
                    MajSettingsStore.setAtPath(rootJson, row.path, merged[which])
                    markDirtyAndRefresh()
                    dialog.dismiss()
                }
                .setNeutralButton("手动输入") { _, _ ->
                    showTextInputDialog(row, isNumber = false, isJsonArray = false)
                }
                .setNegativeButton("取消", null)
                .show()
            return
        }

        when (row.value) {
            is Boolean -> {
                MajSettingsStore.setAtPath(rootJson, row.path, !row.value)
                markDirtyAndRefresh()
            }
            is Number -> showTextInputDialog(row, isNumber = true, isJsonArray = false)
            is JSONArray -> showTextInputDialog(row, isNumber = false, isJsonArray = true)
            else -> showTextInputDialog(row, isNumber = false, isJsonArray = false)
        }
    }

    private fun showTextInputDialog(row: ListRow.Entry, isNumber: Boolean, isJsonArray: Boolean) {
        val meta = MajSettingsSchema.fieldMeta(row.dotPath)
        val input = EditText(this).apply {
            val initial = when (val v = row.value) {
                is JSONArray -> v.toString(2)
                null -> ""
                else -> v.toString()
            }
            setText(initial)
            setSelection(text.length)
            if (isNumber) {
                inputType = InputType.TYPE_CLASS_NUMBER or
                    InputType.TYPE_NUMBER_FLAG_DECIMAL or
                    InputType.TYPE_NUMBER_FLAG_SIGNED
            } else if (isJsonArray) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                minLines = 4
            } else {
                inputType = InputType.TYPE_CLASS_TEXT
            }
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }

        val hintSuffix = buildString {
            if (meta?.minNumber != null || meta?.maxNumber != null) {
                append("\n建议范围：${meta.minNumber ?: "-∞"} ~ ${meta.maxNumber ?: "+∞"}")
            }
            if (!meta?.description.isNullOrBlank()) {
                append("\n${meta?.description}")
            }
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("${row.label} (${row.dotPath})$hintSuffix")
            .setView(container)
            .setNegativeButton("取消", null)
            .setPositiveButton("确定") { _, _ ->
                val text = input.text?.toString().orEmpty()
                try {
                    val newValue: Any = when {
                        isNumber -> {
                            val trimmed = text.trim()
                            val parsed = trimmed.toDoubleOrNull()
                                ?: throw IllegalArgumentException("请输入有效数字")
                            if (row.value is Int || row.value is Long) {
                                parsed.toLong()
                            } else {
                                parsed
                            }
                        }
                        isJsonArray -> JSONArray(text)
                        else -> text
                    }
                    MajSettingsStore.setAtPath(rootJson, row.path, newValue)
                    markDirtyAndRefresh()
                } catch (e: Exception) {
                    Toast.makeText(this, "输入无效：${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun markDirtyAndRefresh() {
        hasUnsavedChanges = true
        binding.btnSaveSettings.isEnabled = true
        rebuildRows()
    }

    private fun saveFile() {
        try {
            MajSettingsStore.writeJsonObjectSafely(targetFile, rootJson)
            hasUnsavedChanges = false
            binding.btnSaveSettings.isEnabled = false
            Snackbar.make(
                binding.editorRoot,
                "已保存 ${targetFile.name}（重启 MajdataPlay 生效）",
                Snackbar.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            Snackbar.make(binding.editorRoot, "保存失败：${e.message}", Snackbar.LENGTH_LONG).show()
        }
    }

    private fun confirmLeaveIfDirty() {
        if (!hasUnsavedChanges) {
            finish()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("有未保存的修改")
            .setMessage("退出将丢弃对 ${targetFile.name} 的修改。")
            .setNegativeButton("继续编辑", null)
            .setNeutralButton("不保存退出") { _, _ -> finish() }
            .setPositiveButton("保存并退出") { _, _ ->
                saveFile()
                if (!hasUnsavedChanges) finish()
            }
            .show()
    }

    private class SettingsEditorAdapter(
        private val onToggleBool: (ListRow.Entry, Boolean) -> Unit,
        private val onClickEntry: (ListRow.Entry) -> Unit
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private var items: List<ListRow> = emptyList()

        fun submitList(newItems: List<ListRow>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun getItemViewType(position: Int): Int {
            return if (items[position] is ListRow.Header) TYPE_HEADER else TYPE_ENTRY
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == TYPE_HEADER) {
                HeaderVH(ItemSettingHeaderBinding.inflate(inflater, parent, false))
            } else {
                EntryVH(ItemSettingEntryBinding.inflate(inflater, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = items[position]) {
                is ListRow.Header -> {
                    (holder as HeaderVH).binding.headerTitle.text = row.title
                }
                is ListRow.Entry -> {
                    val b = (holder as EntryVH).binding
                    b.entryLabel.text = row.label
                    b.entryKey.text = row.dotPath
                    if (!row.description.isNullOrBlank()) {
                        b.entryDesc.visibility = View.VISIBLE
                        b.entryDesc.text = row.description
                    } else {
                        b.entryDesc.visibility = View.GONE
                    }

                    if (row.value is Boolean) {
                        b.entryValue.visibility = View.GONE
                        b.entrySwitch.visibility = View.VISIBLE
                        b.entrySwitch.setOnCheckedChangeListener(null)
                        b.entrySwitch.isChecked = row.value
                        b.entrySwitch.setOnCheckedChangeListener { _, isChecked ->
                            onToggleBool(row, isChecked)
                        }
                        b.root.setOnClickListener {
                            b.entrySwitch.isChecked = !b.entrySwitch.isChecked
                        }
                    } else {
                        b.entrySwitch.visibility = View.GONE
                        b.entryValue.visibility = View.VISIBLE
                        b.entryValue.text = when (val v = row.value) {
                            null -> "null"
                            is JSONArray -> "[数组: ${v.length()} 项]"
                            is String -> v.ifEmpty { "(空)" }
                            else -> v.toString()
                        }
                        b.root.setOnClickListener { onClickEntry(row) }
                    }
                }
            }
        }

        override fun getItemCount(): Int = items.size

        class HeaderVH(val binding: ItemSettingHeaderBinding) : RecyclerView.ViewHolder(binding.root)
        class EntryVH(val binding: ItemSettingEntryBinding) : RecyclerView.ViewHolder(binding.root)

        companion object {
            private const val TYPE_HEADER = 0
            private const val TYPE_ENTRY = 1
        }
    }

    companion object {
        const val EXTRA_TARGET = "settings_target"
    }
}
