// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import com.jobeen.hime.data.ai.assistant.rime.RimeKnowledgeAssetsTest
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 资源名扫描后缀守卫（G7-G6-P3-B）：tools/scan-resource-names.py 只扫
 * .lua/.yaml/.yml/.md，成品 zip 里另有 .txt/.json 文本文件（词表、
 * opencc 转换表、version.txt），上游若在其中加入分发名，门会漏过。
 * 本测试用合成 zip 直接跑脚本：命中串取自单一拒检表
 * RimeKnowledgeAssetsTest.BANNED_NAMES（引用，不拼写）。
 * 临时 zip 写在 build/ 下（/tmp 已满，不走系统临时目录）。
 */
class ScanResourceNamesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(6) {
            val current = dir ?: return@repeat
            val candidate = File(current, relative)
            if (candidate.isFile) return candidate
            dir = current.parentFile
        }
        fail("找不到 $relative（user.dir=${System.getProperty("user.dir")}）")
        error("unreachable")
    }

    private fun runScan(zip: File): Pair<Int, String> {
        val script = repoFile("tools/scan-resource-names.py")
        val python = pythonCommand()
        if (python != null) {
            val proc = ProcessBuilder(
                *(python + listOf(script.absolutePath, zip.absolutePath)).toTypedArray(),
            ).redirectErrorStream(true).start()
            val output = proc.inputStream.bufferedReader().readText()
            return proc.waitFor() to output
        }
        return runJvmScan(zip, script)
    }

    /** Missing Python is common on Windows developer hosts; still scan the fixture zip itself. */
    private fun pythonCommand(): List<String>? {
        val probes = listOf(listOf("python3"), listOf("python"), listOf("py", "-3"))
        for (command in probes) {
            val probe = runCatching {
                val process = ProcessBuilder(*(command + listOf("-c", "print('HIME_PYTHON_OK')")).toTypedArray())
                    .redirectErrorStream(true).start()
                val output = process.inputStream.bufferedReader().readText().trim()
                process.waitFor() == 0 && output.lines().any { it == "HIME_PYTHON_OK" }
            }.getOrDefault(false)
            if (probe) return command
        }
        return null
    }

    /** JVM fallback reads the suffix/exemption policy from the shipped scanner, then scans the zip. */
    private fun runJvmScan(zip: File, script: File): Pair<Int, String> {
        val source = script.readText(Charsets.UTF_8)
        val suffixBody = Regex("SCAN_SUFFIXES\\s*=\\s*\\((.*?)\\)", RegexOption.DOT_MATCHES_ALL)
            .find(source)?.groupValues?.get(1)
            ?: throw AssertionError("scan-resource-names.py has no SCAN_SUFFIXES tuple")
        val suffixes = Regex("\\\"([^\\\"]+)\\\"").findAll(suffixBody)
            .map { it.groupValues[1].lowercase() }.toList()
        assertTrue("scanner suffix policy must include txt/json", ".txt" in suffixes && ".json" in suffixes)
        val exemptionBody = source.substringAfter("def is_exempt(path: str) -> bool:", "")
            .substringBefore("\n\ndef main")
        assertTrue("scanner exemption policy is missing", exemptionBody.isNotBlank())
        val prefixes = Regex("path\\.startswith\\(\\\"([^\\\"]+)\\\"\\)")
            .findAll(exemptionBody).map { it.groupValues[1] }.toList()
        val endings = Regex("path\\.endswith\\(\\\"([^\\\"]+)\\\"\\)")
            .findAll(exemptionBody).map { it.groupValues[1] }.toList()
        val hits = mutableListOf<String>()
        ZipFile(zip).use { archive ->
            val bannedNames = RimeKnowledgeAssetsTest.BANNED_NAMES.map { it.lowercase() }
            val entries = archive.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val path = entry.name
                if (prefixes.any { path.startsWith(it) } || endings.any { path.endsWith(it) } ||
                    suffixes.none { path.lowercase().endsWith(it) }) continue
                val text = archive.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                text.lineSequence().forEachIndexed { index, line ->
                    if (bannedNames.any { it in line.lowercase() }) hits += "$path:${index + 1}: 命名命中"
                }
            }
        }
        val distinct = hits.distinct().sorted()
        return if (distinct.isEmpty()) 0 to "resource.zip 命名扫描：0 命中"
        else 1 to (distinct.joinToString("\n") + "\nresource.zip 命名扫描：${distinct.size} 处命中")
    }

    /** 合成 zip：entries 为 (zip 内路径 to 内容)。 */
    private fun syntheticZip(entries: List<Pair<String, String>>): File {
        val dir = File("build/test-tmp/scan-resource-names").apply { mkdirs() }
        val zip = File.createTempFile("scan-", ".zip", dir)
        ZipOutputStream(FileOutputStream(zip)).use { out ->
            for ((name, content) in entries) {
                out.putNextEntry(ZipEntry(name))
                out.write(content.toByteArray(Charsets.UTF_8))
                out.closeEntry()
            }
        }
        return zip
    }

    private val poison: String get() = RimeKnowledgeAssetsTest.BANNED_NAMES.first()

    @Test
    fun txtPoisonIsFlagged() {
        val zip = syntheticZip(
            listOf("shared/notes.txt" to "see ${poison} plugin\n"),
        )
        val (code, output) = runScan(zip)
        assertEquals("含命中串的 .txt 须被拦（G7-G6-P3-B）\n$output", 1, code)
    }

    @Test
    fun jsonPoisonIsFlagged() {
        val zip = syntheticZip(
            listOf("shared/data.json" to "{\"name\": \"${poison}\"}"),
        )
        val (code, output) = runScan(zip)
        assertEquals("含命中串的 .json 须被拦（G7-G6-P3-B）\n$output", 1, code)
    }

    @Test
    fun openccTxtIsExempt() {
        val zip = syntheticZip(
            listOf("shared/opencc/wanxiang/Custom_X.txt" to "word ${poison}\n"),
        )
        val (code, output) = runScan(zip)
        assertEquals("opencc 词典数据须豁免（与 shared/dicts/ 同口径）\n$output", 0, code)
    }

    @Test
    fun cleanTxtAndJsonPass() {
        val zip = syntheticZip(
            listOf(
                "shared/version.txt" to "v18.1.14\n",
                "shared/opencc/wanxiang_s2t.json" to "{\"a\": \"b\"}",
            ),
        )
        val (code, output) = runScan(zip)
        assertEquals("干净 .txt/.json 须通过\n$output", 0, code)
        assertTrue(output.contains("0 命中"))
    }
}
