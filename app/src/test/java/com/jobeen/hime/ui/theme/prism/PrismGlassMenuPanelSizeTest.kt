// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.theme.prism

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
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
    fun panelSizeAtZero_isMorphCircle() {
        val (w, h) = menuPanelSizeAt(0f, 138.dp, 288.dp)
        assertEquals(38.dp, w)
        assertEquals(38.dp, h)
    }
}
