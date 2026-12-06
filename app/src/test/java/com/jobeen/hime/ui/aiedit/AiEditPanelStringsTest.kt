// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.aiedit

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G3-N-P2-2 回归（仅 AiEditPanel 一处）：面板不得硬编码中文文案，
 * “指令：”前缀须走 stringResource；ai_edit_instruction 键须在
 * values 与 values-en 双语存在且格式参数一致。
 */
class AiEditPanelStringsTest {

    @Test
    fun instructionPrefixUsesStringResource() {
        val source = readSource("src/main/java/com/jobeen/hime/ui/aiedit/AiEditPanel.kt")
        assertTrue("AiEditPanel 不得含硬编码“指令：”", !source.contains("指令："))
        assertTrue("指令前缀须走 R.string.ai_edit_instruction", source.contains("R.string.ai_edit_instruction"))
    }

    @Test
    fun instructionKeyExistsInBothLanguagesWithSameFormat() {
        val def = parseStrings(readSource("src/main/res/values/strings.xml"))
        val en = parseStrings(readSource("src/main/res/values-en/strings.xml"))
        assertTrue("values 缺 ai_edit_instruction", def.containsKey("ai_edit_instruction"))
        assertTrue("values-en 缺 ai_edit_instruction", en.containsKey("ai_edit_instruction"))
        assertEquals(
            "中英文格式参数须一致",
            formatSpecs(def.getValue("ai_edit_instruction")),
            formatSpecs(en.getValue("ai_edit_instruction")),
        )
        assertTrue("中文串须含 %1\$s 占位", def.getValue("ai_edit_instruction").contains("%1\$s"))
    }

    private fun parseStrings(xml: String): Map<String, String> =
        Regex("""<string name="([^"]+)">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).associate { it.groupValues[1] to it.groupValues[2] }

    private fun formatSpecs(text: String): List<String> =
        Regex("""%(\d+\$)?[sdf]""").findAll(text).map { it.value }.toList()

    private fun readSource(rel: String): String {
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
