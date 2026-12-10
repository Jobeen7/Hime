// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.image

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-R10 / SK-D19：SceneryBackgrounds.applyToStyle 生产零调用——
 * 实际激活走预设 id 一条路（#330 报告确认；#330 未接线本函数，
 * 执行前已核对 #330 文件清单）。删除死 API，不留第二条激活路
 * 的误导。源码扫描口径（沿 IconThemeSwitchWiringTest 既有做法）。
 */
class ApplyToStyleRemovedTest {

    @Test fun applyToStyle_hasNoProductionReferences() {
        val mainRoot = resolveMainRoot()
        val hits = mainRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file -> file.readLines().mapIndexed { i, line -> file to (i + 1 to line) } }
            .filter { (_, line) -> line.second.contains("applyToStyle") }
            .toList()
        assertTrue(
            "applyToStyle 应已删除，仍有引用：$hits",
            hits.isEmpty(),
        )
    }

    @Test fun sceneryActivationDocs_doNotPromiseSecondPath() {
        val source = File(resolveMainRoot(), "skin/image/SceneryBackgrounds.kt").readText()
        assertFalse(
            "头注不得再把 applyToStyle 写成接线链路",
            source.contains("[applyToStyle]"),
        )
    }

    private fun resolveMainRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/java/com/jobeen/hime/skin/image/SceneryBackgrounds.kt").isFile) {
                return File(dir, "src/main/java/com/jobeen/hime")
            }
            dir = dir.parentFile
        }
        throw IllegalStateException("module main root not found")
    }
}
