// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.1-5 剪贴板关键词分组库：Number / Phone / Ip / Url / Email 五组分类规则。
 *
 * RED：实现 [ClipKeywordGroups] 尚不存在时全部失败；GREEN 后逐条通过。
 * 本轮未执行（内存不足禁跑 Gradle），见报告。
 */
class ClipKeywordGroupsTest {

    private fun groups(text: String): List<ClipKeywordGroup> =
        ClipKeywordGroups.classify(text).map { it.group }

    private fun texts(text: String, group: ClipKeywordGroup): List<String> =
        ClipKeywordGroups.classify(text).filter { it.group == group }.map { it.text }

    @Test
    fun url_httpLink_classified() {
        val hits = ClipKeywordGroups.classify("官网 https://example.com/a?x=1 详见")
        assertEquals(1, hits.count { it.group == ClipKeywordGroup.URL })
        assertTrue(hits.first { it.group == ClipKeywordGroup.URL }.text.startsWith("https://example.com"))
    }

    @Test
    fun url_bareDomain_notUrl() {
        // 引擎链接口径要求 http(s):// 前缀：裸域名不算 Url 组。
        assertTrue(groups("去 example.com 看看").none { it == ClipKeywordGroup.URL })
    }

    @Test
    fun email_classified() {
        assertEquals(listOf("a@b.com"), texts("联系 a@b.com 即可", ClipKeywordGroup.EMAIL))
        // 邮箱不重复进 Url 组。
        assertTrue(groups("联系 a@b.com 即可").none { it == ClipKeywordGroup.URL })
    }

    @Test
    fun phone_mobile_classified() {
        assertEquals(listOf("13812345678"), texts("电话 13812345678 请联系", ClipKeywordGroup.PHONE))
    }

    @Test
    fun phone_notAlsoNumber() {
        // 手机号只进 Phone 组，不重复进 Number 组。
        assertTrue(groups("电话 13812345678").none { it == ClipKeywordGroup.NUMBER })
    }

    @Test
    fun phone_countryCode_classified() {
        val hits = texts("+86 13812345678", ClipKeywordGroup.PHONE)
        assertEquals(1, hits.size)
        assertTrue(hits.single().contains("13812345678"))
    }

    @Test
    fun phone_wrongPrefix_notPhone() {
        // 12 开头不是手机号段：不进 Phone 组。
        assertTrue(groups("12345678901").none { it == ClipKeywordGroup.PHONE })
    }

    @Test
    fun phone_tooLong_notPhone() {
        // 12 位数字串不是 11 位手机号。
        assertTrue(groups("138123456789").none { it == ClipKeywordGroup.PHONE })
    }

    @Test
    fun ip_valid_classified() {
        assertEquals(listOf("192.168.1.1"), texts("服务器 192.168.1.1 在线", ClipKeywordGroup.IP))
    }

    @Test
    fun ip_notAlsoNumber() {
        // IP 只进 Ip 组，不拆成 Number 组。
        assertTrue(groups("服务器 192.168.1.1").none { it == ClipKeywordGroup.NUMBER })
    }

    @Test
    fun ip_octetOverflow_notIp() {
        // 999 超出 0–255：不是合法 IPv4，不进 Ip 组。
        assertTrue(groups("999.168.1.1").none { it == ClipKeywordGroup.IP })
    }

    @Test
    fun number_integer_classified() {
        assertEquals(listOf("42"), texts("共 42 个", ClipKeywordGroup.NUMBER))
    }

    @Test
    fun number_decimal_classified() {
        assertEquals(listOf("3.14"), texts("价格 3.14 元", ClipKeywordGroup.NUMBER))
    }

    @Test
    fun number_thousands_classified() {
        assertEquals(listOf("1,234,567"), texts("合计 1,234,567 元", ClipKeywordGroup.NUMBER))
    }

    @Test
    fun number_noTrailingComma() {
        // 句中 "42，" 的逗号是标点，不是数字的一部分。
        assertEquals(listOf("42"), texts("共 42，谢谢", ClipKeywordGroup.NUMBER))
    }

    @Test
    fun number_version_notPartial() {
        // "1.2.3" 不是一个数字：不把 "1.2" 切出来，也不把尾段 "3" 单算。
        assertTrue(groups("版本 1.2.3").none { it == ClipKeywordGroup.NUMBER })
    }

    @Test
    fun number_date_notSplitWithSign() {
        // 日期 "2026-12-08" 不拆出 "-12"、"08" 这种带符号/分段的假数字。
        val numbers = texts("2026-12-08", ClipKeywordGroup.NUMBER)
        assertTrue(numbers.none { it.startsWith("-") })
        assertTrue(numbers.none { it == "08" })
        assertEquals(listOf("2026"), numbers)
    }

    @Test
    fun classify_emptyOrBlank() {
        assertTrue(ClipKeywordGroups.classify("").isEmpty())
        assertTrue(ClipKeywordGroups.classify("   ").isEmpty())
        assertTrue(ClipKeywordGroups.classify("今天天气不错").isEmpty())
    }

    @Test
    fun classify_mixedText_sortedByPosition() {
        val hits = ClipKeywordGroups.classify(
            "电话 13812345678，服务器 192.168.1.1，官网 https://example.com，邮箱 a@b.com，共 42 个",
        )
        assertEquals(
            listOf(
                ClipKeywordGroup.PHONE,
                ClipKeywordGroup.IP,
                ClipKeywordGroup.URL,
                ClipKeywordGroup.EMAIL,
                ClipKeywordGroup.NUMBER,
            ),
            hits.map { it.group },
        )
        assertEquals(listOf("13812345678"), texts("电话 13812345678", ClipKeywordGroup.PHONE))
        // 位置按原文顺序排列。
        assertTrue(hits.zipWithNext().all { (a, b) -> a.start < b.start })
    }

    @Test
    fun url_beatsPhoneInsideLink() {
        // 链接路径里的一串 11 位数字是链接的一部分，不单独进 Phone 组；
        // Url 组仍完整保留，firstUrl 可用。
        val hits = ClipKeywordGroups.classify("见 https://example.com/13812345678 详见")
        assertEquals(1, hits.size)
        assertEquals(ClipKeywordGroup.URL, hits.single().group)
        assertEquals(
            "https://example.com/13812345678",
            ClipKeywordGroups.firstUrl("见 https://example.com/13812345678 详见"),
        )
    }

    @Test
    fun firstUrl_returnsFirstUrl() {
        assertEquals(
            "https://first.example",
            ClipKeywordGroups.firstUrl("见 https://first.example 和 https://second.example"),
        )
    }

    @Test
    fun firstUrl_nullWithoutUrl() {
        assertNull(ClipKeywordGroups.firstUrl("电话 13812345678"))
        assertNull(ClipKeywordGroups.firstUrl(""))
    }
}
