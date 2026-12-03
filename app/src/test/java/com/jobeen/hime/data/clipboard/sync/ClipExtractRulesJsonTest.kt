// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** G02：自定义提取规则 JSON 往返（纯函数，管理页导入/导出与偏好读写共用）。 */
class ClipExtractRulesJsonTest {

    @Test
    fun roundTrip_keepsNameAndPattern() {
        val rules = listOf(
            ClipExtractRule("订单号", """订单号[:：]\s*([A-Za-z0-9]{6,})"""),
            ClipExtractRule("快递单号", """SF\d{13}"""),
        )
        val decoded = ClipExtractRulesJson.decode(ClipExtractRulesJson.encode(rules))
        assertEquals(rules, decoded)
    }

    @Test
    fun decode_malformedOrNonArray_returnsNull() {
        assertNull(ClipExtractRulesJson.decode("not json"))
        assertNull(ClipExtractRulesJson.decode("""{"name": "x"}"""))
        assertNull(ClipExtractRulesJson.decode(""))
    }

    @Test
    fun decode_skipsBlankEntries_keepsValidOnes() {
        val decoded = ClipExtractRulesJson.decode(
            """[{"name": "", "pattern": "x"}, {"name": "ok", "pattern": "y"}, {"name": "no-pattern", "pattern": ""}, {"pattern": "z"}]""",
        )
        assertEquals(listOf(ClipExtractRule("ok", "y")), decoded)
    }

    @Test
    fun encode_skipsBlankEntriesAndCapsAtMaxRules() {
        val many = (1..25).map { ClipExtractRule("r$it", "x") } +
            listOf(ClipExtractRule("", "x"), ClipExtractRule("blank-pattern", ""))
        val decoded = ClipExtractRulesJson.decode(ClipExtractRulesJson.encode(many))
        assertEquals(ClipExtractEngine.MAX_RULES, decoded!!.size)
        assertTrue(decoded.all { it.name.startsWith("r") })
    }

    @Test
    fun decode_doesNotFilterUncompilablePatterns() {
        // 可编译性由调用方（导入）过滤，与旧 loadRules 口径一致：
        // 存过的坏规则仍能读回、进管理页编辑，不静默丢失。
        val decoded = ClipExtractRulesJson.decode("""[{"name": "bad", "pattern": "([unclosed"}]""")
        assertEquals(listOf(ClipExtractRule("bad", "([unclosed")), decoded)
    }
}
