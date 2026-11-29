// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 53 项缺口修复的纯函数回归（无需设备；设备功能不在此宣称通过）。 */
class MergeGapRepairTest {

    @Test
    fun sync_sameVersionDifferentText_localWins() {
        val d = ClipboardSync.diff(
            listOf(ClipboardSync.Entry("a", "old", 1)),
            listOf(ClipboardSync.Entry("a", "new", 1)),
        )
        assertEquals(0, d.add.size)
        assertEquals(1, d.keep.size)
        assertEquals("old", d.keep[0].text)
        assertEquals(1, d.conflicts.size)
        assertEquals("a", d.conflicts[0].id)
    }

    @Test
    fun sync_overlongText_rejectedNotTruncated() {
        val big = "x".repeat(5000)
        val d = ClipboardSync.diff(emptyList(), listOf(ClipboardSync.Entry("a", big, 1)))
        assertEquals(1, d.add.size)
        assertEquals(5000, d.add[0].text.length)
        val tooBig = "x".repeat(ClipboardSync.MAX_TEXT_LEN + 1)
        val d2 = ClipboardSync.diff(emptyList(), listOf(ClipboardSync.Entry("b", tooBig, 1)))
        assertEquals(0, d2.add.size)
        assertEquals(1, d2.rejectedIds.size)
        assertEquals("b", d2.rejectedIds[0])
    }

    @Test
    fun fuzzy_expandedInitials() {
        // 止血：正确拼写不改写，模糊只给候选
        assertEquals("san", FuzzySound.normalize("san"))
        assertEquals("fang", FuzzySound.normalize("fang"))
        assertEquals("pan", FuzzySound.normalize("pan"))
        assertEquals("hello", FuzzySound.normalize("hello"))
        assertTrue(FuzzySound.candidatesFor("san").contains("zan"))
    }

    @Test
    fun layoutYaml_inlineCommentQuotesListPrefix() {
        val keys = LayoutImport.parseYaml("A: a # comment\n- B: \"b\"\nC: 'c' # x\n")
        assertEquals(3, keys.size)
        assertEquals("a", keys[0].value)
        assertEquals("b", keys[1].value)
        assertEquals("c", keys[2].value)
    }

    @Test
    fun layoutYaml_duplicateKeepsFirst() {
        val keys = LayoutImport.parseYaml("A: a\nA: b\n")
        assertEquals(1, keys.size)
        assertEquals("a", keys[0].value)
    }

    @Test
    fun layoutIni_quotedValue() {
        val keys = LayoutImport.parseIni("[r]\nA=\"a b\"\n")
        assertEquals(1, keys.size)
        assertEquals("a b", keys[0].value)
    }

    @Test
    fun backup_rejectsBadChecksumDupAndTraversal() {
        assertNull(UnifiedBackup.build(listOf(UnifiedBackup.Entry("data/a", 10, "zzzzzzzz"))))
        assertNull(UnifiedBackup.build(listOf(UnifiedBackup.Entry("../etc", 10, "abcd1234"))))
        assertNull(
            UnifiedBackup.build(
                listOf(
                    UnifiedBackup.Entry("data/a", 10, "abcd1234"),
                    UnifiedBackup.Entry("data/a", 10, "abcd1234"),
                ),
            ),
        )
    }

    @Test
    fun script_rejectsUnsafeCommandName() {
        val bad = listOf(ScriptExtension.Command("../evil", 1))
        assertTrue(ScriptExtension.validate("s", "1.0", bad) != null)
        val good = listOf(ScriptExtension.Command("say_ok-1", 1))
        assertNull(ScriptExtension.validate("s", "1.0", good))
    }

    @Test
    fun floating_and_assistant_guardsHold() {
        assertFalse(FloatingKeyboard.clamp(0, 0, 0, 0, 400, 800).width <= 0)
        assertTrue(Assistant.buildPrompt(Assistant.Intent.SUMMARIZE, "x").isNotEmpty())
    }
}
