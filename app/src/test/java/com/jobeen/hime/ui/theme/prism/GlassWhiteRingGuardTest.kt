// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.theme.prism

import com.jobeen.hime.ui.screen.catalogPages
import com.jobeen.hime.ui.screen.catalogRows
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 玻璃白圈守卫（2026-12-12 定版口径）：
 * - 共用玻璃链两层白边都清：无白描边、highlight 关到 alpha=0，
 *   玻璃本身（染色／模糊／折射／饱和）不动。
 * - 开关轨道白圈去掉；旋钮白色渐变与黑色细描边保留。
 * - 底栏条 rim 与选中胶囊 rim 归零，hairline 暗线保留，
 *   折射／模糊／染色参数不动，不再钉归零前的旧 rim 值。
 * - PrismCorner.menu／sheet 圆角值钉死，防令牌漂移。
 * - 设置入口计数：catalogRows 162、catalogPages 22，不重不漏。
 *
 * 本守卫先于 prism 层落到 main：prism 目录尚不存在时，读 prism
 * 源码的断言以 Assume 跳过（不假绿、不假红），目录计数断言照常跑；
 * prism 层合入后同一文件自动全量生效。prism 目录已存在但目标文件
 * 缺失属于部分合入，直接失败，不跳过。主机无 Robolectric，读源码。
 */
class GlassWhiteRingGuardTest {

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "app/src/main/java").isDirectory) return current
            dir = current.parentFile
        }
        throw AssertionError("找不到仓库根（user.dir=${System.getProperty("user.dir")}）")
    }

    /** prism 层未合入时跳过；已合入但文件缺失时失败。 */
    private fun prismSource(relative: String): String {
        val root = repoRoot()
        val prismDir = File(root, "app/src/main/java/com/jobeen/hime/ui/theme/prism")
        assumeTrue("prism 层尚未合入，跳过源码断言", prismDir.isDirectory)
        val file = File(root, relative)
        assertTrue("prism 层已存在但缺文件：$relative", file.isFile)
        return file.readText()
    }

    private fun prismFile(name: String): String =
        prismSource("app/src/main/java/com/jobeen/hime/ui/theme/prism/$name")

    private fun flGlassChainBody(): String {
        val text = prismFile("KyantGlass.kt")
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
        val text = prismFile("LiquidGlass.kt")
        // 仅断言代码（注释里对端参照值的文字 rim/hairline 不管）。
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
    fun flGlassChain_saturationWired() {
        // saturation 参数须真正进效果链，不许只抄值不抄行为。
        val body = flGlassChainBody()
        assertTrue(body.contains("colorControls(") && body.contains("saturation"))
    }

    @Test
    fun switchTrack_hasNoWhiteRing() {
        // 开关轨道白描边去掉（2026-12-12 定版）：整段圆角矩形白描边
        // 不许残留；旋钮白色渐变与黑色细描边是旋钮本体，保留。
        val text = prismFile("PrismComponents.kt")
        val start = text.indexOf("fun PrismSwitch(")
        assertTrue(start >= 0)
        val end = text.indexOf("fun PrismPillButton(", start)
        assertTrue(end > start)
        val body = text.substring(start, end)
        assertFalse(body.contains("Color.White.copy(alpha = if (colors.isDark) 0.10f else 0.55f)"))
        assertFalse(body.contains("drawRoundRect"))
        assertTrue(body.contains("listOf(Color.White, Color(0xFFF2F5F4))"))
        assertTrue(body.contains("Color.Black.copy(alpha = 0.10f)"))
    }

    @Test
    fun dockRim_zeroed_hairlineKept() {
        // 底栏白边去掉定版（2026-12-12）：条 rim 与胶囊 rim 归零；
        // hairline 暗线保留（条 0、胶囊 0.42），rimWidth 保留，
        // 折射／模糊／染色／饱和参数不动。
        val text = prismFile("LiquidPrismDock.kt")
        assertFalse(text.contains("rim = 0.35f"))
        assertFalse(text.contains("rim = if (colors.isDark) 0.3f else 0.6f"))
        assertEquals(2, Regex("rim = 0f").findAll(text).count())
        // 条：rimWidth 1.3、hairline 0、折射 60、饱和 1.925、
        // 染色走 containerColor、模糊 haze 0.72@15.6。
        assertTrue(text.contains("rimWidthDp = 1.3f"))
        assertTrue(text.contains("hairline = 0f"))
        assertTrue(text.contains("refractionDp = 60f"))
        assertTrue(text.contains("saturation = 1.925f"))
        assertTrue(text.contains("tint = containerColor"))
        assertTrue(text.contains("haze = 0.72f"))
        assertTrue(text.contains("hazeBlurDp = 15.6f"))
        // 胶囊：rimWidth 1.1、hairline 0.42、折射 -4.3、染色透明。
        assertTrue(text.contains("rimWidthDp = 1.1f"))
        assertTrue(text.contains("hairline = 0.42f"))
        assertTrue(text.contains("refractionDp = -4.3f"))
        assertTrue(text.contains("tint = Color.Transparent"))
    }

    @Test
    fun prismCorner_menuAndSheetPinned() {
        // 菜单／sheet 圆角令牌钉死（PrismTokens 现行值），防漂移。
        val text = prismFile("PrismTokens.kt")
        assertTrue(text.contains("val menu = 18.dp"))
        assertTrue(text.contains("val sheet = 28.dp"))
    }

    @Test
    fun glassSurface_constantStructure() {
        // 背板翻转不重建 content 子树：单 Box＋条件 modifier，
        // content() 只出现一次，不许双分支各一份。
        val text = prismFile("LiquidGlass.kt")
        val start = text.indexOf("fun GlassSurface(")
        assertTrue(start >= 0)
        val body = text.substring(start).lines()
            .filterNot { it.trimStart().startsWith("//") }
            .joinToString("\n")
        assertEquals(1, Regex("content\\(\\)").findAll(body).count())
    }

    @Test
    fun prismRow_subtitleUnlimited() {
        // 副标题不限行对齐现行行口径。
        val text = prismFile("PrismComponents.kt")
        assertTrue(text.contains("subtitleMaxLines: Int = Int.MAX_VALUE"))
    }

    @Test
    fun deadCode_removed() {
        // LocalPrismRowCard 与两个死文件删除后不许复活。
        val components = prismFile("PrismComponents.kt")
        assertFalse(components.contains("LocalPrismRowCard"))
        val base = File(repoRoot(), "app/src/main/java/com/jobeen/hime/ui/theme")
        assertFalse("GlassStyle.kt 死文件未删", File(base, "GlassStyle.kt").exists())
        assertFalse("ThemeColor.kt 死文件未删", File(base, "ThemeColor.kt").exists())
    }

    @Test
    fun catalogCounts_unchanged() {
        // 入口计数口径：行 162、页 22（与目录自身守卫同口径，
        // 玻璃转换不许增删入口；补行补页须同步改两处断言）。
        assertEquals(162, catalogRows().size)
        assertEquals(22, catalogPages().size)
        assertEquals(22, catalogPages().map { it.key }.distinct().size)
    }
}
