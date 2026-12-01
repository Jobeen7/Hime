// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.data.merge.CandidateCardLoader.Field
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** F01 候选字卡：查表二分查找、模型组装、真实资产覆盖。 */
class CandidateCardTest {

    private class FakeSource(
        private val characters: Map<String, String> = emptyMap(),
        private val phrases: Map<String, String> = emptyMap(),
        private val charReadings: Map<String, String> = emptyMap(),
        private val wubi: Map<String, String> = emptyMap(),
    ) : CandidateCardLoader.DataSource {
        override fun characterRow(character: String): String? = characters[character]
        override fun phraseReading(phrase: String): String? = phrases[phrase]
        override fun charReading(character: String): String? = charReadings[character]
        override fun wubiCode(character: String): String? = wubi[character]
    }

    private fun hanSource() = FakeSource(
        characters = mapOf(
            "汉" to "氵\t5\t氵 又\tD D T HP N",
            "语" to "讠\t9\t讠 吾\tD HZT H S HZ H S HZ H",
            "的" to "白\t8\t白 勺\tP S HZ H H P HZG D",
            "国" to "囗\t8\t囗 玉\tS HZ H H S H D H",
            "一" to "一\t1\t\t",
        ),
        phrases = mapOf("汉语" to "hàn yǔ"),
        charReadings = mapOf(
            "汉" to "hàn",
            "语" to "yǔ / yù",
            "的" to "dì / de / dī / dí",
            "国" to "guó",
            "一" to "yī / yí / yì",
        ),
        wubi = mapOf("汉" to "icy", "语" to "ygk", "的" to "r", "国" to "lgy", "一" to "ggl"),
    )

    @Test fun tableLookupHitsAndMisses() {
        // 键须按 UTF-8 字节序：汉(E6 B1 89) < 的(E7 9A 84) < 语(E8 AF AD)。
        val table = CandidateCardTable(
            "汉\tx1\n的\tx2\n语\tx3\n".encodeToByteArray(),
        )
        assertEquals("x1", table.lookup("汉"))
        assertEquals("x2", table.lookup("的"))
        assertEquals("x3", table.lookup("语"))
        assertNull(table.lookup("国"))
        assertNull(table.lookup("汉字"))
        assertNull(table.lookup(""))
    }

    @Test fun tableLookupAsciiRows() {
        val table = CandidateCardTable("a\t1\nb\t2\nc\t3\n".encodeToByteArray())
        assertEquals("1", table.lookup("a"))
        assertEquals("3", table.lookup("c"))
        assertNull(table.lookup("d"))
    }

    @Test fun singleCharCardHasAllSevenFields() {
        val card = CandidateCardLoader.load(hanSource(), "汉")!!
        assertEquals("汉", card.text)
        assertEquals("hàn", card.phraseReading)
        assertEquals("icy", card.wubiCode)
        assertEquals(1, card.characters.size)
        val rows = card.characters[0].rows().associate { it.field to it.value }
        assertEquals("hàn", rows[Field.READING])
        assertEquals("氵", rows[Field.RADICAL])
        assertEquals("5", rows[Field.STROKES])
        assertEquals("氵 又", rows[Field.PARTS])
        assertEquals("丶丶㇀㇇㇏", rows[Field.STROKE_ORDER])
        assertEquals("U+6C49 · 中日韩统一表意文字", rows[Field.UNICODE])
        assertEquals("icy", rows[Field.WUBI])
    }

    @Test fun polyphonicSingleCharShowsAllReadings() {
        val card = CandidateCardLoader.load(hanSource(), "的")!!
        assertEquals("dì / de / dī / dí", card.phraseReading)
        val rows = card.characters[0].rows().associate { it.field to it.value }
        assertEquals("dì / de / dī / dí", rows[Field.READING])
        assertEquals("r", rows[Field.WUBI])
    }

    @Test fun phraseCardUsesPhraseReading() {
        val card = CandidateCardLoader.load(hanSource(), "汉语")!!
        assertEquals("hàn yǔ", card.phraseReading)
        assertEquals(2, card.characters.size)
        assertEquals("hàn", card.characters[0].reading)
        assertEquals("yǔ", card.characters[1].reading)
        assertEquals("icy ygk", card.wubiCode)
    }

    @Test fun emptyPartsAndStrokeOrderShowDash() {
        val card = CandidateCardLoader.load(hanSource(), "一")!!
        val rows = card.characters[0].rows().associate { it.field to it.value }
        assertEquals("一", rows[Field.RADICAL])
        assertEquals("1", rows[Field.STROKES])
        assertEquals(CandidateCardLoader.NO_DATA, rows[Field.PARTS])
        assertEquals(CandidateCardLoader.NO_DATA, rows[Field.STROKE_ORDER])
        assertEquals("U+4E00 · 中日韩统一表意文字", rows[Field.UNICODE])
    }

    @Test fun nonHanHasNoCard() {
        assertNull(CandidateCardLoader.load(hanSource(), "abc"))
        assertNull(CandidateCardLoader.load(hanSource(), "123"))
        assertNull(CandidateCardLoader.load(hanSource(), ""))
        assertNull(CandidateCardLoader.load(hanSource(), "   "))
    }

    @Test fun unicodeDescriptionBlocks() {
        assertEquals(
            "U+6C49 · 中日韩统一表意文字",
            CandidateCardLoader.unicodeDescription(0x6C49),
        )
        assertEquals(
            "U+20000 · 中日韩统一表意文字扩展B区",
            CandidateCardLoader.unicodeDescription(0x20000),
        )
        assertTrue(CandidateCardLoader.unicodeDescription('A'.code).startsWith("U+0041 · "))
    }

    @Test fun realAssetTablesCoverCommonChars() {
        // 真实资产文件断言：以仓库内实际拷入的表为准；换工作目录跑单测
        // 时文件不可见则跳过（不谎报失败）。
        val dir = File("src/main/assets/candidate-card")
        val characters = File(dir, "characters.tsv")
        val phrases = File(dir, "phrase-pinyin.tsv")
        val charPinyin = File(dir, "char-pinyin.tsv")
        val wubi = File(dir, "wubi.tsv")
        assumeTrue(characters.exists() && phrases.exists() && charPinyin.exists() && wubi.exists())
        val source = object : CandidateCardLoader.DataSource {
            private val charactersTable = CandidateCardTable(characters.readBytes())
            private val phrasesTable = CandidateCardTable(phrases.readBytes())
            private val charTable = CandidateCardTable(charPinyin.readBytes())
            private val wubiTable = CandidateCardTable(wubi.readBytes())
            override fun characterRow(character: String) = charactersTable.lookup(character)
            override fun phraseReading(phrase: String) = phrasesTable.lookup(phrase)
            override fun charReading(character: String) = charTable.lookup(character)
            override fun wubiCode(character: String) = wubiTable.lookup(character)
        }
        for (ch in listOf("汉", "语", "的", "国")) {
            val card = CandidateCardLoader.load(source, ch)
                ?: throw AssertionError("$ch 应有字卡")
            val rows = card.characters[0].rows().associate { it.field to it.value }
            for (field in Field.entries) {
                assertTrue(
                    "$ch 的 $field 不应为空数据，实际=${rows[field]}",
                    rows[field] != CandidateCardLoader.NO_DATA,
                )
            }
        }
        val phraseCard = CandidateCardLoader.load(source, "汉语")!!
        assertEquals("hàn yǔ", phraseCard.phraseReading)
    }
}
