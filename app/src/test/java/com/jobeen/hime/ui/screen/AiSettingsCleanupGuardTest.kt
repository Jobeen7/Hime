// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AI 辅助页清理守卫：系统／用户提示词只列不改的展示组与命令面板
 * 前缀组已删；提示词数据现在用于指令编辑器关联，不能误删有效接线。
 * Compose 接线以源码扫描断言（与 ExtP2FirstUseConfirmTest 同款）。
 */
class AiSettingsCleanupGuardTest {

    @Test
    fun readOnlyPromptAndDeadPrefixGroupsStayRemoved() {
        val source = readMain("ui/screen/AiSettingsScreen.kt")
        for (gone in listOf(
            "R.string.ai_system_prompts",
            "R.string.ai_user_prompts",
            "R.string.ai_prefix_title",
            "R.string.ai_prefix",
            "R.string.ai_history_prefix",
            "R.string.ai_history_limit",
            "getCommandViewAiPrefix",
            "getCommandViewAiHistoryPrefix",
            "getConversationHistoryLimit",
        )) {
            assertFalse("AI 辅助页不应再有：$gone", source.contains(gone))
        }
        // 服务商与指令保留。
        assertTrue("服务商组须保留", source.contains("R.string.ai_providers"))
        assertTrue("指令组须保留", source.contains("R.string.ai_instructions"))
        // 读取提示词供指令编辑器选择，并保存引用；不再是旧的只读展示组。
        for (required in listOf(
            "repository.getSystemPrompts()",
            "repository.getUserPrompts()",
            "R.string.ai_instruction_system_prompt",
            "R.string.ai_instruction_user_prompt",
            "systemPromptID = instructionSystemPromptId.ifBlank { null }",
            "userPromptID = instructionUserPromptId.ifBlank { null }",
            "repository.updateInstruction(saved)",
        )) {
            assertTrue("指令编辑器缺少有效接线：$required", source.contains(required))
        }
    }

    @Test
    fun removedStringsAndDeadPrefsGone() {
        for (key in listOf(
            "ai_system_prompts",
            "ai_user_prompts",
            "ai_prefix_title",
            "ai_prefix",
            "ai_history_prefix",
            "ai_history_limit",
        )) {
            assertFalse("中文文案应删：$key", stringsXml().contains("name=\"$key\""))
            assertFalse("英文文案应删：$key", stringsEnXml().contains("name=\"$key\""))
        }
        val prefs = readMain("data/ai/AiPrefs.kt")
        for (gone in listOf(
            "commandViewAIPrefix",
            "commandViewAIHistoryPrefix",
            "aiConversationHistoryLimit",
        )) {
            assertFalse("无消费方的前缀偏好应删：$gone", prefs.contains(gone))
        }
        assertTrue("首次确认旗标须保留", prefs.contains("aiFirstUseConfirmShown"))
    }

    private fun readMain(rel: String): String {
        val root = resolveProjectRoot()
        val file = File(root, "src/main/java/com/jobeen/hime/$rel")
        assertTrue("找不到 $rel（root=$root）", file.isFile)
        return file.readText()
    }

    private fun stringsXml(): String = readRes("src/main/res/values/strings.xml")

    private fun stringsEnXml(): String = readRes("src/main/res/values-en/strings.xml")

    private fun readRes(rel: String): String {
        val root = resolveProjectRoot()
        val file = File(root, rel)
        assertTrue("找不到 $rel（root=$root）", file.isFile)
        return file.readText()
    }

    private fun resolveProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/values/strings.xml").isFile) return dir
            dir = dir.parentFile
        }
        throw AssertionError("找不到模块根目录（user.dir=${System.getProperty("user.dir")}）")
    }
}
