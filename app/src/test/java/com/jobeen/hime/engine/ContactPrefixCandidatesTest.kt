// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.engine

import com.jobeen.hime.data.merge.ContactItem
import com.jobeen.hime.engine.data.EngineMessage.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** C07 联系人联想候选转换：去重／序号基数／类型／无效编码短路。 */
class ContactPrefixCandidatesTest {

    private val items = listOf(
        ContactItem("张三", "", isName = true),
        ContactItem("13800001111", "张三", isName = false),
    )

    @Test fun mapsItemsToContactCandidates() {
        val out = contactPrefixCandidates("zhangsan", "zhangsan", items, listOf("别的词"))
        assertEquals(2, out.size)
        assertEquals(Candidate.CONTACT_INDEX_BASE, out[0].index)
        assertEquals(Candidate.CONTACT_INDEX_BASE + 1, out[1].index)
        assertEquals("张三", out[0].text)
        assertEquals("", out[0].comment)
        assertEquals("13800001111", out[1].text)
        assertEquals("张三", out[1].comment)
        assertTrue(out.all { it.type == Candidate.TYPE_CONTACT })
    }

    @Test fun dedupsAgainstExistingCandidates() {
        val out = contactPrefixCandidates("zhangsan", "zhangsan", items, listOf("张三"))
        assertEquals(listOf("13800001111"), out.map { it.text })
    }

    @Test fun emptyItemsReturnsEmpty() {
        assertTrue(
            contactPrefixCandidates("zhangsan", "zhangsan", emptyList(), emptyList()).isEmpty(),
        )
    }

    @Test fun invalidCodeReturnsEmpty() {
        // 编码含汉字与数字混杂：字母与数字两路都认不出，不注入。
        assertTrue(
            contactPrefixCandidates("zhang三", "zhang三", items, emptyList()).isEmpty(),
        )
        assertTrue(
            contactPrefixCandidates("", "", items, emptyList()).isEmpty(),
        )
    }

    @Test fun digitsCodePasses() {
        val out = contactPrefixCandidates("94264726", "94264726", items, emptyList())
        assertEquals(2, out.size)
    }
}
