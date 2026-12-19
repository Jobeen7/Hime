// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 预览几何：等比模式必须铺满预览框宽度（与真机键盘铺满窗口宽
 * 同口径），不许因框高不足把整块键盘等比缩小、左右留大黑边。
 */
class ThemeEditorPreviewGeometryTest {

    @Test
    fun fit_fillsWidth_noSideMargins() {
        // 框 360x200dp、4 行：旧口径内容高 260dp 被缩到 0.77，
        // 左右各留约 41dp 黑边（真机录屏实测）。
        val m = previewMetrics(
            widthPx = 360f, heightPx = 200f, rows = 4,
            mode = PreviewMode.FIT, density = 1f,
        )
        assertEquals(1f, m.scale, 0.001f)
        assertEquals(0f, m.tx, 0.001f)
        assertEquals(360f, m.contentWidthPx, 0.001f)
        // 行高由框高推出：候选栏 36 + 底距 8，余下均分 4 行。
        assertEquals((200f - 36f - 8f) / 4f, m.rowHeightPx, 0.001f)
    }

    @Test
    fun crop_keepsRealRowHeight() {
        val m = previewMetrics(
            widthPx = 360f, heightPx = 200f, rows = 4,
            mode = PreviewMode.CROP, density = 1f,
        )
        assertEquals(54f, m.rowHeightPx, 0.001f)
        assertEquals(1f, m.scale, 0.001f)
        assertEquals(0f, m.tx, 0.001f)
    }

    @Test
    fun defaultPreviewHeight_matchesRealRowHeight() {
        // 默认框高 = 候选栏 36 + 4 行 x 54 + 底距 8，与真机行高一致。
        assertEquals(260, ThemeEditorState.DEFAULT_PREVIEW_HEIGHT_DP)
    }
}
