// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.panel.toolbar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 工具栏主题图标染色口径：tint=1 单色 PNG 必须染色，全彩图不染。 */
class ToolbarIconTintTest {

    @Test fun tintPngNeedsTint() {
        assertTrue(toolbarIconValueNeedsTint("data:image/png;tint=1;base64,iVBORw0KGgo="))
    }

    @Test fun fullColorValuesDoNotNeedTint() {
        assertFalse(toolbarIconValueNeedsTint("data:image/png;base64,iVBORw0KGgo="))
        // 三修改口径：无 fill/stroke 的 SVG 是默认黑单色，须染色
        // （旧口径不染，深色皮肤上黑字形不可见）。
        assertTrue(toolbarIconValueNeedsTint("<svg viewBox='0 0 32 32'></svg>"))
        assertTrue(toolbarIconValueNeedsTint("<?xml version='1.0'?><svg></svg>"))
        assertTrue(toolbarIconValueNeedsTint("svg:<svg></svg>"))
    }

    @Test fun tintTrueAndMonochromeSvgNeedTint() {
        assertTrue(toolbarIconValueNeedsTint("data:image/png;tint=true;base64,iVBORw0KGgo="))
        assertTrue(toolbarIconValueNeedsTint(
            "<svg><path fill=\"#222222\" d=\"M0 0h24v24H0z\"/></svg>"))
        assertFalse(toolbarIconValueNeedsTint(
            "<svg><path fill=\"#ff8800\" d=\"M0 0h24v24H0z\"/></svg>"))
    }

    @Test fun namedAndMissingValuesNeedTint() {
        assertTrue(toolbarIconValueNeedsTint("clipboard"))
        assertTrue(toolbarIconValueNeedsTint(null))
    }

    @Test fun fixedSlotValues_tintJudgmentSameAsCenter() {
        // 固定槽（菜单／返回／收起）接入主题后 tint 判定与中央
        // 池钮同口径：全彩图不染、tint=1 单色图染、单色 SVG 染。
        assertFalse(toolbarIconValueNeedsTint("data:image/png;base64,iVBORw0KGgo="))
        assertTrue(toolbarIconValueNeedsTint("data:image/png;tint=1;base64,iVBORw0KGgo="))
        assertTrue(toolbarIconValueNeedsTint(
            "<svg viewBox='0 0 24 24'><path stroke=\"#000000\" d=\"M4 12h16\"/></svg>"))
        assertFalse(toolbarIconValueNeedsTint(
            "<svg viewBox='0 0 24 24'><rect fill=\"#fdfdff\" width=\"24\" height=\"24\"/>" +
                "<path stroke=\"#f0869e\" d=\"M4 12h16\"/></svg>"))
    }
}
