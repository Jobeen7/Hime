// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.panel.toolbar

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m5：缺图标空白按钮护栏——渲染器实例化依赖 Android，JVM 单测覆盖
 * 不到 buildCenterButtons / userCenterSlots 的运行时行为；以源码
 * 扫描钉死修法：出厂路跳过无图标按钮、用户路过滤无图标池钮、
 * 缺默认图记 toolbar_icon_missing、过期注释已改。
 */
class ToolbarMissingIconTest {

    @Test
    fun `factory path skips null icon buttons`() {
        val text = readRenderer()
        assertTrue(text.contains("mapNotNull { action ->"))
        assertFalse(text.contains("iconFor(action, fallbackCenterIconOverrides), action, iconScale = iconScale,"))
    }

    @Test
    fun `user path filters null icon pool items`() {
        val text = readRenderer()
        assertTrue(text.contains("userCenterIconQuiet(item.action) != null"))
        assertTrue(text.contains("private fun userCenterIconQuiet"))
    }

    @Test
    fun `missing default icon is logged`() {
        val text = readRenderer()
        assertTrue(text.contains("toolbar_icon_missing"))
    }

    @Test
    fun `stale blank button comment is gone`() {
        val root = resolveRepoRoot()
        val resources = File(
            root,
            "app/src/main/java/com/jobeen/hime/input/panel/toolbar/ToolbarRendererResources.kt",
        )
        assertTrue("找不到 ToolbarRendererResources.kt（root=$root）", resources.isFile)
        assertFalse(resources.readText().contains("绘制为空白但动作仍可触发"))
    }

    private fun readRenderer(): String {
        val root = resolveRepoRoot()
        val file = File(
            root,
            "app/src/main/java/com/jobeen/hime/input/panel/toolbar/ToolbarRenderer.kt",
        )
        assertTrue("找不到 ToolbarRenderer.kt（root=$root）", file.isFile)
        return file.readText()
    }

    private fun resolveRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/java").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError("找不到仓库根目录（user.dir=${System.getProperty("user.dir")}）")
    }
}
