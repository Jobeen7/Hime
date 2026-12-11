// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m-06（色带部分）：PresetSwatch 曾只画浅色变体，深色变体键面在
 * 列表里永远看不到；现浅深双变体并排。MiniKeyboard 手绘预览与真
 * 机像素差属预览架构问题，待 Lee 新设置页落地后复核，不在本批
 * 改动。Compose 组合逻辑无法在 JVM 实例化，以源码扫描钉死。
 */
class PresetSwatchDualVariantTest {

    @Test
    fun `preset swatch draws both light and dark variants`() {
        val root = resolveRepoRoot()
        val file = File(
            root,
            "app/src/main/java/com/jobeen/hime/ui/screen/AppearanceEditorScreen.kt",
        )
        assertTrue("找不到 AppearanceEditorScreen.kt（root=$root）", file.isFile)
        val text = file.readText()
        val swatch = text.substringAfter("private fun PresetSwatch(")
        assertTrue(swatch.contains("colorsFor(dark = false)"))
        assertTrue(swatch.contains("colorsFor(dark = true)"))
        assertTrue(swatch.contains("PresetSwatchStrip"))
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
