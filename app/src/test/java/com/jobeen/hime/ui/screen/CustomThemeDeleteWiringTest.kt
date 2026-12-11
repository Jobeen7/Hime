// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-I14：C5 新建主题（与旧槽自定义主题）无删除入口。
 * 修法：皮肤页“自定义主题”组列出用户包 + 旧槽自定义主题，删除行 +
 * 确认对话框；删生效中的主题时先切回内置默认（同步清槽位）。
 * “重置内置”对话框承诺不删用户数据，故 resetToDefault 本身不删
 * 自定义主题（只清三个主题槽位 id）——本测试同时锁死该口径。
 * 源码扫描口径（沿 IconThemeSwitchWiringTest 既有做法）。
 */
class CustomThemeDeleteWiringTest {

    @Test fun deleteEntry_existsForUserPacksAndOldSlotThemes() {
        val source = builtinThemeScreenSource()
        assertTrue(
            "须有“自定义主题”分组",
            source.contains("R.string.custom_theme_section"),
        )
        assertTrue(
            "用户包删除须走 UserThemePack.delete",
            source.contains("UserThemePack.delete("),
        )
        assertTrue(
            "用户包删除须同步剔除内存缓存",
            source.contains("ThemePackStore.removeUserPack("),
        )
        assertTrue(
            "旧槽自定义主题删除须走 ThemeStore.delete",
            source.contains("ThemeStore.delete("),
        )
        assertTrue(
            "删除须先弹确认",
            source.contains("R.string.custom_theme_delete_confirm"),
        )
    }

    @Test fun deletingActiveTheme_switchesBackFirst() {
        val source = builtinThemeScreenSource()
        val deleteCustom = source.substringAfter("fun deleteCustomTheme")
        assertTrue(
            "删生效中的自定义主题须先切回默认（同步清槽位）",
            deleteCustom.contains("activateDefaultTheme()"),
        )
    }

    @Test fun resetToDefault_clearsSlotsButNeverDeletesUserThemes() {
        val source = builtinThemeScreenSource()
        // 切片须以函数体为界：fun toast( 在 resetToDefault 之前（:300），
        // 旧 substringBefore("fun toast(") 取不到分界会吞到文件尾，把
        // deleteCustomTheme 的 ThemeStore.delete 也算进来而误红。
        val reset = source.substringAfter("fun resetToDefault()")
            .substringBefore("\n    fun ")
        assertTrue(
            "重置须把三个主题槽位都设回默认",
            reset.contains("KeyboardManager.Keyboard.setThemeId(") &&
                reset.contains("setLightThemeId(") &&
                reset.contains("setDarkThemeId("),
        )
        assertFalse(
            "重置对话框承诺不删用户数据：resetToDefault 不得删自定义主题",
            reset.contains("ThemeStore.delete"),
        )
    }

    private fun builtinThemeScreenSource(): String {
        val root = resolveModuleRoot()
        val file = File(root, "src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt")
        assertTrue("BuiltinThemeScreen.kt not found under $root", file.isFile)
        return file.readText()
    }

    private fun resolveModuleRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt").isFile) return dir
            dir = dir.parentFile
        }
        throw IllegalStateException("module root not found")
    }
}
