// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.ai.assistant.rime.RimeKnowledgeAssetsTest
import com.jobeen.hime.data.manager.parseDefaultYamlSchemaList
import com.jobeen.hime.data.manager.parseSchemaFile
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 14/15/17 键 companion schema 守卫（14/17 键后续批，方案侧选 B）：
 * 上游 lite 包与万象方案仓均无 14/17 键方案、亦无 15 键音节表，
 * 故三方案为 Hime 自拟 companion schema：以已适配的
 * wanxiang_lite.schema.yaml 为底本克隆，只改方案元数据、翻译器
 * prism/user_dict、纠错开关与（15 键）拼写字母表；其余引擎管线、
 * 开关、语法、反查、表情、简繁转换与 lua 处理器与 lite 逐字节同
 * 口径。读的是 tools/wanxiang-builtin 的适配源文件，不是生成后
 * 的方案文件。15 键的音节映射已落地：speller/algebra 在 lite 全拼
 * 后追加 15jian 规则组（23 条 xform + 1 条 xlit + 5 条 erase），
 * 规则与研究报告 §7 的逐条对应及投影推演见 Wanxiang15KeyAlgebraTest，
 * 本文件只在 15 键上加一道存在性与顺序冒烟断言。
 */
class WanxiangCompanionSchemaGuardTest {

    private data class CompanionSpec(
        val file: String,
        val id: String,
        val layout: String,
        /** speller 字母表应含的字母（小写；15 键只含 15 个发送字母）。 */
        val letters: String,
    )

    private val SPECS = listOf(
        CompanionSpec(
            "wanxiang_14key.schema.yaml", "wanxiang_14key", "T14",
            "abcdefghijklmnopqrstuvwxyz",
        ),
        CompanionSpec(
            "wanxiang_15key.schema.yaml", "wanxiang_15key", "T15",
            "qwertasdfgzxcvb",
        ),
        CompanionSpec(
            "wanxiang_17key.schema.yaml", "wanxiang_17key", "T17",
            "abcdefghijklmnopqrstuvwxyz",
        ),
    )

    private fun schemaFile(name: String): File {
        val relative = "tools/wanxiang-builtin/$name"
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

    /** speller 段的 alphabet: 行（未加引号的原始串）。 */
    private fun spellerAlphabet(text: String): String {
        val line = text.lines().firstOrNull {
            it.trimStart().startsWith("alphabet:") && !it.trimStart().startsWith("#")
        }
        if (line == null) {
            fail("找不到 speller alphabet 行")
            error("unreachable")
        }
        return line.substringAfter("alphabet:").trim()
    }

    @Test
    fun companionSchemasHaveHimeSchemaFields() {
        for (spec in SPECS) {
            val file = schemaFile(spec.file)
            val disk = parseSchemaFile(file)
            assertEquals(spec.id, disk?.id)
            assertEquals(spec.layout, disk?.layout)
            assertEquals("FullWidth", disk?.punctuation)
            assertEquals("PinYin", disk?.kind)
            // parseSchemaFile 不采集 candidateKind，文本直断。
            assertTrue(
                "${spec.id} 须写 candidateKind PinYin",
                file.readText().contains("  candidateKind: \"PinYin\"\n"),
            )
        }
    }

    @Test
    fun companionSchemasUseLiteDictionaryWithOwnPrism() {
        for (spec in SPECS) {
            val text = schemaFile(spec.file).readText()
            assertTrue(
                "${spec.id} 主翻译器须挂 wanxiang_lite 词典",
                text.contains("  dictionary: wanxiang_lite"),
            )
            assertTrue(
                "${spec.id} 须用自有 prism 隔离学习词",
                text.contains("  prism: ${spec.id}"),
            )
            assertTrue(
                "${spec.id} 须用自有 user_dict 隔离学习词",
                text.contains("  user_dict: ${spec.id}"),
            )
        }
    }

    @Test
    fun companionSchemasUseLiteSpellingAlgebra() {
        for (spec in SPECS) {
            val text = schemaFile(spec.file).readText()
            assertTrue(
                "${spec.id} 拼写代数须引 lite 全拼",
                text.contains("wanxiang_algebra:/lite/全拼"),
            )
        }
    }

    @Test
    fun companion15KeyAlgebraAppends15JianAfterLite() {
        val text = schemaFile("wanxiang_15key.schema.yaml").readText()
        val lite = text.indexOf("wanxiang_algebra:/lite/全拼")
        val append = text.indexOf("- __append:")
        assertTrue("15 键代数须先引 lite 全拼", lite >= 0)
        assertTrue("15jian __append 须接在 lite 补丁之后", append > lite)
        assertTrue(
            "15 键代数须含 15jian 终末 xlit",
            text.contains("- xlit/QWERTASDFGZXCVB/qwertasdfgzxcvb/"),
        )
        assertTrue(
            "15 键代数须含多字母拼写擦除",
            text.contains("- erase/^[a-z]{2,}$/"),
        )
        // 14/17 键仍为结构版：只有 lite 补丁，无 __append。
        for (name in listOf("wanxiang_14key.schema.yaml", "wanxiang_17key.schema.yaml")) {
            assertFalse(
                "$name 不得含 15jian 规则",
                schemaFile(name).readText().contains("__append:"),
            )
        }
    }

    @Test
    fun companionSchemasDisableCorrection() {
        for (spec in SPECS) {
            val text = schemaFile(spec.file).readText()
            assertTrue(
                "${spec.id} 须关邻键纠错（合并键无邻键可纠）",
                text.contains("  enable_correction: false"),
            )
        }
    }

    @Test
    fun companionSchemasHaveExpectedSpellerAlphabet() {
        for (spec in SPECS) {
            val alphabet = spellerAlphabet(schemaFile(spec.file).readText())
            for (letter in spec.letters) {
                assertTrue(
                    "${spec.id} 拼写字母表须含 $letter",
                    alphabet.contains(letter),
                )
                assertTrue(
                    "${spec.id} 拼写字母表须含 ${letter.uppercaseChar()}",
                    alphabet.contains(letter.uppercaseChar()),
                )
            }
            // 字母表不得含预期之外的 a–z 字母（15 键只含 15 个发送字母）。
            for (letter in 'a'..'z') {
                if (letter !in spec.letters) {
                    assertTrue(
                        "${spec.id} 拼写字母表不得含 $letter",
                        !alphabet.contains(letter) &&
                            !alphabet.contains(letter.uppercaseChar()),
                    )
                }
            }
        }
    }

    @Test
    fun companionSchemasHaveNoActiveAutoPhrase() {
        for (spec in SPECS) {
            val lines = schemaFile(spec.file).readLines()
            val active = lines.filter {
                it.contains("auto_phrase") && !it.trimStart().startsWith("#")
            }
            assertTrue(
                "${spec.file} 不得启用 auto_phrase（禁学习门控绕过），命中行：$active",
                active.isEmpty(),
            )
        }
    }

    @Test
    fun companionSchemasHaveNoBannedNames() {
        for (spec in SPECS) {
            val lower = schemaFile(spec.file).readText().lowercase()
            for (banned in RimeKnowledgeAssetsTest.BANNED_NAMES) {
                assertTrue(
                    "${spec.file} 含第三方输入法名 $banned",
                    !lower.contains(banned),
                )
            }
        }
    }

    @Test
    fun defaultSchemaListEnablesCompanionSchemasInOrder() {
        val text = repoFile("tools/wanxiang-builtin/default.yaml").readText()
        assertEquals(
            listOf(
                "wanxiang_t9", "wanxiang_lite", "wanxiang_english", "wanxiang_mixedcode",
                "wanxiang_14key", "wanxiang_15key", "wanxiang_17key",
            ),
            parseDefaultYamlSchemaList(text),
        )
    }
}
