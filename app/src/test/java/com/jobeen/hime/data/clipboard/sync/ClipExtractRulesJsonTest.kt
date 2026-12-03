// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** G02：自定义提取规则 JSON 往返（纯函数，管理页导入/导出与偏好读写共用；规则匿名，只有 pattern）。 */
class ClipExtractRulesJsonTest {

    @Test
    fun roundTrip_keepsPattern() {
        val rules = listOf(
            ClipExtractRule("""订单号[:：]\s*([A-Za-z0-9]{6,})"""),
            ClipExtractRule("""SF\d{13}"""),
        )
        val decoded = ClipExtractRulesJson.decode(ClipExtractRulesJson.encode(rules))
        assertEquals(rules, decoded)
    }

    @Test
    fun decode_malformedOrNonArray_returnsNull() {
        assertNull(ClipExtractRulesJson.decode("not json"))
        assertNull(ClipExtractRulesJson.decode("""{"pattern": "x"}"""))
        assertNull(ClipExtractRulesJson.decode(""))
    }

    @Test
    fun decode_skipsBlankEntries_keepsValidOnes() {
        val decoded = ClipExtractRulesJson.decode(
            """[{"pattern": ""}, {"pattern": "y"}, {"name": "dropped", "pattern": "z"}]""",
        )
        assertEquals(listOf(ClipExtractRule("y"), ClipExtractRule("z")), decoded)
    }

    @Test
    fun decode_dropsNameFieldFromLegacyNamedRules() {
        // 旧版带名规则迁移：只留正则、去掉名字段，不丢规则。
        val decoded = ClipExtractRulesJson.decode(
            """[{"name": "订单号", "pattern": "x"}, {"name": "快递单号", "pattern": "y"}]""",
        )
        assertEquals(listOf(ClipExtractRule("x"), ClipExtractRule("y")), decoded)
        // 编码不再写 name：往返后旧名彻底消失。
        assertEquals("""[{"pattern":"x"},{"pattern":"y"}]""", ClipExtractRulesJson.encode(decoded!!))
    }

    @Test
    fun encode_skipsBlankEntriesAndCapsAtMaxRules() {
        val many = (1..25).map { ClipExtractRule("x") } +
            listOf(ClipExtractRule(""))
        val decoded = ClipExtractRulesJson.decode(ClipExtractRulesJson.encode(many))
        assertEquals(ClipExtractEngine.MAX_RULES, decoded!!.size)
        assertTrue(decoded.all { it.pattern == "x" })
    }

    @Test
    fun decode_doesNotFilterUncompilablePatterns() {
        // 可编译性由调用方（导入）过滤，与旧 loadRules 口径一致：
        // 存过的坏规则仍能读回、进管理页编辑，不静默丢失。
        val decoded = ClipExtractRulesJson.decode("""[{"pattern": "([unclosed"}]""")
        assertEquals(listOf(ClipExtractRule("([unclosed")), decoded)
    }
}
