// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.ui.screen

import com.jobeen.hime.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m-13/m-14：字体对话框——主题绑定字体曾被标成“跟随”，导入失败
 * 曾只有一句通用提示；现绑定字体有专属第六项，失败原因按码区分。
 * fontImportErrorRes 为纯函数，直接断言；对话框组合逻辑以源码
 * 扫描钉死。
 */
class FontDialogTest {

    @Test
    fun `import failure reason maps to distinct message`() {
        assertEquals(R.string.font_import_failed_size, fontImportErrorRes("size_invalid"))
        assertEquals(R.string.font_import_failed_format, fontImportErrorRes("ext_unsupported"))
        assertEquals(R.string.font_import_failed_invalid, fontImportErrorRes("font_invalid"))
        assertEquals(R.string.font_import_failed_io, fontImportErrorRes("unreadable"))
        assertEquals(R.string.font_import_failed, fontImportErrorRes("dir_failed"))
        assertEquals(R.string.font_import_failed, fontImportErrorRes("unknown"))
    }

    @Test
    fun `bundled choice has its own dialog option and picker restricts mime`() {
        val root = resolveRepoRoot()
        val file = File(
            root,
            "app/src/main/java/com/jobeen/hime/ui/screen/AppearanceScreen.kt",
        )
        assertTrue("找不到 AppearanceScreen.kt（root=$root）", file.isFile)
        val text = file.readText()
        assertTrue(text.contains("is FontChoice.Bundled -> -1"))
        assertTrue(text.contains("if (choice is FontChoice.Bundled)"))
        assertTrue(text.contains("BundledThemeFonts.displayName(choice.fontId)"))
        assertTrue(text.contains("fontPicker.launch(arrayOf(\"font/ttf\", \"font/otf\""))
        assertTrue(!text.contains("fontPicker.launch(arrayOf(\"*/*\"))"))
        assertTrue(text.contains("var fontImportError by rememberSaveable { mutableStateOf<String?>(null) }"))
        assertTrue(text.contains("var pendingFontRole by rememberSaveable { mutableStateOf<FontRole?>(null) }"))
        assertTrue("字体选择器回调必须先清除待处理角色", text.contains("pendingFontRole = null"))
        assertTrue("导入失败原因必须在角色编辑页展示", text.contains("fontImportError?.let { reason ->"))
        assertTrue(text.contains("fontPicker.launch(arrayOf(\"font/ttf\", \"font/otf\", \"application/x-font-ttf\", \"application/x-font-opentype\"))"))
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
