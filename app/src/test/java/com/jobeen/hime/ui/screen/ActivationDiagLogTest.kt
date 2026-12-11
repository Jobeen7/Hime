// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m-10/m-11：外观编辑器与皮肤页激活口进诊断日志——外观编辑器曾零
 * DiagLog 点位，皮肤页 5 个激活口（风景/包家族/默认/莫奈/随机）
 * 无日志。Compose 组合逻辑无法在 JVM 实例化，以源码扫描钉死。
 */
class ActivationDiagLogTest {

    @Test
    fun `appearance editor logs preset wallpaper and reset actions`() {
        val text = readMain("ui/screen/AppearanceEditorScreen.kt")
        assertTrue(text.contains("\"appearance-editor\", \"preset_apply\""))
        assertTrue(text.contains("\"appearance-editor\", \"wallpaper_pick_failed\""))
        assertTrue(text.contains("\"appearance-editor\", \"wallpaper_apply\""))
        assertTrue(text.contains("\"appearance-editor\", \"wallpaper_apply_failed\""))
        assertTrue(text.contains("\"appearance-editor\", \"reset_default\""))
    }

    @Test
    fun `library logs all five activation ports`() {
        val text = readMain("ui/screen/BuiltinThemeScreen.kt")
        assertTrue(text.contains("\"library\", \"pack_family_apply\""))
        assertTrue(text.contains("\"library\", \"scenery_apply\""))
        assertTrue(text.contains("\"library\", \"monet_apply\""))
        assertTrue(text.contains("\"library\", \"random_apply\""))
        assertTrue(text.contains("\"library\", \"random_apply_failed\""))
        assertTrue(text.contains("\"library\", \"default_theme_apply\""))
    }

    private fun readMain(relative: String): String {
        val root = resolveRepoRoot()
        val file = File(root, "app/src/main/java/com/jobeen/hime/$relative")
        assertTrue("找不到 $relative（root=$root）", file.isFile)
        // 换行不敏感：多行书写的 DiagLog 调用（如 wallpaper_pick_failed）
        // 标签与事件分在两行，逐字 contains 会漏判；护栏只关心点位存在。
        return file.readText().replace(Regex("\\s+"), " ")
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
