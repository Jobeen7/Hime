// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-R4：条区高度写死 48dp，注释撒谎——`panelBarHeightPx` 注释称
 * “皮肤 toolbarHeight 优先”，实现恒返 `PANEL_HEIGHT_DP(48)`；
 * `toolbarHeight` 全仓只出现在这处注释，无模型字段可接。
 * 修法（与 M-R3 一致）：不接线，删撒谎注释并注明固定 48dp
 *（皮肤工具栏已删，工具栏定制只走图标主题覆盖）。
 * 例外：外部皮肤包转换层读声明里的 toolbarHeight 只为折算
 * 总高百分比（2026-12-15 效果对照修复），不接条区高度模型，
 * 故只放行该文件。
 */
class PanelBarHeightFixedTest {

    @Test fun noToolbarHeightReferenceRemains() {
        val mainRoot = resolveMainRoot()
        val hits = mainRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "ExternalSkinPackConverter.kt" }
            .flatMap { file -> file.readLines() }
            .filter { it.contains("toolbarHeight") }
            .toList()
        assertTrue("toolbarHeight 应无任何生产引用：$hits", hits.isEmpty())
    }

    @Test fun panelBarHeight_documentsFixed48dp() {
        val source = File(
            resolveMainRoot(),
            "input/keyboard/window/KeyboardWindowView.kt",
        ).readText()
        assertTrue(
            "条区高度应注明固定 48dp",
            source.contains("条区高度固定 48dp"),
        )
        assertFalse(
            "不得再称皮肤 toolbarHeight 优先",
            source.contains("toolbarHeight 优先"),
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
