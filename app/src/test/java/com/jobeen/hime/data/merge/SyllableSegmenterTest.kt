// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyllableSegmenterTest {

    @Test fun basicSegmentation() {
        assertEquals(listOf("ni", "hao"), SyllableSegmenter.segment("nihao"))
        assertEquals(listOf("zhuang"), SyllableSegmenter.segment("zhuang"))
        assertEquals(listOf("xian"), SyllableSegmenter.segment("xian"))
        assertEquals(listOf("zhong", "guo"), SyllableSegmenter.segment("zhongguo"))
        assertEquals(listOf("wo", "ai", "ni"), SyllableSegmenter.segment("woaini"))
    }

    @Test fun longestMatchWins() {
        // 优先长音节：xian 不切成 xi + an。
        assertEquals(listOf("xian"), SyllableSegmenter.segment("xian"))
        // 歧义串按最长优先：shangan → shang + an（另一读法 shan + gan
        // 无法仅凭字母区分，显示层以此为准，不宣称唯一读法）。
        assertEquals(listOf("shang", "an"), SyllableSegmenter.segment("shangan"))
    }

    @Test fun realSyllablesPreferredOverPerChar() {
        // "hello" 有合法整切分 he + l + lo（lo 是实有音节），不逐字；
        // 无合法多字音节时逐字："xxx" → x + x + x。
        // 单字母全是实有音节，故逐字兜底分支仅作防御，a-z 输入恒有整切分。
        assertEquals(listOf("he", "l", "lo"), SyllableSegmenter.segment("hello"))
        assertEquals(listOf("x", "x", "x"), SyllableSegmenter.segment("xxx"))
    }

    @Test fun emptyAndCase() {
        assertTrue(SyllableSegmenter.segment("").isEmpty())
        assertEquals(listOf("ni", "hao"), SyllableSegmenter.segment("NIHAO"))
    }

    @Test fun longInputTruncated() {
        val segmented = SyllableSegmenter.segment("a".repeat(100))
        assertEquals(64, segmented.size)
        assertTrue(segmented.all { it == "a" })
    }
}
