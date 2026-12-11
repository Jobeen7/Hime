// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.layout

import com.jobeen.hime.R
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutEditorDraftTest {

    private fun key(
        stableId: String,
        label: String,
        width: Double,
        tap: SkinAction? = SkinAction.Text(label),
    ) = LayoutKeyModel(
        stableId = stableId,
        label = label,
        widthWeight = width,
        rowSpan = 1,
        alignSpanEnd = false,
        tap = tap,
        swipeUp = null,
        swipeDown = null,
        longPress = null,
    )

    private fun model(vararg rows: List<LayoutKeyModel>) = LayoutModel(
        layoutId = "layout-test",
        name = "测试",
        rows = rows.toList(),
    )

    // ---- 校验：行宽和 ----

    @Test fun rowSum_exactlyOne_ok() {
        val issues = LayoutEditorValidator.validate(
            model(listOf(key("a", "q", 0.5), key("b", "w", 0.5))),
        )
        assertTrue(issues.isEmpty())
    }

    @Test fun rowSum_overOne_reportedWithRowNumber() {
        val issues = LayoutEditorValidator.validate(
            model(
                listOf(key("a", "q", 0.5), key("b", "w", 0.5)),
                listOf(key("c", "a", 0.7), key("d", "s", 0.6)),
            ),
        )
        val over = issues.filter { it.code == "row_width_over" }
        assertEquals(1, over.size)
        assertEquals(1, over[0].row)
        assertEquals(R.string.layout_issue_validator_row_width_over, over[0].template)
        assertEquals(listOf(2, "1.3"), over[0].args)
        assertTrue(issues.none { it.code == "bad_width" })
    }

    @Test fun rowSum_underOne_ok() {
        val issues = LayoutEditorValidator.validate(model(listOf(key("a", "q", 0.4))))
        assertTrue(issues.isEmpty())
    }

    @Test fun badWidth_zeroAndNegative() {
        val issues = LayoutEditorValidator.validate(
            model(listOf(key("a", "q", 0.0), key("b", "w", -1.0))),
        )
        assertEquals(2, issues.count { it.code == "bad_width" })
    }

    @Test fun emptyRow_and_emptyLayout() {
        assertTrue(
            LayoutEditorValidator.validate(model(emptyList())).any { it.code == "row_empty" },
        )
        assertTrue(
            LayoutEditorValidator.validate(model().copy(rows = emptyList())).any { it.code == "layout_empty" },
        )
    }

    @Test fun duplicateStableId_rejected() {
        val issues = LayoutEditorValidator.validate(
            model(listOf(key("a", "q", 0.5), key("a", "w", 0.5))),
        )
        assertTrue(issues.any { it.code == "duplicate_stable_id" })
    }

    @Test fun missingTap_and_emptyTextTap_rejected() {
        val noTap = LayoutEditorValidator.validate(
            model(listOf(key("a", "q", 1.0, tap = null))),
        )
        assertTrue(noTap.any { it.code == "missing_tap" })
        val emptyTap = LayoutEditorValidator.validate(
            model(listOf(key("a", "", 1.0, tap = SkinAction.Text("")))),
        )
        assertTrue(emptyTap.any { it.code == "empty_tap" })
    }

    @Test fun longPress_moreThanOne_rejected() {
        val k = key("a", "q", 1.0).copy(
            longPress = listOf(SkinAction.Text("1"), SkinAction.Text("2")),
        )
        val issues = LayoutEditorValidator.validate(model(listOf(k)))
        assertTrue(issues.any { it.code == "long_press_too_many" })
    }

    @Test fun heightPercent_outOfRange_rejected() {
        val issues = LayoutEditorValidator.validate(
            model(listOf(key("a", "q", 1.0))).copy(heightPercent = 201.0),
        )
        assertTrue(issues.any { it.code == "bad_height_percent" })
        assertTrue(
            LayoutEditorValidator.validate(
                model(listOf(key("a", "q", 1.0))).copy(heightPercent = 100.0),
            ).isEmpty(),
        )
    }

    @Test fun heightTiers_outOfRange_rejected() {
        val base = model(listOf(key("a", "q", 1.0)))
        assertTrue(
            LayoutEditorValidator.validate(base.copy(heightPercentLandscape = 201.0))
                .any { it.code == "bad_height_percent" },
        )
        assertTrue(
            LayoutEditorValidator.validate(base.copy(heightPercentTablet = 10.0))
                .any { it.code == "bad_height_percent" },
        )
        assertTrue(
            LayoutEditorValidator.validate(base.copy(heightPercentTabletLandscape = Double.NaN))
                .any { it.code == "bad_height_percent" },
        )
        assertTrue(
            LayoutEditorValidator.validate(
                base.copy(
                    heightPercentLandscape = 80.0,
                    heightPercentTablet = 140.0,
                    heightPercentTabletLandscape = 120.0,
                ),
            ).isEmpty(),
        )
    }

    // ---- 草稿操作 ----

    @Test fun seeded26_rowsAre10_9_7_andLettersOnce() {
        val draft = LayoutEditorDraft.newSeeded26("layout-seed", "种子")
        assertNotNull(draft)
        val rows = draft!!.model.rows
        assertEquals(listOf(10, 9, 7), rows.map { it.size })
        val labels = rows.flatten().map { it.label }
        assertEquals(26, labels.toSet().size)
        assertEquals("abcdefghijklmnopqrstuvwxyz".map { it.toString() }.toSet(), labels.toSet())
        assertTrue(rows.flatten().all { it.widthWeight > 0 && it.widthWeight <= 1.0 })
        assertTrue(LayoutEditorValidator.validate(draft.model).isEmpty())
    }

    @Test fun moveKey_keepsStableIds_reorderOnly() {
        val draft = LayoutEditorDraft(
            model(
                listOf(key("a", "q", 0.25), key("b", "w", 0.25), key("c", "e", 0.25), key("d", "r", 0.25)),
            ),
        )
        val moved = draft.moveKey(0, 0, 3)
        assertNotNull(moved)
        assertEquals(
            listOf("b", "c", "d", "a"),
            moved!!.model.rows[0].map { it.stableId },
        )
        assertEquals(listOf("w", "e", "r", "q"), moved.model.rows[0].map { it.label })
    }

    @Test fun moveKey_outOfRange_rejected() {
        val draft = LayoutEditorDraft(model(listOf(key("a", "q", 1.0))))
        assertNull(draft.moveKey(0, 0, 5))
        assertNull(draft.moveKey(0, 3, 0))
    }

    @Test fun updateKey_cannotChangeStableId() {
        val draft = LayoutEditorDraft(model(listOf(key("a", "q", 1.0))))
        val other = key("b", "w", 1.0)
        assertNull(draft.updateKey(0, 0, other))
        assertNotNull(draft.updateKey(0, 0, key("a", "w", 0.5)))
    }

    @Test fun removeRow_lastRow_rejected() {
        val draft = LayoutEditorDraft(model(listOf(key("a", "q", 1.0))))
        assertNull(draft.removeRow(0))
        val two = LayoutEditorDraft(
            model(listOf(key("a", "q", 1.0)), listOf(key("b", "w", 1.0))),
        )
        assertNotNull(two.removeRow(0))
    }

    @Test fun rename_blank_rejected() {
        val draft = LayoutEditorDraft(model(listOf(key("a", "q", 1.0))))
        assertNull(draft.rename("  "))
        assertEquals("新名", draft.rename("新名")!!.model.name)
    }

    @Test fun withEqualWidths_keepsRowSumOne() {
        val draft = LayoutEditorDraft(
            model(listOf(key("a", "q", 0.5), key("b", "w", 0.5))),
        ).addKey(0, LayoutEditorDraft.newKey("e"))!!
        val equalized = draft.withEqualWidths(0)!!
        assertEquals(3, equalized.model.rows[0].size)
        val sum = equalized.model.rows[0].sumOf { it.widthWeight }
        assertEquals(1.0, sum, 1e-9)
        assertTrue(LayoutEditorValidator.validate(equalized.model).isEmpty())
    }

    @Test fun newKey_defaultsTextTap() {
        val k = LayoutEditorDraft.newKey("z")
        assertEquals(SkinAction.Text("z"), k.tap)
        assertEquals("z", k.label)
        assertFalse(k.stableId.isEmpty())
    }

    @Test fun setHeightPercent_outOfRange_rejected() {
        val draft = LayoutEditorDraft(model(listOf(key("a", "q", 1.0))))
        assertNull(draft.setHeightPercent(49.0))
        assertNull(draft.setHeightPercent(201.0))
        assertNotNull(draft.setHeightPercent(null))
        assertEquals(150.0, draft.setHeightPercent(150.0)!!.model.heightPercent)
    }

    @Test fun commandTap_validates() {
        val k = key("a", "⌫", 1.0, tap = SkinAction.Command(WhitelistAction.DELETE))
        assertTrue(LayoutEditorValidator.validate(model(listOf(k))).isEmpty())
    }

    @Test fun stableIds_uniqueAcrossNewKeys() {
        val ids = (1..50).map { LayoutEditorDraft.newKey("x").stableId }.toSet()
        assertEquals(50, ids.size)
        assertNotEquals(
            LayoutEditorDraft.newKey("x").stableId,
            LayoutEditorDraft.newKey("x").stableId,
        )
    }

    // E1：FMT-m22 —— 校验器补跨列区间检查。
    // 红（旧代码）：spanCol=2, spanColEnd=2 不报任何问题。
    @Test fun validator_spanRangeChecked() {
        val bad = key("a", "q", 0.5).copy(spanCol = 2, spanColEnd = 2)
        val issues = LayoutEditorValidator.validate(model(listOf(bad, key("b", "w", 0.5))))
        assertEquals(1, issues.filter { it.code == "bad_span" }.size)
        val ok = key("a", "q", 0.5).copy(spanCol = 0, spanColEnd = 1)
        assertTrue(
            LayoutEditorValidator.validate(model(listOf(ok, key("b", "w", 0.5))))
                .none { it.code == "bad_span" },
        )
    }

    // E1：FMT-m22 —— 校验器给 keyStyles 表时查悬空 styleRef；不给表时不报。
    @Test fun validator_danglingStyleRefCheckedWhenTableGiven() {
        val keyWithRef = key("a", "q", 0.5).copy(styleRef = "ghost")
        val issues = LayoutEditorValidator.validate(
            model(listOf(keyWithRef, key("b", "w", 0.5))),
            keyStyles = setOf("plain"),
        )
        assertEquals(1, issues.filter { it.code == "dangling_style_ref" }.size)
        assertTrue(
            LayoutEditorValidator.validate(model(listOf(keyWithRef, key("b", "w", 0.5))))
                .none { it.code == "dangling_style_ref" },
        )
        val live = key("a", "q", 0.5).copy(styleRef = "plain")
        assertTrue(
            LayoutEditorValidator.validate(
                model(listOf(live, key("b", "w", 0.5))),
                keyStyles = setOf("plain"),
            ).none { it.code == "dangling_style_ref" },
        )
    }
}
