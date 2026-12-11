// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.editor.SkinOverrides
import com.jobeen.hime.skin.store.SkinSnapshotStore
import java.io.File
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * M-U7 守门（决定书 §6 守门测试原案）：编辑器改模糊／亮度值后应用，
 * 覆盖层文件含该值；快照投影进方案的 `backgroundBlurRadiusDp`／
 * `backgroundBrightness` 等于新值；未指定时回落基线，越界值钳制。
 */
class ThemeEditorBlurTest {

    @Before
    fun setUp() {
        SkinSnapshotStore.clearMemoryForTest()
    }

    @After
    fun tearDown() {
        SkinSnapshotStore.clearMemoryForTest()
    }

    @Test fun draftBlur_roundTripsThroughPatchAndOverrideFile() {
        val root = tempRoot()
        try {
            val state = ThemeEditorState(EditorTestFixtures.testSnapshot())
            state.updateStyleDirect {
                it.copy(backgroundBlurRadius = 10.0, backgroundBrightness = 1.5)
            }
            val patch = state.draft.toPatchJson()
            assertEquals(10f, patch["backgroundBlurRadius"]?.jsonPrimitive?.float)
            assertEquals(1.5f, patch["backgroundBrightness"]?.jsonPrimitive?.float)
            assertTrue(SkinSnapshotStore.applyDraft(root, state.draft))
            val read = SkinOverrides.read(root, state.draft.themeId, state.draft.themeId)
            assertNotNull(read)
            assertEquals(10f, read!!["backgroundBlurRadius"]?.jsonPrimitive?.float)
            assertEquals(1.5f, read["backgroundBrightness"]?.jsonPrimitive?.float)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun snapshotColors_projectsBlurAndBrightness() {
        val base = EditorTestFixtures.testScheme(dark = false)
        val withValues = EditorTestFixtures.testSnapshot().copy(
            style = EditorTestFixtures.testStyle().copy(
                backgroundBlurRadius = 10.0,
                backgroundBrightness = 1.5,
            ),
        )
        val scheme = KeyboardColors.applySnapshotColors(base, withValues, false)
        assertEquals(10f, scheme.backgroundBlurRadiusDp, 0.001f)
        assertEquals(1.5f, scheme.backgroundBrightness, 0.001f)
        // 未指定时回落基线值。
        val fallback = KeyboardColors.applySnapshotColors(
            base, EditorTestFixtures.testSnapshot(), false,
        )
        assertEquals(base.backgroundBlurRadiusDp, fallback.backgroundBlurRadiusDp, 0.001f)
        assertEquals(base.backgroundBrightness, fallback.backgroundBrightness, 0.001f)
        // 越界值钳制（方案文档口径：模糊 0–25、亮度 0–2）。
        val clamped = KeyboardColors.applySnapshotColors(
            base,
            EditorTestFixtures.testSnapshot().copy(
                style = EditorTestFixtures.testStyle().copy(
                    backgroundBlurRadius = 99.0,
                    backgroundBrightness = 9.0,
                ),
            ),
            false,
        )
        assertEquals(25f, clamped.backgroundBlurRadiusDp, 0.001f)
        assertEquals(2f, clamped.backgroundBrightness, 0.001f)
    }

    private fun tempRoot(): File =
        File(System.getProperty("java.io.tmpdir"), "hime-blur-${System.nanoTime()}").apply { mkdirs() }
}
