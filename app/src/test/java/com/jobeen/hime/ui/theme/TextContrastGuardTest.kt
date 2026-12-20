// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.jobeen.hime.ui.theme.prism.prismFallbackColors
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 文字颜色／字阶守卫（UI 复查组 A，2026-12-12）：
 * - accent 实心面上的勾／心必须走 onPrimary（深色品牌色 #5FD3C4 上
 *   白勾只有 1.81:1，非文字图形门槛 3:1 也不过）；
 * - 进度药丸文字不得硬编码白字（浅色未填充段约 1.74:1）；
 * - 说明文字不得再叠 alpha 压对比度（onSurfaceVariant@0.6 浅色 2.75:1）；
 * - 设置页不得再出现字阶外的 14sp（旧 M3 bodyMedium，prism 阶梯
 *   无 14，副标题统一 subheadline 15/20）；
 * - 兜底配色次级／三级文字在四级表面上须 ≥4.5（WCAG AA 正文）。
 * 主机无 Robolectric，组件面守卫读源码（同 GlassWhiteRingGuardTest）。
 */
class TextContrastGuardTest {

    private fun sourceText(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            val current = dir ?: return@repeat
            val candidate = File(current, relative)
            if (candidate.isFile) return candidate.readText()
            dir = current.parentFile
        }
        throw AssertionError("找不到 $relative（user.dir=${System.getProperty("user.dir")}）")
    }

    private fun functionBody(relative: String, signature: String): String {
        val text = sourceText(relative)
        val start = text.indexOf(signature)
        assertTrue("$relative 缺 $signature", start >= 0)
        val rest = text.substring(start + signature.length)
        val next = rest.indexOf("\n@Composable")
        return if (next >= 0) rest.substring(0, next) else rest
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        val (hi, lo) = if (la >= lb) la to lb else lb to la
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun checkboxAndRadio_marksUseOnPrimary_notHardWhite() {
        val prism = "app/src/main/java/com/jobeen/hime/ui/theme/prism/PrismComponents.kt"
        for (sig in listOf("fun PrismCheckbox(", "fun PrismRadio(")) {
            val body = functionBody(prism, sig)
            assertFalse("$sig 仍硬编码白勾／白心", body.contains("Color.White"))
            assertTrue("$sig 未走 onPrimary", body.contains("onPrimary"))
        }
    }

    @Test
    fun pillAction_onAccentUsesOnPrimary_notHardWhite() {
        val body = functionBody(
            "app/src/main/java/com/jobeen/hime/ui/screen/SettingsControls.kt",
            "fun HcPillAction(",
        )
        assertFalse(body.contains("Color.White"))
        assertTrue(body.contains("onPrimary"))
    }

    @Test
    fun progressButton_textNotHardWhite_usesFootnoteToken() {
        val body = functionBody(
            "app/src/main/java/com/jobeen/hime/ui/screen/ScreenComponent.kt",
            "fun ProgressButton(",
        )
        assertFalse(body.contains("color = Color.White"))
        assertTrue(body.contains("prismType.footnote"))
    }

    @Test
    fun initActivity_secondaryTextNotAlphaDimmed() {
        val text = sourceText("app/src/main/java/com/jobeen/hime/ui/InitActivity.kt")
        assertFalse(text.contains("onSurfaceVariant.copy(alpha = 0.6f)"))
    }

    @Test
    fun settingsScreens_noOffScale14sp() {
        val root = File(
            sourceText("app/src/main/java/com/jobeen/hime/ui/screen/ScreenComponent.kt")
                .let { "app/src/main/java/com/jobeen/hime/ui/screen" },
        )
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        var screenDir: File? = null
        repeat(6) {
            val current = dir ?: return@repeat
            val candidate = File(current, root.path)
            if (candidate.isDirectory) screenDir = candidate
            dir = current.parentFile
        }
        val files = screenDir!!.listFiles { f -> f.extension == "kt" }.orEmpty()
        assertTrue(files.isNotEmpty())
        for (file in files) {
            assertFalse(
                "${file.name} 仍有字阶外 14sp",
                file.readText().contains("fontSize = 14.sp"),
            )
        }
    }

    @Test
    fun sectionHeader_usesFootnoteToken_notCopiedSize() {
        val body = functionBody(
            "app/src/main/java/com/jobeen/hime/ui/theme/prism/PrismComponents.kt",
            "fun PrismSectionHeader(",
        )
        assertFalse(body.contains("copy(fontSize = 13.sp)"))
        assertTrue(body.contains("prismType.footnote"))
    }

    @Test
    fun fallbackColors_secondaryAndTertiaryPassOnAllSurfaces() {
        val colors = prismFallbackColors()
        val surfaces = listOf(colors.page, colors.card, colors.block, colors.inset)
        for (fg in listOf(colors.label, colors.secondaryLabel, colors.tertiaryLabel)) {
            for (bg in surfaces) {
                val ratio = contrast(fg, bg)
                assertTrue("兜底文字 $fg 在 $bg 上对比度 $ratio < 4.5", ratio >= 4.5)
            }
        }
    }
}
