// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.impl

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * m5：空格「选定」标——组字中空格标「选定」（压过皮肤文案与方案名），
 * 否则皮肤文案优先、无文案时回落方案名。只改标，不改点按行为
 * （上屏首选的引擎侧 SPACE 语义须先核实再定，不在本批改）。
 */
class SpaceLabelTest {

    @Test
    fun `composing shows confirm label over skin and fallback`() {
        assertEquals(
            "选定",
            BaseKeyboard.resolveSpaceLabelText(
                composing = true,
                confirmText = "选定",
                skinText = "皮肤空格",
                fallback = "万象",
            ),
        )
        assertEquals(
            "选定",
            BaseKeyboard.resolveSpaceLabelText(
                composing = true,
                confirmText = "选定",
                skinText = null,
                fallback = "万象",
            ),
        )
    }

    @Test
    fun `not composing keeps skin first then fallback`() {
        assertEquals(
            "皮肤空格",
            BaseKeyboard.resolveSpaceLabelText(
                composing = false,
                confirmText = "选定",
                skinText = "皮肤空格",
                fallback = "万象",
            ),
        )
        assertEquals(
            "万象",
            BaseKeyboard.resolveSpaceLabelText(
                composing = false,
                confirmText = "选定",
                skinText = null,
                fallback = "万象",
            ),
        )
        assertEquals(
            "万象",
            BaseKeyboard.resolveSpaceLabelText(
                composing = false,
                confirmText = "选定",
                skinText = "",
                fallback = "万象",
            ),
        )
    }
}
