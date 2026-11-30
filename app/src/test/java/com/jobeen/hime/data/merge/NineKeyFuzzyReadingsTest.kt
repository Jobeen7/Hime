// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.base.util.PinYinUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NineKeyFuzzyReadingsTest {

    @Test fun codeOfMapsLettersToGroups() {
        // 九键组码：n→M、a→A、l→J、z→W、h→G、s→P。
        assertEquals("MAM", NineKeyFuzzyReadings.codeOf("nan"))
        assertEquals("JAM", NineKeyFuzzyReadings.codeOf("lan"))
        assertEquals("WGAM", NineKeyFuzzyReadings.codeOf("zhan"))
        assertEquals("PGAM", NineKeyFuzzyReadings.codeOf("shan"))
    }

    @Test fun optionsExactOnlyWithoutGroups() {
        val readings = NineKeyFuzzyReadings(emptySet()).options("MAM")
        assertTrue(readings.any { it.pinyin == "nan" && !it.near })
        assertTrue(readings.none { it.near })
        assertFalse(readings.any { it.pinyin == "lan" })
    }

    @Test fun optionsIncludesNearReadings() {
        // 码 MAM：精确 man/mao/nan/nao 在前（mao/nao 是 MAM 的实有精确
        // 读音，不可漏），近音 lan/lao 在后；短码段同理（ma/na/la、m/n/o/l）。
        // 档内顺序跟音节表顺序（精确在前、近音在后）。
        val readings = NineKeyFuzzyReadings(setOf("n_l")).options("MAM")
        val pinyins = readings.map { it.pinyin }
        assertEquals(
            listOf("man", "mao", "nan", "nao", "lan", "lao", "ma", "na", "la", "m", "n", "o", "l"),
            pinyins,
        )
        val lan = readings.first { it.pinyin == "lan" }
        assertTrue(lan.near)
        assertTrue(pinyins.indexOf("nan") < pinyins.indexOf("lan"))
        assertFalse(readings.first { it.pinyin == "nan" }.near)
    }

    @Test fun optionsNearIsSymmetric() {
        // 码 JAM（lan）：精确 kan/kao/lan/lao 在前（音节表顺序 kan 在首），
        // 近音 nan/nao 在后；精确 lan 在近音 nan 之前。
        val readings = NineKeyFuzzyReadings(setOf("n_l")).options("JAM")
        assertFalse(readings.first().near)
        assertTrue(readings.any { it.pinyin == "lan" && !it.near })
        assertTrue(readings.any { it.pinyin == "nan" && it.near })
        assertTrue(
            readings.indexOfFirst { it.pinyin == "lan" } <
                readings.indexOfFirst { it.pinyin == "nan" }
        )
    }

    @Test fun optionsSShPair() {
        // s_sh 组：san（PAM）↔ shan（PGAM）互为近音。
        val san = NineKeyFuzzyReadings(setOf("s_sh")).options("PAM")
        assertTrue(san.any { it.pinyin == "san" && !it.near })
        assertTrue(san.any { it.pinyin == "shan" && it.near })
        val shan = NineKeyFuzzyReadings(setOf("s_sh")).options("PGAM")
        assertTrue(shan.any { it.pinyin == "shan" && !it.near })
        assertTrue(shan.any { it.pinyin == "san" && it.near })
    }

    @Test fun optionsZZhPair() {
        // z_zh 组：zan（WAM）↔ zhan（WGAM）互为近音。
        // shan 与 zhan 不是同一组（sh↔s、zh↔z 各成一组），不互为近音。
        val zan = NineKeyFuzzyReadings(setOf("z_zh")).options("WAM")
        assertTrue(zan.any { it.pinyin == "zan" && !it.near })
        assertTrue(zan.any { it.pinyin == "zhan" && it.near })
        val zhan = NineKeyFuzzyReadings(setOf("z_zh")).options("WGAM")
        assertTrue(zhan.any { it.pinyin == "zhan" && !it.near })
        assertTrue(zhan.any { it.pinyin == "zan" && it.near })
        val shan = NineKeyFuzzyReadings(setOf("z_zh")).options("PGAM")
        assertFalse(shan.any { it.pinyin == "zhan" })
    }

    @Test fun fuzzyVariantsChainInitialThenFinal() {
        // 两段连锁：chang + c_ch + an_ang → cang / chan / can。
        assertEquals(
            setOf("cang", "chan", "can"),
            NineKeyFuzzyReadings.fuzzyVariants("chang", setOf("c_ch", "an_ang")),
        )
        assertTrue(NineKeyFuzzyReadings.fuzzyVariants("chang", emptySet()).isEmpty())
        // 派生不含原读音。
        assertFalse(
            NineKeyFuzzyReadings.fuzzyVariants("zhang", setOf("z_zh", "an_ang")).contains("zhang")
        )
    }

    @Test fun t9CombinationsAppendNearAfterExact() {
        // PinYinUtil 九键展开：无组时无近音；有 n_l 组时 lan 补在精确读音之后。
        val plain = PinYinUtil.possibleCombinations(PinYinUtil.CandidateKindT9, "626").toList()
        assertTrue(plain.contains("nan"))
        assertFalse(plain.contains("lan"))
        val fuzzy = PinYinUtil.possibleCombinations(
            PinYinUtil.CandidateKindT9, "626", setOf("n_l"),
        ).toList()
        assertTrue(fuzzy.contains("nan"))
        assertTrue(fuzzy.contains("lan"))
        assertTrue(fuzzy.indexOf("nan") < fuzzy.indexOf("lan"))
        // 全拼段不受九键模糊音组影响（先只做九键）。
        val full = PinYinUtil.possibleCombinations(
            PinYinUtil.CandidateKindFull, "nan", setOf("n_l"),
        ).toList()
        assertFalse(full.contains("lan"))
    }
}
