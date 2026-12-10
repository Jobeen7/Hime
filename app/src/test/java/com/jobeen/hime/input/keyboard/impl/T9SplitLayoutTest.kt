// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.skin.layout.SplitConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 九键分体布局（§3.2-19）：数字半与字母半拼成一行链，中缝对调并记住。
 * 纯函数单测；双半渲染与中缝按钮点按须真机验收，列为未核实。
 */
class T9SplitLayoutTest {

    private val variant = KeyDef.Appearance.Variant.Normal

    private fun inRowKeys(row: List<KeyDef>): List<KeyDef> =
        row.filter { it.appearance.rowSpan <= 1 }

    @Test fun combineNumbersLeftByDefault() {
        val combined = T9SplitLayout.combine(
            NumberKeyboard.buildLayout(variant, splitHalf = true),
            T9Keyboard.buildLayout(variant, splitHalf = true),
            numbersRight = false,
        )
        assertEquals(4, combined.rows.size)
        // 合树后底行 7 键：14 项「%」键加入（分体时「返回」已去掉）。
        assertEquals(listOf(4, 4, 4, 7), combined.rowBreaks)
        // 左半第一行以数字 1 开头（侧栏是跨行键，不计入行内键）。
        assertEquals(KeyIds.Number.NUM_KEY_1, inRowKeys(combined.rows[0]).first().id)
        // 左半第四行以符号键开头。
        assertEquals(KeyIds.Number.NUM_SYMBOL, inRowKeys(combined.rows[3]).first().id)
    }

    @Test fun combineNumbersRightWhenSwapped() {
        val combined = T9SplitLayout.combine(
            NumberKeyboard.buildLayout(variant, splitHalf = true),
            T9Keyboard.buildLayout(variant, splitHalf = true),
            numbersRight = true,
        )
        // 左半是九键半：行内键为分词、2、3、退格（分词键保留，不随分体去掉），
        // 第 2 行回车跨行不计入行内键，第 3 行「123」切换键已去掉。
        assertEquals(listOf(4, 4, 3, 3), combined.rowBreaks)
        // 左半第一行以分词键开头，数字半在右（数字 1 是右半第一行首键，左半 4 键后）。
        assertEquals(KeyIds.T9.T9_SEGMENT, inRowKeys(combined.rows[0]).first().id)
        assertEquals(KeyIds.Number.NUM_KEY_1, inRowKeys(combined.rows[0])[4].id)
    }

    @Test fun combineDropsUselessSwitchKeys() {
        val combined = T9SplitLayout.combine(
            NumberKeyboard.buildLayout(variant, splitHalf = true),
            T9Keyboard.buildLayout(variant, splitHalf = true),
            numbersRight = false,
        )
        val ids = combined.rows.flatten().mapNotNull { it.id }
        // 拆开后「返回」回九键没用、「123」切数字没用（另一半就在旁边）。
        assertFalse(ids.contains(KeyIds.Number.NUM_RESUME))
        assertFalse(ids.contains(KeyIds.T9.T9_LAYOUT_NUMBER))
    }

    @Test fun combineKeepsExactlyOneSidePanel() {
        val combined = T9SplitLayout.combine(
            NumberKeyboard.buildLayout(variant, splitHalf = true),
            T9Keyboard.buildLayout(variant, splitHalf = true),
            numbersRight = false,
        )
        val panels = combined.rows.flatten()
            .count { it.appearance is KeyDef.Appearance.SidePannel }
        // 数字半的侧栏去掉，只留九键半那一个（行链里恒放最左）。
        assertEquals(1, panels)
    }

    @Test fun combineWidensZeroAndSpaceIntoFreedSlots() {
        val combined = T9SplitLayout.combine(
            NumberKeyboard.buildLayout(variant, splitHalf = true),
            T9Keyboard.buildLayout(variant, splitHalf = true),
            numbersRight = false,
        )
        val all = combined.rows.flatten()
        val zero = all.first { it.id == KeyIds.Number.NUM_KEY_0 }
        val space = all.first { it.id == KeyIds.T9.T9_SPACE }
        // 「返回」0.15 让给 0，「123」0.15 让给空格。
        // 合树口径：14 项「%」键已先从 0 扣走 0.10（0.20333→0.10333），
        // 故分体时 0 = 0.10333 + 0.15 = 0.25333（行宽账仍恰为 1.0）。
        assertEquals(0.25333f, zero.appearance.percentWidth, 0.001f)
        assertEquals(0.56f, space.appearance.percentWidth, 0.001f)
    }

    @Test fun splitConfigurationIsAlwaysWithRowBreaks() {
        // 拆点取合树后实际值（底行 7 键，见 combineNumbersLeftByDefault）。
        val cfg = T9SplitLayout.splitConfiguration(listOf(4, 4, 4, 7))
        assertEquals(SplitConfiguration.Activation.ALWAYS, cfg.activation)
        assertEquals(listOf(4, 4, 4, 7), cfg.rowBreaks)
        // 拆点落在每行键数内，校验通过。
        cfg.validate(listOf(7, 8, 7, 9))
    }

    @Test fun nonSplitLayoutsKeepSwitchKeys() {
        // 未分体时出厂布局不变：两个切换键都在。
        val numbers = NumberKeyboard.buildLayout(variant)
        val t9 = T9Keyboard.buildLayout(variant)
        assertTrue(numbers.flatten().mapNotNull { it.id }.contains(KeyIds.Number.NUM_RESUME))
        assertTrue(t9.flatten().mapNotNull { it.id }.contains(KeyIds.T9.T9_LAYOUT_NUMBER))
    }

    @Test fun combineMismatchedRowCountsThrows() {
        // SF-09 的崩溃根因：两半行数失配时 combine 的 require 直接抛；
        // 生产入口不得直调 combine，必须经 splitLayoutOrFallback 回落。
        val numbers = NumberKeyboard.buildLayout(variant, splitHalf = true).dropLast(1)
        val t9 = T9Keyboard.buildLayout(variant, splitHalf = true)
        try {
            T9SplitLayout.combine(numbers, t9, numbersRight = false)
            fail("行数失配时 combine 必须抛 IllegalArgumentException")
        } catch (ex: IllegalArgumentException) {
            assertTrue(ex.message?.contains("same row count") == true)
        }
    }

    @Test fun splitOrFallbackReturnsSplitRowsWhenCombineSucceeds() {
        // KeyDef 是普通类、无结构 equals：整行 assertEquals 只比引用，
        // 两次 combine 永远不等——按 id／宽度逐项比（与本文件既有风格一致）。
        val rows = T9Keyboard.splitLayoutOrFallback(variant, numbersRight = false)
        val expected = T9SplitLayout.combine(variant, false).rows
        assertEquals(expected.map { it.map { def -> def.id } }, rows.map { it.map { def -> def.id } })
        assertEquals(
            expected.flatten().map { it.appearance.percentWidth },
            rows.flatten().map { it.appearance.percentWidth },
        )
    }

    @Test fun splitOrFallbackFallsBackToNonSplitLayoutWhenCombineThrows() {
        // 行数失配时回落非分体布局、不崩：与正常出厂布局逐行一致（id／宽度）。
        val rows = T9Keyboard.splitLayoutOrFallback(variant, numbersRight = false) { _, _ ->
            throw IllegalArgumentException("t9 split halves must have the same row count")
        }
        val expected = T9Keyboard.buildLayout(variant)
        assertEquals(expected.map { it.map { def -> def.id } }, rows.map { it.map { def -> def.id } })
        assertEquals(
            expected.flatten().map { it.appearance.percentWidth },
            rows.flatten().map { it.appearance.percentWidth },
        )
    }
}
