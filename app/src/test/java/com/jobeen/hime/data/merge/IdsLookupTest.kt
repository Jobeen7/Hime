// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** E08 部件反查 IDS：IDS 解析/展开/查询（纯函数，不联网不读盘）。 */
class IdsLookupTest {

    /** 最小正确样本（IDS 均按真实拆字）：林 ⿰木木、杏 ⿱木口、森 ⿱木林→木木木。 */
    private val sampleLines = listOf(
        "林\t⿰木木",
        "杏\t⿱木口",
        "森\t⿱木林",
        "好\t⿰女子",
        "明\t⿰日月",
        "木\t木",
        "口\t口",
        "休\t⿰亻木",
        "句\t⿰口勹",
        "一\t一",
        "丨\t丨",
    )

    private fun sampleIndex(): Map<List<String>, List<String>> {
        val entries = sampleLines.mapNotNull { IdsLookup.parseIdsLine(it) }
        assertEquals(sampleLines.size, entries.size)
        return IdsLookup.buildIndex(entries)
    }

    @Test fun idsValidation() {
        assertTrue(IdsLookup.validateIds("⿰木木"))
        assertTrue(IdsLookup.validateIds("⿱木口"))
        assertTrue(IdsLookup.validateIds("木"))
        assertTrue(IdsLookup.validateIds("⿲木木木"))
        assertFalse(IdsLookup.validateIds("⿰木"))
        assertFalse(IdsLookup.validateIds("⿰木木木"))
        assertFalse(IdsLookup.validateIds(""))
        assertEquals(listOf("木", "木"), IdsLookup.decomposeIds("⿰木木"))
        assertNull(IdsLookup.decomposeIds("⿰木"))
    }

    @Test fun parseLines() {
        assertEquals(
            IdsLookup.IdsEntry("林", "⿰木木"),
            IdsLookup.parseIdsLine("林\t⿰木木"),
        )
        assertEquals(
            IdsLookup.IdsEntry("林", "⿰木木"),
            IdsLookup.parseIdsLine("U+6797 林 ⿰木木"),
        )
        assertEquals(
            IdsLookup.IdsEntry("木", "木"),
            IdsLookup.parseIdsLine("木 木"),
        )
        assertNull(IdsLookup.parseIdsLine("# 注释行"))
        assertNull(IdsLookup.parseIdsLine("林 ⿰木"))
        assertNull(IdsLookup.parseIdsLine("不是一行数据"))
    }

    @Test fun lookupExactComponents() {
        val index = sampleIndex()
        assertEquals(listOf("林"), IdsLookup.lookup("I木木", index))
        assertEquals(listOf("明"), IdsLookup.lookup("I日月", index))
        assertEquals(listOf("好"), IdsLookup.lookup("I女子", index))
        assertEquals(listOf("休"), IdsLookup.lookup("I亻木", index))
        assertEquals(listOf("句"), IdsLookup.lookup("I口勹", index))
        assertEquals(listOf("一"), IdsLookup.lookup("I一", index))
        // 森 ⿱木林 → 展开为木木木。
        assertEquals(listOf("森"), IdsLookup.lookup("I木木木", index))
        assertEquals(listOf("木"), IdsLookup.lookup("I木", index))
    }

    /**
     * 上游文本实况（ids_lv1.txt 行格式）：行内标注、多变体、笔画-only 行、
     * ⿼/⿾/⿿ 算子。2026-12-01 用真实文件全量核对：101,952 条可解析、
     * 81 行笔画-only、0 坏行。
     */
    @Test fun parseRealFormatLines() {
        // 行内标注 (.,H) 在切词前去掉。
        assertEquals(
            IdsLookup.IdsEntry("杏", "⿱木口"),
            IdsLookup.parseIdsLine("杏\t⿱木口(.,H)"),
        )
        assertEquals(
            IdsLookup.IdsEntry("七", "⿻乚一"),
            IdsLookup.parseIdsLine("七\t⿻乚一(.,T)"),
        )
        // 多变体取首个；变体间 `;` 分隔取首段。
        assertEquals(
            IdsLookup.IdsEntry("三", "⿱一二"),
            IdsLookup.parseIdsLine("三\t⿱一二\t⿱二一"),
        )
        assertEquals(
            IdsLookup.IdsEntry("丣", "⿱一⿲匚丿⿰丨コ"),
            IdsLookup.parseIdsLine("丣\t⿱一⿲匚丿⿰丨コ(.);⿱一⿲匚〢コ(s)"),
        )
        // 笔画组变体在后：取首个含算子的变体。
        assertEquals(
            IdsLookup.IdsEntry("口", "⿴〢二"),
            IdsLookup.parseIdsLine("口\t#(-丨𠃍-一z)(.);#(-𠃊𠃍z)(y);⿴〢二(q3162)"),
        )
        // 笔画-only 行：无 IDS 式，跳过（不计坏行）。
        assertNull(IdsLookup.parseIdsLine("一\t#(H)(.);{一}#(T)(t)"))
        assertFalse(IdsLookup.lineHasIdsOperator("一\t#(H)(.);{一}#(T)(t)"))
        assertFalse(IdsLookup.lineHasIdsOperator("口\t#(-丨𠃍-一z)(.)"))
        assertTrue(IdsLookup.lineHasIdsOperator("杏\t⿱木口(.,H)"))
        // ⿼ 二元、⿾/⿿ 一元。
        assertEquals(
            IdsLookup.IdsEntry("丑", "⿼ユ十"),
            IdsLookup.parseIdsLine("丑\t⿼ユ十(.)"),
        )
        assertTrue(IdsLookup.validateIds("⿱口⿾巴"))
        assertEquals(listOf("口", "巴"), IdsLookup.decomposeIds("⿱口⿾巴"))
        assertTrue(IdsLookup.validateIds("⿰虎⿿戈"))
        // `#(...)` 笔画组占一个子位。
        assertTrue(IdsLookup.validateIds("⿱丶#(㇇乀)"))
        assertEquals(listOf("丶", "#"), IdsLookup.decomposeIds("⿱丶#(㇇乀)"))
    }

    /** 读音表：上游 pinyin_readings.txt 展开（219 音节），草稿 3 处错误已纠正。 */
    @Test fun readingsTableSpotChecks() {
        // 勹是 bao 不是 gou；丨是 gun；一/丨的 heng/shu 是笔画名别名。
        assertTrue(IdsLookup.COMPONENT_READINGS["bao"]?.contains("勹") == true)
        assertTrue(IdsLookup.COMPONENT_READINGS["gou"]?.contains("句") == true)
        assertTrue(IdsLookup.COMPONENT_READINGS["gou"]?.contains("勹") != true)
        assertTrue(IdsLookup.COMPONENT_READINGS["gun"]?.contains("丨") == true)
        assertTrue(IdsLookup.STROKE_NAME_ALIASES["heng"]?.contains("一") == true)
        assertTrue(IdsLookup.STROKE_NAME_ALIASES["shu"]?.contains("丨") == true)
        // 部首变体有读音：氵 shui、扌 shou、亻 ren、犭 quan、示 shi。
        // （礻的读音确为 shi，但它在 IDS 数据里作叶部件出现 0 次，
        //  未进 ≥100 次的读音表；示是同部首的全形，已在表内。）
        assertTrue(IdsLookup.COMPONENT_READINGS["shui"]?.contains("氵") == true)
        assertTrue(IdsLookup.COMPONENT_READINGS["shou"]?.contains("扌") == true)
        assertTrue(IdsLookup.COMPONENT_READINGS["ren"]?.contains("亻") == true)
        assertTrue(IdsLookup.COMPONENT_READINGS["quan"]?.contains("犭") == true)
        assertTrue(IdsLookup.COMPONENT_READINGS["shi"]?.contains("示") == true)
        assertTrue(IdsLookup.COMPONENT_READINGS.size >= 200)
        // 混打：koubao → 口勹 → 句；heng 别名 → 一。
        val index = sampleIndex()
        assertEquals(listOf("句"), IdsLookup.lookup("Ikoubao", index))
        assertEquals(listOf("一"), IdsLookup.lookup("Iheng", index))
    }

    /**
     * 方案卡验收例写 `I木口`→林，但 IDS 拆字是 ⿱木口 = 杏、⿰木木 = 林；
     * 总控已裁决：验收例纠正为 `I木木`→林，`I木口`→杏作对照。
     * 本单测锁定正确语义。
     */
    @Test fun lookupMuKouGivesXingNotLin() {
        val index = sampleIndex()
        assertEquals(listOf("杏"), IdsLookup.lookup("I木口", index))
    }

    @Test fun lookupMixedPinyinComponents() {
        val index = sampleIndex()
        // mu → {木, 目}，与木组合命中林；mumu 全拼同样命中。
        assertEquals(listOf("林"), IdsLookup.lookup("Imu木", index))
        assertEquals(listOf("林"), IdsLookup.lookup("Imumu", index))
        assertEquals(listOf("明"), IdsLookup.lookup("Iriyue", index))
    }

    @Test fun lookupRejectsNonQueries() {
        val index = sampleIndex()
        assertTrue(IdsLookup.lookup("lin", index).isEmpty())
        assertTrue(IdsLookup.lookup("I", index).isEmpty())
        assertTrue(IdsLookup.lookup("Ixyz", index).isEmpty())
        assertTrue(IdsLookup.lookup("I木木木木木木木木木", index).isEmpty())
        assertFalse(IdsLookup.isIdsQuery("lin"))
        assertTrue(IdsLookup.isIdsQuery("I木"))
    }
}
