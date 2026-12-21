// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.theme.prism

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 玻璃链白圈守卫（液态玻璃移植第 1 层，2026-12-12）：
 * 白边在共用玻璃链 flGlassChain 上有两层——两道白 .border() 与
 * drawBackdrop 的 Highlight.Default（0.5dp 白色方向加亮带）。
 * 两层都清：无 border、highlight 关到 alpha=0。
 * 底栏 shader 的 rim 是另一条渲染路，本层保留原值不动；
 * 开关轨道白圈去掉（2026-12-12 定版，与主线同口径）。
 * 主机无 Robolectric，守卫读源码。
 */
class GlassWhiteRingGuardTest {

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

    private fun flGlassChainBody(): String {
        val text = sourceText("app/src/main/java/com/jobeen/hime/ui/theme/prism/KyantGlass.kt")
        val start = text.indexOf("fun Modifier.flGlassChain(")
        assertTrue(start >= 0)
        return text.substring(start)
    }

    @Test
    fun flGlassChain_hasNoWhiteBorder() {
        val body = flGlassChainBody()
        assertFalse(body.contains(".border("))
        assertFalse(body.contains("Color.White"))
        assertFalse(body.contains("rimAlpha"))
        assertFalse(body.contains("hairlineAlpha"))
    }

    @Test
    fun flGlassChain_highlightOff() {
        val body = flGlassChainBody()
        assertFalse(body.contains("Highlight.Default"))
        assertTrue(body.contains("Highlight(alpha = 0f)"))
    }

    @Test
    fun glassStyle_hasNoRimOrHairlineConfig() {
        val text = sourceText("app/src/main/java/com/jobeen/hime/ui/theme/prism/LiquidGlass.kt")
        // 仅断言代码（KDoc 里对端参照值的文字 rim/hairline 不管）。
        assertFalse(text.contains("val rim"))
        assertFalse(text.contains("val hairline"))
        assertFalse(text.contains("rim ="))
        assertFalse(text.contains("hairline ="))
        assertFalse(text.contains("rimAlpha"))
        assertFalse(text.contains("hairlineAlpha"))
        assertFalse(text.contains(".rim"))
        assertFalse(text.contains(".hairline"))
    }

    @Test
    fun flGlassChain_keepsTintBlurLens() {
        // 只去白边两层：玻璃本身（底色／模糊／折射）不动。
        val body = flGlassChainBody()
        assertTrue(body.contains("drawBackdrop"))
        assertTrue(body.contains("blur("))
        assertTrue(body.contains("lens("))
        assertTrue(body.contains("drawRect(tint)"))
    }

    @Test
    fun switchTrack_hasNoWhiteRing() {
        // 开关轨道白描边去掉（2026-12-12 定版）：深 0.10／浅 0.55 白圈不保留。
        val text = sourceText("app/src/main/java/com/jobeen/hime/ui/theme/prism/PrismComponents.kt")
        assertFalse(text.contains("Color.White.copy(alpha = if (colors.isDark) 0.10f else 0.55f)"))
    }

    @Test
    fun dockRim_zeroed_hairlineKept() {
        // 底栏白边去掉定版（2026-12-12）：条 rim 0.35→0、胶囊 rim
        // 0.3 深/0.6 浅→0；hairline（胶囊 0.42）与 rimWidth 保留，
        // 折射/模糊/染色不动。
        val text = sourceText("app/src/main/java/com/jobeen/hime/ui/theme/prism/LiquidPrismDock.kt")
        assertFalse(text.contains("rim = 0.35f"))
        assertFalse(text.contains("rim = if (colors.isDark) 0.3f else 0.6f"))
        assertEquals(2, Regex("rim = 0f").findAll(text).count())
        // 条三值：rim 0 / rimWidth 1.3 / hairline 0（原值）。
        assertTrue(text.contains("rimWidthDp = 1.3f"))
        assertTrue(text.contains("hairline = 0f"))
        // 胶囊三值：rim 0 / rimWidth 1.1 / hairline 0.42（保留）。
        assertTrue(text.contains("rimWidthDp = 1.1f"))
        assertTrue(text.contains("hairline = 0.42f"))
    }

    @Test
    fun glassSurface_constantStructure() {
        // 背板翻转不重建 content 子树（深审 E 组 P1）：单 Box＋条件
        // modifier，content() 只出现一次，不许双分支各一份。
        val text = sourceText("app/src/main/java/com/jobeen/hime/ui/theme/prism/LiquidGlass.kt")
        val start = text.indexOf("fun GlassSurface(")
        assertTrue(start >= 0)
        val body = text.substring(start).lines()
            .filterNot { it.trimStart().startsWith("//") }
            .joinToString("\n")
        assertEquals(1, Regex("content\\(\\)").findAll(body).count())
    }

    @Test
    fun flGlassChain_saturationWired() {
        // saturation 参数须真正进效果链（深审 E 组 P2-1：抄值未抄行为）。
        val body = flGlassChainBody()
        assertTrue(body.contains("colorControls(") && body.contains("saturation"))
    }

    @Test
    fun prismRow_subtitleUnlimited() {
        // 副标题不限行对齐 .11（深审 B 组 P1-2）。
        val text = sourceText("app/src/main/java/com/jobeen/hime/ui/theme/prism/PrismComponents.kt")
        assertTrue(text.contains("subtitleMaxLines: Int = Int.MAX_VALUE"))
    }

    @Test
    fun deadCode_removed() {
        // LocalPrismRowCard / glassChainFor / ThemeAccent 无引用死代码删除。
        val components = sourceText("app/src/main/java/com/jobeen/hime/ui/theme/prism/PrismComponents.kt")
        assertFalse(components.contains("LocalPrismRowCard"))
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        var root: File? = null
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "app/src/main/java").isDirectory) root = current
            dir = current.parentFile
        }
        val base = File(root, "app/src/main/java/com/jobeen/hime/ui/theme")
        assertFalse("GlassStyle.kt 死文件未删", File(base, "GlassStyle.kt").exists())
        assertFalse("ThemeColor.kt 死文件未删", File(base, "ThemeColor.kt").exists())
    }
}
