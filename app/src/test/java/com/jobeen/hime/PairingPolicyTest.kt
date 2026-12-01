// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.engine.data.PairCommitQueue
import com.jobeen.hime.input.PairingPolicy
import com.jobeen.hime.input.SymbolPairingSettings
import org.junit.Assert.assertEquals
import org.junit.Test

/** 符号成对（E09）：三开关／全半角分套／右半边跳过／组字／密码门、引号前文守卫、侧队列 FIFO。 */
class PairingPolicyTest {

    private val allOn = SymbolPairingSettings(enabled = true, halfWidth = true, fullWidth = true)
    private val halfOnly = SymbolPairingSettings(enabled = true, halfWidth = true, fullWidth = false)
    private val fullOnly = SymbolPairingSettings(enabled = true, halfWidth = false, fullWidth = true)
    private val masterOff = SymbolPairingSettings(enabled = false, halfWidth = true, fullWidth = true)

    @Test
    fun pairText_mapsOpenersPerSet() {
        assertEquals("()", PairingPolicy.pairText('('))
        assertEquals("[]", PairingPolicy.pairText('['))
        assertEquals("（）", PairingPolicy.pairText('（'))
        assertEquals("《》", PairingPolicy.pairText('《'))
        assertEquals(null, PairingPolicy.pairText('a'))
        assertEquals(null, PairingPolicy.pairText(')'))
        // 所属套关闭时不成对。
        assertEquals(null, PairingPolicy.pairText('(', halfWidth = false))
        assertEquals(null, PairingPolicy.pairText('（', fullWidth = false))
        assertEquals("()", PairingPolicy.pairText('(', halfWidth = true, fullWidth = false))
        assertEquals("（）", PairingPolicy.pairText('（', halfWidth = false, fullWidth = true))
    }

    @Test
    fun decide_setsAreIndependent() {
        // 半角开、全角关：半角成对，全角原样。
        assertEquals(
            PairingPolicy.Action.Insert("()"),
            PairingPolicy.decide("(", halfOnly, false, false, "", null),
        )
        assertEquals(
            PairingPolicy.Action.Pass,
            PairingPolicy.decide("（", halfOnly, false, false, "", null),
        )
        // 全角开、半角关：反之。
        assertEquals(
            PairingPolicy.Action.Insert("（）"),
            PairingPolicy.decide("（", fullOnly, false, false, "", null),
        )
        assertEquals(
            PairingPolicy.Action.Pass,
            PairingPolicy.decide("(", fullOnly, false, false, "", null),
        )
    }

    @Test
    fun decide_gates() {
        assertEquals(
            PairingPolicy.Action.Pass,
            PairingPolicy.decide("(", masterOff, false, false, "", null),
        )
        assertEquals(
            PairingPolicy.Action.Pass,
            PairingPolicy.decide("(", allOn, true, false, "", null),
        )
        assertEquals(
            PairingPolicy.Action.Pass,
            PairingPolicy.decide("(", allOn, false, true, "", null),
        )
        assertEquals(
            PairingPolicy.Action.Pass,
            PairingPolicy.decide("ab", allOn, false, false, "", null),
        )
        assertEquals(
            PairingPolicy.Action.Pass,
            PairingPolicy.decide("x", allOn, false, false, "", null),
        )
        assertEquals(
            PairingPolicy.Action.Insert("()"),
            PairingPolicy.decide("(", allOn, false, false, "", null),
        )
        assertEquals(
            PairingPolicy.Action.Insert("【】"),
            PairingPolicy.decide("【", allOn, false, false, "hello", null),
        )
    }

    @Test
    fun decide_skipRight() {
        // 光标后已是同一右半边：只挪光标，不提交。
        assertEquals(
            PairingPolicy.Action.SkipRight,
            PairingPolicy.decide(")", allOn, false, false, "", ")"),
        )
        assertEquals(
            PairingPolicy.Action.SkipRight,
            PairingPolicy.decide("）", allOn, false, false, "", "）"),
        )
        // 光标后不是同一字符：右半边本身不成对，原样提交。
        assertEquals(
            PairingPolicy.Action.Pass,
            PairingPolicy.decide(")", allOn, false, false, "", "x"),
        )
        assertEquals(
            PairingPolicy.Action.Pass,
            PairingPolicy.decide(")", allOn, false, false, "", null),
        )
        // 所属套关闭时不跳过。
        assertEquals(
            PairingPolicy.Action.Pass,
            PairingPolicy.decide(")", fullOnly, false, false, "", ")"),
        )
        assertEquals(
            PairingPolicy.Action.Pass,
            PairingPolicy.decide("）", halfOnly, false, false, "", "）"),
        )
        // 同形引号：光标后已有引号时跳过，不往后长。
        assertEquals(
            PairingPolicy.Action.SkipRight,
            PairingPolicy.decide("\"", allOn, false, false, "", "\""),
        )
    }

    @Test
    fun decide_quoteGuard() {
        assertEquals(
            PairingPolicy.Action.Insert("\"\""),
            PairingPolicy.decide("\"", allOn, false, false, "", null),
        )
        assertEquals(
            PairingPolicy.Action.Insert("\"\""),
            PairingPolicy.decide("\"", allOn, false, false, " ", null),
        )
        assertEquals(
            PairingPolicy.Action.Insert("\"\""),
            PairingPolicy.decide("\"", allOn, false, false, "，", null),
        )
        assertEquals(
            PairingPolicy.Action.Pass,
            PairingPolicy.decide("\"", allOn, false, false, null, null),
        )
        assertEquals(
            PairingPolicy.Action.Pass,
            PairingPolicy.decide("\"", allOn, false, false, "a", null),
        )
        assertEquals(
            PairingPolicy.Action.Pass,
            PairingPolicy.decide("'", allOn, false, false, "中", null),
        )
        assertEquals(
            PairingPolicy.Action.Insert("''"),
            PairingPolicy.decide("'", allOn, false, false, "（", null),
        )
    }

    @Test
    fun pairCommitQueue_fifoAndEmptyZero() {
        assertEquals(0, PairCommitQueue.poll())
        PairCommitQueue.offer(1)
        PairCommitQueue.offer(1)
        assertEquals(1, PairCommitQueue.poll())
        assertEquals(1, PairCommitQueue.poll())
        assertEquals(0, PairCommitQueue.poll())
        PairCommitQueue.offer(1)
        PairCommitQueue.removeLast()
        assertEquals(0, PairCommitQueue.poll())
    }
}
