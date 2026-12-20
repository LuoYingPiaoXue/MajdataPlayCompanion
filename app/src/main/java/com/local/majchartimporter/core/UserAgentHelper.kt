package com.local.majchartimporter.core

enum class UserAgentMode(val label: String) {
    CHROME_MOBILE("Chrome 手机版（默认）"),
    CHROME_DESKTOP("Chrome 桌面版"),
    SYSTEM_DEFAULT("系统默认 WebView"),
    CUSTOM("自定义 UA")
}

/**
 * Builds clean Chrome User-Agent strings from the device's actual WebView UA
 * so the Chromium version stays aligned with the installed WebView engine.
 */
object UserAgentHelper {
    private const val FALLBACK_CHROME_VERSION = "131.0.0.0"
    private val WV_TOKEN_REGEX = Regex(";\\s*wv(?=\\))", RegexOption.IGNORE_CASE)
    private val VERSION_TOKEN_REGEX = Regex("\\bVersion/\\d+(?:\\.\\d+)*\\s+", RegexOption.IGNORE_CASE)
    private val CHROME_VERSION_REGEX = Regex("Chrome/(\\d+(?:\\.\\d+)*)")
    private val CHROME_MAJOR_REGEX = Regex("Chrome/(\\d+)")
    private val MULTI_SPACE_REGEX = Regex("\\s{2,}")

    fun resolveUserAgent(
        mode: UserAgentMode,
        defaultWebViewUa: String,
        customUa: String = ""
    ): String {
        return when (mode) {
            UserAgentMode.CHROME_MOBILE -> toChromeMobileUa(defaultWebViewUa)
            UserAgentMode.CHROME_DESKTOP -> toChromeDesktopUa(defaultWebViewUa)
            UserAgentMode.SYSTEM_DEFAULT -> defaultWebViewUa
            UserAgentMode.CUSTOM -> customUa.trim().ifBlank { toChromeMobileUa(defaultWebViewUa) }
        }
    }

    /**
     * Strips WebView markers (`; wv` and `Version/x.x`) from the system WebView UA.
     */
    fun toChromeMobileUa(defaultWebViewUa: String): String {
        val cleaned = defaultWebViewUa
            .replace(WV_TOKEN_REGEX, "")
            .replace(VERSION_TOKEN_REGEX, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        return if (cleaned.contains("Chrome/")) {
            cleaned
        } else {
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$FALLBACK_CHROME_VERSION Mobile Safari/537.36"
        }
    }

    /**
     * Builds a Windows Chrome desktop UA matching the installed WebView Chromium major version.
     */
    fun toChromeDesktopUa(defaultWebViewUa: String): String {
        val major = CHROME_MAJOR_REGEX.find(defaultWebViewUa)?.groupValues?.get(1)
        val version = if (major != null) {
            "$major.0.0.0"
        } else {
            CHROME_VERSION_REGEX.find(defaultWebViewUa)?.groupValues?.get(1) ?: FALLBACK_CHROME_VERSION
        }
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$version Safari/537.36"
    }
}
