// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** C07 联系人候选合并：名字+号码条目／开关／去重／插入位置。 */
class ContactCandidatesTest {

    private val entries = listOf(
        ContactIndex.Entry("张三", listOf("13800001111", "01012345678")),
        ContactIndex.Entry("李四", listOf("13900002222")),
    )

    @Test fun itemsNameAndPhones() {
        val items = ContactCandidates.items(entries, names = true, phones = true)
        assertEquals(
            listOf(
                ContactItem("张三", "", isName = true),
                ContactItem("13800001111", "张三", isName = false),
                ContactItem("01012345678", "张三", isName = false),
                ContactItem("李四", "", isName = true),
                ContactItem("13900002222", "李四", isName = false),
            ),
            items,
        )
    }

    @Test fun itemsRespectSwitches() {
        assertEquals(
            listOf(ContactItem("张三", "", true), ContactItem("李四", "", true)),
            ContactCandidates.items(entries, names = true, phones = false),
        )
        assertEquals(
            listOf(
                ContactItem("13800001111", "张三", false),
                ContactItem("01012345678", "张三", false),
                ContactItem("13900002222", "李四", false),
            ),
            ContactCandidates.items(entries, names = false, phones = true),
        )
        assertTrue(ContactCandidates.items(entries, names = false, phones = false).isEmpty())
    }

    @Test fun itemsCapsPhonesAtTwo() {
        val many = listOf(ContactIndex.Entry("张三", listOf("111", "222", "333")))
        assertEquals(
            listOf(
                ContactItem("张三", "", true),
                ContactItem("111", "张三", false),
                ContactItem("222", "张三", false),
            ),
            ContactCandidates.items(many, names = true, phones = true),
        )
    }

    @Test fun dedupDropsAlreadyPresent() {
        val items = ContactCandidates.items(entries, names = true, phones = true)
        // 引擎已给出“张三”：联系人条目里不再重复插名字，号码仍保留。
        val kept = ContactCandidates.dedup(items, listOf("张三", "别的词"))
        assertEquals(
            listOf(
                ContactItem("13800001111", "张三", false),
                ContactItem("01012345678", "张三", false),
                ContactItem("李四", "", true),
                ContactItem("13900002222", "李四", false),
            ),
            kept,
        )
        // 候选栏空时不去重。
        assertEquals(items, ContactCandidates.dedup(items, emptyList()))
    }

    @Test fun insertAtAfterFirstOrFirst() {
        assertEquals(0, ContactCandidates.insertAt(0))
        assertEquals(1, ContactCandidates.insertAt(1))
        assertEquals(1, ContactCandidates.insertAt(9))
    }
}
