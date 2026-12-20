package com.local.majchartimporter.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserAgentHelperTest {

    private val sampleWebViewUa =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/134.0.6998.135 Mobile Safari/537.36"

    @Test
    fun stripsWebViewTokensForChromeMobileUa() {
        val mobile = UserAgentHelper.toChromeMobileUa(sampleWebViewUa)
        assertFalse(mobile.contains("; wv"))
        assertFalse(mobile.contains("Version/4.0"))
        assertTrue(mobile.contains("Chrome/134.0.6998.135"))
        assertTrue(mobile.contains("Mobile Safari/537.36"))
    }

    @Test
    fun buildsChromeDesktopUaMatchingMajorVersion() {
        val desktop = UserAgentHelper.toChromeDesktopUa(sampleWebViewUa)
        assertEquals(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36",
            desktop
        )
    }

    @Test
    fun resolvesCustomAndFallbackCorrectly() {
        assertEquals(
            "CustomBrowser/1.0",
            UserAgentHelper.resolveUserAgent(UserAgentMode.CUSTOM, sampleWebViewUa, "  CustomBrowser/1.0  ")
        )
        assertEquals(
            UserAgentHelper.toChromeMobileUa(sampleWebViewUa),
            UserAgentHelper.resolveUserAgent(UserAgentMode.CUSTOM, sampleWebViewUa, "   ")
        )
        assertEquals(
            sampleWebViewUa,
            UserAgentHelper.resolveUserAgent(UserAgentMode.SYSTEM_DEFAULT, sampleWebViewUa)
        )
    }

    @Test
    fun fallsBackWhenWebViewUaMissingChromeToken() {
        val weird = "Mozilla/5.0 (Linux; Android 14; wv)"
        val mobile = UserAgentHelper.toChromeMobileUa(weird)
        assertTrue(mobile.contains("Chrome/"))
        assertFalse(mobile.contains("; wv"))
    }
}
