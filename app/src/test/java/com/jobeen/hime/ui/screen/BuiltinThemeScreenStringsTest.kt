// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G3-N-P2-2 回归：BuiltinThemeScreen 内第四轮修复新写的 4 处中文硬编码
 * 必须走 strings.xml（英文环境仍显示中文，Impeccable H2/H4）。
 * 源码扫描口径，沿 SceneryThumbnailRecycleGuardTest 既有做法：
 * 只认带 ASCII 引号的字面量——注释/KDoc 里的「系统默认」「无预览图」
 * 用中文引号，不触发。
 */
class BuiltinThemeScreenStringsTest {

    @Test fun noHardcodedChineseStringsInBuiltinThemeScreen() {
        val source = builtinThemeScreenSource()
        assertFalse(
            "toast 硬编码未抽资源",
            source.contains("\"图标主题应用失败，请重试\""),
        )
        assertFalse(
            "“系统默认”行标题硬编码未抽资源",
            source.contains("\"系统默认\""),
        )
        assertFalse(
            "“系统默认”行副标题硬编码未抽资源",
            source.contains("\"默认图标\""),
        )
        assertFalse(
            "“无预览图”后缀硬拼未抽资源",
            source.contains("\" · 无预览图\""),
        )
    }

    @Test fun hardcodedStringsReplacedByStringResources() {
        val source = builtinThemeScreenSource()
        // 图标主题组在皮肤页（D 组挪回），三条文案随组在 IconThemeSection。
        assertFalse(source.contains("R.string.icon_theme_apply_failed"))
        // Section 内行须渲染真预览图（previewSvg），不回退首字块冒充。
        assertFalse(source.contains("R.string.icon_theme_section"))
        val section = java.io.File(
            resolveModuleRoot(),
            "src/main/java/com/jobeen/hime/ui/screen/IconThemeSection.kt",
        ).readText()
        assertTrue(section.contains("R.string.icon_theme_apply_failed"))
        assertTrue(section.contains("R.string.icon_theme_system_default"))
        assertTrue(section.contains("R.string.icon_theme_default_icon"))
        assertTrue(section.contains("R.string.icon_theme_count"))
        assertTrue(section.contains("pack.previewSvg"))
        // 预览解码走统一加载口（SVG/PNG 同路），不再直连 SVG 渲染器。
        assertTrue(section.contains("decodeIconPreview"))
        assertFalse(section.contains("AndroidSvgRenderer"))
        // 图标主题组唯一入口在皮肤页，工具栏页不得再挂。
        assertTrue(source.contains("IconThemeSection("))
        val toolbar = java.io.File(
            resolveModuleRoot(),
            "src/main/java/com/jobeen/hime/ui/screen/ToolbarScreen.kt",
        ).readText()
        assertFalse(toolbar.contains("IconThemeSection("))
    }

    @Test fun addThemeRowUsesStringResources() {
        val source = builtinThemeScreenSource()
        assertTrue(source.contains("R.string.theme_add_new"))
        assertTrue(source.contains("R.string.theme_add_new_done"))
        assertTrue(source.contains("R.string.theme_add_new_failed"))
        assertFalse(
            "“新增主题”行标题硬编码未抽资源",
            source.contains("\"新增主题\""),
        )
    }

    @Test fun skinPageGroupsInOrder() {
        // 2026-12-12 重排：颜色模式／皮肤／背景／自定义（随机主题已删）。
        val source = builtinThemeScreenSource()
        val order = listOf(
            "R.string.skin_color_mode_section",
            "R.string.skin_section",
            "R.string.user_background_section",
            "R.string.custom_theme_section",
        ).map { source.indexOf(it) }
        assertTrue("分组缺失: $order", order.all { it >= 0 })
        assertTrue("分组顺序不对: $order", order == order.sorted())
    }

    private fun builtinThemeScreenSource(): String {
        val root = resolveModuleRoot()
        val file = File(root, "src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt")
        assertTrue("BuiltinThemeScreen.kt not found under $root", file.isFile)
        return file.readText()
    }

    private fun resolveModuleRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt").isFile) return dir
            dir = dir.parentFile
        }
        throw IllegalStateException("module root not found")
    }
}
