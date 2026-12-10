// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.engine

import com.jobeen.hime.engine.data.EngineMessage.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** §3.1-16 符号短码触发接线：短码成帧为候选（计算器候选同款）。 */
class SymbolShortcodePrefixCandidatesTest {

    @Test fun slashShortcodeFramesAsCandidate() {
        val out = symbolShortcodePrefixCandidates("/tm", "/tm")
        assertEquals(1, out.size)
        assertEquals("™", out[0].text)
        assertEquals("/tm", out[0].comment)
        assertEquals(Candidate.TYPE_SYMBOL_SHORTCODE, out[0].type)
        assertEquals(Candidate.SYMBOL_SHORTCODE_INDEX_BASE, out[0].index)
    }

    @Test fun capitalizedGreekKeepsCanonicalCodeInComment() {
        val out = symbolShortcodePrefixCandidates("/Alpha", "/Alpha")
        assertEquals(1, out.size)
        assertEquals("Α", out[0].text)
        assertEquals("/Alpha", out[0].comment)
    }

    @Test fun uppercaseFallsBackToLowercaseCodeInComment() {
        val out = symbolShortcodePrefixCandidates("/TM", "/TM")
        assertEquals(1, out.size)
        assertEquals("™", out[0].text)
        assertEquals("/tm", out[0].comment)
    }

    @Test fun blankRawInputFallsBackToPreedit() {
        val out = symbolShortcodePrefixCandidates("", "/pi")
        assertEquals(1, out.size)
        assertEquals("π", out[0].text)
    }

    @Test fun nonShortcodeInputProducesNoCandidate() {
        assertTrue(symbolShortcodePrefixCandidates("tm", "tm").isEmpty())
        assertTrue(symbolShortcodePrefixCandidates("nihao", "nihao").isEmpty())
        assertTrue(symbolShortcodePrefixCandidates("", "").isEmpty())
        assertTrue(symbolShortcodePrefixCandidates("/", "/").isEmpty())
        assertTrue(symbolShortcodePrefixCandidates("/xyz", "/xyz").isEmpty())
        assertTrue(symbolShortcodePrefixCandidates("/tm1", "/tm1").isEmpty())
    }
}
