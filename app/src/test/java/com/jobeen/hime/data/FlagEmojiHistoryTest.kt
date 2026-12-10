// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 旗帜表情使用记录（纯 JVM 单测，内存偏好替身）：
 *
 * 能测（本文件）：记一次旗帜即为最近使用地区、非旗帜不记、
 * 后记的覆盖先记的、读到非法存值时按无记录处理。
 *
 * 测不了（需真机验收）：SharedPreferences 真实落盘与跨进程可见、
 * EmojiKeyboard 点旗帜后调用 remember——以上均需 Context /
 * 实例化 View，本模块只有 JUnit、无 Robolectric/Mockito，做不到。
 */
class FlagEmojiHistoryTest {

    private class MemoryPrefs : FlagPrefs {
        val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
    }

    @Test
    fun freshHistoryHasNoRecentRegion() {
        assertEquals("", FlagEmojiHistory(MemoryPrefs()).recentRegion)
    }

    @Test
    fun rememberFlagRecordsItsRegion() {
        val history = FlagEmojiHistory(MemoryPrefs())
        assertTrue(history.remember("🇨🇳"))
        assertEquals("CN", history.recentRegion)
    }

    @Test
    fun rememberNonFlagReturnsFalseAndKeepsRegion() {
        val history = FlagEmojiHistory(MemoryPrefs())
        assertTrue(history.remember("🇨🇳"))
        assertFalse(history.remember("😀"))
        assertFalse(history.remember("🏁"))
        assertFalse(history.remember(""))
        assertEquals("CN", history.recentRegion)
    }

    @Test
    fun laterRememberOverwritesEarlier() {
        val history = FlagEmojiHistory(MemoryPrefs())
        assertTrue(history.remember("🇨🇳"))
        assertTrue(history.remember("🇺🇸"))
        assertEquals("US", history.recentRegion)
    }

    @Test
    fun rememberSameFlagTwiceKeepsRegion() {
        val history = FlagEmojiHistory(MemoryPrefs())
        assertTrue(history.remember("🇨🇳"))
        assertTrue(history.remember("🇨🇳"))
        assertEquals("CN", history.recentRegion)
    }

    @Test
    fun storedInvalidValueReadsAsEmpty() {
        val prefs = MemoryPrefs()
        prefs.map[FlagEmojiHistory.KEY_RECENT_REGION] = "XX"
        assertEquals("", FlagEmojiHistory(prefs).recentRegion)
        prefs.map[FlagEmojiHistory.KEY_RECENT_REGION] = "hello"
        assertEquals("", FlagEmojiHistory(prefs).recentRegion)
    }
}
