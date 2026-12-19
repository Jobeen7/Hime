// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设置合并守卫：智能助手与 AI 辅助只留一个入口（门控在 AI 辅助页，
 * 连接只认服务商一份）、离线翻译语言包入口已删、裸卡跟在卡后须有
 * 组间间距。Compose 接线以源码扫描断言（与 AiSettingsCleanupGuardTest
 * 同款）。
 */
class SettingsMergeGuardTest {

    @Test
    fun assistantEntryMergedIntoAiSettings() {
        val activity = readMain("ui/AiActivity.kt")
        assertFalse("父页不应再有智能助手行", activity.contains("R.string.merged_assistant_title"))
        assertFalse("父页行只留标题", activity.contains("row_sub_"))
        assertTrue("旧分段键须落到 AI 辅助页", activity.contains("\"ai\", \"assistant\""))
        val settings = readMain("ui/screen/AiSettingsScreen.kt")
        assertTrue(
            "智能助手门控须在 AI 辅助页",
            settings.contains("MergedGateRow(MergeFeatureGate.Feature.AI_ASSISTANT)"),
        )
        assertFalse("离线翻译包入口须删", settings.contains("translation_packs"))
        val merged = readMain("ui/screen/MergedSections.kt")
        assertFalse("智能助手分段须删", merged.contains("MergedAssistantSection"))
        assertFalse("端点填写处须删", merged.contains("merged_ai_endpoint"))
    }

    @Test
    fun bareCardsAfterCardsKeepSectionGap() {
        val theme = readMain("ui/screen/HimeThemeScreen.kt")
        assertTrue(
            "字号卡后的裸卡须有组间间距",
            theme.contains("Spacer(Modifier.height(16.dp))\n        GroupCard {"),
        )
        val external = readMain("ui/screen/ExternalRimeDirScreen.kt")
        assertTrue(
            "外部目录说明卡须有组间间距",
            external.contains("Spacer(Modifier.height(16.dp))\n        ScreenComponent.GroupCard {"),
        )
        val about = readMain("ui/screen/AboutScreen.kt")
        assertTrue(
            "更新卡须有组间间距",
            Regex("Spacer\\(Modifier\\.height\\(16\\.dp\\)\\)\\s*\\n\\s*GroupCard \\{").containsMatchIn(about),
        )
    }

    private fun readMain(rel: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val file = File(dir, "src/main/java/com/jobeen/hime/$rel")
            if (file.isFile) return file.readText()
            dir = dir.parentFile
        }
        throw AssertionError("找不到 $rel")
    }
}
