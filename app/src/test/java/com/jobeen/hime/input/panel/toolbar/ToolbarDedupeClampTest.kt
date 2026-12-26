// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.panel.toolbar

import com.jobeen.hime.input.panel.PanelAction
import org.junit.Assert.assertEquals
import org.junit.Test

/** 工具栏中间图标重叠修复：中央区动作去重 + 图标绘制尺寸钳到槽宽。 */
class ToolbarDedupeClampTest {

    @Test
    fun actionsFor_dedupesRepeatedIds() {
        assertEquals(
            listOf(PanelAction.EmojiKeyboard, PanelAction.Clipboard),
            ToolbarConfig.actionsFor(listOf("emoji", "emoji", "clipboard", "emoji", "clipboard")),
        )
    }

    @Test
    fun clampedIconSize_neverExceedsSlotWidth() {
        // 大图（主题缩放后 96px）落进 60px 槽：等比钳到槽宽，不与邻钮重叠。
        assertEquals(60f to 30f, clampedToolbarIconSize(96f, 48f, 60f))
        // 小图原样。
        assertEquals(24f to 24f, clampedToolbarIconSize(24f, 24f, 60f))
        // 槽宽未知（<=0）原样，不把图标钳没。
        assertEquals(96f to 48f, clampedToolbarIconSize(96f, 48f, 0f))
    }
}
