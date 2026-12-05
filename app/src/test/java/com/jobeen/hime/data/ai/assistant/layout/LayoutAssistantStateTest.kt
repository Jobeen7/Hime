/* SPDX-License-Identifier: Apache-2.0 */

package com.jobeen.hime.data.ai.assistant.layout

import com.jobeen.hime.skin.layout.LayoutEditorDraft
import com.jobeen.hime.skin.layout.LayoutModel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 布局助手状态测试（来源 LayoutAssistantStateTest 的 Hime 版）。
 *
 * 来源对整份 LayoutDocument 做指纹；Hime 版对 LayoutModel＋
 * sourceTree 做指纹（未知节点随文件往返，必须进指纹，否则
 * 外部改动会被当成同一份源）。
 */
class LayoutAssistantStateTest {

    private fun state(
        model: LayoutModel = twoRowModel(),
        layoutId: String = "test-layout",
        selected: Pair<Int, Int>? = 0 to 0,
        orientation: String = "portrait",
        sourceTree: JsonObject? = null,
    ) = LayoutAssistantState(
        layoutId = layoutId,
        selectedKey = selected,
        orientation = orientation,
        draft = LayoutEditorDraft(model, sourceTree),
        availableLayouts = listOf("test-layout", "other-layout"),
    )

    @Test
    fun fullDocumentAndAllEditingContextParticipateInTheSourceAndFingerprint() {
        val model = twoRowModel()
        val base = state(model = model)
        val renamed = state(model = model.copy(name = "Renamed"))
        val reselected = state(model = model, selected = 1 to 0)
        val retargeted = state(layoutId = "other-layout")
        assertFalse(base.sameSource(renamed))
        assertFalse(base.sameSource(reselected))
        assertFalse(base.sameSource(retargeted))
        assertNotEquals(base.fingerprint(), renamed.fingerprint())
        assertNotEquals(base.fingerprint(), reselected.fingerprint())
        assertNotEquals(base.fingerprint(), retargeted.fingerprint())
        // 只差选键的两份状态：恢复指纹（选键置空后）相同。
        assertEquals(
            base.copy(selectedKey = null).fingerprint(),
            reselected.copy(selectedKey = null).fingerprint(),
        )
        // sourceTree 未知节点进指纹。
        val withTree = state(
            model = model,
            sourceTree = JsonObject(mapOf("custom" to JsonObject(mapOf("x" to JsonPrimitive(1))))),
        )
        assertFalse(base.sameSource(withTree))
        assertNotEquals(base.fingerprint(), withTree.fingerprint())
    }

    @Test
    fun sameTargetIgnoresOnlyTheDocument() {
        val base = state()
        val edited = state(model = twoRowModel().copy(name = "Renamed"))
        assertTrue(base.sameTarget(edited))
        assertFalse(base.sameTarget(state(selected = 1 to 0)))
        assertFalse(base.sameTarget(state(orientation = "landscape")))
    }

    @Test
    fun contextContainsActualSelectionOrientationAndSavedHeight() {
        val s = state(model = twoRowModel().copy(heightPercent = 120.0))
        val ctx = s.context()
        assertEquals("test-layout", ctx["layoutId"]?.jsonPrimitive?.content)
        assertEquals("Test", ctx["name"]?.jsonPrimitive?.content)
        assertEquals(120.0, ctx["heightPercent"]?.jsonPrimitive?.content?.toDouble())
        assertEquals("portrait", ctx["orientation"]?.jsonPrimitive?.content)
        val selected = ctx["selectedKey"]!!.jsonObject
        assertEquals(0, selected["row"]?.jsonPrimitive?.content?.toInt())
        assertEquals(0, selected["column"]?.jsonPrimitive?.content?.toInt())
        val rows = ctx["rows"]!!.jsonArray
        assertEquals(2, rows.size)
        assertEquals("a", rows[0].jsonObject["keys"]!!.jsonArray[0].jsonObject["label"]?.jsonPrimitive?.content)
        assertEquals(
            listOf("other-layout", "test-layout"),
            ctx["availableLayouts"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
    }
}
