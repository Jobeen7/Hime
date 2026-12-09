// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 紧凑布局自动生成（紧凑布局思路，自研）：
 * 9 键为既有 T9 分组锚点；14/18 键为 QWERTY 行内相邻合并；
 * 17 键为万象原分组（逐项取自 layout_9_18_26keys.json 的
 * wanxiang_17key 模式，非左起合并，见 t17GroupingMatchesWanxiangLayout）。
 */
class CompactLayoutGeneratorTest {

    @Test
    fun t9GroupingMatchesLegacyKeyMap() {
        val grouping = CompactLayoutGenerator.groupingFor(9)!!
        assertEquals(9, grouping.keyCount)
        assertEquals(
            listOf("abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz"),
            grouping.groups.map { it.letters },
        )
        // 组码即 t9KeyMap 的码：A/D/G/J/M/P/T/W。
        assertEquals("ADGJMPTW", grouping.groups.joinToString("") { it.code.toString() })
        assertEquals('A', grouping.codeForInput('b'))
        assertEquals('A', grouping.codeForInput('2'))
        assertEquals('W', grouping.codeForInput('9'))
        assertEquals('W', grouping.codeForInput('z'))
    }

    @Test
    fun t14GroupingMergesQwertyAdjacentPairs() {
        val grouping = CompactLayoutGenerator.groupingFor(14)!!
        assertEquals(14, grouping.keyCount)
        assertEquals(
            listOf("qw", "er", "ty", "ui", "op", "as", "df", "gh", "jk", "l", "zx", "cv", "bn", "m"),
            grouping.groups.map { it.letters },
        )
        // 26 个字母恰好一次，QWERTY 顺序。
        assertEquals("qwertyuiopasdfghjklzxcvbnm", grouping.letters)
        // 组码互不相同。
        assertEquals(14, grouping.groups.map { it.code }.toSet().size)
        // 数字不认（14 键无数字键）。
        assertNull(grouping.codeForInput('2'))
        assertEquals('Q', grouping.codeForInput('w'))
        assertEquals('B', grouping.codeForInput('n'))
    }

    @Test
    fun t17GroupingMatchesWanxiangLayout() {
        // 万象 17 键原分组：行内合并位置不是左起打包（第二行 G/H 单键
        // 夹在合并对之间、第三行 CV/BN 在中部），左起合并算不出，
        // 故用显式分组表；逐项取自 wanxiang_17key JSON 模式的
        // main/displayText（Layout1417ModesTest 锁死同一来源）。
        val grouping = CompactLayoutGenerator.groupingFor(17)!!
        assertEquals(17, grouping.keyCount)
        assertEquals(
            listOf("qw", "er", "t", "yu", "i", "op", "as", "df", "g", "h", "j", "kl", "z", "x", "cv", "bn", "m"),
            grouping.groups.map { it.letters },
        )
        // 26 个字母恰好一次，QWERTY 顺序。
        assertEquals("qwertyuiopasdfghjklzxcvbnm", grouping.letters)
        // 组码互不相同。
        assertEquals(17, grouping.groups.map { it.code }.toSet().size)
        // 数字不认（17 键无数字键）。
        assertNull(grouping.codeForInput('2'))
        // 合并对内字母归一到组首字母：u/y 同属 yu 组，l/k 同属 kl 组。
        assertEquals('Y', grouping.codeForInput('u'))
        assertEquals('Y', grouping.codeForInput('y'))
        assertEquals('K', grouping.codeForInput('l'))
        assertEquals('J', grouping.codeForInput('j'))
    }

    @Test
    fun t18GroupingMergesFewerPairs() {
        val grouping = CompactLayoutGenerator.groupingFor(18)!!
        assertEquals(18, grouping.keyCount)
        assertEquals(
            listOf("qw", "er", "ty", "u", "i", "o", "p", "as", "df", "gh", "j", "k", "l", "zx", "cv", "b", "n", "m"),
            grouping.groups.map { it.letters },
        )
        assertEquals("qwertyuiopasdfghjklzxcvbnm", grouping.letters)
        assertEquals(18, grouping.groups.map { it.code }.toSet().size)
        // 18 键比 14 键少合并：u/i/o/p 各自成组。
        assertEquals('U', grouping.codeForInput('u'))
        assertEquals('I', grouping.codeForInput('i'))
    }

    @Test
    fun mergeRowMergesLeftmostPairsFirst() {
        assertEquals(
            listOf("qw", "er", "ty", "ui", "op"),
            CompactLayoutGenerator.mergeRow("qwertyuiop", 5).map { it.letters },
        )
        assertEquals(
            listOf("qw", "er", "ty", "u", "i", "o", "p"),
            CompactLayoutGenerator.mergeRow("qwertyuiop", 3).map { it.letters },
        )
        assertEquals(
            listOf("zx", "cv", "bn", "m"),
            CompactLayoutGenerator.mergeRow("zxcvbnm", 3).map { it.letters },
        )
        assertEquals(
            listOf("a", "b"),
            CompactLayoutGenerator.mergeRow("ab", 0).map { it.letters },
        )
    }

    @Test
    fun unknownKeyCountAndBadAlphabetReturnNull() {
        assertNull(CompactLayoutGenerator.groupingFor(26))
        assertNull(CompactLayoutGenerator.groupingFor(14, "aabc"))
        // 字母表缺字母时组数不够 → null。
        assertNull(CompactLayoutGenerator.groupingFor(14, "abcdefghij"))
    }

    @Test
    fun groupFirstAndSecondLetters() {
        val pair = CompactKeyGroup("qw")
        assertEquals('q', pair.first)
        assertEquals('w', pair.second)
        assertEquals('Q', pair.code)
        val single = CompactKeyGroup("m")
        assertEquals('m', single.first)
        assertEquals('m', single.second)
    }

    @Test
    fun groupingCoversAlphabetExactlyOnce() {
        for (keyCount in listOf(9, 14, 17, 18)) {
            val grouping = CompactLayoutGenerator.groupingFor(keyCount)!!
            assertEquals(26, grouping.letters.length)
            assertEquals(26, grouping.letters.toSet().size)
            assertTrue(grouping.letters.toSet() == ('a'..'z').toSet())
        }
    }
}
