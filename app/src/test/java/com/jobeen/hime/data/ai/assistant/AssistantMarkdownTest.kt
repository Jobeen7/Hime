/* SPDX-License-Identifier: LGPL-2.1-or-later */
package com.jobeen.hime.data.ai.assistant

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.*
import org.junit.Test

/**
 * Markdown 解析＋调色板测试（来源：配置助手移植 S1，切片 2）。
 *
 * 来源的 AssistantMarkdownViewTest 是 Robolectric＋View 断言；
 * Hime 版解析是纯 Kotlin、渲染是 Compose，故这里断言块模型与
 * AnnotatedString span（渲染层只按模型画，不再二次解析）。
 */
class AssistantMarkdownTest {
    private val style = AssistantMarkdownStyle(
        bodyText = 0xff1a1a1a.toInt(),
        codeSurface = 0xfff0f0f0.toInt(),
        link = 0xff0059a7.toInt(),
    )

    private fun parse(source: String) = AssistantMarkdownParser.parseMarkdown(source, style)

    @Test fun headingsListsQuotesAndParagraphsParseIntoBlocks() {
        val blocks = parse("# 标题\n\n段落第一行\n第二行\n\n- 一项\n1. 两项\n\n> 引用\n> 第二行\n")
        assertEquals(AssistantMarkdownBlock.Heading::class, blocks[0]::class)
        assertEquals(1, (blocks[0] as AssistantMarkdownBlock.Heading).level)
        assertEquals("标题", blocks[0].let { (it as AssistantMarkdownBlock.Heading).text.text })
        assertEquals("段落第一行\n第二行", (blocks[1] as AssistantMarkdownBlock.Paragraph).text.text)
        assertEquals("• 一项", (blocks[2] as AssistantMarkdownBlock.ListItem).text.text)
        assertEquals("1. 两项", (blocks[3] as AssistantMarkdownBlock.ListItem).text.text)
        assertEquals("引用\n第二行", (blocks[4] as AssistantMarkdownBlock.Quote).text.text)
    }

    @Test fun fencesUseOnlyTheRequestedLanguageAndPreserveContent() {
        for ((language, source) in listOf("json" to "{\"key\": -12}", "yaml" to "key: +12 # comment", "yml" to "key: false")) {
            val blocks = parse("```$language\n$source\n```")
            assertEquals(1, blocks.size)
            val code = blocks[0] as AssistantMarkdownBlock.Code
            assertEquals(source, code.lines.joinToString("\n") { it.text.text })
            assertTrue(code.lines.any { it.text.spanStyles.isNotEmpty() })
        }
        val diff = "-old\n+new"
        val diffBlocks = parse("```diff\n$diff\n```")
        val diffCode = diffBlocks[0] as AssistantMarkdownBlock.Code
        assertEquals(diff, diffCode.lines.joinToString("\n") { it.text.text })
        assertTrue(diffCode.lines[0].background != null)
        assertTrue(diffCode.lines[1].background != null)
        assertNotEquals(diffCode.lines[0].background, diffCode.lines[1].background)
        val kotlin = parse("```kotlin\nval n = 42\n```")[0] as AssistantMarkdownBlock.Code
        // 未支持的高亮语言只剩等宽基底样式，不带任何语法 token 样式。
        assertTrue(kotlin.lines.all { line ->
            line.text.spanStyles.all { it.item.fontFamily == FontFamily.Monospace }
        })
    }

    @Test fun tablesParseHeaderAlignmentsAndRows() {
        val blocks = parse("| 名称 | 数量 |\n| :---: | ---: |\n| 苹果 | 3 |\n| 梨 | 12 |\n")
        assertEquals(1, blocks.size)
        val table = blocks[0] as AssistantMarkdownBlock.Table
        assertEquals(listOf("名称", "数量"), table.header.map { it.text })
        assertEquals(listOf(AssistantTableAlign.CENTER, AssistantTableAlign.END), table.aligns)
        assertEquals(2, table.rows.size)
        assertEquals(listOf("苹果", "3"), table.rows[0].map { it.text })
        assertEquals(listOf("梨", "12"), table.rows[1].map { it.text })
    }

    @Test fun inlineBoldItalicCodeAndLinksBecomeSpans() {
        val blocks = parse("这是 **粗体** 与 *斜体* 与 `代码` 与 [文字](https://example.com) 与 ![图](https://example.com/x.png)。")
        val text = (blocks[0] as AssistantMarkdownBlock.Paragraph).text
        assertEquals("这是 粗体 与 斜体 与 代码 与 文字 与 ![图](https://example.com/x.png)。", text.text)
        val bold = text.spanStyles.single { it.item.fontWeight == FontWeight.Bold }
        assertEquals("粗体", text.text.substring(bold.start, bold.end))
        val italic = text.spanStyles.single { it.item.fontStyle == FontStyle.Italic }
        assertEquals("斜体", text.text.substring(italic.start, italic.end))
        val code = text.spanStyles.single { it.item.fontFamily == FontFamily.Monospace }
        assertEquals("代码", text.text.substring(code.start, code.end))
        val link = text.getStringAnnotations("URL", 0, text.length).single()
        assertEquals("https://example.com", link.item)
        assertEquals("文字", text.text.substring(link.start, link.end))
        // 图片不渲染、不取媒体：原样留在正文里。
        assertTrue(text.text.contains("![图]"))
    }

    @Test fun unsafeLinksStayLiteralText() {
        val blocks = parse("[点我](javascript:alert(1)) 与 [文件](file:///etc/passwd)。")
        val text = (blocks[0] as AssistantMarkdownBlock.Paragraph).text
        assertTrue(text.getStringAnnotations("URL", 0, text.length).isEmpty())
        assertTrue(AssistantMarkdownParser.safeHttp("https://example.com/a?b=c"))
        assertFalse(AssistantMarkdownParser.safeHttp("javascript:alert(1)"))
        assertFalse(AssistantMarkdownParser.safeHttp("https://user@example.com/"))
    }

    @Test fun codeAndDiffEntryPointsPreserveSource() {
        val source = "{\"key\": -12, \"enabled\": true}"
        val code = AssistantMarkdownParser.parseCode(source, "json", style)[0] as AssistantMarkdownBlock.Code
        assertEquals(source, code.lines.joinToString("\n") { it.text.text })
        assertTrue(code.lines.any { it.text.spanStyles.isNotEmpty() })
        val diffSource = "--- before.json\r\n+++ after.json\r\n@@ -1 +1 @@\r\n-\t$source\r\n+\t$source\r\n"
        val diff = AssistantMarkdownParser.parseDiff(diffSource, "json", style)[0] as AssistantMarkdownBlock.Code
        assertEquals(diffSource, diff.lines.joinToString("\n") { it.text.text })
        val backgrounds = diff.lines.mapNotNull { it.background }
        assertEquals(2, backgrounds.size)
        assertNotEquals(backgrounds[0], backgrounds[1])
        assertTrue(diff.lines.any { it.text.spanStyles.size > 8 })
    }

    @Test fun largeMaliciousTextKeepsItsTail() {
        val tail = "\n+ final-change\t -1 +2 😀"
        val source = "+\"" + "\\".repeat(2 * 1024 * 1024 - tail.length - 2) + tail
        val diff = AssistantMarkdownParser.parseDiff(source, "json", style)[0] as AssistantMarkdownBlock.Code
        assertEquals(source, diff.lines.joinToString("\n") { it.text.text })
        assertTrue(diff.lines.joinToString("\n") { it.text.text }.endsWith(tail))
        // 超预算丢高亮、只剩等宽基底样式：不带任何语法 token 样式。
        assertTrue(diff.lines.all { line ->
            line.text.spanStyles.all { it.item.fontFamily == FontFamily.Monospace }
        })
        assertTrue(diff.lines.all { it.background == null })
    }

    @Test fun paletteKeepsEveryTokenReadableOnLightAndDarkSurfaces() {
        // 深浅两面 × 三种行底色 × 全部 token 种类的前景色 ≥ 4.5:1。
        for ((surface, text) in listOf(0xfff5f5f5.toInt() to 0xff1a1a1a.toInt(), 0xff1e1e1e.toInt() to 0xffe8e8e8.toInt())) {
            val palette = AssistantSyntaxPalette(surface, text)
            for (tone in AssistantSyntaxHighlighter.Tone.entries) {
                for (kind in AssistantSyntaxHighlighter.Kind.entries) {
                    val contrast = AssistantSyntaxPalette.contrast(
                        palette.foreground(kind, tone), palette.background(tone),
                    )
                    assertTrue("$kind/$tone contrast $contrast", contrast >= 4.5)
                }
                assertNotEquals(
                    palette.background(AssistantSyntaxHighlighter.Tone.ADDED),
                    palette.background(AssistantSyntaxHighlighter.Tone.REMOVED),
                )
            }
        }
        // 候选色本身可读时原样留，不被拉向黑白。
        val palette = AssistantSyntaxPalette(0xffffffff.toInt(), 0xff000000.toInt())
        assertEquals(Color(0xff0059a7.toInt()), Color(palette.foreground(AssistantSyntaxHighlighter.Kind.KEY, AssistantSyntaxHighlighter.Tone.PLAIN)))
    }
}
