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
 * 设置项只保留标题＋卡片令牌一致性守卫：
 * 说明性副标题不再回潮（数值／状态副标题不在此列）；
 * 目录页无副标题；已删入口不在目录与页面里；
 * 卡片背景／字号／字色／间距只走玻璃令牌一处。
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
    fun catalogPages_haveNoSubtitle() {
        assertTrue(catalogPages().all { it.subtitleRes == null })
    }

    @Test
    fun catalogRows_totalCountAfterRemovals() {
        // 不同步的分组与九宫格快捷符号目录行已删：137 行（计数守卫与目录测试同口径）。
        assertEquals(137, catalogRows().size)
    }

    @Test
    fun settingsScreens_noExplanatorySubtitle() {
        // 说明性副标题的资源名形态：*_desc／*_hint／row_sub_* 直接作副标题。
        // 数值／状态副标题（当前值、计数、已选、测试结果）资源名不在此形态内。
        val pattern = Regex(
            """subtitle\s*=\s*stringResource\(\s*R\.string\.[a-z0-9_]*(?:_desc|_hint)\b""" +
                """|subtitle\s*=\s*stringResource\(\s*R\.string\.row_sub_""",
        )
        val dir = File(
            sourceText("app/src/main/java/com/jobeen/hime/ui/screen/ScreenComponent.kt")
                .let { "app/src/main/java/com/jobeen/hime/ui/screen" },
        )
        var root: File? = File(System.getProperty("user.dir") ?: ".")
        var screenDir: File? = null
        repeat(6) {
            val current = root ?: return@repeat
            val candidate = File(current, dir.path)
            if (candidate.isDirectory) screenDir = candidate
            root = current.parentFile
        }
        val files = (screenDir ?: throw AssertionError("找不到 screen 目录"))
            .listFiles { f -> f.name.endsWith(".kt") }.orEmpty()
        assertTrue(files.isNotEmpty())
        for (file in files) {
            assertFalse(file.name, pattern.containsMatchIn(file.readText()))
        }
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
        // 间距：页边距 16＋卡内横向 24＝行文字 40；组间距 16、组头下 6、
        // 卡内纵向 6；圆角 26。数值出处 PrismTokens（上游 metrics/shape）。
        assertEquals(16.dp, PrismMetrics.listMarginCompact)
        assertEquals(24.dp, PrismMetrics.listRowHorizontalPadding)
        assertEquals(16.dp, PrismMetrics.listSectionGap)
        assertEquals(6.dp, PrismMetrics.listHeaderGap)
        assertEquals(6.dp, PrismMetrics.cardVerticalPadding)
        assertEquals(54.dp, PrismMetrics.listRowMinHeight)
        assertEquals(26.dp, PrismCorner.listGroup)
        // 字号：行标题 body 17、副标题 subheadline 15、组标题 footnote 13。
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
