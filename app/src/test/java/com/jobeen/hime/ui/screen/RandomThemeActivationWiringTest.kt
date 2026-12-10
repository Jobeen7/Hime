// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-A7 收敛（激活侧）：随机主题不再经 ThemeImport.import 进 ThemeStore
 * 固定槽，改为 UserThemePack.savePack + ThemePackStore.addUserPack
 * 追加进包家族后激活；ThemeImport.apply 各口统一清包家族，不留
 * 双生效。源码扫描口径（沿 IconThemeSwitchWiringTest 既有做法）。
 */
class RandomThemeActivationWiringTest {

    @Test fun applyRandomTheme_usesPackPathNotThemeStoreSlot() {
        val source = builtinThemeScreenSource()
        // 切片须以函数体为界：无界 substringAfter 会吞到文件尾，把
        // 后续导入入口的 ThemeImport.import 也算进来而误红。
        val activate = source.substringAfter("fun activateRandomTheme")
            .substringBefore("\n    fun ")
        assertTrue(
            "随机激活须经 UserThemePack.savePack 落盘",
            activate.contains("UserThemePack.savePack"),
        )
        assertTrue(
            "随机激活须经 ThemePackStore.addUserPack 进清单",
            activate.contains("ThemePackStore.addUserPack"),
        )
        assertFalse(
            "随机激活不得再经 ThemeImport.import 进固定槽",
            activate.contains("ThemeImport.import"),
        )
    }

    @Test fun themeImportApply_clearsPackFamily() {
        val source = readSource(
            "src/main/java/com/jobeen/hime/data/keyboard/theme/ThemeImport.kt",
        )
        val apply = source.substringAfter("fun apply(")
        assertTrue(
            "ThemeImport.apply 须清包家族（各口统一，不留双生效）",
            apply.contains("SkinLibraryPrefs.setActivePackFamily(context, null)"),
        )
    }

    private fun builtinThemeScreenSource(): String =
        readSource("src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt")

    private fun readSource(relativePath: String): String {
        val root = resolveModuleRoot()
        val file = File(root, relativePath)
        assertTrue("$relativePath not found under $root", file.isFile)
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
