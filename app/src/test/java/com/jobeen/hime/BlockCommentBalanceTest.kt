// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 块注释闭合守门（PR #338 首轮 CI 红：ThemeArchive.kt 的 KDoc 里
 * 写了 scenery 目录加星号 png 拼成的路径，其中的斜杠星号被当成
 * 嵌套块注释的开端，永不闭合，文件尾报 Unclosed comment，
 * main 编译全失败）。
 *
 * 只断言“每文件块注释深度在 EOF 归零”，不禁合法的平衡嵌套
 * （如 RichMediaCommitter.kt:58 的嵌套注释是平衡的，可编译）。
 * 扫描时跳过字符串、字符与行注释内的注释起始/结束符。
 */
class BlockCommentBalanceTest {

    @Test
    fun blockComments_areClosedAtEndOfFile() {
        val root = resolveProjectRoot()
        val sources = File(root, "src/main").walkTopDown()
            .filter { it.isFile && it.extension == "kt" } +
            File(root, "src/test").walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
        val hits = mutableListOf<String>()
        for (file in sources) {
            val depth = blockCommentDepthAtEof(file.readText())
            if (depth != 0) {
                hits += "${file.relativeTo(root)}: unclosed block comment (depth $depth at EOF)"
            }
        }
        assertTrue(
            "block comments must be closed at EOF, found: ${hits.take(10)}",
            hits.isEmpty(),
        )
    }

    /** 扫描源码文本，返回 EOF 时的块注释嵌套深度（0 = 全部闭合）。 */
    internal fun blockCommentDepthAtEof(text: String): Int {
        var depth = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (depth == 0) {
                when {
                    text.startsWith("//", i) -> {
                        val nl = text.indexOf('\n', i)
                        i = if (nl < 0) text.length else nl
                    }
                    text.startsWith("/*", i) -> {
                        depth = 1
                        i += 2
                    }
                    text.startsWith("\"\"\"", i) -> {
                        val end = text.indexOf("\"\"\"", i + 3)
                        i = if (end < 0) text.length else end + 3
                    }
                    c == '"' -> {
                        var j = i + 1
                        while (j < text.length && text[j] != '"' && text[j] != '\n') {
                            if (text[j] == '\\') j++
                            j++
                        }
                        i = minOf(j + 1, text.length)
                    }
                    c == '\'' -> {
                        var j = i + 1
                        while (j < text.length && text[j] != '\'' && text[j] != '\n') {
                            if (text[j] == '\\') j++
                            j++
                        }
                        i = minOf(j + 1, text.length)
                    }
                    else -> i++
                }
            } else {
                when {
                    text.startsWith("/*", i) -> {
                        depth++
                        i += 2
                    }
                    text.startsWith("*/", i) -> {
                        depth--
                        i += 2
                    }
                    else -> i++
                }
            }
        }
        return depth
    }

    private fun resolveProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/values/strings.xml").isFile) return dir
            dir = dir.parentFile
        }
        throw IllegalStateException("project root not found")
    }
}
