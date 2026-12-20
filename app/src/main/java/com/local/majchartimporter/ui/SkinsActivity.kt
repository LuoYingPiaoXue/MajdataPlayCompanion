package com.local.majchartimporter.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.local.majchartimporter.R
import com.local.majchartimporter.core.AppPreferences
import com.local.majchartimporter.core.MajSettingsStore
import com.local.majchartimporter.core.RemoteSkinEntry
import com.local.majchartimporter.core.SkinRepository
import com.local.majchartimporter.core.StorageHelper
import com.local.majchartimporter.databinding.ActivitySkinsBinding
import com.local.majchartimporter.databinding.ItemSkinBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SkinsActivity : AppCompatActivity() {

    private data class SkinRowItem(
        val skinName: String,
        val remote: RemoteSkinEntry?,
        val installedLocally: Boolean,
        val isActive: Boolean,
        val updateAvailable: Boolean
    )

    private lateinit var binding: ActivitySkinsBinding
    private lateinit var prefs: AppPreferences
    private lateinit var adapter: SkinsAdapter

    private var remoteEntries: List<RemoteSkinEntry> = emptyList()
    private var lastSourceLabel: String = "未拉取"
    private var isBusy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySkinsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.skinsRoot) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        prefs = AppPreferences(this)
        binding.toolbar.setNavigationOnClickListener { finish() }

        adapter = SkinsAdapter(
            onInstall = { item -> installSkin(item) },
            onApply = { item -> confirmApplySkin(item.skinName) },
            onDelete = { item -> confirmDeleteSkin(item.skinName) }
        )
        binding.skinsRecycler.layoutManager = LinearLayoutManager(this)
        binding.skinsRecycler.adapter = adapter

        binding.btnToggleSource.setOnClickListener {
            prefs.skinSourcePreferCnb = !prefs.skinSourcePreferCnb
            updateSourceLabel()
            refreshSkins()
        }
        binding.btnRefreshSkins.setOnClickListener { refreshSkins() }

        updateSourceLabel()
        rebuildList()
        refreshSkins()
    }

    private fun updateSourceLabel() {
        val prefer = if (prefs.skinSourcePreferCnb) "CNB 镜像优先" else "GitHub 优先"
        binding.sourceStatusText.text = "首选源：$prefer（当前：$lastSourceLabel）"
    }

    private fun refreshSkins() {
        if (isBusy) return
        isBusy = true
        showProgress("正在获取皮肤仓库索引…")
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    SkinRepository.fetchSkinsIndex(prefs.skinSourcePreferCnb)
                }
                remoteEntries = result.entries
                lastSourceLabel = result.usedSource.displayName
                updateSourceLabel()
                rebuildList()
            } catch (e: Exception) {
                Snackbar.make(binding.skinsRoot, "获取皮肤列表失败：${e.message}", Snackbar.LENGTH_LONG).show()
                rebuildList()
            } finally {
                isBusy = false
                hideProgress()
            }
        }
    }

    private fun rebuildList() {
        val hasPerm = StorageHelper.hasStoragePermission(this)
        val installedNames = if (hasPerm) {
            SkinRepository.listInstalledSkinNames(StorageHelper.getSkinsDir())
        } else {
            emptyList()
        }
        val activeSkin = if (hasPerm) {
            MajSettingsStore.getDisplaySkin(StorageHelper.getUserSettingsFile())
        } else {
            null
        }
        val recordedSizes = prefs.getInstalledSkinSizes()

        val rows = mutableListOf<SkinRowItem>()
        val seenNames = mutableSetOf<String>()

        for (remote in remoteEntries) {
            val installed = installedNames.any { it.equals(remote.skinName, ignoreCase = true) }
            val matchedLocalName = installedNames.firstOrNull { it.equals(remote.skinName, ignoreCase = true) }
                ?: remote.skinName
            val recorded = recordedSizes[remote.skinName]
            val updateAvailable = installed && recorded != null && recorded > 0 && remote.sizeBytes > 0 && recorded != remote.sizeBytes
            val isActive = activeSkin != null && activeSkin.equals(matchedLocalName, ignoreCase = true)
            seenNames.add(matchedLocalName.lowercase())
            rows.add(
                SkinRowItem(
                    skinName = matchedLocalName,
                    remote = remote,
                    installedLocally = installed,
                    isActive = isActive,
                    updateAvailable = updateAvailable
                )
            )
        }

        // Also show locally installed skins not listed in the remote repo.
        for (local in installedNames) {
            if (local.lowercase() in seenNames) continue
            rows.add(
                SkinRowItem(
                    skinName = local,
                    remote = null,
                    installedLocally = true,
                    isActive = activeSkin != null && activeSkin.equals(local, ignoreCase = true),
                    updateAvailable = false
                )
            )
        }

        adapter.submitList(rows)
        binding.skinsEmptyText.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        binding.skinsRecycler.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun installSkin(item: SkinRowItem) {
        val remote = item.remote ?: return
        if (!StorageHelper.hasStoragePermission(this)) {
            MaterialAlertDialogBuilder(this)
                .setTitle("需要存储权限")
                .setMessage("安装皮肤需要写入 Documents/MajdataPlay/Skins，请先授予存储访问权限。")
                .setNegativeButton("取消", null)
                .setPositiveButton("去授权") { _, _ ->
                    startActivity(StorageHelper.createAllFilesAccessIntent(this))
                }
                .show()
            return
        }
        if (isBusy) return
        isBusy = true
        showProgress("正在准备下载 ${remote.skinName} …")

        lifecycleScope.launch {
            try {
                val (dir, source) = withContext(Dispatchers.IO) {
                    val skinsDir = StorageHelper.ensureSkinsDir()
                    SkinRepository.downloadAndInstall(
                        entry = remote,
                        preferCnb = prefs.skinSourcePreferCnb,
                        cacheDir = cacheDir,
                        skinsRoot = skinsDir
                    ) { status ->
                        runOnUiThread { showProgress(status) }
                    }
                }
                prefs.recordInstalledSkinSize(remote.skinName, remote.sizeBytes)
                lastSourceLabel = source.displayName
                updateSourceLabel()
                rebuildList()
                Snackbar.make(
                    binding.skinsRoot,
                    "已安装皮肤：${dir.name}（来源：${source.displayName}）",
                    Snackbar.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                Snackbar.make(binding.skinsRoot, "安装失败：${e.message}", Snackbar.LENGTH_LONG).show()
            } finally {
                isBusy = false
                hideProgress()
            }
        }
    }

    private fun confirmApplySkin(skinName: String) {
        if (!StorageHelper.hasStoragePermission(this)) {
            Toast.makeText(this, "请先授予存储权限", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("设为当前皮肤")
            .setMessage("将把 settings.json 中的 Display.Skin 修改为「$skinName」（修改前自动备份为 settings.json.bak）。\n\n请确认已关闭 MajdataPlay 后台。")
            .setNegativeButton("取消", null)
            .setPositiveButton("确认应用") { _, _ ->
                try {
                    MajSettingsStore.setDisplaySkin(StorageHelper.getUserSettingsFile(), skinName)
                    rebuildList()
                    Snackbar.make(binding.skinsRoot, "已切换为皮肤：$skinName", Snackbar.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Snackbar.make(binding.skinsRoot, "写入失败：${e.message}", Snackbar.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun confirmDeleteSkin(skinName: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle("删除皮肤")
            .setMessage("确定删除本地皮肤文件夹 Skins/$skinName 吗？")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ ->
                try {
                    SkinRepository.deleteInstalledSkin(StorageHelper.getSkinsDir(), skinName)
                    prefs.removeInstalledSkinSize(skinName)
                    rebuildList()
                    Toast.makeText(this, "已删除：$skinName", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Snackbar.make(binding.skinsRoot, "删除失败：${e.message}", Snackbar.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun showProgress(message: String) {
        binding.skinsProgressLayout.visibility = View.VISIBLE
        binding.skinsProgressText.text = message
    }

    private fun hideProgress() {
        binding.skinsProgressLayout.visibility = View.GONE
    }

    private class SkinsAdapter(
        private val onInstall: (SkinRowItem) -> Unit,
        private val onApply: (SkinRowItem) -> Unit,
        private val onDelete: (SkinRowItem) -> Unit
    ) : RecyclerView.Adapter<SkinsAdapter.VH>() {

        private var items: List<SkinRowItem> = emptyList()

        fun submitList(newItems: List<SkinRowItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            return VH(ItemSkinBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            val ctx = holder.binding.root.context
            holder.binding.skinNameText.text = item.skinName

            val (badge, colorRes) = when {
                item.isActive -> "当前使用" to R.color.status_ok
                item.updateAvailable -> "可更新" to R.color.status_warn
                item.installedLocally -> "已安装" to R.color.brand_primary
                else -> "未安装" to R.color.text_secondary
            }
            holder.binding.skinBadgeText.text = badge
            holder.binding.skinBadgeText.setTextColor(ContextCompat.getColor(ctx, colorRes))

            holder.binding.skinMetaText.text = if (item.remote != null) {
                val mb = String.format("%.2f MB", item.remote.sizeBytes / (1024.0 * 1024.0))
                "在线包：${item.remote.fileName} · $mb"
            } else {
                "本地目录：Skins/${item.skinName}"
            }

            holder.binding.btnDeleteSkin.visibility = if (item.installedLocally) View.VISIBLE else View.GONE
            holder.binding.btnDeleteSkin.setOnClickListener { onDelete(item) }

            holder.binding.btnApplySkin.visibility = if (item.installedLocally && !item.isActive) View.VISIBLE else View.GONE
            holder.binding.btnApplySkin.setOnClickListener { onApply(item) }

            if (item.remote == null) {
                holder.binding.btnInstallSkin.visibility = View.GONE
            } else {
                holder.binding.btnInstallSkin.visibility = View.VISIBLE
                holder.binding.btnInstallSkin.text = when {
                    item.updateAvailable -> "更新"
                    item.installedLocally -> "重新安装"
                    else -> "安装"
                }
                holder.binding.btnInstallSkin.setOnClickListener { onInstall(item) }
            }
        }

        override fun getItemCount(): Int = items.size

        class VH(val binding: ItemSkinBinding) : RecyclerView.ViewHolder(binding.root)
    }
}
