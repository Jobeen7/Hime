// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.neural

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * E07 设置面英文覆盖回归（与 AppLanguageTest
 * `settingsSurfaceCoveredByEnglish` 同口径，只覆盖 E07 新增面）。
 *
 * AppLanguageTest 本身随 B10 组 1（应用语言切换）合入，届时由总控
 * 在组分支重跑；本测试保证 E07 新增的每个文案键在合入时已满足
 * 它的规则：设置面引用的键在 values-en 有翻译、无孤儿键、格式
 * 参数与默认一致。
 */
class NeuralRerankStringsTest {

    @Test fun e07SurfaceCoveredByEnglish() {
        val root = resolveProjectRoot()
        val referenced = listOf(
            "src/main/java/com/jobeen/hime/ui/screen/NeuralRerankSettingsScreen.kt",
            "src/main/java/com/jobeen/hime/ui/screen/MainSettingsCatalog.kt",
        ).flatMap { rel ->
            val file = File(root, rel)
            assertTrue("找不到 $rel（root=$root）", file.isFile)
            Regex("""R\.string\.([A-Za-z0-9_]+)""").findAll(file.readText())
                .map { it.groupValues[1] }
        }.filter { it.startsWith("neural_rerank") || it == "row_sub_neural_rerank" }.toSet()
        assertTrue("E07 设置面未引用任何文案键", referenced.isNotEmpty())

        val defaultKeys = parseStrings(File(root, "src/main/res/values/strings.xml").readText())
        val enFile = File(root, "src/main/res/values-en/strings.xml")
        assertTrue("找不到 values-en/strings.xml", enFile.isFile)
        val enKeys = parseStrings(enFile.readText())

        val missing = referenced.filter { it !in enKeys }.sorted()
        assertTrue("E07 设置面缺英文翻译：$missing", missing.isEmpty())
        val missingDefault = referenced.filter { it !in defaultKeys }.sorted()
        assertTrue("E07 设置面缺默认文案：$missingDefault", missingDefault.isEmpty())
        val orphans = enKeys.keys
            .filter { it.startsWith("neural_rerank") || it == "row_sub_neural_rerank" }
            .filter { it !in defaultKeys }.sorted()
        assertTrue("values-en 有 E07 孤儿键：$orphans", orphans.isEmpty())
        val badFormat = referenced.filter { key ->
            val def = defaultKeys[key] ?: return@filter false
            val en = enKeys[key] ?: return@filter false
            formatSpecs(def) != formatSpecs(en)
        }.sorted()
        assertTrue("英文翻译格式参数与默认不一致：$badFormat", badFormat.isEmpty())
    }

    private fun parseStrings(xml: String): Map<String, String> =
        Regex("""<string name="([^"]+)">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).associate { it.groupValues[1] to it.groupValues[2] }

    private fun formatSpecs(text: String): List<String> =
        Regex("""%(\d+\$)?[sdf]""").findAll(text).map { it.value }.toList()

    private fun resolveProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/values/strings.xml").isFile) return dir
            dir = dir.parentFile
        }
        throw AssertionError("找不到模块根目录（user.dir=${System.getProperty("user.dir")}）")
    }
}
