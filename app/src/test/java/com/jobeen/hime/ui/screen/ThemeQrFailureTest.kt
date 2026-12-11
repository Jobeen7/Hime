// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m-01：主题二维码生成失败护栏——导出菜单曾只置 showQrDialog，
 * qrBitmap 为 null 时对话框守卫静默拦住，用户点按无反应；现点按
 * 时先同步验算，失败 toast。Compose 组合逻辑无法在 JVM 实例化，
 * 以源码扫描钉死（仓库内同类护栏口径）。
 */
class ThemeQrFailureTest {

    @Test
    fun `export validates QR generation and toasts on failure`() {
        val root = resolveRepoRoot()
        val file = File(
            root,
            "app/src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt",
        )
        assertTrue("找不到 BuiltinThemeScreen.kt（root=$root）", file.isFile)
        val text = file.readText()
        assertTrue(text.contains("ThemeCode.toBitmapOrNull(code) == null"))
        assertTrue(text.contains("toast(qrFailedText)"))
        assertTrue(text.contains("R.string.keyboard_theme_qr_failed"))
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
