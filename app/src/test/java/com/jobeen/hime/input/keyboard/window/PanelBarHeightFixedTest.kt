// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-R4：不支持的 toolbarHeight 不得伪装成条区运行时配置。
 * 当前候选条允许导入独立的 collapsedHeightDp，测量和布局必须共用
 * ExternalCandidateGeometry 的 36..56dp 限幅；普通 Hime 仍用 48dp。
 * 具体边界数值由 ExternalCandidateGeometryTest 直接覆盖。
 * 外部转换层可读 toolbarHeight，只用于折算包内总高百分比。
 */
class PanelBarHeightFixedTest {

    @Test fun noToolbarHeightReferenceRemains() {
        val mainRoot = resolveMainRoot()
        val hits = mainRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "ExternalSkinPackConverter.kt" && !it.path.contains("skin/compat/") }
            .flatMap { file -> file.readLines() }
            .filter { it.contains("toolbarHeight") }
            .toList()
        assertTrue("toolbarHeight 应无任何生产引用：$hits", hits.isEmpty())
    }

    @Test fun panelBarHeight_usesSharedBoundedGeometry() {
        val source = File(
            resolveMainRoot(),
            "input/keyboard/window/KeyboardWindowView.kt",
        ).readText()
        assertTrue(
            "条区测量和布局必须使用共用的导入高度限幅函数",
            source.contains("ExternalCandidateGeometry.barHeightDp(") &&
                source.contains("external, PANEL_HEIGHT_DP.toFloat()"),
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
