// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.icon

import com.jobeen.hime.base.util.JsonUtil
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工具栏图标再核查（2026-12-14 B 组）五环断环回归：
 * 1 已激活套旧落盘副本升级后自动刷新（绑定副本同修）；
 * 2 绑定覆盖与用户显式切换状态一致（切换清绑定图标覆盖）；
 * 3 绑定应用时图标包未加载按 slug 加载不回落；
 * 4 未接线固定图标接线（剪贴板搜索/清空、复制药丸）；
 * 5 菜单开着切主题刷新、编辑器保存 invalidate。
 * 主机单测无 Robolectric，Android 侧接线沿既有源码扫描口径钉死，
 * 纯函数环（固定槽映射、素材完整性）直接断言行为。
 */
class ToolbarIconFix2Test {

    @Test fun fixedOverridesOf_mapsClipboardBarAndPillSlots() {
        val theme = HimeIconTheme(
            name = "t",
            icons = mapOf(
                "system.clipboard_search" to "search_img",
                "system.clipboard_delete" to "clear_img",
                "toolbar.clipboard" to "clip_img",
            ),
        )
        val fixed = fixedOverridesOf(theme)
        assertEquals("search_img", fixed["clipboard_search"])
        assertEquals("clear_img", fixed["clipboard_clear"])
        assertEquals("clip_img", fixed["clipboard_pill"])
    }

    @Test fun bundledIconThemes_clipboardBarSlotsComplete() {
        // 剪贴板条搜索/清空与复制药丸接线后，14 套随包主题
        // 须都有对应槽位素材，缺一套该套就回落内置图混排。
        val dir = bundledIconThemesDir()
        val files = dir.listFiles { f -> f.extension == "json" }
            ?.sortedBy { it.name }.orEmpty()
        assertTrue("bundled icon themes: ${files.size}", files.size >= 14)
        val missing = mutableListOf<String>()
        for (file in files) {
            val theme = JsonUtil.lenient.decodeFromString<HimeIconTheme>(file.readText())
            for (slot in listOf(
                "system.clipboard_search",
                "system.clipboard_delete",
                "toolbar.clipboard",
            )) {
                if (theme.icons[slot]?.isNotBlank() != true) {
                    missing += "${file.name}:$slot"
                }
            }
        }
        assertEquals("missing clipboard bar slots", emptyList<String>(), missing)
    }

    @Test fun rendererDrawsClipboardBarAndPillViaFixedSlots() {
        val source = mainSource(
            "input/panel/toolbar/ToolbarRenderer.kt",
        )
        assertTrue(
            "剪贴板条搜索未接固定槽",
            source.contains("\"clipboard_search\""),
        )
        assertTrue(
            "剪贴板条清空未接固定槽",
            source.contains("\"clipboard_clear\""),
        )
        assertTrue(
            "复制药丸剪贴板图标未接固定槽",
            source.contains("\"clipboard_pill\""),
        )
    }

    @Test fun startupRefreshesStaleBundledCopies() {
        val startup = mainSource("engine/AppStartup.kt")
        assertTrue(
            "启动链未刷新已激活/绑定套的旧落盘副本，升级后补槽不生效",
            startup.contains("refreshBundledCopies"),
        )
    }

    @Test fun userSwitchClearsBoundIconOverride() {
        val section = mainSource("ui/screen/IconThemeSection.kt")
        assertTrue(
            "用户显式切换图标主题未清绑定图标覆盖，工具栏纹丝不动却显示已选中",
            section.contains("clearIconOverride"),
        )
        // 失效自检须比对用户选择而非绑定生效主题，否则重开页
        // 会把用户包 id 抹掉。
        assertTrue(
            "失效自检仍拿绑定生效主题比对用户选择",
            !section.contains(
                "iconThemeSelectionStale(\n                selectedPack?.name,\n" +
                    "                IconThemeManager.activeTheme(context),",
            ),
        )
    }

    @Test fun iconPackForLoadsWhenUnloaded() {
        val store = mainSource("skin/pack/ThemePackStore.kt")
        val body = store.substringAfter("fun iconPackFor")
            .substringBefore("\n    // ---- 内部 ----")
        assertTrue(
            "iconPackFor 未加载时仍直接回落 null，绑定按 slug 名加载失败",
            body.contains("loadIconThemes") || body.contains("bundledIconPack"),
        )
    }

    @Test fun menuRefreshThemeRereadsOverrides() {
        val menu = mainSource("input/panel/component/MenuGridView.kt")
        val body = menu.substringAfter("override fun refreshTheme")
            .substringBefore("fun refreshPredictionState")
        assertTrue(
            "菜单开着切主题 refreshTheme 不重读覆盖，菜单格保持旧图",
            body.contains("menuOverrides"),
        )
    }

    @Test fun editorSaveInvalidatesActiveTheme() {
        val editor = mainSource("ui/screen/IconThemeEditorScreen.kt")
        assertTrue(
            "编辑器保存已激活/绑定主题后未 invalidate，工具栏不更新",
            editor.contains("onStoredThemeChanged"),
        )
    }

    private fun bundledIconThemesDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/assets/skin/bundled/icon_themes")
            if (candidate.isDirectory) return candidate
            dir = dir.parentFile
        }
        throw IllegalStateException("bundled icon_themes dir not found")
    }

    private fun mainSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/jobeen/hime/$relative")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("source not found: $relative")
    }
}
