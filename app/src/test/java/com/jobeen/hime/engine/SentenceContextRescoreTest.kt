// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.2-16 整句重排：Kotlin 层二次排序（纯函数单测）。
 *
 * 口径（见 SentenceContextRescore）：上文 = 光标前已上屏的文字；
 * 打分源是已学搭配（前一词段 → 后一词段的计数），不是原生词组
 * 模型；融合公式与原生同形（plain + w*(with - plain)，w = 0.5），
 * plain 以名次先验 -ln(1+i) 计、with 以搭配计数对数证据计。
 * 无上文／声母输入／九键数字串／无搭配证据时顺序不变。
 */
class SentenceContextRescoreTest {

    /** 假搭配表：前一词段 →（后一词段 → 计数）。 */
    private fun store(vararg pairs: Pair<String, List<Pair<String, Int>>>): (String) -> List<Pair<String, Int>> {
        val table = mapOf(*pairs)
        return { prev -> table[prev].orEmpty() }
    }

    @Test
    fun withContext_strongEvidence_promotesSecondToFirst() {
        val order = rescoreSentenceOrder(
            texts = listOf("世界", "明天", "今天"),
            preedit = "mingtian",
            leftContext = "你好",
            continuations = store("你好" to listOf("明天" to 5)),
        )
        assertEquals(listOf(1, 0, 2), order)
    }

    @Test
    fun withContext_weakEvidence_keepsOrder() {
        // 计数 1 的证据不够把第二位推过首位（-ln2 + 0.5*ln2 < 0）。
        val order = rescoreSentenceOrder(
            texts = listOf("世界", "明天", "今天"),
            preedit = "mingtian",
            leftContext = "你好",
            continuations = store("你好" to listOf("明天" to 1)),
        )
        assertEquals(listOf(0, 1, 2), order)
    }

    @Test
    fun withContext_strongEvidenceFromThird_promotesToFirst() {
        val order = rescoreSentenceOrder(
            texts = listOf("世界", "今天", "明天"),
            preedit = "mingtian",
            leftContext = "你好",
            continuations = store("你好" to listOf("明天" to 20)),
        )
        assertEquals(listOf(2, 0, 1), order)
    }

    @Test
    fun withoutContext_orderUnchanged() {
        val order = rescoreSentenceOrder(
            texts = listOf("世界", "明天", "今天"),
            preedit = "mingtian",
            leftContext = "",
            continuations = store("你好" to listOf("明天" to 5)),
        )
        assertEquals(listOf(0, 1, 2), order)
    }

    @Test
    fun unrelatedContext_orderUnchanged() {
        val order = rescoreSentenceOrder(
            texts = listOf("世界", "明天", "今天"),
            preedit = "mingtian",
            leftContext = "天气",
            continuations = store("你好" to listOf("明天" to 5)),
        )
        assertEquals(listOf(0, 1, 2), order)
    }

    @Test
    fun initialsOnly_noRescore() {
        // 声母输入（preedit 全是声母字母）不用上文，哪怕证据很强。
        val order = rescoreSentenceOrder(
            texts = listOf("世界", "明天", "今天"),
            preedit = "mt",
            leftContext = "你好",
            continuations = store("你好" to listOf("明天" to 5)),
        )
        assertEquals(listOf(0, 1, 2), order)
    }

    @Test
    fun digitPreedit_noRescore() {
        // 九键数字串不走本重排（走自训提升），原样返回。
        val order = rescoreSentenceOrder(
            texts = listOf("行", "中", "种"),
            preedit = "946",
            leftContext = "你好",
            continuations = store("你好" to listOf("中" to 5)),
        )
        assertEquals(listOf(0, 1, 2), order)
    }

    @Test
    fun prefixMatch_sentenceStartingWithLearnedWordRises() {
        // 整句的首词跟在前文后也算接得上。
        val order = rescoreSentenceOrder(
            texts = listOf("世界很大", "明天去公园", "今天下雨"),
            preedit = "mingtianqugongyuan",
            leftContext = "你好",
            continuations = store("你好" to listOf("明天" to 5)),
        )
        assertEquals(listOf(1, 0, 2), order)
    }

    @Test
    fun longestPrevWins() {
        // 上文末尾能对上多个已学前文时，最长的胜出（不是计数大的短前文）。
        val order = rescoreSentenceOrder(
            texts = listOf("世界", "明天", "今天"),
            preedit = "mingtian",
            leftContext = "你好",
            continuations = store(
                "你好" to listOf("明天" to 5),
                "好" to listOf("世界" to 99),
            ),
        )
        assertEquals(listOf(1, 0, 2), order)
    }

    @Test
    fun weightZero_noRescore() {
        val order = rescoreSentenceOrder(
            texts = listOf("世界", "明天", "今天"),
            preedit = "mingtian",
            leftContext = "你好",
            contextWeight = 0.0,
            continuations = store("你好" to listOf("明天" to 5)),
        )
        assertEquals(listOf(0, 1, 2), order)
    }

    @Test
    fun singleCandidate_identity() {
        val order = rescoreSentenceOrder(
            texts = listOf("明天"),
            preedit = "mingtian",
            leftContext = "你好",
            continuations = store("你好" to listOf("明天" to 5)),
        )
        assertEquals(listOf(0), order)
    }

    @Test
    fun isInitialsOnlyInput_cases() {
        assertTrue(isInitialsOnlyInput("nh"))
        assertTrue(isInitialsOnlyInput("zh"))
        assertTrue(isInitialsOnlyInput("n"))
        assertFalse(isInitialsOnlyInput("nihao"))
        assertFalse(isInitialsOnlyInput("xi'an"))
        assertFalse(isInitialsOnlyInput("946"))
        assertFalse(isInitialsOnlyInput(""))
    }
}
