// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import org.junit.Assert.assertTrue
import org.junit.Test

/** F13 提取引擎：地址解析＋链接／邮箱（内置提取）。 */
class ClipExtractEngineTest {

    @Test
    fun chineseAddress_extracted() {
        val hits = ClipExtractEngine.extractBuiltin("请寄到北京市朝阳区望京街道阜通东大街 6 号，谢谢")
        val addr = hits.firstOrNull { it.kind == ClipExtractEngine.KIND_ADDRESS }
        assertTrue(addr != null)
        assertTrue(addr!!.text.contains("北京市朝阳区"))
        assertTrue(addr.text.contains("6 号"))
    }

    @Test
    fun linkAndEmail_extracted() {
        val hits = ClipExtractEngine.extractBuiltin(
            "官网 https://example.com/a?x=1 联系 a@b.com 即可",
        )
        assertTrue(hits.any { it.kind == ClipExtractEngine.KIND_LINK && it.text.startsWith("https://example.com") })
        assertTrue(hits.any { it.kind == ClipExtractEngine.KIND_EMAIL && it.text == "a@b.com" })
    }

    @Test
    fun noMatch_empty() {
        assertTrue(ClipExtractEngine.extractBuiltin("今天天气不错").isEmpty())
        assertTrue(ClipExtractEngine.extractBuiltin("").isEmpty())
    }

    @Test
    fun extractBuiltin_beyondScanLimit_notExtracted() {
        val text = "x".repeat(ClipExtractEngine.MAX_SCAN_LENGTH) + " https://example.com/late"
        assertTrue(ClipExtractEngine.extractBuiltin(text).none { it.kind == ClipExtractEngine.KIND_LINK })
    }
}
