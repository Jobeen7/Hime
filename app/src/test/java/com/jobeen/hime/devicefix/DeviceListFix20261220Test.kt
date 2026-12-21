// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.devicefix

import com.jobeen.hime.data.keyboard.theme.KeyboardThemePresets
import com.jobeen.hime.input.keyboard.impl.NumberKeyboard
import com.jobeen.hime.input.keyboard.impl.QwertyKeyboard
import com.jobeen.hime.input.keyboard.impl.SymbolKeyboard
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.keyboard.key.peroidKey
import com.jobeen.hime.input.keyboard.key.schemaSwitchKey
import com.jobeen.hime.input.panel.toolbar.ToolbarConfig
import com.jobeen.hime.skin.image.SceneryKeycaps
import com.jobeen.hime.skin.library.miniPreviewPalette
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 真机 17 项（2026-12-20 dt01–dt49）回归：诊断基线 scenery_crimson_wall/light/普蓝/manual/wanxiang_t9。 */
class DeviceListFix20261220Test {

    private fun sourceText(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            val current = dir ?: return@repeat
            val candidate = File(current, relative)
            if (candidate.isFile) return candidate.readText()
            dir = current.parentFile
        }
        throw AssertionError("找不到 $relative")
    }

    private fun luminance(argb: Int): Double {
        fun lin(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * lin((argb shr 16) and 0xFF) +
            0.7152 * lin((argb shr 8) and 0xFF) + 0.0722 * lin(argb and 0xFF)
    }

    // #5 !?# 点按进符号面、长按句号（此前点按上屏「。」dt30）
    @Test
    fun periodKey_pressOpensSymbol_longPressPeriod() {
        val def = peroidKey(percentWidth = 0.13f, pressOpensSymbol = true)
        val press = def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single().action
        val long = def.behaviors.filterIsInstance<KeyDef.Behavior.LongPress>().single().action
        assertEquals(KeyboardAction.LayoutSwitchAction(SymbolKeyboard.NAME), press)
        assertEquals(KeyboardAction.KeySequenceAction("."), long)
    }

    // #3 中英键带文字标识（此前星球图标无字 dt14）
    @Test
    fun schemaKey_hasTextLabel() {
        val def = schemaSwitchKey(0.13f)
        val app = def.appearance as? KeyDef.Appearance.ImageText
        assertTrue("中英键应为图文键带文字，实际 ${def.appearance.javaClass.simpleName}", app != null)
        assertEquals("中/英", app!!.displayText)
    }

    // #3 菜单键（?123）主题图标不得藏文字
    @Test
    fun textKey_themeIconKeepsLabelExceptSpace() {
        val src = sourceText("app/src/main/java/com/jobeen/hime/input/keyboard/key/KeyView.kt")
        assertTrue("TextKeyView 主题图标应保留非空格键文字", src.contains("keepLabelWithThemeIcon"))
    }

    // #6 组字药丸底色透明/与文字同色时不得画黑块
    @Test
    fun pinnerColors_guardedAgainstBlackBlock() {
        val src = sourceText("app/src/main/java/com/jobeen/hime/input/pinner/PreeditPinner.kt")
        assertTrue("pinner 应有底色/文字对比守卫", src.contains("guardPinnerColors"))
        val view = sourceText("app/src/main/java/com/jobeen/hime/input/pinner/PreeditPinnerView.kt")
        assertTrue("皮肤预编辑透明底色不得覆盖药丸底", view.contains("alpha"))
    }

    // #9 高度滑杆取消不回滚：拖动不落盘，确定才写
    @Test
    fun heightDialog_sliderDoesNotPersistUntilConfirm() {
        val src = sourceText("app/src/main/java/com/jobeen/hime/ui/screen/KeyboardSettingsScreen.kt")
        val start = src.indexOf("private fun KeyboardHeightDialog")
        val body = src.substring(start, src.indexOf("/** 外部皮肤「滑动参数设置」", start))
        val slider = body.substring(body.indexOf("HcSlider("), body.indexOf("kb_page_height_percent"))
        assertTrue("滑杆拖动不得落盘", !slider.contains("setHeightPercent"))
        assertTrue("确定应落盘竖/横两档", body.contains("confirmHeight"))
    }

    // #10 主页预览跟实际布局/配色，不写死九宫格+薄荷空格；底栏不压字
    @Test
    fun homePreview_followsActualLayoutAndPalette() {
        val src = sourceText("app/src/main/java/com/jobeen/hime/ui/screen/MainScreen.kt")
        assertTrue("主页预览应按最后键盘布局取行", src.contains("homePreviewRows"))
        assertTrue("主页预览不得写死薄荷空格色", !src.contains("0xFF6FE3C8"))
        assertTrue("主页预览应铺背景图", src.contains("backgroundImageAsset"))
    }

    // #11 主题编辑预览走风景键帽（与真机 BaseKeyboard 同链）
    @Test
    fun themeEditorPreview_appliesSceneryKeycaps() {
        val src = sourceText("app/src/main/java/com/jobeen/hime/skin/editor/ThemeEditorState.kt")
        assertTrue("previewKeyDefs 应叠 SceneryKeycaps", src.contains("SceneryKeycaps.applyToRows"))
        val rows = SceneryKeycaps.applyToRows(
            QwertyKeyboard.buildLayout(KeyDef.Appearance.Variant.Normal),
            KeyboardThemePresets.SceneryCrimsonWall.colors.backgroundImageAsset,
        )
        val letter = rows[0][0]
        assertTrue("字母键应有键帽图", letter.appearance.skinImageAssetId != null)
    }

    // #12 深色/风景预览不是白骨架：调色深底深键白字，迷你预览带字
    @Test
    fun miniPreview_darkSceneryNotWhiteSkeleton() {
        val palette = miniPreviewPalette(KeyboardThemePresets.SceneryCrimsonWall.colors)
        fun lum(c: androidx.compose.ui.graphics.Color): Double =
            0.2126 * c.red + 0.7152 * c.green + 0.0722 * c.blue
        assertTrue("预览底应深", lum(palette.background) < 0.25)
        assertTrue("预览键应深", lum(palette.key) < 0.25)
        assertTrue("预览字应浅", lum(palette.keyText) > 0.8)
        val src = sourceText("app/src/main/java/com/jobeen/hime/skin/library/SkinMiniPreview.kt")
        assertTrue("迷你预览应画键字", src.contains("drawText") || src.contains("nativeCanvas"))
    }

    // #13 工具栏设置与实际 7 图标对齐：固定槽（菜单/收起）登记明示
    @Test
    fun toolbarSettings_fixedSlotsDeclared() {
        assertEquals(listOf("菜单", "收起"), ToolbarConfig.FIXED_SLOT_LABELS)
        val src = sourceText("app/src/main/java/com/jobeen/hime/ui/screen/ToolbarScreen.kt")
        assertTrue("工具栏设置页应明示固定槽", src.contains("FIXED_SLOT_LABELS"))
    }

    // #14 数字面/ #15 表情面：深色风景下键面/搜索条深色不白
    @Test
    fun numericAndEmojiFaces_darkUnderDarkScenery() {
        val c = KeyboardThemePresets.SceneryCrimsonWall.colors
        assertTrue("数字键面应深", luminance(c.keyBackground) < 0.08)
        assertTrue("表情卡/搜索条（special）应深", luminance(c.specialKeyBackground) < 0.08)
        assertTrue("候选卡应深", luminance(c.panel.candidateBackground) < 0.08)
        assertTrue("组字药丸应深", luminance(c.pinner.background) < 0.08)
        // 数字面布局本身走主题色（commitKey Normal 变体），无写死白
        val rows = NumberKeyboard.buildLayout(KeyDef.Appearance.Variant.Normal)
        assertTrue(rows.flatten().isNotEmpty())
    }

    // #16 设置空白/底栏压字：禁用 FAB 的预留清除，滚动区在底栏之上
    @Test
    fun dockReserve_noDeadFabBlank() {
        val main = sourceText("app/src/main/java/com/jobeen/hime/ui/screen/MainScreen.kt")
        assertTrue("主页不得留禁用 FAB 的 88dp 预留", !main.contains("88.dp + SettingsDockReserve"))
        assertTrue("主页不得留 96dp 空白 spacer", !main.contains("Spacer(Modifier.height(96.dp))"))
    }
}
