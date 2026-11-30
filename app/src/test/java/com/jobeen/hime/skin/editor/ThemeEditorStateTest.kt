// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.skin.library.BuiltinPreviewLayout
import com.jobeen.hime.skin.store.SkinSnapshotStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 编辑器状态机单测（施工方案 §2.3 第 3/4 条）：
 * 撤销、字号/阴影改动、导出、单键补丁隔离。
 * 需 Context 的应用/导入不在主机单测覆盖（走真机验收）。
 */
class ThemeEditorStateTest {

    @Before
    fun setUp() {
        SkinSnapshotStore.clearMemoryForTest()
    }

    @After
    fun tearDown() {
        SkinSnapshotStore.clearMemoryForTest()
    }

    private fun state() = ThemeEditorState(EditorTestFixtures.testSnapshot())

    @Test
    fun setColor_thenUndoRestores() {
        val s = state()
        val before = s.draft.currentColors()[SkinColorRoles.KEY_BACK]
        s.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        assertEquals("#FF00FF00", s.draft.currentColors()[SkinColorRoles.KEY_BACK])
        assertTrue(s.isDirty)
        assertTrue(s.canUndo)
        s.undo()
        assertEquals(before, s.draft.currentColors()[SkinColorRoles.KEY_BACK])
        assertFalse(s.isDirty)
    }

    @Test
    fun undoStack_capsAtFifty() {
        val s = state()
        repeat(60) { i ->
            s.setColor(SkinColorRoles.KEY_BACK, "#FF%06X".format(i))
        }
        assertEquals(50, s.undoDepth)
    }

    @Test
    fun sliderDrag_pushesUndoOnce() {
        val s = state()
        s.beginChange()
        s.updateStyleDirect { it.copy(typography = it.typography.copy(keySize = 24.0)) }
        s.updateStyleDirect { it.copy(typography = it.typography.copy(keySize = 26.0)) }
        s.updateStyleDirect { it.copy(typography = it.typography.copy(keySize = 28.0)) }
        assertEquals(1, s.undoDepth)
        s.undo()
        assertEquals(22.0, s.draft.style.typography.keySize!!, 0.0)
    }

    @Test
    fun switchScheme_keepsSeparateSlots() {
        val s = state()
        s.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        s.switchScheme(ThemeDraft.DARK)
        // 深色槽未改过：夹具深色 keyBackground = 0xFF2A2A2A。
        assertEquals("#FF2A2A2A", s.draft.currentColors()[SkinColorRoles.KEY_BACK])
        s.setColor(SkinColorRoles.KEY_BACK, "#FF0000FF")
        s.switchScheme(ThemeDraft.LIGHT)
        assertEquals("#FF00FF00", s.draft.currentColors()[SkinColorRoles.KEY_BACK])
    }

    @Test
    fun switchPreviewLayout_changesDefs() {
        val s = state()
        val qwerty = s.previewKeyDefs(s.previewScheme(EditorTestFixtures.testScheme()))
        s.switchPreviewLayout(BuiltinPreviewLayout.T9)
        val t9 = s.previewKeyDefs(s.previewScheme(EditorTestFixtures.testScheme()))
        assertFalse(qwerty == t9)
    }

    @Test
    fun previewScheme_appliesDraftColorsAndTextScale() {
        val s = state()
        s.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        s.updateStyle { it.copy(typography = it.typography.copy(keySize = 33.0)) }
        val scheme = s.previewScheme(EditorTestFixtures.testScheme())
        assertEquals(0xFF00FF00.toInt(), scheme.keyBackground)
        assertEquals(1.5f, scheme.keyTextScale, 0.001f)
    }

    @Test
    fun previewScheme_shadowFromDraft() {
        val s = state()
        s.setColor(SkinColorRoles.SHADOW, "#FF101010")
        s.updateStyle {
            it.copy(keycap = it.keycap.copy(shadowDp = 4.0, shadowDyDp = 2.0))
        }
        val scheme = s.previewScheme(EditorTestFixtures.testScheme())
        assertEquals(0xFF101010.toInt(), scheme.keyShadowColor)
        assertEquals(4f, scheme.keyShadowDp)
        assertEquals(2f, scheme.keyShadowDyDp)
    }

    @Test
    fun singleKeyPatch_onlyAffectsThatKey() {
        val s = state()
        val base = EditorTestFixtures.testScheme()
        val before = s.previewKeyDefs(s.previewScheme(base))
        val path = KeyLayoutGeometry.KeyPath("Qwerty", 0, 0)
        s.setKeyField(path, "face", "#FFFF0000")
        val after = s.previewKeyDefs(s.previewScheme(base))
        // 只改一键：除 (0,0) 外所有键的面色决议不变。
        for (r in before.indices) {
            for (c in before[r].indices) {
                val faceBefore = KeyFacePainter.resolveFace(s.previewScheme(base), before[r][c])
                val faceAfter = KeyFacePainter.resolveFace(s.previewScheme(base), after[r][c])
                if (r == 0 && c == 0) {
                    assertEquals(0xFFFF0000.toInt(), faceAfter.fillColor)
                } else {
                    assertEquals(faceBefore, faceAfter)
                }
            }
        }
    }

    @Test
    fun exportPatch_containsDraftChanges() {
        val s = state()
        s.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        val text = s.exportPatch("0.0.1")
        val result = SkinOverrides.validatePatchImport(text, "amoled")
        assertTrue(result is SkinOverrides.PatchImport.Ok)
        val patch = (result as SkinOverrides.PatchImport.Ok).patch
        val restored = state()
        restored.draft.applyPatchJson(patch)
        assertEquals("#FF00FF00", restored.draft.currentColors()[SkinColorRoles.KEY_BACK])
    }

    @Test
    fun resetToBaseline_clearsDraft() {
        val s = state()
        s.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        s.resetToBaseline()
        assertFalse(s.isDirty)
        // 复位本身可撤销（恢复复位前的改动），不是清空撤销栈。
        assertTrue(s.canUndo)
        s.undo()
        assertEquals("#FF00FF00", s.draft.currentColors()[SkinColorRoles.KEY_BACK])
    }

    @Test
    fun previewHeight_clampsAndResets() {
        val s = state()
        s.setPreviewHeight(10)
        assertEquals(ThemeEditorState.MIN_PREVIEW_HEIGHT_DP, s.previewHeightDp)
        s.setPreviewHeight(9999)
        assertEquals(ThemeEditorState.MAX_PREVIEW_HEIGHT_DP, s.previewHeightDp)
        s.resetPreviewHeight()
        assertEquals(ThemeEditorState.DEFAULT_PREVIEW_HEIGHT_DP, s.previewHeightDp)
    }
}
