// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.keyboard.theme.KeyboardTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.2-8 批量管理：主题多选删除＋逐个删、失败汇总（TDD：先写失败测试）。
 *
 * 只测纯函数 [ThemeStore.computeBatchDelete]：它只对传入的自定义主题
 * 列表做集合运算，不触 KeyboardThemePresets（其初始化调
 * android.graphics.Color，主机单测会抛）与 App（需 appContext），
 * 故可在主机 JVM 单测里跑。触 Presets/App 的薄包装 [ThemeStore.delete]／
 * [ThemeStore.deleteAll]（内存更新＋复用既有落盘通道）不在主机单测
 * 覆盖内，待 CI 验证。
 *
 * 口径：只删自定义主题——内置／风景／主题包主题从不在 customThemes
 * 列表里，结构上删不到；请求里找不到的 id 进失败汇总，不抛错、
 * 不中断其余删除。
 */
class ThemeStoreDeleteTest {

    private fun sampleTheme(id: String, name: String) = KeyboardTheme(
        id = id,
        name = name,
        colors = KeyboardColors.ColorScheme(
            keyBackground = 0xFF1A3F4E.toInt(),
            keyPressed = 0xFF24546A.toInt(),
            keyBorderStroke = 0xFF2F6280.toInt(),
            specialKeyBackground = 0xFF16333F.toInt(),
            specialKeyPressed = 0xFF205067.toInt(),
            specialKeyBorderStroke = 0xFF2F6280.toInt(),
            accentKeyBackground = 0xFF2EC2E6.toInt(),
            accentKeyPressed = 0xFF6BD6EF.toInt(),
            accentKeyBorderStroke = 0xFF2EC2E6.toInt(),
            keyText = 0xFFE8F6FA.toInt(),
            specialKeyText = 0xFF8FC3D4.toInt(),
            accentKeyText = 0xFF062331.toInt(),
            altText = 0xFF6FA8BC.toInt(),
            background = 0xFF0F2A33.toInt(),
            panel = KeyboardColors.ColorScheme.PanelColors(
                background = 0xFF0F2A33.toInt(),
                toolbarText = 0xFFE8F6FA.toInt(),
                toolbarActived = 0xFF2EC2E6.toInt(),
                toolbarIcon = 0xFF8FC3D4.toInt(),
                candidateBackground = 0xFF1A3F4E.toInt(),
                candidateText = 0xFFE8F6FA.toInt(),
                candidateIndex = 0xFF6FA8BC.toInt(),
                candidateDivider = 0xFF6FA8BC.toInt(),
                toolbarPressed = 0xFF24546A.toInt(),
            ),
            pinner = KeyboardColors.ColorScheme.PinnerColors(
                background = 0xFF1A3F4E.toInt(),
                textColor = 0xFFE8F6FA.toInt(),
                secondaryTextColor = 0xFF6FA8BC.toInt(),
            ),
        ),
    )

    private fun threeCustom() = listOf(
        sampleTheme("custom_a", "甲"),
        sampleTheme("custom_b", "乙"),
        sampleTheme("custom_c", "丙"),
    )

    @Test
    fun deletePresentId_removesItAndReportsDeleted() {
        val (remaining, result) = ThemeStore.computeBatchDelete(threeCustom(), listOf("custom_b"))
        assertEquals(listOf("custom_a", "custom_c"), remaining.map { it.id })
        assertEquals(listOf("custom_b"), result.deletedIds)
        assertTrue(result.notFoundIds.isEmpty())
    }

    @Test
    fun deleteAbsentId_keepsListAndReportsNotFound() {
        val (remaining, result) = ThemeStore.computeBatchDelete(threeCustom(), listOf("custom_nope"))
        assertEquals(listOf("custom_a", "custom_b", "custom_c"), remaining.map { it.id })
        assertTrue(result.deletedIds.isEmpty())
        assertEquals(listOf("custom_nope"), result.notFoundIds)
    }

    @Test
    fun deleteMixedIds_deletesPresentAndSummarizesFailures() {
        val (remaining, result) = ThemeStore.computeBatchDelete(
            threeCustom(), listOf("custom_a", "custom_missing", "custom_c"),
        )
        assertEquals(listOf("custom_b"), remaining.map { it.id })
        assertEquals(listOf("custom_a", "custom_c"), result.deletedIds)
        assertEquals(listOf("custom_missing"), result.notFoundIds)
    }

    @Test
    fun deleteDuplicateRequestedId_countsOnce() {
        val (remaining, result) = ThemeStore.computeBatchDelete(
            threeCustom(), listOf("custom_a", "custom_a"),
        )
        assertEquals(listOf("custom_b", "custom_c"), remaining.map { it.id })
        assertEquals(listOf("custom_a"), result.deletedIds)
        assertTrue(result.notFoundIds.isEmpty())
    }

    @Test
    fun deleteEmptyRequest_changesNothing() {
        val (remaining, result) = ThemeStore.computeBatchDelete(threeCustom(), emptyList())
        assertEquals(listOf("custom_a", "custom_b", "custom_c"), remaining.map { it.id })
        assertTrue(result.deletedIds.isEmpty())
        assertTrue(result.notFoundIds.isEmpty())
    }

    @Test
    fun deleteFromEmptyList_reportsAllNotFound() {
        val (remaining, result) = ThemeStore.computeBatchDelete(
            emptyList(), listOf("custom_a", "custom_b"),
        )
        assertTrue(remaining.isEmpty())
        assertTrue(result.deletedIds.isEmpty())
        assertEquals(listOf("custom_a", "custom_b"), result.notFoundIds)
    }

    @Test
    fun deleteBuiltinId_isNotFoundBecauseBuiltinsAreNeverCustom() {
        // 内置主题不在 customThemes 列表里：即使请求删内置 id，也只进
        // 失败汇总，绝不会动内置主题（结构性防护）。
        val (remaining, result) = ThemeStore.computeBatchDelete(
            threeCustom(), listOf("amoled", "light"),
        )
        assertEquals(listOf("custom_a", "custom_b", "custom_c"), remaining.map { it.id })
        assertTrue(result.deletedIds.isEmpty())
        assertEquals(listOf("amoled", "light"), result.notFoundIds)
    }

    @Test
    fun deleteKeepsOriginalOrder() {
        val (remaining, result) = ThemeStore.computeBatchDelete(
            threeCustom(), listOf("custom_c", "custom_a"),
        )
        assertEquals(listOf("custom_b"), remaining.map { it.id })
        assertEquals(listOf("custom_c", "custom_a"), result.deletedIds)
    }
}
