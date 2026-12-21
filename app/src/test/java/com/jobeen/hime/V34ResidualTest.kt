// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import com.jobeen.hime.input.keyboard.impl.NumberKeyboard
import com.jobeen.hime.input.keyboard.impl.QwertyKeyboard
import com.jobeen.hime.input.keyboard.impl.T9Keyboard
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.skin.icon.IconThemeManager
import com.jobeen.hime.skin.image.SceneryKeycaps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.0.1.34 残口：底行键帽一致 + 图标包 id 残留判定。 */
class V34ResidualTest {

    @Test
    fun `bottom row function keys get scenery keycaps on qwerty t9 number`() {
        val faces = listOf(
            QwertyKeyboard.buildLayout(Variant.Accent),
            T9Keyboard.buildLayout(Variant.Accent),
        )
        for (layout in faces) {
            val bottom = layout.last().filter { it.appearance.rowSpan <= 1 }
            // 底行每键都须有键帽素材，不留深色块/红光不一致键。
            for (def in bottom) {
                assertNotNull(
                    "bottom key ${def.id} has no scenery keycap",
                    SceneryKeycaps.materialNameFor(def),
                )
            }
        }
        // ?123 = mode、!?# = period、中/英 = mode。
        val qwertyBottom = QwertyKeyboard.buildLayout(Variant.Accent).last()
        assertEquals("mode.png", SceneryKeycaps.materialNameFor(qwertyBottom[0]))
        assertEquals("period.png", SceneryKeycaps.materialNameFor(qwertyBottom[1]))
        assertEquals("mode.png", SceneryKeycaps.materialNameFor(qwertyBottom[3]))
        // 数字面底行功能键同口径：返回/符号=模式/句号键帽，
        // 逗号/句号/回车有键帽；数字与 @ 无素材（风景套只有
        // 26 字母+功能键）保持颜色键面，不假装有图。
        val numberBottom = NumberKeyboard.buildLayout(Variant.Accent).last()
        assertEquals("mode.png", SceneryKeycaps.materialNameFor(numberBottom[0]))
        assertEquals("period.png", SceneryKeycaps.materialNameFor(numberBottom[1]))
        assertEquals("comma.png", SceneryKeycaps.materialNameFor(numberBottom[2]))
        assertEquals(null, SceneryKeycaps.materialNameFor(numberBottom[3]))
        assertEquals("period.png", SceneryKeycaps.materialNameFor(numberBottom[4]))
        assertEquals(null, SceneryKeycaps.materialNameFor(numberBottom[5]))
        assertEquals("enter.png", SceneryKeycaps.materialNameFor(numberBottom[6]))
    }

    @Test
    fun `stale icon pack id cleared only when no active or bound name`() {
        assertTrue(
            IconThemeManager.shouldClearStalePackId(null, null, "icon:x"),
        )
        assertTrue(
            IconThemeManager.shouldClearStalePackId("", " ", "icon:x"),
        )
        assertFalse(
            IconThemeManager.shouldClearStalePackId("送你一朵小红花", null, "icon:x"),
        )
        assertFalse(
            IconThemeManager.shouldClearStalePackId(null, "绑定套", "icon:x"),
        )
        assertFalse(IconThemeManager.shouldClearStalePackId(null, null, null))
    }
}
