// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m-3：主题包／图标主题登记数注释滞后（树内曾同时出现“14 套”与
 * “16 套”，盘上 20 套，A 批 #336 补登记后又会变）——注释一律
 * 不写死套数，套数以登记表（BUNDLED_THEMES／BUNDLED_ICON_THEMES）
 * 与清单测试为准。扫描钉死注释里无硬编码套数。
 */
class PackCountCommentTest {

    @Test
    fun `no hardcoded pack counts in comments`() {
        val root = resolveRepoRoot()
        val files = listOf(
            "app/src/main/java/com/jobeen/hime/skin/pack/ThemePack.kt",
            "app/src/main/java/com/jobeen/hime/skin/pack/ThemePackStore.kt",
            "app/src/main/java/com/jobeen/hime/skin/pack/UserThemePack.kt",
            "app/src/main/java/com/jobeen/hime/skin/pack/IconThemeRegistry.kt",
            "app/src/main/java/com/jobeen/hime/skin/pack/LayoutPackStore.kt",
            "app/src/main/java/com/jobeen/hime/skin/icon/KeyIconLoader.kt",
            "app/src/main/java/com/jobeen/hime/skin/icon/AndroidSvgRenderer.kt",
            "app/src/main/java/com/jobeen/hime/skin/store/SkinCatalog.kt",
            "app/src/main/java/com/jobeen/hime/data/merge/FeatureRegistry.kt",
            "app/src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt",
        )
        val banned = listOf("14 套", "16 套", "5 套", "11 个家族", "20 套", "13 套")
        for (relative in files) {
            val file = File(root, relative)
            assertTrue("找不到 $relative（root=$root）", file.isFile)
            val text = file.readText()
            for (phrase in banned) {
                assertTrue("$relative 仍含硬编码套数“$phrase”", !text.contains(phrase))
            }
        }
    }

    private fun resolveRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/java").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError("找不到仓库根目录（user.dir=${System.getProperty("user.dir")}）")
    }
}
