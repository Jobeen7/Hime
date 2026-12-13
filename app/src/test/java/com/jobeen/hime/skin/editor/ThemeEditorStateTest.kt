// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.compat.AppearanceJsonReader
import com.jobeen.hime.skin.library.BuiltinPreviewLayout
import com.jobeen.hime.skin.model.SkinStyle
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
    fun editorForThemeB_hasNoPatchesFromThemeA() {
        // BL-2 失败复现：A 主题改单键 → 切 B → 进 B 编辑器，
        // 草稿须无 A 补丁（否则点「应用」即把 A 补丁写进 B 覆盖层）。
        val pathQ = KeyLayoutGeometry.KeyPath("Qwerty", 0, 0)
        SkinSnapshotStore.setForTest(
            EditorTestFixtures.testSnapshot(skinId = "amoled"),
            mapOf(pathQ to mapOf("face" to "#FFFF0000")),
        )
        val stateB = ThemeEditorState(
            EditorTestFixtures.testSnapshot(skinId = "light", name = "浅色"),
        )
        assertTrue(stateB.draft.patches.isEmpty())
    }

    @Test
    fun refreshFromSnapshot_dropsPatchesFromOtherTheme() {
        val pathQ = KeyLayoutGeometry.KeyPath("Qwerty", 0, 0)
        SkinSnapshotStore.setForTest(
            EditorTestFixtures.testSnapshot(skinId = "amoled"),
            mapOf(pathQ to mapOf("face" to "#FFFF0000")),
        )
        val state = ThemeEditorState(EditorTestFixtures.testSnapshot(skinId = "amoled"))
        assertEquals(1, state.draft.patches.size)
        state.refreshFromSnapshot(
            EditorTestFixtures.testSnapshot(skinId = "light", name = "浅色"),
        )
        assertTrue(state.draft.patches.isEmpty())
    }

    @Test
    fun appliedPatches_areBaseline_notDirty_andSurviveReset() {
        // 已应用单键补丁是基线不是未保存改动：打开不脏；
        // 改色后回基线，补丁仍在且不再脏。
        val pathQ = KeyLayoutGeometry.KeyPath("Qwerty", 0, 0)
        SkinSnapshotStore.setForTest(
            EditorTestFixtures.testSnapshot(skinId = "amoled"),
            mapOf(pathQ to mapOf("face" to "#FFFF0000")),
        )
        val s = ThemeEditorState(EditorTestFixtures.testSnapshot(skinId = "amoled"))
        assertEquals(1, s.draft.patches.size)
        assertFalse("已应用补丁不应使草稿一打开就脏", s.isDirty)
        s.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        assertTrue(s.isDirty)
        s.resetToBaseline()
        assertEquals("#FFFF0000", s.draft.patches[pathQ]?.get("face"))
        assertFalse(s.isDirty)
        // 删基线补丁本身是改动，须判脏。
        s.clearKey(pathQ)
        assertTrue(s.isDirty)
    }

    @Test
    fun previewScheme_appliesAppearanceLayerAfterDraft() {
        // M-U1 守门（报告 F-UI-03 草图）：外观预设激活 + 草稿改
        // key_back_color，预览须与真机同色——外观层最后赢。
        // 草稿把键底改绿，外观层把键底定蓝：预览须为蓝。
        val s = state()
        s.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        val base = EditorTestFixtures.testScheme(dark = false)
        val appearance = SkinStyle(colors = mapOf("key" to "#FF0000FF"))
        assertEquals(0xFF0000FF.toInt(), s.previewScheme(base, appearance).keyBackground)
        // 对照：无外观层时草稿赢（分叉的前提仍在）。
        assertEquals(0xFF00FF00.toInt(), s.previewScheme(base).keyBackground)
    }

    @Test
    fun resetToBaseline_restoresDraftAndClearsDirty() {
        // M-U4：放弃/回基线入口用现成的 resetToBaseline()——草稿回到
        // 打开时状态，补丁清空，不碰盘。
        val s = state()
        val before = s.draft.currentColors()[SkinColorRoles.KEY_BACK]
        s.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        assertTrue(s.isDirty)
        s.resetToBaseline()
        assertEquals(before, s.draft.currentColors()[SkinColorRoles.KEY_BACK])
        assertFalse(s.isDirty)
    }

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
    fun importAppearance_validSkinJson_replacesWorkingStyle() {
        val s = state()
        s.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        val reason = s.importAppearance(
            """{"formatVersion":1,"id":"imp","name":"Imp",
                "variants":{"light":{"colors":{"key":"#FF112233","text":"#FF445566"}}}}""",
        )
        assertEquals(null, reason)
        // 解码器把颜色归一化为 6 位 #RRGGBB（variantColors 的 #%06X 口径）。
        assertEquals("#112233", s.draft.currentColors()[SkinColorRoles.KEY_BACK])
        assertEquals("#445566", s.draft.currentColors()[SkinColorRoles.KEY_TEXT])
        assertTrue(s.isDirty)
        // 撤销回到导入前（导入前改过的绿色还在）。
        assertTrue(s.canUndo)
        s.undo()
        assertEquals("#FF00FF00", s.draft.currentColors()[SkinColorRoles.KEY_BACK])
    }

    @Test
    fun importAppearance_unknownKeys_tolerated() {
        val s = state()
        val reason = s.importAppearance(
            """{"formatVersion":1,"id":"imp","name":"Imp","futureField":1,
                "variants":{"light":{"colors":{"key":"#FF112233"},"extra":{}},"unknownVariant":{}}}""",
        )
        assertEquals(null, reason)
        assertEquals("#112233", s.draft.currentColors()[SkinColorRoles.KEY_BACK])
    }

    @Test
    fun importAppearance_previewSchemeMatchesLiveColors() {
        // 导入的 wire 样式：预览方案与真机快照配色在颜色字段上必须一致
        // （wire 角色 → 编辑器角色的翻译若漏翻，预览与真机即分叉）。
        val json = """{"formatVersion":1,"id":"imp","name":"Imp",
            "variants":{"light":{"colors":{
              "panel":"#FF101010","key":"#FF112233","pressed":"#FF223344",
              "border":"#FF334455","control":"#FF445566","accent":"#FF556677",
              "accentText":"#FF667788","text":"#FF778899","secondaryText":"#FF8899AA"}}}}"""
        val s = state()
        assertEquals(null, s.importAppearance(json))
        val base = EditorTestFixtures.testScheme()
        val preview = s.previewScheme(base)
        val wireStyle = AppearanceJsonReader.decode(json)!!.style!!
        val live = KeyboardColors.applySnapshotColors(
            base,
            EditorTestFixtures.testSnapshot().copy(style = wireStyle),
            isDark = false,
        )
        assertEquals(live.background, preview.background)
        assertEquals(live.keyBackground, preview.keyBackground)
        assertEquals(live.keyPressed, preview.keyPressed)
        assertEquals(live.keyBorderStroke, preview.keyBorderStroke)
        assertEquals(live.specialKeyBackground, preview.specialKeyBackground)
        assertEquals(live.specialKeyPressed, preview.specialKeyPressed)
        assertEquals(live.specialKeyBorderStroke, preview.specialKeyBorderStroke)
        assertEquals(live.accentKeyBackground, preview.accentKeyBackground)
        assertEquals(live.accentKeyPressed, preview.accentKeyPressed)
        assertEquals(live.accentKeyBorderStroke, preview.accentKeyBorderStroke)
        assertEquals(live.keyText, preview.keyText)
        assertEquals(live.specialKeyText, preview.specialKeyText)
        assertEquals(live.accentKeyText, preview.accentKeyText)
        assertEquals(live.altText, preview.altText)
        assertEquals(live.panel.background, preview.panel.background)
        assertEquals(live.panel.toolbarText, preview.panel.toolbarText)
        assertEquals(live.panel.toolbarActived, preview.panel.toolbarActived)
        assertEquals(live.panel.toolbarIcon, preview.panel.toolbarIcon)
        assertEquals(live.panel.toolbarPressed, preview.panel.toolbarPressed)
        assertEquals(live.panel.candidateBackground, preview.panel.candidateBackground)
        assertEquals(live.panel.candidateText, preview.panel.candidateText)
        assertEquals(live.panel.candidateIndex, preview.panel.candidateIndex)
        assertEquals(live.panel.candidateDivider, preview.panel.candidateDivider)
        assertEquals(live.pinner.background, preview.pinner.background)
        assertEquals(live.pinner.textColor, preview.pinner.textColor)
        assertEquals(live.pinner.secondaryTextColor, preview.pinner.secondaryTextColor)
    }

    @Test
    fun importAppearance_invalidJson_rejectedAndKeepsDraft() {
        val before = state().draft.currentColors()[SkinColorRoles.KEY_BACK]
        val s = state()
        s.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        assertEquals("invalid_appearance", s.importAppearance("{not json"))
        assertEquals("invalid_appearance", s.importAppearance("""{"formatVersion":99,"id":"imp","name":"Imp","variants":{}}"""))
        assertEquals("no_style", s.importAppearance("""{"formatVersion":1,"id":"x","name":"X","input":{"schemaID":"x"},"rows":[{"keys":[{"label":"a","action":{"type":"code","value":"a"}}]}]}"""))
        assertEquals("#FF00FF00", s.draft.currentColors()[SkinColorRoles.KEY_BACK])
        // 拒收的导入不产生撤销点：栈里只有 setColor 的一次；撤销一次即回基线。
        assertTrue(s.canUndo)
        s.undo()
        assertEquals(before, s.draft.currentColors()[SkinColorRoles.KEY_BACK])
        assertFalse(s.canUndo)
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

    @Test
    fun initialScheme_darkWhenCallerResolvedDark() {
        val dark = ThemeEditorState(
            EditorTestFixtures.testSnapshot(),
            initialSchemeId = ThemeDraft.DARK,
        )
        assertEquals(ThemeDraft.DARK, dark.draft.schemeId)
        val light = ThemeEditorState(EditorTestFixtures.testSnapshot())
        assertEquals(ThemeDraft.LIGHT, light.draft.schemeId)
    }
}
