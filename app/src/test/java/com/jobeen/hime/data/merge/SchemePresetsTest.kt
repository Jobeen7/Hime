// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8 个方案预设与 SchemeIdMap 的对应刻画（基线 2026-11-29，main 43b6793）。
 * 当前约定（不改映射值）：
 * - 仅 "wanxiang" 存在显式映射：PRESET_TO_BUILTIN["wanxiang"] = DEFAULT_ID。
 * - 其余 7 个预设（雾凇/小鹤/五笔/笔画/仓颉/注音/粤语拼音）无内置
 *   schema_id 对应，严格映射返回 null，启动时回调用方传入的 fallback；
 *   这是刻画现状而非缺陷断言，新增内置映射时须先改 SchemeIdMap 再更新本表。
 * - 每个预设 ID 都必须经严格映射/启动判定成功（不抛错），启动判定在
 *   传入安全默认作 fallback 时返回内置列表中的可用项。
 */
class SchemePresetsTest {

    @Test
    fun all_eightPresets_noDuplicateIdsOrNames() {
        assertEquals(8, SchemePresets.all.size)
        val ids = SchemePresets.all.map { it.id }
        val names = SchemePresets.all.map { it.name }
        assertEquals(ids.toSet().size, ids.size)
        assertEquals(names.toSet().size, names.size)
    }

    @Test
    fun lookup_byIdAndName() {
        assertEquals("雾凇拼音", SchemePresets.byId("wusong")?.name)
        assertEquals("jyutping", SchemePresets.byName("粤语拼音")?.id)
        assertNull(SchemePresets.byId("nonexistent"))
        assertNull(SchemePresets.byName("不存在"))
    }

    @Test
    fun eachPresetId_resolvesToUsableBuiltin() {
        for (preset in SchemePresets.all) {
            val resolved = SchemeIdMap.startupTarget(
                preset.id, SchemeIdMap.BUILTIN_IDS, SchemeIdMap.DEFAULT_ID,
            )
            assertTrue(
                "预设 ${preset.id} 应落到内置列表内，实际 $resolved",
                resolved in SchemeIdMap.BUILTIN_IDS,
            )
        }
    }

    @Test
    fun mappingCorrespondence_documented() {
        // wanxiang 显式映射到安全默认
        assertEquals(SchemeIdMap.DEFAULT_ID, SchemeIdMap.mappedId("wanxiang"))
        // 其余 7 个预设当前无显式内置映射：严格映射返回 null，
        // 启动判定回调用方传入的 fallback。此为现状刻画。
        val others = SchemePresets.all.filter { it.id != "wanxiang" }
        assertEquals(7, others.size)
        for (preset in others) {
            assertNull(
                "预设 ${preset.id} 当前无显式内置映射",
                SchemeIdMap.mappedId(preset.id),
            )
            assertEquals(
                SchemeIdMap.DEFAULT_ID,
                SchemeIdMap.startupTarget(
                    preset.id, SchemeIdMap.BUILTIN_IDS, SchemeIdMap.DEFAULT_ID,
                ),
            )
        }
    }

    @Test
    fun strictMapping_neverThrows_onAllPresetIds() {
        for (preset in SchemePresets.all) {
            SchemeIdMap.mappedId(preset.id)
            assertNotNull(
                SchemeIdMap.startupTarget(preset.id, emptyList(), SchemeIdMap.DEFAULT_ID),
            )
            assertNotNull(
                SchemeIdMap.startupTarget(preset.id, listOf("wanxiang_t9"), "wanxiang_t9"),
            )
        }
    }
}
