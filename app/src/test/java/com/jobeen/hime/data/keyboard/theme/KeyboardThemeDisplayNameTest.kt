// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.keyboard.theme

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 内置主题显示名（P2-7）：描述性名按语言取，英文环境取英文名、
 * 其余取中文名；自定义主题（不在表内）原样取 name；已删落日不在表内。
 * 只用手写配色值建主题，不触 KeyboardThemePresets（其初始化调
 * android.graphics.Color，主机单测会抛；表放 KeyboardTheme 伴生
 * 对象正是为此）。
 */
class KeyboardThemeDisplayNameTest {

    private fun sampleTheme(id: String, name: String) = KeyboardTheme(
        id = id,
        name = name,
        colors = KeyboardColors.ColorScheme(
            keyBackground = 0xFF1A3F4E.toInt(),
            keyPressed = 0xFF24546A.toInt(),
            keyBorderStroke = 0xFF2F6280.toInt(),
            specialKeyBackground = 0xFF16333F.toInt(),
            specialKeyPressed = 0xFF205067.toInt(),
            specialKeyBorderStroke = 0xFF2F6280.toInt(),
            accentKeyBackground = 0xFF2EC2E6.toInt(),
            accentKeyPressed = 0xFF6BD6EF.toInt(),
            accentKeyBorderStroke = 0xFF2EC2E6.toInt(),
            keyText = 0xFFE8F6FA.toInt(),
            specialKeyText = 0xFF8FC3D4.toInt(),
            accentKeyText = 0xFF062331.toInt(),
            altText = 0xFF6FA8BC.toInt(),
            background = 0xFF0F2A33.toInt(),
            panel = KeyboardColors.ColorScheme.PanelColors(
                background = 0xFF0F2A33.toInt(),
                toolbarText = 0xFFE8F6FA.toInt(),
                toolbarActived = 0xFF2EC2E6.toInt(),
                toolbarIcon = 0xFF8FC3D4.toInt(),
                candidateBackground = 0xFF1A3F4E.toInt(),
                candidateText = 0xFFE8F6FA.toInt(),
                candidateIndex = 0xFF6FA8BC.toInt(),
                candidateDivider = 0xFF6FA8BC.toInt(),
                toolbarPressed = 0xFF24546A.toInt(),
            ),
            pinner = KeyboardColors.ColorScheme.PinnerColors(
                background = 0xFF1A3F4E.toInt(),
                textColor = 0xFFE8F6FA.toInt(),
                secondaryTextColor = 0xFF6FA8BC.toInt(),
            ),
        ),
    )

    @Test
    fun englishLocale_getsEnglishNames() {
        val en = Locale.ENGLISH
        assertEquals("Midnight", KeyboardTheme.displayNameFor("amoled", en))
        assertEquals("Plain White", KeyboardTheme.displayNameFor("light", en))
        assertEquals("Monet (Keyboard)", KeyboardTheme.displayNameFor("monet", en))
        assertEquals("Scenery", KeyboardTheme.displayNameFor("native_scenic", en))
        assertEquals("Black Gold · Flowing Lines", KeyboardTheme.displayNameFor("scenery_black_gold", en))
        assertEquals("Ink Wash · Lotus Mist", KeyboardTheme.displayNameFor("scenery_ink_lotus", en))
        assertEquals("Moon Sea · Star Ripples", KeyboardTheme.displayNameFor("scenery_moon_sea", en))
        assertEquals("Cherry Creek · Spring Shadows", KeyboardTheme.displayNameFor("scenery_cherry_creek", en))
        assertEquals("Jade Pond · Koi", KeyboardTheme.displayNameFor("scenery_koi_pond", en))
        assertEquals("Spring Field · White Steed", KeyboardTheme.displayNameFor("scenery_spring_steed", en))
        assertEquals("Crimson Flame · Great Wall", KeyboardTheme.displayNameFor("scenery_crimson_wall", en))
        assertEquals("Glassmorphism", KeyboardTheme.displayNameFor("native_glass", en))
        assertEquals("Minimal", KeyboardTheme.displayNameFor("native_minimal", en))
    }

    @Test
    fun chineseLocale_getsChineseNames() {
        val zh = Locale.CHINESE
        assertEquals("暗夜", KeyboardTheme.displayNameFor("amoled", zh))
        assertEquals("素白", KeyboardTheme.displayNameFor("light", zh))
        assertEquals("莫奈色（键盘）", KeyboardTheme.displayNameFor("monet", zh))
        assertEquals("墨金流纹", KeyboardTheme.displayNameFor("scenery_black_gold", zh))
        assertEquals("水墨荷烟", KeyboardTheme.displayNameFor("scenery_ink_lotus", zh))
        assertEquals("月海星澜", KeyboardTheme.displayNameFor("scenery_moon_sea", zh))
        assertEquals("樱溪春影", KeyboardTheme.displayNameFor("scenery_cherry_creek", zh))
        assertEquals("碧池锦鲤", KeyboardTheme.displayNameFor("scenery_koi_pond", zh))
        assertEquals("春野白驹", KeyboardTheme.displayNameFor("scenery_spring_steed", zh))
        assertEquals("赤焰长城", KeyboardTheme.displayNameFor("scenery_crimson_wall", zh))
    }

    @Test
    fun unknownId_returnsNull() {
        assertNull(KeyboardTheme.displayNameFor("custom_foo", Locale.ENGLISH))
        // 已删落日不在表内（P3-1）
        assertNull(KeyboardTheme.displayNameFor("sunset", Locale.ENGLISH))
        assertNull(KeyboardTheme.displayNameFor("sunset", Locale.CHINESE))
    }

    @Test
    fun displayName_fallsBackToNameForCustomThemes() {
        val custom = sampleTheme("custom_foo", "我的主题")
        assertEquals("我的主题", custom.displayName(Locale.ENGLISH))
        assertEquals("我的主题", custom.displayName(Locale.CHINESE))
    }

    @Test
    fun displayName_usesTableForBuiltins() {
        val amoled = sampleTheme("amoled", "暗夜")
        assertEquals("Midnight", amoled.displayName(Locale.ENGLISH))
        assertEquals("暗夜", amoled.displayName(Locale.CHINESE))
    }
}
