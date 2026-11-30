// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.skin.model.Keycap
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.Spacing
import com.jobeen.hime.skin.model.Typography
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 草稿单测（施工方案 §2.3 第 3 条）：
 * 配色改动/复位、单键补丁、序列化往返、撤销快照、脏标记。
 */
class ThemeDraftTest {

    private fun baseStyle() = SkinStyle(
        colors = mapOf(
            SkinColorRoles.BACK to "#FF222222",
            SkinColorRoles.KEY_BACK to "#FF333333",
        ),
        darkColors = mapOf(
            SkinColorRoles.BACK to "#FF111111",
            SkinColorRoles.KEY_BACK to "#FF222222",
        ),
        typography = Typography(keySizeSp = 22f),
        keycap = Keycap(cornerRadiusDp = 5f, borderWidthDp = 1f),
        spacing = Spacing(visualInsetXDp = 3f, visualInsetYDp = 4f),
    )

    private fun draft() = ThemeDraft(
        themeId = "amoled",
        themeName = "暗夜",
        baseStyle = baseStyle(),
    )

    @Test
    fun setColor_onlyTouchesCurrentSlot() {
        val d = draft()
        d.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        assertEquals("#FF00FF00", d.currentColors()[SkinColorRoles.KEY_BACK])
        assertEquals("#FF222222", d.style.darkColors[SkinColorRoles.KEY_BACK])
        assertTrue(d.isDirty())
        assertEquals(1L, d.revision)
    }

    @Test
    fun resetColor_restoresBaseValue() {
        val d = draft()
        d.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        d.resetColor(SkinColorRoles.KEY_BACK)
        assertEquals("#FF333333", d.currentColors()[SkinColorRoles.KEY_BACK])
        assertFalse(d.isDirty())
    }

    @Test
    fun resetColor_removesKeyAbsentFromBase() {
        val d = draft()
        d.setColor(SkinColorRoles.SHADOW, "#FF000000")
        assertTrue(d.currentColors().containsKey(SkinColorRoles.SHADOW))
        d.resetColor(SkinColorRoles.SHADOW)
        assertFalse(d.currentColors().containsKey(SkinColorRoles.SHADOW))
    }

    @Test
    fun setColor_darkSlot() {
        val d = draft().apply { schemeId = ThemeDraft.DARK }
        d.setColor(SkinColorRoles.BACK, "#FF000000")
        assertEquals("#FF000000", d.style.darkColors[SkinColorRoles.BACK])
        assertEquals("#FF222222", d.style.colors[SkinColorRoles.BACK])
    }

    @Test
    fun keyField_setRemoveClear() {
        val d = draft()
        val path = KeyLayoutGeometry.KeyPath("Qwerty", 0, 0)
        assertNull(d.keyField(path, "face"))
        assertFalse(d.hasKeyField(path, "face"))
        d.setKeyField(path, "face", "#FFFF0000")
        assertEquals("#FFFF0000", d.keyField(path, "face"))
        assertTrue(d.hasKeyField(path, "face"))
        assertTrue(d.isDirty())
        // 删除标记：值 null 但仍算覆盖。
        d.clearKeyField(path, "face")
        assertNull(d.keyField(path, "face"))
        assertTrue(d.hasKeyField(path, "face"))
        // 去掉记录：回到未覆盖。
        d.removeKeyField(path, "face")
        assertFalse(d.hasKeyField(path, "face"))
        assertFalse(d.isDirty())
    }

    @Test
    fun clearKey_removesAllFieldsOfOneKey() {
        val d = draft()
        val path = KeyLayoutGeometry.KeyPath("Qwerty", 0, 0)
        d.setKeyField(path, "face", "#FFFF0000")
        d.setKeyField(path, "text", "#FFFFFFFF")
        d.clearKey(path)
        assertFalse(d.hasKeyField(path, "face"))
        assertFalse(d.hasKeyField(path, "text"))
        assertFalse(d.isDirty())
    }

    @Test
    fun updateStyle_bumpsRevisionAndDirties() {
        val d = draft()
        d.updateStyle { it.copy(typography = it.typography.copy(keySizeSp = 26f)) }
        assertEquals(26f, d.style.typography.keySizeSp)
        assertTrue(d.isDirty())
        assertEquals(1L, d.revision)
    }

    @Test
    fun patchJson_roundTrip() {
        val d = draft()
        d.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        d.setKeyField(KeyLayoutGeometry.KeyPath("Qwerty", 1, 2), "face", "#FFFF0000")
        d.updateStyle { it.copy(keycap = it.keycap.copy(shadowDp = 4f, shadowDyDp = 2f)) }
        val json = d.toPatchJson()
        val restored = draft()
        restored.applyPatchJson(json)
        assertEquals("#FF00FF00", restored.currentColors()[SkinColorRoles.KEY_BACK])
        assertEquals(
            "#FFFF0000",
            restored.keyField(KeyLayoutGeometry.KeyPath("Qwerty", 1, 2), "face"),
        )
        assertEquals(4f, restored.style.keycap.shadowDp)
        assertEquals(2f, restored.style.keycap.shadowDyDp)
    }

    @Test
    fun snapshotRestore_roundTrip() {
        val d = draft()
        d.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        val saved = d.snapshotState()
        d.setColor(SkinColorRoles.KEY_BACK, "#FF0000FF")
        assertEquals("#FF0000FF", d.currentColors()[SkinColorRoles.KEY_BACK])
        d.restoreState(saved)
        assertEquals("#FF00FF00", d.currentColors()[SkinColorRoles.KEY_BACK])
    }

    @Test
    fun resetToBase_clearsEverything() {
        val d = draft()
        d.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        d.setKeyField(KeyLayoutGeometry.KeyPath("Qwerty", 0, 0), "face", "#FFFF0000")
        d.resetToBase()
        assertEquals("#FF333333", d.currentColors()[SkinColorRoles.KEY_BACK])
        assertFalse(d.hasPatches())
        assertFalse(d.isDirty())
    }
}
