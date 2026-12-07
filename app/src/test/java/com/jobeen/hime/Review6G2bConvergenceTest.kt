// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第六遍修复轮 w6-g2b 收敛守卫（C7/C8/C13/C15/命名命中）：
 * 源码树级断言，防收敛退化。只读源码，不触 Android 运行时。
 */
class Review6G2bConvergenceTest {

    private fun resolveRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/java/com/jobeen/hime/base/util/FileStamp.kt").isFile) return dir
            dir = dir.parentFile
        }
        throw AssertionError("找不到仓库根目录（user.dir=${System.getProperty("user.dir")}）")
    }

    private fun mainKtFiles(): List<File> {
        val root = File(resolveRepoRoot(), "app/src/main/java")
        return root.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.toList()
    }

    private fun testKtFiles(): List<File> {
        val root = File(resolveRepoRoot(), "app/src/test/java")
        return root.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.toList()
    }

    /** 非注释行：去行首 `*`（KDoc）与 `//` 行注释。 */
    private fun codeLines(file: File): List<String> =
        file.readLines(Charsets.UTF_8).filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//")
        }

    @Test
    fun jsonInstancesConverged() {
        // 允许保留的独立配置（见各文件 KDoc）：ClipSyncWire（传输口径
        // explicitNulls=false/coerceInputValues）、CrossDeviceJson（2 空格
        // 缩进＋explicitNulls=false）、ShuangpinHints（2 空格缩进）、
        // IconThemeQrCodec（isLenient：扫码/粘贴的外部文本）。
        val allowed = setOf(
            "ClipSyncWire.kt", "CrossDeviceJson.kt", "ShuangpinHints.kt", "IconThemeQrCodec.kt",
        )
        val hits = mutableListOf<String>()
        for (file in mainKtFiles()) {
            if (file.name == "JsonUtil.kt" || file.name in allowed) continue
            val jsonCtor = Regex("(?<![A-Za-z])Json\\s*\\{")
            codeLines(file).forEachIndexed { idx, line ->
                if (jsonCtor.containsMatchIn(line)) hits += "${file.name}:${idx + 1}"
            }
        }
        assertEquals("main 树仍有未收敛的 Json { 构造：$hits", emptyList<String>(), hits)
    }

    @Test
    fun timestampLiteralsConverged() {
        // FileStamp.kt 自身定义格式串；ClipSyncWire.kt 的同串只在解析候选
        // 数组里（多格式回落解析，非格式化输出），保留。
        val literals = listOf("yyyyMMdd-HHmm", "yyyy-MM-dd HH:mm", "yyyy-MM-dd HH:mm:ss", "yyyyMMdd-HHmmss")
        val hits = mutableListOf<String>()
        for (file in mainKtFiles()) {
            if (file.name == "FileStamp.kt" || file.name == "ClipSyncWire.kt") continue
            codeLines(file).forEachIndexed { idx, line ->
                if (literals.any { "\"$it\"" in line }) hits += "${file.name}:${idx + 1}"
            }
        }
        assertEquals("main 树仍有未收敛的时间戳格式串：$hits", emptyList<String>(), hits)
    }

    @Test
    fun keyActionListenerNameUnique() {
        val root = resolveRepoRoot()
        val classFile = File(root, "app/src/main/java/com/jobeen/hime/input/KeyActionListener.kt")
        assertFalse("类文件 input/KeyActionListener.kt 应已改名", classFile.isFile)
        val renamed = File(root, "app/src/main/java/com/jobeen/hime/input/KeyActionHandler.kt")
        assertTrue("类文件 input/KeyActionHandler.kt 应存在", renamed.isFile)
        val hits = mainKtFiles().filter { file ->
            codeLines(file).any { Regex("class KeyActionListener\\b").containsMatchIn(it) }
        }.map { it.name }
        assertEquals("仍有 class KeyActionListener：$hits", emptyList<String>(), hits)
    }

    @Test
    fun testClassNamesUnique() {
        val seen = mutableMapOf<String, String>()
        val dups = mutableListOf<String>()
        for (file in testKtFiles()) {
            for (line in file.readLines(Charsets.UTF_8)) {
                val name = Regex("^class (\\w+)").find(line.trim())?.groupValues?.get(1) ?: continue
                val prev = seen.putIfAbsent(name, file.name)
                if (prev != null) dups += "$name（$prev / ${file.name}）"
            }
        }
        assertEquals("测试树仍有同名测试类：$dups", emptyList<String>(), dups)
    }

    @Test
    fun namingFixtureNeutral() {
        // 拒检表字面量本身（与 RimeKnowledgeAssetsTest.BANNED_NAMES 同口径豁免）：
        // 固件串里不得再出现该插件命名空间标识。
        val bannedMarker = "foxy.plugin.register"
        val root = resolveRepoRoot()
        val test = File(
            root,
            "app/src/test/java/com/jobeen/hime/data/ai/assistant/layout/LayoutAssistantJsAppCatalogTest.kt",
        )
        assertTrue("LayoutAssistantJsAppCatalogTest.kt 应存在", test.isFile)
        assertFalse(
            "测试固件仍含插件命名空间标识",
            test.readText(Charsets.UTF_8).contains(bannedMarker),
        )
    }
}
