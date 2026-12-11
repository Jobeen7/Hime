// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-R6：GIF 背景是死代码——`gifDrawable` 全仓只在两处被 stop 后置
 * null，永不赋非 null；`applyWindowBackground` 注释称“动画 GIF 解
 * 原文件成 AnimatedImageDrawable”无对应代码；GIF 经 BitmapFactory
 * 解码只剩静态首帧。决定：删字段与注释，文档注明只显示首帧。
 */
class GifBackgroundDeadCodeTest {

    @Test fun gifDrawable_hasNoProductionReferences() {
        val mainRoot = resolveMainRoot()
        val hits = mainRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().mapIndexed { i, line -> "${file.name}:${i + 1}: $line" }
            }
            .filter { it.contains("gifDrawable") }
            .toList()
        assertTrue("gifDrawable 死代码应已删除：$hits", hits.isEmpty())
    }

    @Test fun applyWindowBackground_documentsFirstFrameOnly() {
        val source = File(
            resolveMainRoot(),
            "input/keyboard/window/KeyboardWindowView.kt",
        ).readText()
        assertTrue(
            "应注明 GIF 背景只显示首帧",
            source.contains("GIF 背景只显示首帧"),
        )
    }

    private fun resolveMainRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/java/com/jobeen/hime/input/keyboard/window/KeyboardWindowView.kt").isFile) {
                return File(dir, "src/main/java/com/jobeen/hime")
            }
            dir = dir.parentFile
        }
        throw IllegalStateException("module main root not found")
    }
}
