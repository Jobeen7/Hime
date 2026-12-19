// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.layout

import com.jobeen.hime.skin.model.SkinAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 布局编辑器侧栏键检查器草稿操作（皮肤第一批 C 组）：整页预览点选
 * 侧栏键后可改/移/删，stableId 不变、非法操作拒绝。
 */
class LayoutAuxEditorDraftTest {

    private fun key(id: String, label: String) = LayoutKeyModel(
        stableId = id, label = label, widthWeight = 0.1,
        rowSpan = 1, alignSpanEnd = false,
        tap = SkinAction.Text(label),
        swipeUp = null, swipeDown = null, longPress = null,
    )

    private fun draft() = LayoutEditorDraft(
        LayoutModel(
            layoutId = "t14",
            name = "14键",
            rows = listOf(listOf(key("k1", "a"))),
            auxBar = AuxBar(
                position = AuxBar.POSITION_LEFT,
                sizePercent = 12.0,
                keys = listOf(key("aux0", "，"), key("aux1", "。")),
            ),
        ),
    )

    @Test
    fun updateAuxKey_replacesKeepingStableId() {
        val updated = draft().updateAuxKey(0, key("aux0", "、"))
        assertEquals("、", updated!!.model.auxBar!!.keys[0].label)
        // stableId 不符拒绝（身份与坐标分离，防串键）。
        assertNull(draft().updateAuxKey(0, key("aux9", "、")))
        assertNull(draft().updateAuxKey(5, key("aux0", "、")))
    }

    @Test
    fun moveAndRemoveAuxKey() {
        val moved = draft().moveAuxKey(0, 1)
        assertEquals(listOf("aux1", "aux0"), moved!!.model.auxBar!!.keys.map { it.stableId })
        assertNull(draft().moveAuxKey(0, -1))
        val removed = draft().removeAuxKey(1)
        assertEquals(listOf("aux0"), removed!!.model.auxBar!!.keys.map { it.stableId })
        // 删到最后一键拒绝（栏不留空壳）。
        assertNull(removed.removeAuxKey(0))
    }

    @Test
    fun noAuxBar_opsRejected() {
        val plain = LayoutEditorDraft(
            LayoutModel(layoutId = "x", name = "x", rows = listOf(listOf(key("k1", "a")))),
        )
        assertNull(plain.updateAuxKey(0, key("aux0", "、")))
        assertNull(plain.moveAuxKey(0, 1))
        assertNull(plain.removeAuxKey(0))
    }
}
