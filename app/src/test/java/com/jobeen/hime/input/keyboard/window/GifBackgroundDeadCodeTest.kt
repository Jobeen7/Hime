// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-R6 原结论：GIF 动图字段是死代码，已删。皮肤再核查 B 组补齐
 * 动图链：首帧位图走既有解码（摆放/镜像/回落），Android 9+ 经
 * SkinImageStore.requestAnimated 解 AnimatedImageDrawable 循环
 * 播放；旧死字段名仍不得回潮。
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

    @Test fun applyWindowBackground_wiresAnimatedGif() {
        val source = File(
            resolveMainRoot(),
            "input/keyboard/window/KeyboardWindowView.kt",
        ).readText()
        assertTrue(
            "应接 GIF 动图层（requestAnimated）",
            source.contains("refreshAnimatedBackground") &&
                source.contains("requestAnimated"),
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
