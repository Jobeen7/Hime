/* SPDX-License-Identifier: Apache-2.0 */

package com.jobeen.hime.data.ai.assistant.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 网格字段补丁测试（来源 LayoutAssistantTextEditingPatchTest 的 Hime 版）。
 *
 * 来源测文本编辑布局的网格坐标（column/columnSpan/rowSpan）与
 * 文本编辑键类型白名单；Hime 没有文本编辑布局，同一批口径改
 * 在 Hime 已有的网格字段上测：rowSpan／spanCol／spanColEnd
 * 的合法域、同位替换保留网格字段、非法网格整批拒绝。
 */
class LayoutAssistantTextEditingPatchTest {

    @Test
    fun gridFieldsAreValidated() {
        val ok = LayoutAssistantPatch.apply(
            twoRowModel(),
            opsJson(
                """{"type":"update_key","row":0,"column":0,"set":{
                    "rowSpan":2,"spanCol":0,"spanColEnd":2}}""",
            ),
        )
        val key = ok.model.rows[0][0]
        assertEquals(2, key.rowSpan)
        assertEquals(0, key.spanCol)
        assertEquals(2, key.spanColEnd)
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                twoRowModel(),
                opsJson("""{"type":"update_key","row":0,"column":0,"set":{"rowSpan":0}}"""),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                twoRowModel(),
                opsJson(
                    """{"type":"update_key","row":0,"column":0,"set":{
                        "spanCol":2,"spanColEnd":2}}""",
                ),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                twoRowModel(),
                opsJson(
                    """{"type":"update_key","row":0,"column":0,"set":{
                        "spanCol":3,"spanColEnd":2}}""",
                ),
            )
        }
    }

    @Test
    fun gridFieldsSurviveSamePositionReplacement() {
        val base = LayoutAssistantPatch.apply(
            twoRowModel(),
            opsJson(
                """{"type":"update_key","row":0,"column":0,"set":{
                    "rowSpan":2,"spanCol":0,"spanColEnd":2}}""",
            ),
        ).model
        val replaced = LayoutAssistantPatch.apply(
            base,
            opsJson(
                """{"type":"replace_row","row":0,"keys":[
                    {"label":"A","tap":{"kind":"text","value":"A"}},
                    {"label":"b","tap":{"kind":"text","value":"b"}}
                ]}""",
            ),
        )
        val key = replaced.model.rows[0][0]
        assertEquals("A", key.label)
        assertEquals(2, key.rowSpan)
        assertEquals(0, key.spanCol)
        assertEquals(2, key.spanColEnd)
        assertEquals(base.rows[0][0].stableId, key.stableId)
    }

    @Test
    fun gridFieldsCanBeCleared() {
        val base = LayoutAssistantPatch.apply(
            twoRowModel(),
            opsJson(
                """{"type":"update_key","row":0,"column":0,"set":{
                    "rowSpan":2,"spanCol":0,"spanColEnd":2}}""",
            ),
        ).model
        val cleared = LayoutAssistantPatch.apply(
            base,
            opsJson(
                """{"type":"update_key","row":0,"column":0,"remove":["spanCol","spanColEnd"]}""",
            ),
        )
        assertEquals(null, cleared.model.rows[0][0].spanCol)
        assertEquals(null, cleared.model.rows[0][0].spanColEnd)
        assertEquals(2, cleared.model.rows[0][0].rowSpan)
        assertTrue(cleared.changes.single().contains("spanCol"))
    }
}
