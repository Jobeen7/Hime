// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.1-18 九键模糊音左栏双读音（栏层合并 + 数据层 typed + 左栏规则段）。
 *
 * 口径（机制笔记 mechanism-3118-dual-reading-2026-12-08.md）：左栏把一对
 * 模糊双读音并成一个可点选项显示为 shu/su，点一次即同时取两种读音的词；
 * 不是同一个读音在列表里出现两次（索引 distinctBy + options 的 seen
 * 去重使“同读音出两次”在构造上不可能，见核验记录
 * verify-local-model-3118-2026-12-08.md）。
 *
 * 本轮未执行：机器内存不足，Gradle 跑不起来，测试由协调器后补执行。
 */
class NineKeyFuzzyRailTest {

    private fun exact(pinyin: String, code: String) =
        NineKeyFuzzyReadings.Reading(pinyin, code, near = false, typed = pinyin)

    private fun near(pinyin: String, code: String, typed: String) =
        NineKeyFuzzyReadings.Reading(pinyin, code, near = true, typed = typed)

    @Test fun shuAndSuMergeIntoOneLabeledOption() {
        // 748743 + s_sh 组：shu 带别名 su、无独立 su、标签 shu/su。
        val options = railOptions(
            listOf(exact("shu", "PGT"), near("su", "PGT", "shu"), exact("ru", "PT"))
        )
        assertEquals(listOf("shu", "ru"), options.map { it.pinyin })
        val shu = options.first()
        assertEquals(listOf("su"), shu.aliases)
        assertEquals("shu/su", shu.label)
        assertFalse(shu.near)
        assertEquals("shu", shu.spelling)
        assertTrue(shu.matches("shu"))
        assertTrue(shu.matches("su"))
        assertFalse(shu.matches("ru"))
        assertTrue(options.none { it.pinyin == "su" })
    }

    @Test fun mingMinKeepSeparateEntriesWithRealIndex() {
        // 6464 + in_ing 组：ming/ning/min/nin/mi/ni 各一次、无合并、
        // 无近音标记；单字母尾 m/n/o 同样各一次、无别名。
        val readings = NineKeyFuzzyReadings(setOf("in_ing")).readings("MGMG")
        val options = railOptions(readings)
        assertEquals(
            listOf("ming", "ning", "min", "nin", "mi", "ni", "m", "n", "o"),
            options.map { it.pinyin },
        )
        assertTrue(options.all { it.aliases.isEmpty() })
        assertTrue(options.none { it.near })
    }

    @Test fun minWithOwnExactEntryIsNotSwallowedByMing() {
        // 有独立短切分的读音不被吞：min 有三键精确项，ming 的四键
        // 近音 min 须先被精确优先去重丢掉，不得并进 ming。
        val options = railOptions(
            listOf(
                exact("ming", "MGMG"), exact("ning", "MGMG"),
                exact("min", "MGM"), exact("nin", "MGM"),
                exact("mi", "MG"), exact("ni", "MG"),
                near("min", "MGMG", "ming"),
            )
        )
        assertEquals(
            listOf("ming", "ning", "min", "nin", "mi", "ni"),
            options.map { it.pinyin },
        )
        assertTrue(options.all { it.aliases.isEmpty() })
        assertEquals(3, options.first { it.pinyin == "min" }.digitLength)
    }

    @Test fun selectedSpellingSkipsMerge() {
        // 已选拼写 + 键数不变时不合并：用户已明确选过 shu 的切分，
        // su 保持为独立近音条目。
        val options = railOptions(
            listOf(exact("shu", "PGT"), near("su", "PGT", "shu")),
            selectedSpelling = "shu",
            selectedLength = 3,
        )
        assertEquals(listOf("shu", "su"), options.map { it.pinyin })
        assertTrue(options.all { it.aliases.isEmpty() })
        assertTrue(options.first { it.pinyin == "su" }.near)
    }

    @Test fun unrelatedNearReadingWithoutExactPrimaryStaysStandalone() {
        // 无关同前缀读音不合并：qiu 的派生来源 qiu 不在栏内以精确
        // 身份出现，qiu 保持为独立近音条目，shu 不带别名。
        val options = railOptions(
            listOf(exact("shu", "PGT"), near("qiu", "PGT", "qiu"))
        )
        assertEquals(listOf("shu", "qiu"), options.map { it.pinyin })
        assertTrue(options.all { it.aliases.isEmpty() })
        assertTrue(options.first { it.pinyin == "qiu" }.near)
    }

    @Test fun nearReadingRecordsTypedSource() {
        // 数据层：近音 su（码 PGT）的 typed == "shu"；精确条目 typed == pinyin。
        val readings = NineKeyFuzzyReadings(setOf("s_sh")).readings("PGT")
        val su = readings.first { it.pinyin == "su" && it.near }
        assertEquals("shu", su.typed)
        assertEquals("PGT", su.code)
        val shu = readings.first { it.pinyin == "shu" && !it.near }
        assertEquals("shu", shu.typed)
    }

    @Test fun railAlgebraLinesKeepDeriveAndDigitStageKeepsFuzz() {
        // 补丁层：左栏规则段含 derive/ 双向、段内无 fuzz/；
        // 数字阶段仍含 fuzz/（降权不变）。
        val rail = FuzzyPatch.railAlgebraLines(setOf("s_sh"))
        assertEquals(listOf("derive/^sh/s/", "derive/^s([^h])/sh\$1/"), rail)
        assertTrue(rail.none { it.startsWith("fuzz/") })
        val digit = FuzzyPatch.algebraLines(setOf("s_sh"))
        assertEquals(listOf("fuzz/^sh/s/", "fuzz/^s([^h])/sh\$1/"), digit)
        assertTrue(FuzzyPatch.railAlgebraLines(emptySet()).isEmpty())
    }
}
