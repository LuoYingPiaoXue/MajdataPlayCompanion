package com.local.majchartimporter.core

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.io.File

/**
 * Resolves the MajdataPlay APK chart root directory and checks/requests storage permissions.
 */
object StorageHelper {
    const val MAJDATA_ROOT_RELATIVE = "Documents/MajdataPlay"
    const val MAI_CHARTS_RELATIVE = "Documents/MajdataPlay/MaiCharts"
    const val SKINS_RELATIVE = "Documents/MajdataPlay/Skins"
    const val USER_SETTINGS_FILE = "settings.json"
    const val SYSTEM_SETTINGS_FILE = "system-settings.json"

    fun getMajdataRootDir(): File {
        return File(Environment.getExternalStorageDirectory(), MAJDATA_ROOT_RELATIVE)
    }

    fun getMaiChartsDir(): File {
        return File(Environment.getExternalStorageDirectory(), MAI_CHARTS_RELATIVE)
    }

    fun getSkinsDir(): File {
        return File(Environment.getExternalStorageDirectory(), SKINS_RELATIVE)
    }

    fun getUserSettingsFile(): File {
        return File(getMajdataRootDir(), USER_SETTINGS_FILE)
    }

    fun getSystemSettingsFile(): File {
        return File(getMajdataRootDir(), SYSTEM_SETTINGS_FILE)
    }

    fun ensureSkinsDir(): File {
        val dir = getSkinsDir()
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val parent = getMajdataRootDir()
        if (parent.exists()) {
            val noMedia = File(parent, ".nomedia")
            if (!noMedia.exists()) {
                runCatching { noMedia.createNewFile() }
            }
        }
        return dir
    }

    fun getDisplayPath(): String {
        return getMaiChartsDir().absolutePath
    }

    fun hasStoragePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            val read = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            val write = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            read && write
        }
    }

    fun createAllFilesAccessIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
            } catch (_: Exception) {
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            }
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
        }
    }

    fun ensureMaiChartsDir(): File {
        val dir = getMaiChartsDir()
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val parent = getMajdataRootDir()
        if (parent.exists()) {
            val noMedia = File(parent, ".nomedia")
            if (!noMedia.exists()) {
                runCatching { noMedia.createNewFile() }
            }
        }
        return dir
    }

    fun getLegacyPermissions(): Array<String> {
        return arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        )
    }
}
