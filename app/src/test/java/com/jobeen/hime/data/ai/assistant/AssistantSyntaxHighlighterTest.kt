/* SPDX-License-Identifier: LGPL-2.1-or-later */
package com.jobeen.hime.data.ai.assistant

import org.junit.Assert.*
import org.junit.Test

/**
 * 扫描器纯逻辑测试（来源：配置助手移植 S1）。
 * 调色板对照度与 View 渲染部分不属于扫描器，见切片 2 的
 * AssistantMarkdownTest（纯 Kotlin 调色板＋Compose 渲染）。
 */
class AssistantSyntaxHighlighterTest {
    private fun sourceTokens(source: String, language: String, diff: Boolean = false) =
        AssistantSyntaxHighlighter.scan(source, language, diff).also { assertFalse(it.budgetExceeded) }.tokens

    private fun tokenText(source: String, tokens: List<AssistantSyntaxHighlighter.Token>, kind: AssistantSyntaxHighlighter.Kind) =
        tokens.filter { it.kind == kind }.map { source.substring(it.start, it.end) }

    @Test fun unifiedDiffKeepsHeadersOutOfSyntaxAndRecognizesTriplePrefixesInsideHunks() {
        val source = "diff --git a/file.yaml b/file.yaml\nindex abc..def 100644\n--- a/file.yaml\n+++ b/file.yaml\n" +
            "@@ -1,3 +1,3 @@ function: +12\n-old: -12 # removed\n+new: +12 # added\n" +
            "--- still source\n+++ still source\n unchanged: true\n\\ No newline at end of file\n" +
            "--- a/second.yaml\n+++ b/second.yaml\n@@ -0,0 +1 @@\n+next: false\n"
        val tokens = sourceTokens(source, "yaml", true)
        assertEquals(7, tokens.count { it.kind == AssistantSyntaxHighlighter.Kind.FILE_HEADER })
        assertEquals(2, tokens.count { it.kind == AssistantSyntaxHighlighter.Kind.HUNK_HEADER })
        assertEquals(listOf("-old: -12 # removed", "--- still source"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.REMOVED_LINE))
        assertEquals(listOf("+new: +12 # added", "+++ still source", "+next: false"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.ADDED_LINE))
        assertEquals(listOf("-12", "+12"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.NUMBER))
        assertEquals(listOf("# removed", "# added"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.COMMENT))
        val headers = tokens.filter { it.kind == AssistantSyntaxHighlighter.Kind.FILE_HEADER || it.kind == AssistantSyntaxHighlighter.Kind.HUNK_HEADER }
        val syntax = tokens.filter { it.kind in setOf(AssistantSyntaxHighlighter.Kind.KEY, AssistantSyntaxHighlighter.Kind.STRING, AssistantSyntaxHighlighter.Kind.NUMBER, AssistantSyntaxHighlighter.Kind.LITERAL, AssistantSyntaxHighlighter.Kind.COMMENT) }
        assertTrue(headers.none { header -> syntax.any { it.start < header.end && it.end > header.start } })
        assertTrue(tokens.filter { it.kind == AssistantSyntaxHighlighter.Kind.ADDED_MARKER }.all { source[it.start] == '+' && it.end == it.start + 1 })
        assertTrue(tokens.filter { it.kind == AssistantSyntaxHighlighter.Kind.REMOVED_MARKER }.all { source[it.start] == '-' && it.end == it.start + 1 })
    }

    @Test fun jsonDiffColorsBothPayloadsWithoutConsumingNegativeSignsOrEscapes() {
        val source = "--- layout.json\r\n+++ layout.json\r\n@@ -1 +1 @@\r\n" +
            "-\t{\"x\": -0.5e+2, \"path\": \"C:\\\\a\\t\\\"b\", \"on\": false}\r\n" +
            "+\t{\"x\": 2, \"path\": \"C:\\\\a\\t\\\"b\", \"on\": true}\r\n"
        val tokens = sourceTokens(source, "json", true)
        assertEquals(listOf("-0.5e+2", "2"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.NUMBER))
        assertEquals(listOf("false", "true"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.LITERAL))
        assertEquals(listOf("\"x\"", "\"path\"", "\"on\"", "\"x\"", "\"path\"", "\"on\""), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.KEY))
        assertEquals(2, tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.STRING).size)
        assertTrue(tokens.all { it.start >= 0 && it.end <= source.length && it.start < it.end })
        assertTrue(tokens.filter { it.kind == AssistantSyntaxHighlighter.Kind.NUMBER }.map { it.tone }.toSet().containsAll(setOf(AssistantSyntaxHighlighter.Tone.ADDED, AssistantSyntaxHighlighter.Tone.REMOVED)))
    }

    @Test fun yamlUnderstandsCommentsQuotedKeysBlockScalarsAndSignedNumbersWithoutParsingValues() {
        val source = "schema:\n  # 配置说明\n  name: 'it''s # literal'\n  \"escaped/key\": \"a\\t\\\"b\"\n" +
            "  number: -1.5e+2\n  positive: +12\n  hex: 0x2A\n  enabled: true\n  nullish: ~\n" +
            "  url: https://example.com/#hash\n  content: |-\n    # not a comment\n    + literal\n" +
            "  aliases: [ &key value, *key ]\n"
        val tokens = sourceTokens(source, "yaml")
        assertEquals(tokens, sourceTokens(source, "yml"))
        assertEquals(listOf("# 配置说明"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.COMMENT))
        assertEquals(listOf("-1.5e+2", "+12", "0x2A"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.NUMBER))
        assertEquals(listOf("true", "~"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.LITERAL))
        assertTrue(tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.KEY).containsAll(listOf("schema", "\"escaped/key\"", "url", "content")))
        assertTrue(tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.STRING).containsAll(listOf("'it''s # literal'", "https://example.com/#hash",
            "    # not a comment", "    + literal")))
        assertTrue(tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.META).containsAll(listOf("|-", "&key", "*key")))
    }

    @Test fun sequenceMappingBlockScalarsEndAtTheirKeyColumnInOrdinaryYaml() {
        for (prefix in listOf("- ", "  - ", "- - ", "  -   -    "))
            for (key in listOf("text", "\"text\""))
                for (header in listOf("|", ">-", "|2")) {
                    val siblingIndent = " ".repeat(prefix.length)
                    val body = "$siblingIndent  body: true # 😀 literal"
                    val source = "$prefix$key: $header\n$body\n\n" +
                        "${siblingIndent}enabled: true\n${siblingIndent}count: 12\n"
                    val tokens = sourceTokens(source, "yaml")
                    assertEquals(listOf(key, "enabled", "count"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.KEY))
                    assertEquals(listOf(body), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.STRING))
                    assertEquals(listOf("true"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.LITERAL))
                    assertEquals(listOf("12"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.NUMBER))
                    assertTrue(tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.COMMENT).isEmpty())
                    assertEquals(listOf(header), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.META))
                }
    }

    @Test fun directSequenceBlockScalarsKeepIndentedSyntaxLookingTextAsStrings() {
        val body = "  enabled: true # literal"
        val source = "- |\n$body\n- false\n"
        val tokens = sourceTokens(source, "yaml")
        assertEquals(listOf(body), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.STRING))
        assertEquals(listOf("false"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.LITERAL))
        assertTrue(tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.KEY).isEmpty())
        assertTrue(tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.COMMENT).isEmpty())
    }

    @Test fun sequenceMappingBlockScalarDiffsRestoreSiblingSyntaxOnBothIndependentSides() {
        for (prefix in listOf("- ", "  - ", "- - ", "  -   -    "))
            for (blockTone in listOf(AssistantSyntaxHighlighter.Tone.REMOVED, AssistantSyntaxHighlighter.Tone.ADDED)) {
                val siblingIndent = " ".repeat(prefix.length)
                val body = "$siblingIndent  body: true # 😀 literal"
                val lines = if (blockTone == AssistantSyntaxHighlighter.Tone.REMOVED) listOf(
                    "@@ -1,4 +1,2 @@", "-${prefix}text: |", "+${prefix}text: false", "-$body", "-",
                    "-${siblingIndent}enabled: false", "+${siblingIndent}enabled: true")
                else listOf(
                    "@@ -1,2 +1,4 @@", "-${prefix}text: false", "+${prefix}text: >-", "+$body", "+",
                    "-${siblingIndent}enabled: false", "+${siblingIndent}enabled: true")
                val source = lines.joinToString("\r\n", postfix = "\r\n")
                val tokens = sourceTokens(source, "yaml", true)
                assertEquals(listOf("text", "text", "enabled", "enabled"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.KEY))
                assertEquals(listOf(body), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.STRING))
                assertEquals(listOf(AssistantSyntaxHighlighter.Tone.REMOVED, AssistantSyntaxHighlighter.Tone.ADDED), tokens.filter {
                    it.kind == AssistantSyntaxHighlighter.Kind.KEY && source.substring(it.start, it.end) == "enabled"
                }.map { it.tone })
                val removedLiterals = tokens.filter { it.kind == AssistantSyntaxHighlighter.Kind.LITERAL && it.tone == AssistantSyntaxHighlighter.Tone.REMOVED }
                val addedLiterals = tokens.filter { it.kind == AssistantSyntaxHighlighter.Kind.LITERAL && it.tone == AssistantSyntaxHighlighter.Tone.ADDED }
                assertEquals(if (blockTone == AssistantSyntaxHighlighter.Tone.REMOVED) listOf("false") else listOf("false", "false"),
                    removedLiterals.map { source.substring(it.start, it.end) })
                assertEquals(if (blockTone == AssistantSyntaxHighlighter.Tone.ADDED) listOf("true") else listOf("false", "true"),
                    addedLiterals.map { source.substring(it.start, it.end) })
                assertTrue(tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.COMMENT).isEmpty())
                val scalar = tokens.single { it.kind == AssistantSyntaxHighlighter.Kind.STRING }
                assertEquals(blockTone, scalar.tone)
                assertEquals(source.indexOf(body), scalar.start)
                assertEquals(scalar.start + body.length, scalar.end)
                assertTrue(tokens.all { it.start >= 0 && it.end <= source.length && it.start < it.end })
            }
    }

    @Test fun removedYamlStateCannotTurnAddedCommentsOrLiteralsIntoOldScalarText() {
        for (old in listOf("|", "\"unfinished")) {
            val source = "@@ -1,2 +1,2 @@\n-text: $old\n+text: false\n-  # old scalar\n+next: true # new comment\n"
            val tokens = sourceTokens(source, "yaml", true)
            assertEquals(listOf("false", "true"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.LITERAL))
            assertEquals(listOf("# new comment"), tokenText(source, tokens, AssistantSyntaxHighlighter.Kind.COMMENT))
            assertTrue(tokens.any { it.kind == AssistantSyntaxHighlighter.Kind.STRING && it.tone == AssistantSyntaxHighlighter.Tone.REMOVED &&
                source.substring(it.start, it.end).contains("# old scalar") })
        }
    }

    @Test fun unsupportedLanguagesStayPlainAndGenericDiffStillHasRedGreenRows() {
        assertTrue(sourceTokens("val number = 42", "kotlin").isEmpty())
        val source = "--- a\n+++ b\n@@ -1 +1 @@\n-before: 1\n+after: 2\n"
        val generic = sourceTokens(source, "diff", true)
        assertTrue(generic.any { it.kind == AssistantSyntaxHighlighter.Kind.ADDED_LINE })
        assertTrue(generic.any { it.kind == AssistantSyntaxHighlighter.Kind.REMOVED_LINE })
        assertTrue(generic.none { it.kind == AssistantSyntaxHighlighter.Kind.KEY || it.kind == AssistantSyntaxHighlighter.Kind.NUMBER })
    }

    @Test fun eachHighlightBudgetFallsBackCompletely() {
        val overCharacters = "[".repeat(AssistantSyntaxHighlighter.MAX_CHARS + 1)
        val overLines = "\n".repeat(AssistantSyntaxHighlighter.MAX_LINES + 1)
        val overSpans = "[0,0,0,0,0,0,0,0]\n".repeat(300)
        for (source in listOf(overCharacters, overLines, overSpans)) {
            val plan = AssistantSyntaxHighlighter.scan(source, "json")
            assertTrue(plan.budgetExceeded)
            assertTrue(plan.tokens.isEmpty())
        }
        val unterminated = "key: \"" + "\\".repeat(10000)
        assertFalse(AssistantSyntaxHighlighter.scan(unterminated, "yaml").budgetExceeded)
    }
}
