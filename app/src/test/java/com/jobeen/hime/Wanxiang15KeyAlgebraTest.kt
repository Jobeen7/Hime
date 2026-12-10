// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 15 键 15jian 代数规则测试（research-t15-algebra-2026-12-10 §7 方案 A）。
 *
 * 测试级别：静态规则断言 + 投影推演测试（非 librime 端到端）。
 * 仓内无现成代数投影测试口径（Kotlin 侧无任何 xform/xlit 求值代码），
 * 故本文件自带一个最小投影求值器，按 librime calculus 语义实现
 * （abbrev 派生保留原拼写；xform/xlit 替换；erase 删除；规则按顺序
 * 作用于每个拼写），输入为从 schema 文件实读的 15jian 规则。
 * 候选排序、补全、联想、反查与用户词典学习均不在本测试覆盖内，
 * 须主机 librime 实测（报告 §8），见工人报告已知差距。
 *
 * 上游 lite abbrev 规则（仅 3 条能产出单字母拼写；其余 lite derive
 * 规则产物均为 2 字母以上，终末 erase 一并擦除，故推演只列这 3 条）：
 * amzxyz/rime-wanxiang 分支 wanxiang 的 wanxiang_algebra.yaml
 * （blob eed3131aefd25e6db4899256c4b4c532467d8e5e）lite/全拼节。
 */
class Wanxiang15KeyAlgebraTest {

    /** 研究报告 §7 的完整规则清单（顺序即生效顺序：29 条）。 */
    private val expectedRules = listOf(
        "erase/^a$/",
        "erase/^e$/",
        "erase/^o$/",
        "erase/^er$/",
        "xform/^zh\$/T/",
        "xform/^ch\$/G/",
        "xform/^sh\$/B/",
        "xform/^b\$/Q/",
        "xform/^p\$/W/",
        "xform/^m\$/E/",
        "xform/^r\$/R/",
        "xform/^f\$/R/",
        "xform/^z\$/T/",
        "xform/^d\$/A/",
        "xform/^t\$/S/",
        "xform/^n\$/D/",
        "xform/^l\$/F/",
        "xform/^c\$/G/",
        "xform/^g\$/Z/",
        "xform/^j\$/Z/",
        "xform/^k\$/X/",
        "xform/^q\$/X/",
        "xform/^h\$/C/",
        "xform/^x\$/C/",
        "xform/^y\$/V/",
        "xform/^w\$/V/",
        "xform/^s\$/B/",
        "xlit/QWERTASDFGZXCVB/qwertasdfgzxcvb/",
        "erase/^[a-z]{2,}\$/",
    )

    /** 上游 lite/全拼的 3 条 abbrev 规则（见文件头注释的来源）。 */
    private val liteAbbrevRules = listOf(
        """abbrev/^([zcs]h).+$/$1/""",
        """abbrev/^([qwrtypsdfghjklzxcbnm]).+$/$1/""",
        """abbrev/^([aoe])([ioun])$/$1/""",
    )

    private sealed interface AlgebraRule
    private data class Abbrev(val pattern: Regex, val replacement: String) : AlgebraRule
    private data class Xform(val pattern: Regex, val replacement: String) : AlgebraRule
    private data class Xlit(val from: String, val to: String) : AlgebraRule
    private data class Erase(val pattern: Regex) : AlgebraRule

    private fun schemaFile(): File {
        val relative = "tools/wanxiang-builtin/wanxiang_15key.schema.yaml"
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

    /** 从 schema 实读 __patch 列表内 __append 字面元素的规则行。 */
    private fun read15JianRules(text: String): List<String> {
        val marker = "      - __append:\n"
        val start = text.indexOf(marker)
        if (start < 0) fail("15 键 schema 代数段找不到 __append 字面元素")
        val rules = mutableListOf<String>()
        for (line in text.substring(start + marker.length).lines()) {
            if (!line.startsWith("        - ")) break
            val rule = line.substring("        - ".length).trim()
            if (!rule.startsWith("erase/") && !rule.startsWith("xform/") &&
                !rule.startsWith("xlit/")
            ) {
                fail("__append 块含非代数规则行：$rule")
            }
            rules += rule
        }
        return rules
    }

    private fun parseRule(rule: String): AlgebraRule {
        val parts = rule.split("/")
        require(parts.size >= 3) { "规则格式非法：$rule" }
        return when (parts[0]) {
            "abbrev" -> Abbrev(Regex(parts[1]), parts[2])
            "xform" -> Xform(Regex(parts[1]), parts[2])
            "xlit" -> Xlit(parts[1], parts[2])
            "erase" -> Erase(Regex(parts[1]))
            else -> error("未知规则 kind：$rule")
        }
    }

    /** 最小投影求值器：音节 → 拼写集，按规则顺序逐条作用。 */
    private fun project(syllable: String, rules: List<AlgebraRule>): Set<String> {
        var spellings = setOf(syllable)
        for (rule in rules) {
            spellings = when (rule) {
                is Abbrev -> {
                    val derived = spellings.mapNotNull { spelling ->
                        if (rule.pattern.containsMatchIn(spelling)) {
                            rule.pattern.replace(spelling, rule.replacement)
                        } else {
                            null
                        }
                    }
                    spellings + derived
                }
                is Xform -> spellings.map { spelling ->
                    if (rule.pattern.containsMatchIn(spelling)) {
                        rule.pattern.replace(spelling, rule.replacement)
                    } else {
                        spelling
                    }
                }.toSet()
                is Xlit -> spellings.map { spelling ->
                    spelling.map { ch ->
                        val index = rule.from.indexOf(ch)
                        if (index >= 0) rule.to[index] else ch
                    }.joinToString("")
                }.toSet()
                is Erase -> spellings.filterNot {
                    rule.pattern.containsMatchIn(it)
                }.toSet()
            }
        }
        return spellings
    }

    private fun pipelineRules(): List<AlgebraRule> {
        val text = schemaFile().readText()
        val rules = read15JianRules(text)
        assertEquals("15jian 规则须与研究报告 §7 逐条对应", expectedRules, rules)
        return (liteAbbrevRules + rules).map(::parseRule)
    }

    @Test
    fun fifteenJianRulesMatchResearchSection7InOrder() {
        val text = schemaFile().readText()
        assertEquals(
            "15jian 规则须与研究报告 §7 逐条对应（29 条，顺序即生效顺序）",
            expectedRules,
            read15JianRules(text),
        )
    }

    @Test
    fun litePatchComesBefore15JianAppend() {
        val text = schemaFile().readText()
        val lite = text.indexOf("wanxiang_algebra:/lite/全拼")
        val append = text.indexOf("- __append:")
        assertTrue("15 键代数须先引 lite 全拼", lite >= 0)
        assertTrue("15jian __append 须接在 lite 补丁之后", append > lite)
    }

    @Test
    fun endToEndFourGroupsProjectToSendLetters() {
        val rules = pipelineRules()
        // 报告 §7 端到端验算：输入码 = 每字音节的发送字母。
        assertEquals(setOf("d"), project("ni", rules))
        assertEquals(setOf("c"), project("hao", rules))
        assertEquals(setOf("t"), project("zhong", rules))
        assertEquals(setOf("z"), project("guo", rules))
        assertEquals(setOf("r"), project("fang", rules))
        assertEquals(setOf("r"), project("fa", rules))
        assertEquals(setOf("b"), project("shou", rules))
        assertEquals(setOf("a"), project("dao", rules))
        // 全拼原拼写须被终末 erase 擦除，不得残留。
        for (syllable in listOf("ni", "hao", "zhong", "guo", "fang", "fa", "shou", "dao")) {
            assertFalse(
                "$syllable 的全拼不得残留为拼写",
                syllable in project(syllable, rules),
            )
        }
    }

    @Test
    fun zeroInitialSyllablesProjectToNothing() {
        val rules = pipelineRules()
        // 报告 §6.2：12 个零声母音节在 15 键上实质不可输入。
        for (syllable in listOf(
            "a", "ai", "an", "ang", "ao",
            "e", "ei", "en", "eng", "er",
            "o", "ou",
        )) {
            assertEquals(
                "$syllable 应无拼写（零声母不可输入）",
                emptySet<String>(),
                project(syllable, rules),
            )
        }
    }

    @Test
    fun accidentalFullSyllablesDoNotSurviveAsSpellings() {
        val rules = pipelineRules()
        // 报告 §6.4：22 个偶然全音节——双键输入恰好拼成的完整音节不得
        // 残留为拼写，否则单字会抢在双字词前面；只剩单字母发送码。
        val expected = mapOf(
            "ba" to "q", "pa" to "w", "ma" to "e", "fa" to "r",
            "da" to "a", "ta" to "s", "la" to "f", "ga" to "z",
            "za" to "t", "ca" to "g", "sa" to "b", "wa" to "v",
            "me" to "e", "de" to "a", "le" to "f", "ge" to "z",
            "re" to "r", "te" to "s", "ze" to "t", "ce" to "g",
            "se" to "b",
        )
        assertEquals("偶然全音节须为 22 个（21 双字母 + er）", 22, expected.size + 1)
        for ((syllable, sendLetter) in expected) {
            assertEquals(
                "$syllable 不得残留为拼写，只剩发送字母 $sendLetter",
                setOf(sendLetter),
                project(syllable, rules),
            )
        }
        // er 是唯一的零声母偶然匹配：全拼与简写一并擦除，无拼写。
        assertEquals(emptySet<String>(), project("er", rules))
    }
}
