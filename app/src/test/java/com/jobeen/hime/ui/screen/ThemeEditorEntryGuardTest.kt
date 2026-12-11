// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-A4：包家族激活时，主题编辑器改的是另一个主题——
 * 编辑入口副标题取包主题名（currentTheme），但 ThemeEditorPage 的编辑
 * 目标是 effectiveBuiltinThemeId（内置槽位主题），点「应用」即把补丁
 * 写进内置主题覆盖层，键盘（包分支优先）毫无变化。
 * 修法：入口守卫——包家族激活时拦截并提示，不开编辑器。
 */
class ThemeEditorEntryGuardTest {

    @Test fun packActive_blocksEditorEntry() {
        assertTrue(isThemeEditorBlockedByPack("some-pack-family"))
    }

    @Test fun noPackActive_allowsEditorEntry() {
        assertFalse(isThemeEditorBlockedByPack(null))
    }

    @Test fun editRowWiring_guardsOnPackFamily() {
        val source = builtinThemeScreenSource()
        assertTrue(
            "编辑入口须以包家族守卫拦截",
            source.contains("isThemeEditorBlockedByPack(activePackFamily)"),
        )
        assertTrue(
            "拦截提示须走字符串资源",
            source.contains("R.string.theme_editor_pack_not_editable"),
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
