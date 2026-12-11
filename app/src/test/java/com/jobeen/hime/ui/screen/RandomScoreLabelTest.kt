// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-I10 守门：随机评分不设门槛（应用按钮不因分数拦截），分数旁标注含义
 * （总分满分 100 + 四项分 + 加权说明），分数仅供参考。
 */
class RandomScoreLabelTest {

    @Test fun randomSection_labelsScoreMeaning() {
        val source = mainSource("ui/screen/BuiltinThemeScreen.kt")
        assertTrue(source.contains("random_theme_scores_note"))
    }

    @Test fun applyButton_hasNoScoreGate() {
        val source = mainSource("ui/screen/BuiltinThemeScreen.kt")
        val section = source.substringAfter("private fun RandomThemeSection(")
        // 应用按钮的 onClick 直接应用，不以 score 设条件。
        assertTrue(section.contains("onClick = { onApplyRandomTheme(pack) }"))
    }

    @Test fun scoreNoteString_existsInBothLocales() {
        for (path in listOf(
            "src/main/res/values/strings_theme_pack.xml",
            "src/main/res/values-en/strings_theme_pack.xml",
        )) {
            val text = resFile(path)
            assertTrue("$path 缺 random_theme_scores_note", text.contains("random_theme_scores_note"))
        }
    }

    private fun mainSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/jobeen/hime/$relative")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("module main root not found: $relative")
    }

    private fun resFile(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("module root not found: $relative")
    }
}
