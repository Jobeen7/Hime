// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SET-DUP-1/3/4/5 回归：四处重复设置入口已删，保留入口仍在且行为不变。
 * 源码扫描口径，沿 BuiltinThemeScreenStringsTest 既有做法：读设置屏
 * 源码文本断言行级存在/不存在；保留入口另读目录与宿主 Activity
 * 断言路由仍在（不跑 Compose，不渲染像素）。
 */
class DedupSettingsRowsTest {

    @Test fun toolbarCustomToolbarsRowRemovedButCurrentRowKept() {
        val source = source("src/main/java/com/jobeen/hime/ui/screen/ToolbarScreen.kt")
        assertFalse(
            "“自定义工具栏”重复行未删：与当前工具栏名行同指 ToolbarPage.TOOLBARS",
            source.contains(
                "title = stringResource(R.string.toolbar_custom_toolbars),\n" +
                    "            subtitle = stringResource(R.string.toolbar_toolbar_count",
            ),
        )
        assertTrue("当前工具栏名行被误删", source.contains("onClick = onOpenToolbars"))
        assertTrue("当前工具栏名行被误删", source.contains("activeToolbar?.name"))
    }

    @Test fun voiceAiRowInVoicePageRemovedButCatalogEntryKept() {
        val source = source("src/main/java/com/jobeen/hime/ui/screen/VoiceSettingsScreen.kt")
        assertFalse("语音页内“语音发 AI”行未删", source.contains("R.string.voice_ai_title"))
        assertFalse("语音页内 onOpenVoiceAi 回调已无调用方，应一并删", source.contains("onOpenVoiceAi"))
        val catalog = source("src/main/java/com/jobeen/hime/ui/screen/MainSettingsCatalog.kt")
        assertTrue(
            "主目录 voice_ai 页被误删",
            catalog.contains("CatalogPage(\"voice_ai\", R.string.voice_ai_title"),
        )
        val main = source("src/main/java/com/jobeen/hime/ui/MainActivity.kt")
        assertTrue("主目录 voice_ai 路由被误删", main.contains("VoiceAiSettingsActivity"))
    }

    @Test fun layoutRowInSkinPageRemovedButCatalogEntryKept() {
        val source = source("src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt")
        assertFalse("皮肤页内“布局”行未删", source.contains("R.string.layout_editor_title"))
        assertFalse("皮肤页内 onOpenLayout 回调已无调用方，应一并删", source.contains("onOpenLayout"))
        val catalog = source("src/main/java/com/jobeen/hime/ui/screen/MainSettingsCatalog.kt")
        assertTrue(
            "主目录 layout_editor 页被误删",
            catalog.contains("CatalogPage(\"layout_editor\", R.string.layout_editor_title"),
        )
        val main = source("src/main/java/com/jobeen/hime/ui/MainActivity.kt")
        assertTrue("主目录 layout_editor 路由被误删", main.contains("onOpenLayoutEditor"))
    }

    @Test fun clipboardSyncRowInClipboardPageRemovedButParentRowKept() {
        val source = source("src/main/java/com/jobeen/hime/ui/screen/ClipboardScreen.kt")
        assertFalse("剪贴板页内“跨设备同步”行未删", source.contains("R.string.clipboard_sync_title"))
        assertFalse("剪贴板页内 onOpenClipboardSync 回调已无调用方，应一并删", source.contains("onOpenClipboardSync"))
        val activity = source("src/main/java/com/jobeen/hime/ui/ClipboardActivity.kt")
        assertTrue("父页列表“跨设备同步”行被误删", activity.contains("R.string.clipboard_sync_title"))
        assertTrue("父页列表 clipboard_sync 落点被误删", activity.contains("nav.open(\"clipboard_sync\")"))
    }

    @Test fun clipExtractRulesRemovedEverywhere() {
        // 剪贴板提取只用内置（地址/链接/邮箱）：规则管理入口整删、防复活。
        val source = source("src/main/java/com/jobeen/hime/ui/screen/ClipboardScreen.kt")
        assertFalse("剪贴板页内提取规则行复活", source.contains("clip_extract_rules"))
        assertFalse("剪贴板页内 onOpenClipExtractRules 回调复活", source.contains("onOpenClipExtractRules"))
        val activity = source("src/main/java/com/jobeen/hime/ui/ClipboardActivity.kt")
        assertFalse("父页列表提取规则行复活", activity.contains("clip_extract_rules"))
        assertFalse("父页列表 clip_rules 落点复活", activity.contains("\"clip_rules\""))
        val catalog = source("src/main/java/com/jobeen/hime/ui/screen/MainSettingsCatalog.kt")
        assertFalse("目录提取规则行复活", catalog.contains("clip_extract_rules"))
    }

    private fun source(relativePath: String): String {
        val root = resolveModuleRoot()
        val file = File(root, relativePath)
        assertTrue("$relativePath not found under $root", file.isFile)
        return file.readText()
    }

    private fun resolveModuleRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/java/com/jobeen/hime/ui/screen/ToolbarScreen.kt").isFile) return dir
            dir = dir.parentFile
        }
        throw IllegalStateException("module root not found")
    }
}
