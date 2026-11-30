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
}
