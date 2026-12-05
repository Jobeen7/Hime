// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F13 同步配置纯函数：后端识别、类型推断、过滤规则默认值。 */
class ClipSyncConfigTest {

    @Test
    fun backendFromProfileType() {
        assertEquals(ClipSyncBackend.ONE_CLIP, ClipSyncBackend.fromProfileType("oneclip"))
        assertEquals(ClipSyncBackend.ONE_CLIP, ClipSyncBackend.fromProfileType("OneClip"))
        assertEquals(ClipSyncBackend.CLIP_CASCADE, ClipSyncBackend.fromProfileType("clipcascade"))
        assertEquals(ClipSyncBackend.SYNC_CLIPBOARD, ClipSyncBackend.fromProfileType(null))
        assertEquals(ClipSyncBackend.SYNC_CLIPBOARD, ClipSyncBackend.fromProfileType("unknown"))
    }

    @Test
    fun kindOf_linkDetection() {
        assertEquals(ClipKind.LINK, ClipSyncPrefs.kindOf("https://example.com/a"))
        assertEquals(ClipKind.TEXT, ClipSyncPrefs.kindOf("https://example.com/a b"))
        assertEquals(ClipKind.TEXT, ClipSyncPrefs.kindOf("hello world"))
        assertEquals(ClipKind.TEXT, ClipSyncPrefs.kindOf("https://example.com/a\nsecond line"))
        assertEquals(ClipKind.IMAGE, ClipSyncPrefs.kindOf("anything", ClipKind.IMAGE))
    }

    @Test
    fun filterRules_defaults() {
        val rules = ClipSyncFilterRules()
        assertTrue(rules.hasActiveRule)
        assertEquals(8L * 1024 * 1024, rules.maxFileSizeBytes)
        assertEquals(100_000, rules.maxTextChars)
        assertEquals(null, rules.minTextChars)
        assertTrue(rules.excludedGroupIds.isEmpty())
        assertTrue(rules.blockedExtensions.contains("apk"))
    }

    @Test
    fun filterRules_emptyRules_inactive() {
        val rules = ClipSyncFilterRules(
            blockedExtensions = emptySet(),
            maxFileSizeBytes = null,
            maxTextChars = null,
        )
        assertFalse(rules.hasActiveRule)
        assertTrue(rules.copy(excludedGroupIds = setOf(1L)).hasActiveRule)
    }

    @Test
    fun serverConfig_isConfigured() {
        assertFalse(ClipSyncServerConfig().isConfigured)
        assertFalse(ClipSyncServerConfig(serverAddress = "   ").isConfigured)
        assertTrue(ClipSyncServerConfig(serverAddress = "example.com").isConfigured)
    }

    @Test
    fun serverConfig_allowPlaintext_defaultsOff() {
        assertFalse(ClipSyncServerConfig().allowPlaintext)
        assertFalse(ClipSyncServerConfig(serverAddress = "http://example.com").allowPlaintext)
        val optedIn = ClipSyncServerConfig(
            serverAddress = "http://example.com",
            allowPlaintext = true,
        )
        assertTrue(optedIn.allowPlaintext)
        assertTrue(optedIn.isConfigured)
    }
}
