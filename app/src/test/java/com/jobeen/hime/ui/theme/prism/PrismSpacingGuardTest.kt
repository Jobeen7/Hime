// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.theme.prism

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 卡片间距守卫（UI 复查组 B，2026-12-12）：横向留白只算一次——
 * 页边距 16（PrismMetrics.listMarginCompact）＋卡内 24
 * （listRowHorizontalPadding）＝行文字 40dp；组间距只由组头上间距
 * （listSectionGap 16）承担。以下双重留白残留不许回来：
 * SettingsGroup 内再套 GroupCard、卡内内容再叠 horizontal 16、
 * SettingsGroup 前再加 Spacer、卡内分隔线再叠 startInset 24、
 * 脚手架内整页再叠 padding(16)。
 * 主机无 Robolectric，守卫读源码。
 */
class PrismSpacingGuardTest {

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
    fun voiceAi_noNestedGroupCardInsideSettingsGroup() {
        val text = screen("VoiceAiSettingsScreen.kt")
        // SettingsGroup 自带 GroupCard；内层再套一张＝双玻璃＋横向 24+24。
        assertFalse(
            Regex("""SettingsGroup\([^)]*\)\s*\{\s*GroupCard\s*\{""").containsMatchIn(text),
        )
    }

    @Test
    fun license_dividerInsideGroupCard_hasNoExtraInset() {
        val text = screen("LicenseScreen.kt")
        // 分隔线在 GroupCard 内，卡已给 24；默认 startInset 24 会叠成 48。
        assertTrue(text.contains("PrismRowDivider(startInset = 0.dp)"))
        assertFalse(text.contains("PrismRowDivider()"))
    }

    @Test
    fun noSpacerBeforeSettingsGroup() {
        // 组头自带 top=listSectionGap(16)；前置 Spacer 会叠成 24/28/32。
        val pattern = Regex(
            """Spacer\(Modifier\.height\(\d+\.dp\)\)\s*\}?\s*(ScreenComponent\.)?SettingsGroup\(""",
        )
        for (name in listOf(
            "ExternalRimeDirScreen.kt",
            "JsToolbarPluginsScreen.kt",
            // LayoutEditScreen 例外：三张条件警告卡靠 Spacer 分隔，删了会贴在一起。
            "ShuangpinHintsScreen.kt",
            "ToolbarScreen.kt",
        )) {
            assertFalse(name, pattern.containsMatchIn(screen(name)))
        }
    }

    @Test
    fun cardInnerContent_noExtraHorizontal16() {
        // GroupCard/SettingsGroup 已给横向 24，卡内再叠 16＝40，文字与行不对齐。
        for (name in listOf("BuiltinThemeScreen.kt", "PoetryScreen.kt")) {
            val text = screen(name)
            assertFalse(name, text.contains("Modifier.padding(16.dp)"))
            assertFalse(name, text.contains("padding(horizontal = 16.dp"))
        }
        val icon = screen("IconThemeEditorScreen.kt")
        assertFalse(icon.contains("Column(Modifier.padding(16.dp))"))
        assertFalse(icon.contains("padding(horizontal = 16.dp, vertical = 12.dp)"))
    }

    @Test
    fun scaffoldPages_noWholePageDoubleMargin() {
        // 脚手架已给页边距 16；整页再 padding(16)＝卡宽少 32dp。
        assertFalse(screen("LanguageLearningScreen.kt").contains(".padding(16.dp)"))
    }

    @Test
    fun clipboardGroups_noFirstSpacer4() {
        // 卡内纵向 6 已由 PrismCard 提供；首行前 Spacer(4) 让上下不对称。
        for (name in listOf("ClipboardScreen.kt", "ClipboardSyncSettingsScreen.kt")) {
            val text = screen(name)
            assertFalse(
                name,
                Regex("""SettingsGroup\([^)]*\)\s*\{\s*Spacer\(Modifier\.height\(4\.dp\)\)""")
                    .containsMatchIn(text),
            )
        }
    }

    @Test
    fun mergedSections_midPage_haveTopSpacer() {
        // 分段首卡（standalone 门控卡）不自带上间距；页中调用点须补
        // 间距，否则与上一卡贴死重叠（2026-12-12 RIME 部署页截图）。
        assertTrue(
            Regex("""Spacer\(modifier = Modifier\.height\(20\.dp\)\)\s*MergedExternalSection\(\)""")
                .containsMatchIn(screen("RimeScreen.kt")),
        )
        assertTrue(
            Regex("""Spacer\(Modifier\.height\(12\.dp\)\)\s*MergedLayoutImportSection\(\)""")
                .containsMatchIn(screen("LayoutEditorScreen.kt")),
        )
    }

    @Test
    fun regularCard_nearOpaqueNoSaturationBoost() {
        // 卡面近实色＋饱和归 1：同页卡色不随极光光斑漂移。
        val text = sourceText(
            "app/src/main/java/com/jobeen/hime/ui/theme/prism/LiquidGlass.kt",
        )
        assertTrue(text.contains("Color(0xEB2E3841)"))
        assertTrue(text.contains("Color(0xEBFDFDFD)"))
        assertFalse(text.contains("saturation = 2.84f"))
        assertFalse(text.contains("saturation = 2.08f"))
    }

    @Test
    fun scaffoldMargin_usesPrismMetricsToken() {
        val text = screen("SettingsPage.kt")
        assertTrue(text.contains("PrismMetrics.listMarginCompact"))
        assertFalse(text.contains(".padding(horizontal = 16.dp)"))
    }
}
