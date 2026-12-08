// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyllableStripTest {

    @Test fun segmentsForBasic() {
        assertEquals(listOf("ni", "hao"), SyllableStrip.segmentsFor("nihao"))
        assertEquals(listOf("wo", "ai", "ni"), SyllableStrip.segmentsFor("woaini"))
    }

    @Test fun segmentsForSkipsConfirmedText() {
        // 已确认的汉字不成音节，只取其中的字母段。
        assertEquals(listOf("ni", "hao"), SyllableStrip.segmentsFor("你好nihao"))
        // 分词符断开两段，各自切分后拼接。
        assertEquals(listOf("ni", "hao"), SyllableStrip.segmentsFor("ni'hao"))
    }

    @Test fun segmentsForEmpty() {
        assertTrue(SyllableStrip.segmentsFor("").isEmpty())
        assertTrue(SyllableStrip.segmentsFor("你好").isEmpty())
        assertFalse(SyllableStrip.visible(SyllableStrip.segmentsFor("")))
        assertTrue(SyllableStrip.visible(SyllableStrip.segmentsFor("nihao")))
    }

    @Test fun displayTextUsesSingleSpaceNoMiddleDot() {
        // 2026-12-08 真机问题：音节条用“·”分隔，Lee 要求去掉中点。
        // 显示文本只用单个空格分隔音节，不得含“·”。
        assertEquals("hou xuan lan pin yin", SyllableStrip.displayText(listOf("hou", "xuan", "lan", "pin", "yin")))
        assertFalse(SyllableStrip.displayText(listOf("hou", "xuan")).contains("·"))
        assertEquals("", SyllableStrip.displayText(emptyList()))
    }

    @Test fun isDuplicateOfPreeditPurePinyin() {
        // 2026-12-08 真机问题：纯拼音组字时音节条与组字串显示同一拼音，
        // 拼音在药丸里出现两遍（重影）。条文本与组字串相同即重复，应隐藏。
        assertTrue(
            SyllableStrip.isDuplicateOfPreedit(
                listOf("hou", "xuan", "lan", "pin", "yin"),
                "hou xuan lan pin yin ",
            ),
        )
    }

    @Test fun isDuplicateOfPreeditMixedNotDuplicate() {
        // 已确认汉字 + 剩余拼音时，条只含拼音段、组字串含汉字，不重复，应显示。
        assertFalse(
            SyllableStrip.isDuplicateOfPreedit(
                listOf("hou", "xuan"),
                "你好hou xuan ",
            ),
        )
        assertFalse(SyllableStrip.isDuplicateOfPreedit(emptyList(), "hou xuan "))
    }
}
