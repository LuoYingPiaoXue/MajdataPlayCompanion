package com.local.majchartimporter.ui

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.local.majchartimporter.core.MajSettingsStore
import com.local.majchartimporter.core.StorageHelper
import com.local.majchartimporter.databinding.ActivityOnlineSettingsBinding

class OnlineSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnlineSettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOnlineSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.onlineRoot) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        binding.toolbar.setNavigationOnClickListener { finish() }

        loadCurrent()

        binding.btnPickMirror.setOnClickListener {
            val presets = MajSettingsStore.ONLINE_MIRROR_PRESETS
            val labels = presets.map { "${it.label}\n${it.url}" }.toTypedArray()
            MaterialAlertDialogBuilder(this)
                .setTitle("选择 API 地址")
                .setItems(labels) { _, which ->
                    binding.editEndpointUrl.setText(presets[which].url)
                }
                .show()
        }

        binding.btnSaveOnline.setOnClickListener { saveChanges() }
    }

    private fun loadCurrent() {
        if (!StorageHelper.hasStoragePermission(this)) {
            binding.onlineFileBanner.text = "未授予存储权限，请先返回授予“所有文件访问权限”。"
            binding.btnSaveOnline.isEnabled = false
            return
        }

        try {
            val snapshot = MajSettingsStore.loadOnlineConfig(StorageHelper.getMajdataRootDir())
            val modeText = if (snapshot.isLegacySingleFile) "旧版单文件 settings.json" else "system-settings.json"
            binding.onlineFileBanner.text = "当前编辑：$modeText\n保存前请先关闭 MajdataPlay 后台，修改会自动备份为 .bak。"

            binding.switchOnlineEnable.isChecked = snapshot.onlineEnabled
            binding.editEndpointName.setText(snapshot.endpointName)
            binding.editEndpointUrl.setText(snapshot.endpointUrl)
            binding.editUsername.setText(snapshot.username)
            binding.editPassword.setText(snapshot.password)
            binding.switchAutoLogin.isChecked = snapshot.autoLogin
            binding.switchProxyEnable.isChecked = snapshot.proxyEnabled
            binding.editProxyUrl.setText(snapshot.proxyUrl)
        } catch (e: Exception) {
            binding.onlineFileBanner.text = "读取配置失败：${e.message}"
        }
    }

    private fun saveChanges() {
        val url = binding.editEndpointUrl.text?.toString()?.trim().orEmpty()
        if (binding.switchOnlineEnable.isChecked && url.isBlank()) {
            Toast.makeText(this, "启用在线功能时 API 地址不能为空", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val savedFile = MajSettingsStore.saveOnlineConfig(
                majdataRootDir = StorageHelper.getMajdataRootDir(),
                onlineEnabled = binding.switchOnlineEnable.isChecked,
                endpointName = binding.editEndpointName.text?.toString().orEmpty(),
                endpointUrl = url,
                username = binding.editUsername.text?.toString().orEmpty(),
                password = binding.editPassword.text?.toString().orEmpty(),
                autoLogin = binding.switchAutoLogin.isChecked,
                proxyEnabled = binding.switchProxyEnable.isChecked,
                proxyUrl = binding.editProxyUrl.text?.toString().orEmpty()
            )
            Snackbar.make(binding.onlineRoot, "已保存至 ${savedFile.name}（重启 MajdataPlay 生效）", Snackbar.LENGTH_LONG).show()
        } catch (e: Exception) {
            Snackbar.make(binding.onlineRoot, "保存失败：${e.message}", Snackbar.LENGTH_LONG).show()
        }
    }
}
