// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test

/** F04a：粤语拼音查词模型——解析/切分/候选（摘录为上游原文逐行抽取）。 */
class JyutpingLookupTest {

    private fun excerpt(): String =
        javaClass.classLoader!!.getResource("jyutping-excerpt.dict.yaml")!!.readText()

    private fun dict(): JyutpingLookup.DictData = JyutpingLookup.parseDictText(excerpt())

    @Test fun parseExcerpt() {
        val d = dict()
        // 33 字表行（唔 m/ng 各一行）+ 2 空码词组行 + 1 坏行
        assertEquals(33, d.entries.size)
        assertEquals(listOf("今日一線", "你好乞人憎啊"), d.wordOnly)
        assertEquals(1, d.skipped)
        // 权重：百分号去尾、缺省为 0
        assertEquals(100L, d.entries.first { it.word == "係" }.weight)
        assertEquals(0L, d.entries.first { it.word == "㢌" }.weight)
        assertEquals(3L, d.entries.first { it.word == "飯" }.weight)
    }

    @Test fun segmentTonelessAndToned() {
        val d = dict()
        assertEquals(listOf("gwong", "dung", "waa"), JyutpingLookup.segment("gwongdungwaa", d.syllables))
        // 声调数字去掉后同一切分（方案为無聲調）
        assertEquals(listOf("gwong", "dung", "waa"), JyutpingLookup.segment("gwong2dung1waa2", d.syllables))
        assertEquals(listOf("nei", "hou"), JyutpingLookup.segment("nei hou", d.syllables))
        assertEquals(listOf("m", "goi"), JyutpingLookup.segment("mgoi", d.syllables))
        assertEquals(listOf("ng"), JyutpingLookup.segment("ng", d.syllables))
        assertTrue(JyutpingLookup.candidates("ng", d, JyutpingLookup.buildPhraseIndex(d, d)).contains("唔"))
        assertNull(JyutpingLookup.segment("zzz", d.syllables))
        assertEquals(emptyList<String>(), JyutpingLookup.segment("", d.syllables))
        assertEquals(emptyList<String>(), JyutpingLookup.segment("  ", d.syllables))
    }

    @Test fun candidatesFromCharDict() {
        val d = dict()
        val phraseIndex = JyutpingLookup.buildPhraseIndex(d, d)
        assertTrue(JyutpingLookup.candidates("gwongdungwaa", d, phraseIndex).contains("廣東話"))
        assertTrue(JyutpingLookup.candidates("gwongdung", d, phraseIndex).contains("廣東"))
        assertTrue(JyutpingLookup.candidates("hoenggong", d, phraseIndex).contains("香港"))
        assertTrue(JyutpingLookup.candidates("neihou", d, phraseIndex).contains("你好"))
        assertTrue(JyutpingLookup.candidates("gamjat", d, phraseIndex).contains("今日"))
        assertTrue(JyutpingLookup.candidates("mgoi", d, phraseIndex).contains("唔該"))
        assertTrue(JyutpingLookup.candidates("ngo", d, phraseIndex).contains("我"))
        assertTrue(JyutpingLookup.candidates("hai", d, phraseIndex).contains("係"))
        // 声调输入同样打出
        assertTrue(JyutpingLookup.candidates("gwong2dung1waa2", d, phraseIndex).contains("廣東話"))
        // 切分失败/无匹配 → 空
        assertEquals(emptyList<String>(), JyutpingLookup.candidates("zzz", d, phraseIndex))
        assertEquals(emptyList<String>(), JyutpingLookup.candidates("", d, phraseIndex))
    }

    @Test fun phraseCodeDerivedFromCharReadings() {
        val d = dict()
        // 空码词组行由字表逐字派生（取首读；啊首读为 a，aa 是另一读音）
        assertEquals("gam jat jat sin", JyutpingLookup.derivePhraseCode("今日一線", d.singleCharReading))
        assertEquals("nei hou hat jan zang a", JyutpingLookup.derivePhraseCode("你好乞人憎啊", d.singleCharReading))
        assertNull(JyutpingLookup.derivePhraseCode("今日一線X", d.singleCharReading))
        // 派生码能查到词组候选
        val phraseIndex = JyutpingLookup.buildPhraseIndex(d, d)
        assertTrue(JyutpingLookup.candidates("gamjatjatsin", d, phraseIndex).contains("今日一線"))
        assertTrue(JyutpingLookup.candidates("nei hou hat jan zang a", d, phraseIndex).contains("你好乞人憎啊"))
    }

    @Test fun candidatesLimitAndDedup() {
        val d = dict()
        val phraseIndex = JyutpingLookup.buildPhraseIndex(d, d)
        // 单音节 "a" 只有「啊」；"aa" 只有「㢌」（最长匹配不把 aa 切成 a+a）
        assertEquals(listOf("啊"), JyutpingLookup.candidates("a", d, phraseIndex, limit = 10))
        assertEquals(listOf("㢌"), JyutpingLookup.candidates("aa", d, phraseIndex, limit = 10))
        assertEquals(1, JyutpingLookup.candidates("a", d, phraseIndex, limit = 1).size)
        assertEquals(emptyList<String>(), JyutpingLookup.candidates("a", d, phraseIndex, limit = 0))
        // 同码多词去重：gwongdungwaa 在字表只有「廣東話」一项
        val all = JyutpingLookup.candidates("gwongdungwaa", d, phraseIndex, limit = 10)
        assertEquals(all.size, all.distinct().size)
    }
}
