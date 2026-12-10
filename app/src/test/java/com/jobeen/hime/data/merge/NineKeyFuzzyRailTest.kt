// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.base.util.PinYinUtil
import com.jobeen.hime.engine.data.CandidatePinYin
import com.jobeen.hime.engine.rime.host.applyRailOptions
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

    // ── §3.1-18 收尾：UI 接线（左栏显示合并项）──

    @Test fun t9RailOptionsMergeShuSu() {
        // 748743 + s_sh 组：左栏把 shu/su 并成一项（机制笔记例）。
        val options = PinYinUtil.possibleT9RailOptions("748743", setOf("s_sh"))
        val shu = options.first { it.pinyin == "shu" }
        assertEquals(listOf("su"), shu.aliases)
        assertEquals("shu/su", shu.label)
        assertEquals("shu", shu.spelling)
        assertTrue(options.none { it.pinyin == "su" })
    }

    @Test fun t9RailOptionsEmptyGroups() {
        assertTrue(PinYinUtil.possibleT9RailOptions("748743", emptySet()).isEmpty())
        assertTrue(PinYinUtil.possibleT9RailOptions("", setOf("s_sh")).isEmpty())
    }

    @Test fun applyRailOptionsKeepsLabelAndMainSpelling() {
        // 合并项显示标签 shu/su、点选只送主读音 shu；su 不再单列。
        val plain = listOf(
            CandidatePinYin("shu", "748", 0),
            CandidatePinYin("su", "748", 0),
            CandidatePinYin("ru", "74", 0),
        )
        val options = railOptions(
            listOf(exact("shu", "PGT"), near("su", "PGT", "shu"), exact("ru", "PT"))
        )
        val merged = applyRailOptions(plain, options)
        assertEquals(listOf("shu", "ru"), merged.map { it.pinYin })
        assertEquals("shu/su", merged.first().label)
        assertEquals("748", merged.first().raw)
        assertEquals(0, merged.first().position)
        assertEquals("ru", merged[1].label)
    }

    @Test fun applyRailOptionsEmptyOptionsReturnsPlain() {
        val plain = listOf(CandidatePinYin("shu", "748", 0))
        assertEquals(plain, applyRailOptions(plain, emptyList()))
    }

    @Test fun applyRailOptionsDropsUnknownSpelling() {
        // 主读音在 plain 里找不到时跳过；全部跳过回落到 plain（旧行为）。
        val plain = listOf(CandidatePinYin("shu", "748", 0))
        val options = listOf(SyllableOption("zzz", 3, "zzz", false))
        assertEquals(plain, applyRailOptions(plain, options))
    }

    @Test fun applyRailOptionsDuplicateSpellingKeepsFirst() {
        // F15：plain 里同读音重复时取首条（associateBy 是末胜，会丢首条
        // 的 raw/position）；当前 possibleCombinations 产出的 plain 读音
        // 唯一，实际撞不上，本例是防御性钉子。
        val plain = listOf(
            CandidatePinYin("shu", "first-raw", 0),
            CandidatePinYin("shu", "second-raw", 1),
            CandidatePinYin("ru", "ru-raw", 2),
        )
        val options = listOf(
            SyllableOption("shu", 6, "shu", false),
            SyllableOption("ru", 2, "ru", false),
        )
        val merged = applyRailOptions(plain, options)
        assertEquals(listOf("shu", "ru"), merged.map { it.pinYin })
        assertEquals("first-raw", merged[0].raw)
        assertEquals(0, merged[0].position)
        assertEquals("ru-raw", merged[1].raw)
    }

    // ── §3.1-18 收尾：规则落盘（锚定 derive/ + xlit）──

    @Test fun railDerivedLinesAnchorsCompleteSyllables() {
        // 补丁层（机制笔记测试计划 3）：左栏规则段含锚定的 derive/ 双向、
        // 段内无 fuzz/；末尾 xlit 把带圈字母换回。
        val rail = FuzzyPatch.railDerivedLines(setOf("s_sh"))
        assertTrue(rail.contains("derive/^(shu)\$/ⓢⓤ/"))
        assertTrue(rail.contains("derive/^(su)\$/ⓢⓗⓤ/"))
        assertTrue(rail.none { it.startsWith("fuzz/") })
        val xlit = rail.last()
        assertTrue(xlit.startsWith("xlit/"))
        assertTrue(xlit.endsWith("/abcdefghijklmnopqrstuvwxyz/"))
        val circled = xlit.removePrefix("xlit/").substringBefore("/")
        assertEquals(26, circled.length)
        assertTrue(circled.none { it in 'a'..'z' })
    }

    @Test fun railDerivedLinesEmptyGroups() {
        assertTrue(FuzzyPatch.railDerivedLines(emptySet()).isEmpty())
    }

    @Test fun blockIncludesRailRulesAndKeepsDigitFuzz() {
        val block = FuzzyPatch.block(setOf("s_sh"))
        assertTrue(block.contains("derive/^(shu)\$/"))
        assertTrue(block.contains("xlit/"))
        assertTrue(block.contains("fuzz/^sh/s/"))
    }

    @Test fun applyToCustomYamlRailIdempotent() {
        // 重复写补丁不叠加：xlit 与 shu 规则各恰好一次。
        val once = FuzzyPatch.applyToCustomYaml(null, setOf("s_sh"))
        val twice = FuzzyPatch.applyToCustomYaml(once, setOf("s_sh"))
        assertTrue(twice.contains("derive/^(shu)\$/"))
        assertEquals(1, twice.split("xlit/").size - 1)
        assertEquals(1, twice.split("derive/^(shu)\$/").size - 1)
    }
}
