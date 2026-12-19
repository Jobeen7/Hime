// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.ui.theme.prism.PrismCorner
import com.jobeen.hime.ui.theme.prism.PrismMetrics
import com.jobeen.hime.ui.theme.prism.PrismType
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设置目录与基础可用性守卫。
 * 分类说明和字段帮助文案由页面设计决定，不禁止说明性副标题。
 * 保留目录数量、已删入口、触控尺寸及公共玻璃组件接线检查。
 * 主机无 Robolectric，页面接缝读源码（与既有间距守卫同体例），
 * 目录与令牌走行为断言。
 */
class SettingsSubtitleCardGuardTest {

    private fun sourceText(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            val current = dir ?: return@repeat
            val candidate = File(current, relative)
            if (candidate.isFile) return candidate.readText()
            dir = current.parentFile
        }
        throw AssertionError("找不到 $relative（user.dir=${System.getProperty("user.dir")}）")
    }

    private fun screen(name: String): String =
        sourceText("app/src/main/java/com/jobeen/hime/ui/screen/$name")

    @Test
    fun catalogRows_totalCountAfterRemovals() {
        // 不同步的分组与九宫格快捷符号目录行已删：137 行（计数守卫与目录测试同口径）。
        assertEquals(136, catalogRows().size)
    }

    @Test
    fun syncFilterPage_noExcludedGroups_andUsesPrismTextTokens() {
        val text = screen("ClipboardSyncSettingsScreen.kt")
        assertFalse(text.contains("excluded_groups"))
        assertFalse(text.contains("excludedGroupIds"))
        // 卡内说明／状态文字走 prism 字阶令牌，不再混 M3 bodyMedium。
        assertFalse(text.contains("MaterialTheme.typography.bodyMedium"))
        assertTrue(text.contains("prismType.subheadline"))
    }

    @Test
    fun aboutPages_noRepoEntry() {
        for (name in listOf("AboutScreen.kt", "AboutTabContent.kt")) {
            val text = screen(name)
            assertFalse(name, text.contains("about_contact_repo"))
            assertFalse(name, text.contains("AboutContact"))
        }
    }

    @Test
    fun cardTokens_singleSource() {
        // 本轮复用既有液态玻璃令牌，不因页面重新分段放宽触控和字号要求。
        assertEquals(16.dp, PrismMetrics.listMarginCompact)
        assertEquals(24.dp, PrismMetrics.listRowHorizontalPadding)
        assertEquals(16.dp, PrismMetrics.listSectionGap)
        assertEquals(6.dp, PrismMetrics.listHeaderGap)
        assertEquals(6.dp, PrismMetrics.cardVerticalPadding)
        assertEquals(50.dp, PrismMetrics.listRowMinHeight)
        assertEquals(22.dp, PrismCorner.listGroup)
        assertEquals(17.sp, PrismType.Default.body.fontSize)
        assertEquals(15.sp, PrismType.Default.subheadline.fontSize)
        assertEquals(13.sp, PrismType.Default.footnote.fontSize)
    }

    @Test
    fun groupCard_usesRegularGlassAndTokenPadding() {
        val text = screen("ScreenComponent.kt")
        assertTrue(text.contains("PrismCard(modifier = modifier)"))
        assertTrue(text.contains("PrismMetrics.listRowHorizontalPadding"))
    }
}
