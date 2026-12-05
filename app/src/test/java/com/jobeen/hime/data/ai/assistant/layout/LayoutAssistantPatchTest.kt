/* SPDX-License-Identifier: Apache-2.0 */

package com.jobeen.hime.data.ai.assistant.layout

import com.jobeen.hime.skin.model.SkinAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 布局补丁测试（来源 LayoutAssistantPatchTest 的 Hime 版）。
 *
 * 来源在另一输入法的 LayoutDocument 上测键类型／macro／layer／
 * 文本编辑网格；Hime 没有那套模型，同一批安全口径改在 Hime
 * 模型上测：操作原子性、字段白名单、动作白名单、行宽和与
 * 点按必填（LayoutEditorValidator 的既有口径）、新键均分、
 * 同位替换保身份、高度域。
 */
class LayoutAssistantPatchTest {

    @Test
    fun failedBatchIsAtomic() {
        val base = twoRowModel()
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                base,
                opsJson(
                    """{"type":"update_key","row":0,"column":0,"set":{"label":"x"}}""",
                    """{"type":"update_key","row":0,"column":0,"set":{"bogus":1}}""",
                ),
            )
        }
        // 补丁是纯函数：失败时原模型对象本身未被改动。
        assertEquals("a", base.rows[0][0].label)
    }

    @Test
    fun updateKeyChangesLabelWidthAndAction() {
        val result = LayoutAssistantPatch.apply(
            twoRowModel(),
            opsJson(
                """{"type":"update_key","row":0,"column":0,"set":{
                    "label":"A",
                    "tap":{"kind":"text","value":"A"},
                    "swipeUp":{"kind":"command","action":"delete"}
                }}""",
            ),
        )
        val key = result.model.rows[0][0]
        assertEquals("A", key.label)
        assertEquals(SkinAction.Text("A"), key.tap)
        assertEquals(
            SkinAction.Command(com.jobeen.hime.skin.model.WhitelistAction.DELETE),
            key.swipeUp,
        )
        assertEquals("b", result.model.rows[0][1].label)
        assertTrue(result.changes.single().startsWith("update_key: row 1, key 1"))
    }

    @Test
    fun updateKeyRemoveClearsSlot() {
        val base = testModel(
            listOf(
                listOf(
                    testKey("a").copy(swipeUp = SkinAction.Command(com.jobeen.hime.skin.model.WhitelistAction.SPACE)),
                    testKey("b"),
                ),
            ),
        )
        val result = LayoutAssistantPatch.apply(
            base,
            opsJson("""{"type":"update_key","row":0,"column":0,"remove":["swipeUp"]}"""),
        )
        assertEquals(null, result.model.rows[0][0].swipeUp)
    }

    @Test
    fun insertKeyWithoutWidthEqualizesRow() {
        val result = LayoutAssistantPatch.apply(
            twoRowModel(),
            opsJson("""{"type":"insert_key","row":0,"column":2,"key":{"label":"d","tap":{"kind":"text","value":"d"}}}"""),
        )
        val row = result.model.rows[0]
        assertEquals(listOf("a", "b", "d"), row.map { it.label })
        assertEquals(1.0, row.sumOf { it.widthWeight }, 1e-9)
        assertTrue(row.all { it.widthWeight > 0.0 && it.widthWeight <= 1.0 })
    }

    @Test
    fun insertKeyWithWidthKeepsOtherWidths() {
        val base = testModel(listOf(listOf(testKey("a", width = 0.4), testKey("b", width = 0.4))))
        val result = LayoutAssistantPatch.apply(
            base,
            opsJson(
                """{"type":"insert_key","row":0,"column":2,"key":{
                    "label":"z","width":0.2,"tap":{"kind":"text","value":"z"}}}""",
            ),
        )
        assertEquals(listOf(0.4, 0.4, 0.2), result.model.rows[0].map { it.widthWeight })
        // 行已满时再插显式宽度会使行宽和超 1.0，整批拒绝。
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                twoRowModel(),
                opsJson(
                    """{"type":"insert_key","row":1,"column":0,"key":{
                        "label":"z","width":0.25,"tap":{"kind":"text","value":"z"}}}""",
                ),
            )
        }
    }

    @Test
    fun deleteAndMoveKeyWithinRow() {
        val deleted = LayoutAssistantPatch.apply(
            twoRowModel(),
            opsJson("""{"type":"delete_key","row":0,"column":1}"""),
        )
        assertEquals(listOf("a"), deleted.model.rows[0].map { it.label })
        val moved = LayoutAssistantPatch.apply(
            twoRowModel(),
            opsJson("""{"type":"move_key","fromRow":0,"fromColumn":0,"toRow":0,"toColumn":1}"""),
        )
        assertEquals(listOf("b", "a"), moved.model.rows[0].map { it.label })
        assertEquals(
            twoRowModel().rows[0][0].stableId,
            moved.model.rows[0][1].stableId,
        )
    }

    @Test
    fun crossRowMoveThatBreaksRowSumIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                twoRowModel(),
                opsJson("""{"type":"move_key","fromRow":0,"fromColumn":0,"toRow":1,"toColumn":1}"""),
            )
        }
    }

    @Test
    fun replaceRowKeepsStableIdsAtSamePositions() {
        val base = twoRowModel()
        val firstId = base.rows[0][0].stableId
        val result = LayoutAssistantPatch.apply(
            base,
            opsJson(
                """{"type":"replace_row","row":0,"keys":[
                    {"label":"A","tap":{"kind":"text","value":"A"}},
                    {"label":"b","tap":{"kind":"text","value":"b"}}
                ]}""",
            ),
        )
        assertEquals(listOf("A", "b"), result.model.rows[0].map { it.label })
        assertEquals(firstId, result.model.rows[0][0].stableId)
    }

    @Test
    fun insertDeleteAndReplaceRows() {
        val inserted = LayoutAssistantPatch.apply(
            twoRowModel(),
            opsJson(
                """{"type":"insert_row","row":1,"keys":[
                    {"label":"x","tap":{"kind":"text","value":"x"}}
                ]}""",
            ),
        )
        assertEquals(3, inserted.model.rows.size)
        assertEquals(listOf("x"), inserted.model.rows[1].map { it.label })
        val deleted = LayoutAssistantPatch.apply(
            twoRowModel(),
            opsJson("""{"type":"delete_row","row":1}"""),
        )
        assertEquals(1, deleted.model.rows.size)
        val replaced = LayoutAssistantPatch.apply(
            twoRowModel(),
            opsJson(
                """{"type":"replace_rows","rows":[
                    [{"label":"q","tap":{"kind":"text","value":"q"}}]
                ]}""",
            ),
        )
        assertEquals(listOf(listOf("q")), replaced.model.rows.map { row -> row.map { it.label } })
    }

    @Test
    fun setHeightPortraitOnlyAndInRange() {
        val set = LayoutAssistantPatch.apply(
            twoRowModel(),
            opsJson("""{"type":"set_height","orientation":"portrait","value":120}"""),
        )
        assertEquals(120.0, set.model.heightPercent)
        val cleared = LayoutAssistantPatch.apply(
            set.model,
            opsJson("""{"type":"set_height","orientation":"portrait","value":null}"""),
        )
        assertEquals(null, cleared.model.heightPercent)
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                twoRowModel(),
                opsJson("""{"type":"set_height","orientation":"landscape","value":120}"""),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                twoRowModel(),
                opsJson("""{"type":"set_height","orientation":"portrait","value":49}"""),
            )
        }
    }

    @Test
    fun unknownFieldsOpsAndActionsAreRejected() {
        val base = twoRowModel()
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                base,
                opsJson("""{"type":"update_key","row":0,"column":0,"set":{"type":"AlphabetKey"}}"""),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                base,
                opsJson("""{"type":"explode","row":0}"""),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                base,
                opsJson(
                    """{"type":"update_key","row":0,"column":0,"set":{
                        "tap":{"kind":"app","id":"js.foo"}}}""",
                ),
            )
        }
    }

    @Test
    fun switchLayoutTargetsAndOpenUrlAreValidated() {
        val ok = LayoutAssistantPatch.apply(
            twoRowModel(),
            opsJson(
                """{"type":"update_key","row":0,"column":0,"set":{
                    "tap":{"kind":"command","action":"switch_layout","value":"custom:test-layout"}}}""",
            ),
        )
        assertEquals(
            SkinAction.Command(
                com.jobeen.hime.skin.model.WhitelistAction.SWITCH_LAYOUT,
                "custom:test-layout",
            ),
            ok.model.rows[0][0].tap,
        )
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                twoRowModel(),
                opsJson(
                    """{"type":"update_key","row":0,"column":0,"set":{
                        "tap":{"kind":"command","action":"switch_layout","value":"NoSuchLayout"}}}""",
                ),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                twoRowModel(),
                opsJson(
                    """{"type":"update_key","row":0,"column":0,"set":{
                        "tap":{"kind":"command","action":"open_url","value":"ftp://example.com"}}}""",
                ),
            )
        }
    }

    @Test
    fun newKeyNeedsTapOrLabelAndDefaultsTapToLabel() {
        val result = LayoutAssistantPatch.apply(
            twoRowModel(),
            opsJson("""{"type":"insert_key","row":0,"column":0,"key":{"label":"n"}}"""),
        )
        assertEquals(SkinAction.Text("n"), result.model.rows[0][0].tap)
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                twoRowModel(),
                opsJson("""{"type":"insert_key","row":0,"column":0,"key":{"label":""}}"""),
            )
        }
    }

    @Test
    fun rowWidthSumAndMissingTapAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                twoRowModel(),
                opsJson("""{"type":"update_key","row":0,"column":0,"set":{"width":0.9}}"""),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                twoRowModel(),
                opsJson("""{"type":"update_key","row":0,"column":0,"remove":["tap"]}"""),
            )
        }
    }

    @Test
    fun operationLimitsAreEnforced() {
        val base = twoRowModel()
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(base, opsJson())
        }
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                base,
                opsJson(*Array(65) { """{"type":"delete_row","row":0}""" }),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                base,
                opsJson("""{"type":"delete_row","row":0}""", """{"type":"delete_row","row":0}"""),
            )
        }
    }

    @Test
    fun combineDepthAndSendKeyCodesAreBounded() {
        val base = twoRowModel()
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                base,
                opsJson(
                    """{"type":"update_key","row":0,"column":0,"set":{
                        "tap":{"kind":"send_keys","keys":[{"code":999,"mods":[]}]}}}""",
                ),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(
                base,
                opsJson(
                    """{"type":"update_key","row":0,"column":0,"set":{
                        "tap":{"kind":"combine","actions":[
                            {"kind":"combine","actions":[
                                {"kind":"combine","actions":[
                                    {"kind":"combine","actions":[
                                        {"kind":"text","value":"x"}
                                    ]}
                                ]}
                            ]}
                        ]}}}""",
                ),
            )
        }
        // 同一 key 上的合法组合与按键序列可通过。
        val ok = LayoutAssistantPatch.apply(
            base,
            opsJson(
                """{"type":"update_key","row":0,"column":0,"set":{
                    "tap":{"kind":"combine","actions":[
                        {"kind":"text","value":"x"},
                        {"kind":"delay","ms":50}
                    ]}}}""",
            ),
        )
        assertNotEquals(base, ok.model)
    }
}
