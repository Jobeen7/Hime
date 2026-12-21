// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m-02：主题包／图标主题加载态与空态——异步加载完成前两组曾无
 * 加载标志、空列表时整组消失；现 packsLoading 守卫组可见，加载
 * 中显示加载行、空列表显示“暂无主题包”。Compose 组合逻辑无法
 * 在 JVM 实例化，以源码扫描钉死。
 */
class ThemePackLoadingStateTest {

    @Test
    fun `packs loading state guards both groups`() {
        val root = resolveRepoRoot()
        val file = File(
            root,
            "app/src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt",
        )
        assertTrue("找不到 BuiltinThemeScreen.kt（root=$root）", file.isFile)
        val text = file.readText()
        assertTrue(text.contains("var packsLoading by remember"))
        assertTrue(text.contains("packsLoading = false"))
        assertTrue(text.contains("if (packsLoading)"))
        assertTrue(text.contains("packFamilies.isEmpty()"))
        // 图标主题组挪工具栏设置页后，加载守卫在 IconThemeSection。
        val section = File(
            root,
            "app/src/main/java/com/jobeen/hime/ui/screen/IconThemeSection.kt",
        ).readText()
        assertTrue(section.contains("var loading by remember"))
        assertTrue(section.contains("loading = false"))
        assertTrue(section.contains("!loading && iconThemes.isEmpty()"))
        assertTrue(text.contains("R.string.theme_pack_empty"))
        assertTrue(text.contains("R.string.layout_editor_loading"))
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
