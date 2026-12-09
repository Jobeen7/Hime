package com.jobeen.hime.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.2-16 整句重排：字母键首键的上文门控与编码（纯函数单测）。
 *
 * 口径（与原生 ParseLeftContext 的编码一致）：上文 = 光标前已上屏
 * 文字；null = 未知（密码框／读不到／上一轮未打完），编为空串；
 * 空输入框编为 "\u001E"（原生侧按句首算）。
 */
class LeftContextGateTest {

    @Test
    fun encode_null_isUnknown() {
        assertEquals("", encodeLeftContext(null))
    }

    @Test
    fun encode_emptyBox_isSentenceStart() {
        assertEquals("\u001E", encodeLeftContext(""))
    }

    @Test
    fun encode_text_getsMarkerPrefix() {
        assertEquals("\u001E你好", encodeLeftContext("你好"))
    }

    @Test
    fun leftContextWindow_is16Chars() {
        assertEquals(16, LEFT_CONTEXT_CHARS)
    }

    @Test
    fun isChineseSchema_englishId_isFalse() {
        assertFalse(isChineseSchema("wanxiang_english"))
    }

    @Test
    fun isChineseSchema_chineseIds_areTrue() {
        assertTrue(isChineseSchema("wanxiang_lite"))
        assertTrue(isChineseSchema("wanxiang_t9"))
        assertTrue(isChineseSchema("wanxiang_mixedcode"))
    }

    @Test
    fun isChineseSchema_unknownId_isNotExcluded() {
        // 只排除已知英文方案 id；未知 id（取不到当前方案时为空串）
        // 不按英文处理——读到的上文只在带 t9/context_weight 的方案里
        // 被消费，英文方案没有该配置。
        assertTrue(isChineseSchema(""))
    }

    @Test
    fun decide_newComposition_allClear_readsOnce() {
        assertEquals(
            LeftContextDecision.READ,
            decideLeftContext(
                hasComposition = false,
                isChineseSchema = true,
                isAsciiMode = false,
                isPasswordField = false,
            ),
        )
    }

    @Test
    fun decide_midComposition_skipsWithoutTouching() {
        assertEquals(
            LeftContextDecision.SKIP,
            decideLeftContext(
                hasComposition = true,
                isChineseSchema = true,
                isAsciiMode = false,
                isPasswordField = false,
            ),
        )
    }

    @Test
    fun decide_midComposition_winsOverPassword() {
        // 打到一半时不碰已存上文，即使当前是密码框。
        assertEquals(
            LeftContextDecision.SKIP,
            decideLeftContext(
                hasComposition = true,
                isChineseSchema = true,
                isAsciiMode = false,
                isPasswordField = true,
            ),
        )
    }

    @Test
    fun decide_passwordField_setsUnknown() {
        assertEquals(
            LeftContextDecision.SET_NULL,
            decideLeftContext(
                hasComposition = false,
                isChineseSchema = true,
                isAsciiMode = false,
                isPasswordField = true,
            ),
        )
    }

    @Test
    fun decide_asciiMode_setsUnknown() {
        assertEquals(
            LeftContextDecision.SET_NULL,
            decideLeftContext(
                hasComposition = false,
                isChineseSchema = true,
                isAsciiMode = true,
                isPasswordField = false,
            ),
        )
    }

    @Test
    fun decide_nonChineseSchema_setsUnknown() {
        assertEquals(
            LeftContextDecision.SET_NULL,
            decideLeftContext(
                hasComposition = false,
                isChineseSchema = false,
                isAsciiMode = false,
                isPasswordField = false,
            ),
        )
    }
}
