// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.panel

import com.jobeen.hime.data.clipboard.sync.ClipExtractEngine
import com.jobeen.hime.data.clipboard.sync.ClipExtractMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SF-16 剪贴板网址入口（v0.0.1.10 核查修复 A 批）：
 * 浏览器建议入口只取提取引擎的链接命中（linkPattern 只产 https?://），
 * 打开前再过 scheme 白名单（纵深防御）。纯函数级单测，不碰视图与意图。
 */
class KawaiiPanelClipboardUrlTest {

    private fun link(text: String) = ClipExtractMatch(ClipExtractEngine.KIND_LINK, text, 0)
    private fun address(text: String) = ClipExtractMatch(ClipExtractEngine.KIND_ADDRESS, text, 0)
    private fun email(text: String) = ClipExtractMatch(ClipExtractEngine.KIND_EMAIL, text, 0)
    private fun custom(text: String) = ClipExtractMatch(ClipExtractEngine.KIND_CUSTOM, text, 0)

    @Test
    fun firstClipboardUrlTakesFirstLinkHit() {
        val matches = listOf(
            address("北京市海淀区中关村大街 1 号"),
            link("https://example.com/a"),
            email("a@b.com"),
            link("http://example.org/b"),
        )
        assertEquals("https://example.com/a", firstClipboardUrl(matches))
    }

    @Test
    fun firstClipboardUrlIgnoresNonLinkHits() {
        // 地址／邮箱／自定义命中再多，没有链接命中就不出浏览器入口。
        val matches = listOf(
            address("北京市海淀区中关村大街 1 号"),
            email("a@b.com"),
            custom("tel:13800000000"),
        )
        assertNull(firstClipboardUrl(matches))
        assertNull(firstClipboardUrl(emptyList()))
    }

    @Test
    fun allowedClipboardUrlAcceptsHttpAndHttps() {
        assertTrue(isAllowedClipboardUrl("http://example.com/"))
        assertTrue(isAllowedClipboardUrl("https://example.com/a?x=1"))
        // scheme 大小写不敏感（URI 规范）。
        assertTrue(isAllowedClipboardUrl("HTTPS://example.com/"))
    }

    @Test
    fun allowedClipboardUrlRejectsNonWebSchemes() {
        // 剪贴板内容不可信：intent:/tel: 等 scheme 不得出浏览器入口。
        assertFalse(isAllowedClipboardUrl("intent://example.com#Intent;scheme=https;end"))
        assertFalse(isAllowedClipboardUrl("tel:13800000000"))
        assertFalse(isAllowedClipboardUrl("ftp://example.com/f"))
        assertFalse(isAllowedClipboardUrl("javascript:alert(1)"))
        assertFalse(isAllowedClipboardUrl("data:text/html,<h1>x</h1>"))
        assertFalse(isAllowedClipboardUrl("example.com/no-scheme"))
        assertFalse(isAllowedClipboardUrl(""))
    }
}
