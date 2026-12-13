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
        assertFalse(toolbarIconValueNeedsTint("<svg viewBox='0 0 32 32'></svg>"))
        assertFalse(toolbarIconValueNeedsTint("<?xml version='1.0'?><svg></svg>"))
        assertFalse(toolbarIconValueNeedsTint("svg:<svg></svg>"))
    }

    @Test fun namedAndMissingValuesNeedTint() {
        assertTrue(toolbarIconValueNeedsTint("clipboard"))
        assertTrue(toolbarIconValueNeedsTint(null))
    }
}
