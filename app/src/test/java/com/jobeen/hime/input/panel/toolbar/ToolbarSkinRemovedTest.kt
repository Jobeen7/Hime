// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.panel.toolbar

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-R3：皮肤工具栏已死——ToolbarSkinResolution.resolve() 是桩（恒返出厂默认），
 * toolbarStyle / toolbarLayout 全仓零赋值点（解析函数已随 v3 死壳删除），
 * 构造点从不传入。决定：删除死壳，只留图标主题覆盖（toolbar.* 槽位）。
 * 源码扫描口径（沿 IconThemeSwitchWiringTest 既有做法）。
 * 例外：外部皮肤包转换层读声明里的 toolbarLayout 单元格、把图标
 * 映射进图标主题槽位（2026-12-15 效果对照修复）——那是喂图标
 * 主题覆盖，不是复活皮肤工具栏渲染死壳，故只放行该文件。
 */
class ToolbarSkinRemovedTest {

    @Test fun skinToolbarSymbols_haveNoProductionReferences() {
        val mainRoot = resolveMainRoot()
        val hits = mainRoot.walkTopDown()
            .filter {
                it.isFile && it.extension == "kt" &&
                    it.name != "ExternalSkinPackConverter.kt"
            }
            .flatMap { file ->
                file.readLines().mapIndexed { i, line -> "${file.name}:${i + 1}: $line" }
            }
            .filter { line ->
                line.contains("toolbarStyle") ||
                    line.contains("toolbarLayout") ||
                    line.contains("ToolbarSkinResolution")
            }
            .toList()
        assertTrue(
            "皮肤工具栏死壳应已删除，仍有生产引用：$hits",
            hits.isEmpty(),
        )
    }

    @Test fun centerButtons_useFallbackActionsDirectly() {
        val source = File(
            resolveMainRoot(),
            "input/panel/toolbar/ToolbarRenderer.kt",
        ).readText()
        // E2 m5：直接用出厂默认动作，但图标解不到的按钮 mapNotNull 过滤，
        // 不建空白可触发按钮；仍不经死壳分流。
        assertTrue(
            "中央区按钮应直接用出厂默认动作，不经死壳分流",
            source.contains("fallbackCenterActions.mapNotNull { action ->"),
        )
    }

    private fun resolveMainRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/java/com/jobeen/hime/input/panel/toolbar/ToolbarRenderer.kt").isFile) {
                return File(dir, "src/main/java/com/jobeen/hime")
            }
            dir = dir.parentFile
        }
        throw IllegalStateException("module main root not found")
    }
}
