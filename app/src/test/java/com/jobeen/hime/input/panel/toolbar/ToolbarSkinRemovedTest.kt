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
 * 外部皮肤现通过 ExternalPanelStyle 的单行按钮/槽位声明进入现有
 * renderer，不恢复旧 ToolbarSkinResolution 死壳。
 */
class ToolbarSkinRemovedTest {

    @Test fun obsoleteToolbarResolution_hasNoProductionReferences() {
        val mainRoot = resolveMainRoot()
        val hits = mainRoot.walkTopDown()
            .filter {
                it.isFile && it.extension == "kt"
            }
            .flatMap { file ->
                file.readLines().mapIndexed { i, line -> "${file.name}:${i + 1}: $line" }
            }
            .filter { line ->
                line.contains("ToolbarSkinResolution")
            }
            .toList()
        assertTrue(
            "皮肤工具栏死壳应已删除，仍有生产引用：$hits",
            hits.isEmpty(),
        )
    }

    @Test fun importedActionsKeepOrderAndExplicitEmptyDoesNotRestoreDefaults() {
        org.junit.Assert.assertEquals(ToolbarConfig.DEFAULT_ACTIONS, ToolbarConfig.actionsFor(null))
        org.junit.Assert.assertEquals(emptyList<com.jobeen.hime.input.panel.PanelAction>(), ToolbarConfig.actionsFor(emptyList()))
        org.junit.Assert.assertEquals(listOf(com.jobeen.hime.input.panel.PanelAction.Paste,
            com.jobeen.hime.input.panel.PanelAction.Copy), ToolbarConfig.actionsFor(listOf("paste", "unknown", "copy")))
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
