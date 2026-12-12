// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.base.deeplink.DeepLinkRouter
import com.jobeen.hime.ui.screen.FOCUS_CONSUMING_PAGE_KEYS
import com.jobeen.hime.ui.screen.catalogPages
import com.jobeen.hime.ui.screen.catalogRows
import com.jobeen.hime.ui.screen.parentPageKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * E3 批（缺陷转交 + 去重遗留）挂接守门测试：
 * 3 个未挂接页面（决定书 四-2：全部挂接，位置待 Lee 新设置页落地后复核）
 * 按 smart_prediction 前例挂为父页内分段——目录行（页标题一行）+
 * parentPageKey 别名 + FOCUS 集 + rowClicks 同款回调（深链经同一别名回调
 * 进父页分段，见 DeepLinkRouterTest 的 P2-1 口径）。
 * 注意：rime_assistant 行曾是反例（别名页键 + sectionKey，搜索点击
 * 在 MainActivity 落空），已改父页键 "schema" + sectionKey 直达分段。
 */
class AuditFixBatchE3MountTest {

    private fun pageOf(uri: String): String? =
        DeepLinkRouter.resolve(DeepLinkRouter.ACTION_VIEW, uri)?.pageKey

    @Test
    fun smartLearning_mountedAsCandidatesSection() {
        val rows = catalogRows().filter { it.pageKey == "smart_learning" }
        assertEquals("自学习页只进一行目录行（页标题行；4 个开关按 NEW-4(a) 不单独立行）", 1, rows.size)
        assertEquals(com.jobeen.hime.R.string.smart_learning_title, rows.single().titleRes)
        assertEquals("candidates", parentPageKey("smart_learning"))
        assertTrue(FOCUS_CONSUMING_PAGE_KEYS.contains("smart_learning"))
        assertEquals("smart_learning", pageOf("hime://com.jobeen.hime/smart_learning"))
    }

    @Test
    fun aiThemeAssistant_mountedAsAiSection() {
        val rows = catalogRows().filter { it.pageKey == "ai_theme_assistant" }
        assertEquals("AI 主题助手页只进一行目录行（页标题行）", 1, rows.size)
        assertEquals(com.jobeen.hime.R.string.ai_theme_assistant_title, rows.single().titleRes)
        assertEquals("ai", parentPageKey("ai_theme_assistant"))
        assertTrue(FOCUS_CONSUMING_PAGE_KEYS.contains("ai_theme_assistant"))
        assertEquals("ai_theme_assistant", pageOf("hime://com.jobeen.hime/ai_theme_assistant"))
    }

    @Test
    fun schemeTool_mountedAsSchemaSection() {
        val rows = catalogRows().filter { it.pageKey == "scheme_tool" }
        assertEquals("方案工具页只进一行目录行（页标题行）", 1, rows.size)
        assertEquals(com.jobeen.hime.R.string.scheme_tool_title, rows.single().titleRes)
        assertEquals("schema", parentPageKey("scheme_tool"))
        assertTrue(FOCUS_CONSUMING_PAGE_KEYS.contains("scheme_tool"))
        assertEquals("scheme_tool", pageOf("hime://com.jobeen.hime/scheme_tool"))
    }

    @Test
    fun catalogPages_stillTwentyTwoParents() {
        // 挂接只加分段，不加父页：主页仍列 22 父页。
        assertEquals(22, catalogPages().size)
    }

    @Test
    fun catalogRows_totalCountIs163() {
        // 159 + AiEdit 两开关行 + 常用句学习开关行 = 162
        // （default_to_last_asr 空转开关行已删，复核关口 G7-02）。
        assertEquals(163, catalogRows().size)
    }

    @Test
    fun emailSuffix_noCatalogRow_new4aCoversIt() {
        // email_suffix_enable 属 NEW-4(a) 结论里的 24 个无独立目录行开关
        // 之一（候选页分组，见精简总报告 §3 NEW-4）：经候选页标题可达，
        // 不另补行。本断言钉死该口径——目录行里无此开关标题。
        assertTrue(
            catalogRows().none { it.titleRes == com.jobeen.hime.R.string.email_suffix_enable },
        )
    }
}
