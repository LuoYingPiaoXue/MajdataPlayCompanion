package com.local.majchartimporter.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets

class MajSettingsStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun updatesDisplaySkinWhilePreservingUnknownKeysAndCreatingBackup() {
        val rootDir = tempFolder.newFolder("MajdataPlay")
        val userFile = File(rootDir, StorageHelper.USER_SETTINGS_FILE)
        val initial = """
            {
              "Display": {
                "Skin": "default",
                "TapScale": 1.0,
                "FutureCustomKey": "keep-me"
              },
              "Game": {
                "TapSpeed": 7.5
              },
              "UnknownSection": {
                "Flag": true
              }
            }
        """.trimIndent()
        userFile.writeText("\uFEFF$initial", StandardCharsets.UTF_8)

        assertEquals("default", MajSettingsStore.getDisplaySkin(userFile))
        MajSettingsStore.setDisplaySkin(userFile, "Light2-星鹿")

        assertEquals("Light2-星鹿", MajSettingsStore.getDisplaySkin(userFile))
        val backup = File(rootDir, "${StorageHelper.USER_SETTINGS_FILE}.bak")
        assertTrue(backup.isFile)
        assertTrue(backup.readText(StandardCharsets.UTF_8).contains("\"default\""))

        val reloaded = MajSettingsStore.readJsonObject(userFile)
        assertEquals("keep-me", reloaded.getJSONObject("Display").getString("FutureCustomKey"))
        assertEquals(7.5, reloaded.getJSONObject("Game").getDouble("TapSpeed"), 0.0001)
        assertTrue(reloaded.getJSONObject("UnknownSection").getBoolean("Flag"))
    }

    @Test
    fun readsAndWritesModernSystemSettingsOnlineConfig() {
        val rootDir = tempFolder.newFolder("MajdataPlay")
        val sysFile = File(rootDir, StorageHelper.SYSTEM_SETTINGS_FILE)
        sysFile.writeText(
            """
            {
              "Rendering": { "FPSLimit": 120 },
              "Network": {
                "Online": {
                  "Enable": false,
                  "ApiEndpoints": [
                    { "Name": "MajdataNET", "Url": "https://majdata.net/api3/api/", "Username": "", "Password": "", "AutoLogin": false }
                  ],
                  "Machine": { "Name": "Android" }
                },
                "Proxy": { "Enable": false, "Url": "" }
              }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8
        )

        val before = MajSettingsStore.loadOnlineConfig(rootDir)
        assertFalse(before.isLegacySingleFile)
        assertFalse(before.onlineEnabled)

        val savedFile = MajSettingsStore.saveOnlineConfig(
            majdataRootDir = rootDir,
            onlineEnabled = true,
            endpointName = "MajdataNET",
            endpointUrl = "https://maj.moyingmoe.top/api3/api/",
            username = "alice",
            password = "secret",
            autoLogin = true,
            proxyEnabled = true,
            proxyUrl = "http://127.0.0.1:7890"
        )
        assertEquals(sysFile.name, savedFile.name)

        val after = MajSettingsStore.loadOnlineConfig(rootDir)
        assertTrue(after.onlineEnabled)
        assertEquals("https://maj.moyingmoe.top/api3/api/", after.endpointUrl)
        assertEquals("alice", after.username)
        assertEquals("secret", after.password)
        assertTrue(after.autoLogin)
        assertTrue(after.proxyEnabled)
        assertEquals("http://127.0.0.1:7890", after.proxyUrl)

        val raw = MajSettingsStore.readJsonObject(sysFile)
        assertEquals(120, raw.getJSONObject("Rendering").getInt("FPSLimit"))
        assertEquals("Android", raw.getJSONObject("Network").getJSONObject("Online").getJSONObject("Machine").getString("Name"))
    }

    @Test
    fun supportsLegacySingleFileOnlineConfigWithoutSplitting() {
        val rootDir = tempFolder.newFolder("MajdataPlay")
        val userFile = File(rootDir, StorageHelper.USER_SETTINGS_FILE)
        userFile.writeText(
            """
            {
              "Display": { "Skin": "default" },
              "Online": {
                "Enable": false,
                "UseProxy": false,
                "Proxy": "",
                "ApiEndpoints": [
                  { "Name": "MajdataNET", "Url": "https://majdata.net/api3/api/", "Username": "", "Password": "", "AutoLogin": false }
                ]
              }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8
        )

        val before = MajSettingsStore.loadOnlineConfig(rootDir)
        assertTrue(before.isLegacySingleFile)

        val savedFile = MajSettingsStore.saveOnlineConfig(
            majdataRootDir = rootDir,
            onlineEnabled = true,
            endpointName = "MajdataNET",
            endpointUrl = "https://maj-2.moyingmoe.top/api3/api/",
            username = "",
            password = "",
            autoLogin = false,
            proxyEnabled = true,
            proxyUrl = "socks5://127.0.0.1:1080"
        )
        assertEquals(userFile.name, savedFile.name)
        assertFalse(File(rootDir, StorageHelper.SYSTEM_SETTINGS_FILE).exists())

        val raw = MajSettingsStore.readJsonObject(userFile)
        assertTrue(raw.getJSONObject("Online").getBoolean("Enable"))
        assertTrue(raw.getJSONObject("Online").getBoolean("UseProxy"))
        assertEquals("socks5://127.0.0.1:1080", raw.getJSONObject("Online").getString("Proxy"))
    }

    @Test
    fun setAndGetAtPathWorkOnNestedObjects() {
        val obj = JSONObject()
        MajSettingsStore.setAtPath(obj, listOf("A", "B", "C"), 42)
        assertEquals(42, MajSettingsStore.getAtPath(obj, listOf("A", "B", "C")))
    }
}
