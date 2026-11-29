// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 止血回归：模糊不改原串、流式布局行解析、布局转换不静默截断/小写、候选跳坏行。 */
class FuzzyConvertStopbloodTest {

    @Test fun zhuangKeptOriginal() {
        assertEquals("zhuang", FuzzySound.normalize("zhuang"))
        assertTrue(FuzzySound.candidatesFor("zhuang").contains("zuang"))
    }

    @Test fun flowLayoutParses() {
        val keys = LayoutImport.parseYaml("- {label: Q, click: q, width: 10, mie: {row: 1}}")
        assertEquals(1, keys.size)
        assertEquals("Q", keys[0].label)
        assertTrue(keys[0].value.startsWith("q"))
    }

    @Test fun convertNoSilentTruncate() {
        val long = "x".repeat(200)
        val yaml = LayoutConvert.toYaml(listOf(LayoutImport.KeyDef("A", long)))
        assertTrue(yaml.contains(long))
        val dv = LayoutConvert.toDvorak(listOf(LayoutImport.KeyDef("A", "B")))
        // 大写非空多余时保留原样而非静默小写（单字符 B 不是邻键映射键，保持原样）
        assertEquals("B", dv[0].value)
    }

    @Test fun featureCountsHonest() {
        assertEquals(14, FeatureRegistry.entries.size)
        assertTrue(FeatureRegistry.entries.any { it.status == FeatureRegistry.Status.OFFLINE })
        assertTrue(FeatureRegistry.entries.any { it.status == FeatureRegistry.Status.PREVIEW })
    }
}
