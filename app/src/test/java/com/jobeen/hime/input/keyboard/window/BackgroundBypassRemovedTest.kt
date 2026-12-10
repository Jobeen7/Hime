// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-R7 接线守门：两条背景旁路统一走主背景管线。
 * - 快照旁路 `applySnapshotBackground` 删除（快照背景图已由
 *   `applySnapshotColors` 投影进方案 `backgroundImageAsset`，
 *   主管线 `applyWindowBackground` 解码并施加效果）。
 * - 自创布局旁路（`CustomLayoutStore` 背景字节）不再直接挂原图，
 *   改经共享效果变换 `effectedBackgroundBitmap`（与主路
 *   `applyBackgroundBitmap` 同一套 BackgroundImageEffect）。
 */
class BackgroundBypassRemovedTest {

    @Test fun applySnapshotBackground_hasNoProductionReferences() {
        val mainRoot = resolveMainRoot()
        val hits = mainRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().mapIndexed { i, line -> "${file.name}:${i + 1}: $line" }
            }
            .filter { it.contains("applySnapshotBackground") }
            .toList()
        assertTrue("快照背景旁路应已删除：$hits", hits.isEmpty())
    }

    @Test fun customLayoutBackground_goesThroughEffectTransform() {
        val source = File(
            resolveMainRoot(),
            "input/keyboard/window/KeyboardWindowView.kt",
        ).readText()
        assertTrue(
            "自创布局背景应经 effectedBackgroundBitmap 施加效果",
            source.contains("effectedBackgroundBitmap(bitmap,"),
        )
        assertFalse(
            "自创布局背景不得再直接挂原图",
            source.contains("BitmapDrawable(resources, bitmap)"),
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
