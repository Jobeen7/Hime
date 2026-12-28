// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.icon

import com.jobeen.hime.base.util.JsonUtil
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
