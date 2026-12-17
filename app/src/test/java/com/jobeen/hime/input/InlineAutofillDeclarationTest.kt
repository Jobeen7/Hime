// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 内联自动填充声明守门（2026-12-17）：官方文档要求 IME 在
 * input-method XML 声明 supportsInlineSuggestions="true"，否则
 * 平台回退系统菜单、onCreateInlineSuggestionsRequest 永不被调用，
 * 胶囊条代码再完整也不生效。此前声明缺失、功能从未生效，故锁死：
 * ① Manifest 的 android.view.im meta-data 指向的 XML 必须带声明；
 * ② 全仓只有一份 input-method XML，不许第二份漏声明。
 */
class InlineAutofillDeclarationTest {

    private fun mainDir(): File {
        for (candidate in listOf(File("src/main"), File("app/src/main"))) {
            if (File(candidate, "AndroidManifest.xml").isFile) return candidate
        }
        error("找不到 src/main（cwd=${File(".").absolutePath}）")
    }

    @Test
    fun imeXmlDeclaresInlineSuggestionsSupport() {
        val manifest = File(mainDir(), "AndroidManifest.xml").readText()
        val resource = Regex(
            """android:name="android\.view\.im"\s+android:resource="@xml/([A-Za-z0-9_]+)"""",
        ).find(manifest)?.groupValues?.get(1)
        assertTrue("Manifest 缺 android.view.im meta-data", resource != null)
        val xml = File(mainDir(), "res/xml/$resource.xml").readText()
        assertTrue(
            "input-method XML 必须声明 supportsInlineSuggestions=\"true\"",
            xml.contains("""android:supportsInlineSuggestions="true""""),
        )
    }

    @Test
    fun onlyOneInputMethodXmlExists() {
        // 含 xml-v30 等限定目录：第二份漏声明同样会让对应系统版本断链。
        val resDir = File(mainDir(), "res")
        val inputMethodXmls = resDir.listFiles { f -> f.isDirectory && f.name.startsWith("xml") }
            .orEmpty()
            .flatMap { dir -> dir.listFiles { f -> f.extension == "xml" }.orEmpty().toList() }
            .filter { it.readText().contains("<input-method") }
            .map { it.name }
        assertEquals(listOf("ime_input_method.xml"), inputMethodXmls)
    }
}
