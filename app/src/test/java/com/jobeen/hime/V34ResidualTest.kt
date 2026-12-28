// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import com.jobeen.hime.input.keyboard.impl.NumberKeyboard
import com.jobeen.hime.input.keyboard.impl.QwertyKeyboard
import com.jobeen.hime.input.keyboard.impl.T9Keyboard
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.skin.icon.IconThemeManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.0.1.34 残口：底行键帽一致 + 图标包 id 残留判定。 */
class V34ResidualTest {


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
