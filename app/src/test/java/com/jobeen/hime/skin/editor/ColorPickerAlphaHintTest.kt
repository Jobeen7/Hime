// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.editor

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m-18：取色器 alpha 为 0 时提示完全透明（不钳制——透明对背景等
 * 角色合法）。Compose 组合逻辑无法在 JVM 实例化，以源码扫描钉死。
 */
class ColorPickerAlphaHintTest {

    @Test
    fun `alpha zero shows fully transparent hint`() {
        val root = resolveRepoRoot()
        val file = File(
            root,
            "app/src/main/java/com/jobeen/hime/skin/editor/ThemeColorPicker.kt",
        )
        assertTrue("找不到 ThemeColorPicker.kt（root=$root）", file.isFile)
        val text = file.readText()
        assertTrue(text.contains("if (alpha == 0)"))
        assertTrue(text.contains("R.string.theme_color_alpha_zero"))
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
