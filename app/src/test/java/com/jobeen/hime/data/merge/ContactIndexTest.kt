// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** C07 联系人索引：拼音键／九键／英文名／去重／号码归一／包含判定。 */
class ContactIndexTest {

    /** 单字读音表（只覆盖测试里用到的字；缺读音的字不建键）。 */
    private val readings: (Int) -> String? = { cp ->
        when (cp.toChar()) {
            '张' -> "zhāng"
            '三' -> "sān"
            '李' -> "lǐ"
            '四' -> "sì"
            '欧' -> "ōu"
            '阳' -> "yáng"
            '小' -> "xiǎo"
            '明' -> "míng"
            '乐' -> "lè/yuè"
            else -> null
        }
    }

    private fun indexOf(vararg contacts: ContactIndex.RawContact): ContactIndex =
        ContactIndex.build(contacts.toList(), readings)

    @Test fun fullPinyinMatchesName() {
        val index = indexOf(ContactIndex.RawContact("张三", listOf("13800001111")))
        assertEquals(listOf("张三"), index.lookup("zhangsan", null).map { it.name })
        assertEquals(listOf("张三"), index.lookup("zhangsan", "94264726").map { it.name })
        // 没打满不命中（精确键匹配，不做前缀联想）。
        assertTrue(index.lookup("zhang", null).isEmpty())
        assertTrue(index.lookup("zhangsa", null).isEmpty())
    }

    @Test fun t9DigitsMatchName() {
        val index = indexOf(ContactIndex.RawContact("张三", listOf("13800001111")))
        assertEquals(listOf("张三"), index.lookup(null, "94264726").map { it.name })
        assertTrue(index.lookup(null, "9426").isEmpty())
    }

    @Test fun initialsOnlyForThreePlusChars() {
        val index = indexOf(ContactIndex.RawContact("欧阳小明", emptyList()))
        assertEquals(listOf("欧阳小明"), index.lookup("oyxm", null).map { it.name })
        assertEquals(listOf("欧阳小明"), index.lookup("ouyangxiaoming", null).map { it.name })
        // 两个字没有首字母键。
        val two = indexOf(ContactIndex.RawContact("张三", emptyList()))
        assertTrue(two.lookup("zs", null).isEmpty())
    }

    @Test fun surnameReadingFirst() {
        // 乐作姓读 yue：yuele 查到；字典读法 le 照样留着（lele 也查到）。
        val index = indexOf(ContactIndex.RawContact("乐乐", emptyList()))
        assertEquals(listOf("乐乐"), index.lookup("yuele", null).map { it.name })
        assertEquals(listOf("乐乐"), index.lookup("lele", null).map { it.name })
    }

    @Test fun latinNameNeedsThreeLetters() {
        val index = indexOf(ContactIndex.RawContact("Alice", listOf("13800002222")))
        assertEquals(listOf("Alice"), index.lookup("alice", null).map { it.name })
        val short = indexOf(ContactIndex.RawContact("Al", emptyList()))
        assertTrue(short.lookup("al", null).isEmpty())
    }

    @Test fun nameWithoutReadingBuildsNoKey() {
        // 王不在读音表里：名字进表（size 计 1），但无拼音键、查不到。
        val index = indexOf(ContactIndex.RawContact("王五", listOf("13900003333")))
        assertEquals(1, index.size)
        assertTrue(index.lookup("wangwu", null).isEmpty())
    }

    @Test fun bracketsAndSpacesCleaned() {
        val index = indexOf(ContactIndex.RawContact("张三(公司) ", emptyList()))
        assertEquals(listOf("张三"), index.lookup("zhangsan", null).map { it.name })
    }

    @Test fun phoneNormalizedAndCappedAtTwo() {
        val index = indexOf(
            ContactIndex.RawContact(
                "李四",
                listOf("+86 138-0000-1111", "010-12345678", "13900002222"),
            ),
        )
        val entry = index.lookup("lisi", null).single()
        assertEquals(listOf("13800001111", "01012345678"), entry.phones)
    }

    @Test fun duplicateContactsDeduped() {
        val index = indexOf(
            ContactIndex.RawContact("张三", listOf("13800001111")),
            ContactIndex.RawContact("张三", listOf("13800001111")),
        )
        assertEquals(1, index.size)
        assertEquals(1, index.lookup("zhangsan", null).size)
    }

    @Test fun containsTextMatchesNameAndPhone() {
        val index = indexOf(ContactIndex.RawContact("张三", listOf("13800001111")))
        assertTrue(index.containsText("张三"))
        assertTrue(index.containsText("13800001111"))
        assertTrue(index.containsText("138 0000 1111"))
        assertFalse(index.containsText("张四"))
        assertFalse(index.containsText("13800001112"))
        assertFalse(index.containsText(""))
        assertFalse(index.containsText("这段文字太长超过四十个字这段文字太长超过四十个字这段文字太长"))
    }

    @Test fun lettersAndDigitsOfParseCode() {
        assertEquals("zhangsan", ContactIndex.lettersOf("zhang'san"))
        assertEquals("zhangsan", ContactIndex.lettersOf("ZhangSan"))
        assertNull(ContactIndex.lettersOf("zhang3"))
        assertNull(ContactIndex.lettersOf(""))
        assertEquals("94264726", ContactIndex.digitsOf("9426 4726"))
        assertNull(ContactIndex.digitsOf("94261"))
        assertNull(ContactIndex.digitsOf(""))
    }

    @Test fun normalizePhoneRules() {
        assertEquals("13800001111", ContactIndex.normalizePhone("+86 138-0000-1111"))
        assertEquals("13800001111", ContactIndex.normalizePhone("008613800001111"))
        assertEquals("01012345678", ContactIndex.normalizePhone("010-12345678"))
        assertNull(ContactIndex.normalizePhone("12"))
        assertNull(ContactIndex.normalizePhone("abc"))
        assertNull(ContactIndex.normalizePhone("138-0000-1111 ext. 9"))
    }

    @Test fun maxHitsCappedAtThree() {
        // 同名不同号 4 条：同一个人名下只给 3 条（MAX_HITS）。
        val same = (1..4).map {
            ContactIndex.RawContact("张三", listOf("1380000111$it"))
        }
        val index = ContactIndex.build(same, readings)
        assertEquals(3, index.lookup("zhangsan", null).size)
    }
}
