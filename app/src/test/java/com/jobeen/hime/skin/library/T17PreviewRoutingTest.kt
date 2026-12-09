// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.library

import com.jobeen.hime.input.keyboard.impl.T17Keyboard
import com.jobeen.hime.skin.editor.ThemeEditorState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 17 键预览路由（登记）：方案 layout 名 "T17" 在皮肤库迷你预览与
 * 主题编辑器里须认到 T17 布局（与 T14/T18 同口径），不回落通用示意行。
 */
class T17PreviewRoutingTest {

    @Test
    fun previewLayoutForNameResolvesT17() {
        assertEquals(BuiltinPreviewLayout.T17, previewLayoutForName(T17Keyboard.NAME))
    }

    @Test
    fun builtinPreviewRowsForT17HasFourRows() {
        val rows = builtinPreviewRows(BuiltinPreviewLayout.T17)
        assertNotNull(rows)
        assertEquals(4, rows!!.size)
    }

    @Test
    fun themeEditorDefsAndAllIncludeT17() {
        val (name, layout) = ThemeEditorState.defs(BuiltinPreviewLayout.T17)
        assertEquals(T17Keyboard.NAME, name)
        assertTrue(layout.flatten().any { it.id == "T17_KEY_1" })
        assertTrue(BuiltinPreviewLayout.T17 in ThemeEditorState.ALL)
    }
}
