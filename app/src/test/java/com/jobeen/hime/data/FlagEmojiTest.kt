// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 旗帜表情排序纯函数（纯 JVM 单测）：
 *
 * 能测（本文件）：语言 tag → 地区码、地区码 → 旗帜、旗帜 → 地区码、
 * 旗帜列表按“语言优先＋最近使用”排序。
 *
 * 测不了（需真机验收）：EmojiKeyboard 的接线（语言 tag 取自
 * AppLanguage、最近使用取自 FlagEmojiHistory、点旗帜后记使用记录、
 * 板重建时重排）——以上均需实例化 View / Context，本模块只有
 * JUnit、无 Robolectric/Mockito，做不到。
 */
class FlagEmojiTest {

    @Test
    fun regionForLanguageTag_bareLanguageUsesLikelyRegion() {
        assertEquals("CN", FlagEmoji.regionForLanguageTag("zh"))
        assertEquals("US", FlagEmoji.regionForLanguageTag("en"))
        assertEquals("JP", FlagEmoji.regionForLanguageTag("ja"))
        assertEquals("KR", FlagEmoji.regionForLanguageTag("ko"))
        assertEquals("FR", FlagEmoji.regionForLanguageTag("fr"))
        assertEquals("BR", FlagEmoji.regionForLanguageTag("pt"))
        assertEquals("HK", FlagEmoji.regionForLanguageTag("yue"))
    }

    @Test
    fun regionForLanguageTag_tagWithRegionUsesItsRegion() {
        assertEquals("CN", FlagEmoji.regionForLanguageTag("zh-CN"))
        assertEquals("TW", FlagEmoji.regionForLanguageTag("zh-TW"))
        assertEquals("HK", FlagEmoji.regionForLanguageTag("zh-HK"))
        assertEquals("GB", FlagEmoji.regionForLanguageTag("en-GB"))
        assertEquals("TW", FlagEmoji.regionForLanguageTag("zh-Hant-TW"))
    }

    @Test
    fun regionForLanguageTag_blankOrUnknownReturnsEmpty() {
        assertEquals("", FlagEmoji.regionForLanguageTag(""))
        assertEquals("", FlagEmoji.regionForLanguageTag("   "))
        assertEquals("", FlagEmoji.regionForLanguageTag("und"))
        assertEquals("", FlagEmoji.regionForLanguageTag("xx"))
    }

    @Test
    fun countryFlag_buildsFlagFromRegion() {
        assertEquals("🇨🇳", FlagEmoji.countryFlag("CN"))
        assertEquals("🇺🇸", FlagEmoji.countryFlag("US"))
        assertEquals("🇯🇵", FlagEmoji.countryFlag("JP"))
    }

    @Test
    fun countryFlag_invalidRegionReturnsNull() {
        assertNull(FlagEmoji.countryFlag("XX"))
        assertNull(FlagEmoji.countryFlag(""))
        assertNull(FlagEmoji.countryFlag("cn"))
        assertNull(FlagEmoji.countryFlag("C"))
        assertNull(FlagEmoji.countryFlag("CNA"))
        assertNull(FlagEmoji.countryFlag("EU"))
    }

    @Test
    fun regionFromFlag_extractsRegionFromCountryFlag() {
        assertEquals("CN", FlagEmoji.regionFromFlag("🇨🇳"))
        assertEquals("US", FlagEmoji.regionFromFlag("🇺🇸"))
        assertEquals("JP", FlagEmoji.regionFromFlag("🇯🇵"))
    }

    @Test
    fun regionFromFlag_nonCountryFlagReturnsNull() {
        assertNull(FlagEmoji.regionFromFlag("🏁"))
        assertNull(FlagEmoji.regionFromFlag("🚩"))
        assertNull(FlagEmoji.regionFromFlag("🏳️"))
        assertNull(FlagEmoji.regionFromFlag("😀"))
        assertNull(FlagEmoji.regionFromFlag(""))
        assertNull(FlagEmoji.regionFromFlag("🇨🇳🇺🇸"))
        assertNull(FlagEmoji.regionFromFlag("🇪🇺"))
        assertNull(FlagEmoji.regionFromFlag("🇽🇰"))
        assertNull(FlagEmoji.regionFromFlag("🏴󠁧󠁢󠁥󠁮󠁧󠁿"))
    }

    @Test
    fun sortFlags_languageFlagFirst() {
        val flags = listOf("🇺🇸", "🇨🇳", "🇯🇵")
        assertEquals(
            listOf("🇨🇳", "🇺🇸", "🇯🇵"),
            FlagEmoji.sortFlags(flags, "zh", ""),
        )
    }

    @Test
    fun sortFlags_recentFlagSecondAfterLanguageFlag() {
        val flags = listOf("🇺🇸", "🇨🇳", "🇯🇵")
        assertEquals(
            listOf("🇨🇳", "🇯🇵", "🇺🇸"),
            FlagEmoji.sortFlags(flags, "zh", "JP"),
        )
    }

    @Test
    fun sortFlags_recentEqualsLanguageFlagAppearsOnce() {
        val flags = listOf("🇺🇸", "🇨🇳", "🇯🇵")
        assertEquals(
            listOf("🇨🇳", "🇺🇸", "🇯🇵"),
            FlagEmoji.sortFlags(flags, "zh", "CN"),
        )
    }

    @Test
    fun sortFlags_englishUserWithRecentFlag() {
        val flags = listOf("🇨🇳", "🇺🇸", "🇯🇵")
        assertEquals(
            listOf("🇺🇸", "🇯🇵", "🇨🇳"),
            FlagEmoji.sortFlags(flags, "en", "JP"),
        )
    }

    @Test
    fun sortFlags_missingPreferredFlagsKeepOriginalOrder() {
        assertEquals(
            listOf("🇺🇸", "🇯🇵"),
            FlagEmoji.sortFlags(listOf("🇺🇸", "🇯🇵"), "zh", ""),
        )
        assertEquals(
            listOf("🇨🇳", "🇺🇸"),
            FlagEmoji.sortFlags(listOf("🇨🇳", "🇺🇸"), "zh", "JP"),
        )
    }

    @Test
    fun sortFlags_nonCountryItemsKeepRelativeOrder() {
        assertEquals(
            listOf("🇨🇳", "🏁", "🇺🇸", "🚩"),
            FlagEmoji.sortFlags(listOf("🏁", "🇺🇸", "🚩", "🇨🇳"), "zh", ""),
        )
    }

    @Test
    fun sortFlags_emptyAndUnknownLanguage() {
        assertEquals(emptyList<String>(), FlagEmoji.sortFlags(emptyList(), "zh", ""))
        assertEquals(
            listOf("🇺🇸", "🇨🇳"),
            FlagEmoji.sortFlags(listOf("🇺🇸", "🇨🇳"), "", ""),
        )
    }
}
