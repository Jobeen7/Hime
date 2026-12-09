// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard

import com.jobeen.hime.data.manager.ClipboardPromptState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.1-17 剪贴板胶囊（纯函数判定）：显示口径与复制提示条一致——
 * 提示条开关、F13d 建议超时、密码框内禁用、验证码优先；显示截断
 * 不截断提交（点按仍提交全文）。
 *
 * RED：ClipboardCapsule 尚不存在，本文件编译即失败；GREEN 后逐条过。
 */
class ClipboardCapsuleTest {

    private fun stateWith(text: String): ClipboardPromptState =
        ClipboardPromptState().also { it.onClipboardText(text) }

    private fun resolve(
        promptState: ClipboardPromptState,
        copiedAt: Long = 1000L,
        now: Long = 2000L,
        timeoutSeconds: Int = 3,
        promptEnabled: Boolean = true,
        suppressCopyBanner: Boolean = false,
    ): ClipboardCapsule.Resolved? = ClipboardCapsule.resolve(
        promptState = promptState,
        copiedAt = copiedAt,
        now = now,
        timeoutSeconds = timeoutSeconds,
        promptEnabled = promptEnabled,
        suppressCopyBanner = suppressCopyBanner,
    )

    @Test
    fun hiddenWhenPromptDisabled() {
        assertNull(resolve(stateWith("hello"), promptEnabled = false))
    }

    @Test
    fun hiddenInPasswordField() {
        assertNull(resolve(stateWith("hello"), suppressCopyBanner = true))
    }

    @Test
    fun hiddenWhenNoClipboardText() {
        assertNull(resolve(ClipboardPromptState()))
    }

    @Test
    fun hiddenWhenStale() {
        assertNull(resolve(stateWith("hello"), copiedAt = 1000L, now = 5000L, timeoutSeconds = 3))
    }

    @Test
    fun hiddenWhenTimeoutZero() {
        assertNull(resolve(stateWith("hello"), timeoutSeconds = 0))
    }

    @Test
    fun hiddenAtExactExpiryBoundary() {
        // F13d 口径：now - copiedAt == timeout 即过期（严格小于才新鲜）。
        assertNull(resolve(stateWith("hello"), copiedAt = 1000L, now = 4000L, timeoutSeconds = 3))
    }

    @Test
    fun shownWhileFresh() {
        val resolved = resolve(stateWith("hello world"))
        assertEquals("hello world", resolved?.displayText)
        assertEquals("hello world", resolved?.commitText)
    }

    @Test
    fun neverTimeoutShowsOldCopy() {
        val resolved = resolve(
            stateWith("hello"),
            copiedAt = 1000L,
            now = 1_000_000_000L,
            timeoutSeconds = -1,
        )
        assertEquals("hello", resolved?.displayText)
        assertEquals("hello", resolved?.commitText)
    }

    @Test
    fun codePreferredOverText() {
        val resolved = resolve(stateWith("您的验证码是123456，请勿泄露"))
        assertEquals("123456", resolved?.displayText)
        assertEquals("123456", resolved?.commitText)
    }

    @Test
    fun longTextTruncatedForDisplayButCommitKeepsFullText() {
        // 35 字 > 32 字上限：显示取前 32 字 + "…"，提交仍是全文。
        val text = "这是一段超过三十二个字符的剪贴板内容，用来验证显示截断是否正确工作正常"
        assertEquals(35, text.length)
        assertTrue(text.length > ClipboardCapsule.MAX_DISPLAY_CHARS)
        val resolved = resolve(stateWith(text))
        assertEquals(
            text.take(ClipboardCapsule.MAX_DISPLAY_CHARS) + "…",
            resolved?.displayText,
        )
        assertEquals(text, resolved?.commitText)
    }

    @Test
    fun blankTextHidden() {
        assertNull(resolve(stateWith("   ")))
    }
}
