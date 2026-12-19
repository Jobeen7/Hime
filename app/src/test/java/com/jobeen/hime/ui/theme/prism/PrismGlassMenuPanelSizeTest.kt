// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.theme.prism

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.io.File
import org.junit.Test

/**
 * 菜单形变尺寸：progress 到 1 时板尺寸必须等于终尺寸。
 * 旧实现 p>=1 切回自然尺寸，内容 matchParentSize 不贡献高度，
 * 板高塌成 0——遮罩还在、菜单消失（录屏「自动收回」）。
 */
class PrismGlassMenuPanelSizeTest {

    @Test
    fun panelSizeAtFullProgress_equalsTargetSize() {
        val (w, h) = menuPanelSizeAt(1f, 138.dp, 288.dp)
        assertEquals(138.dp, w)
        assertEquals(288.dp, h)
    }

    @Test
    fun anchoredPanel_leftChipDoesNotOverflowScreenLeft() {
        // 左侧 chip 右缘约 100dp、板宽 140dp：旧口径右缘贴锚点，
        // 左缘落到 -40dp 被屏幕裁掉（录屏贴左边缘溢出）。
        val left = anchoredMenuPanelLeft(100.dp, 140.dp, 400.dp)
        assertEquals(16.dp, left)
    }

    @Test
    fun anchoredPanel_rightRowKeepsRightEdgeOnAnchor() {
        val left = anchoredMenuPanelLeft(384.dp, 140.dp, 400.dp)
        assertEquals(244.dp, left)
    }

    @Test
    fun scrimAlphaCapsAtDialogLevel() {
        // 遮罩终值与对话框统一 0.18：0.28 会把整页压暗变色。
        assertEquals(0.18f, morphScrimAlpha(1f), 0.0001f)
        assertEquals(0f, morphScrimAlpha(0f), 0.0001f)
        assertEquals(0.09f, morphScrimAlpha(0.5f), 0.0001f)
    }

    @Test
    fun scrimHasNoRippleAndPanelUsesMenuStyleAndExitEaseIn() {
        // Compose 接线环源码守门（与既有口径一致）：遮罩关波纹、
        // 板走 menu 档、退场 EaseIn。
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        var src: String? = null
        repeat(6) {
            val current = dir ?: return@repeat
            val candidate = File(
                current,
                "app/src/main/java/com/jobeen/hime/ui/theme/prism/PrismGlassMenu.kt",
            )
            if (candidate.isFile) src = candidate.readText()
            dir = current.parentFile
        }
        val srcText = src ?: throw AssertionError("PrismGlassMenu.kt not found")
        val src2 = srcText
        assertTrue(src2.contains("GlassStyle.menu(prismColors.isDark)"))
        assertTrue(src2.contains("PrismMotion.EaseIn"))
        val scrim = src2.substringAfter("morphScrimAlpha(p))")
            .substringBefore("placement")
        assertTrue("scrim clickable must disable indication", scrim.contains("indication = null"))
    }

    @Test
    fun scrimAndPanelHaveStableHitTestOrder() {
        val src = sourceText()
        // The full-screen dismiss layer is a sibling of the panel. Keep the
        // panel explicitly above it so menu rows receive taps instead of the
        // scrim closing the menu.
        assertTrue(src.contains(".zIndex(0f)"))
        assertTrue(src.contains(".zIndex(1f)"))
    }

    private fun sourceText(): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            val current = dir ?: return@repeat
            val candidate = File(
                current,
                "app/src/main/java/com/jobeen/hime/ui/theme/prism/PrismGlassMenu.kt",
            )
            if (candidate.isFile) return candidate.readText()
            dir = current.parentFile
        }
        throw AssertionError("PrismGlassMenu.kt not found")
    }

    @Test
    fun panelSizeAtZero_isMorphCircle() {
        val (w, h) = menuPanelSizeAt(0f, 138.dp, 288.dp)
        assertEquals(38.dp, w)
        assertEquals(38.dp, h)
    }
}
