// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.theme.prism

import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 顶栏按钮守卫（组 D 续，2026-12-12 Jobeen 令：右上图标重设计＋
 * 菜单文字绝不淡入）：
 * - 右上菜单钮是自绘横三点（PrismMoreButton，同芯 38dp 玻璃圆／
 *   48dp 命中），三点包围盒中心恒为圆心 (0,0)；
 * - 箭头自绘圆润（折线／带杆），包围盒中心恒 (0,0)；
 * - PrismGlassMenu 无量尺寸 alpha(0f) 帧、文字全程不透明，
 *   板尺寸预计算，进场 250ms／退场 200ms 不变；
 * - 顶栏面无 MoreVert／MoreHoriz／ArrowBack／DropdownMenu 残留。
 * 主机无 Robolectric，守卫读源码＋几何函数直算。
 */
class TopBarButtonGuardTest {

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

    private fun mainSource(relative: String): String =
        sourceText("app/src/main/java/com/jobeen/hime/$relative")

    /** 去掉注释行，只留代码（KDoc 里提旧图标名不算残留）。 */
    private fun codeOnly(text: String): String =
        text.lineSequence()
            .filterNot { line ->
                val t = line.trimStart()
                t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")
            }
            .joinToString("\n")

    @Test
    fun moreDots_geometryCentered() {
        assertEquals(listOf(-7f, 0f, 7f), MoreDotCentersX)
        assertEquals(4.5f, MoreDotDiameter, 0f)
        val b = moreDotsBounds()
        assertEquals(0f, b.center.x, 0f)
        assertEquals(0f, b.center.y, 0f)
    }

    @Test
    fun arrows_geometryCentered() {
        for (dir in ChevronDirection.entries) {
            val b = chevronBounds(TopBarChevronGeometry)
            assertEquals(0f, b.center.x, 0f)
            assertEquals(0f, b.center.y, 0f)
            assertTrue(dir.name.isNotEmpty())
        }
        for (dir in ArrowDirection.entries) {
            val b = strokeArrowBounds(dir)
            assertEquals(0f, b.center.x, 0f)
            assertEquals(0f, b.center.y, 0f)
        }
    }

    @Test
    fun circleButton_visual38_hit48() {
        assertEquals(38.dp, TopBarButtonVisualSize)
        assertEquals(48.dp, TopBarButtonHitSize)
    }

    @Test
    fun glassMenu_noMeasureFrame_noTextFade() {
        val code = codeOnly(mainSource("ui/theme/prism/PrismGlassMenu.kt"))
        // 量尺寸不可见帧已删：无 alpha(0f)、无 onSizeChanged 回调量板。
        assertFalse(code.contains("alpha(0f)"))
        assertFalse(code.contains("onSizeChanged"))
        assertFalse(code.contains("measuredSize"))
        // 文字绝不淡入：菜单文件里不许有任何 alpha 修饰（遮罩走
        // Color.Black.copy(alpha=…) 的颜色通道，不走 Modifier.alpha）。
        assertFalse(code.contains(".alpha("))
        assertFalse(code.contains("fadeIn"))
        assertFalse(code.contains("fadeOut"))
        assertFalse(code.contains("Crossfade"))
        // 文字直接显示：内容按终尺寸固定排版＋面板裁剪露出，
        // 不随形变逐帧重排换行（重排观感即淡入，2026-12-12 复报）。
        assertTrue(code.contains("requiredSize(targetW, targetH)"))
        assertTrue(code.contains(".clip("))
    }

    @Test
    fun glassMenu_panelSizePrecomputed() {
        // 板高公式：项数×46+12；板宽：最长项文字宽+36，夹 112..280。
        assertEquals(58.dp, menuPanelHeight(1))
        assertEquals(196.dp, menuPanelHeight(4))
        assertEquals(112.dp, menuPanelWidth(10.dp))
        assertEquals(136.dp, menuPanelWidth(100.dp))
        assertEquals(280.dp, menuPanelWidth(400.dp))
        val code = codeOnly(mainSource("ui/theme/prism/PrismGlassMenu.kt"))
        assertTrue(code.contains("rememberTextMeasurer"))
    }

    @Test
    fun glassMenu_morphTimingKept() {
        assertEquals(250, MenuMorphEnterMs)
        assertEquals(200, MenuMorphExitMs)
    }

    @Test
    fun topBarSurface_noLegacyIconsOrDropdown() {
        // 顶栏面：全 app 主源码代码里不许再出现竖／横三点 Material
        // 图标、裸 ArrowBack、Material DropdownMenu（含行内菜单）。
        val root = File(
            generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
                .take(6)
                .first { File(it, "app/src/main/java/com/jobeen/hime").isDirectory },
            "app/src/main/java/com/jobeen/hime",
        )
        val banned = listOf("MoreVert", "MoreHoriz", "ArrowBack", "DropdownMenu")
        val hits = mutableListOf<String>()
        root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val code = codeOnly(file.readText())
                for (name in banned) {
                    if (code.contains(name)) hits += "${file.name}: $name"
                }
            }
        assertTrue("顶栏面残留：$hits", hits.isEmpty())
    }

    @Test
    fun sharpArrows_replaced() {
        // 尖角箭头字形全清：上下移／行尾一律自绘圆润。
        val files = listOf(
            "ui/screen/ToolbarScreen.kt",
            "ui/screen/KeyboardMenuSettingsScreen.kt",
            "ui/screen/T9QuickSymbolsScreen.kt",
            "ui/screen/SchemaSettingsScreen.kt",
        )
        for (f in files) {
            val code = codeOnly(mainSource(f))
            assertFalse(f, code.contains("ArrowUpward"))
            assertFalse(f, code.contains("ArrowDownward"))
            assertFalse(f, code.contains("KeyboardArrowUp"))
            assertFalse(f, code.contains("KeyboardArrowDown"))
            assertFalse(f, code.contains("KeyboardArrowRight"))
        }
    }
}
