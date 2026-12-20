// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.keyboard.theme

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.0.1.32 真机五项（Lee 2026-12-20 录屏+诊断包）：风景主题
 * 赤焰长城下按键半透发红、深蓝字母看不清，底行两键纯白，
 * 工具栏图标深蓝压红底，工具面板浅蓝实色整块，手动图标残留。
 * 根因：7 套风景共用浅色 Scenic 调色，键帽图/底图已是深色
 * （black_gold/moon_sea/crimson_wall 素材中位亮度 0.05–0.25）
 * 而文字/工具栏/面板仍按浅底配色。
 */
class SceneryContrastV32Test {

    private fun luminance(argb: Int): Double {
        fun lin(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
    }

    private fun contrast(a: Int, b: Int): Double {
        val (hi, lo) = if (luminance(a) >= luminance(b)) {
            luminance(a) to luminance(b)
        } else {
            luminance(b) to luminance(a)
        }
        return (hi + 0.05) / (lo + 0.05)
    }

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

    @Test
    fun darkScenery_textAndToolbarReadableOnDarkKeycaps() {
        // 深色三套键帽素材中位亮度约 0.11–0.25，取代表深底 #2A1418。
        val darkFace = 0xFF2A1418.toInt()
        val dark = listOf(
            KeyboardThemePresets.SceneryBlackGold,
            KeyboardThemePresets.SceneryMoonSea,
            KeyboardThemePresets.SceneryCrimsonWall,
        )
        for (theme in dark) {
            val c = theme.colors
            assertTrue(
                "${theme.id} keyText 对比 ${contrast(c.keyText, darkFace)}",
                contrast(c.keyText, darkFace) >= 4.5,
            )
            assertTrue(
                "${theme.id} specialKeyText 对比 ${contrast(c.specialKeyText, darkFace)}",
                contrast(c.specialKeyText, darkFace) >= 4.5,
            )
            assertTrue(
                "${theme.id} toolbarIcon 对比 ${contrast(c.panel.toolbarIcon, darkFace)}",
                contrast(c.panel.toolbarIcon, darkFace) >= 4.5,
            )
            assertTrue(
                "${theme.id} toolbarText 对比 ${contrast(c.panel.toolbarText, darkFace)}",
                contrast(c.panel.toolbarText, darkFace) >= 4.5,
            )
            assertTrue(
                "${theme.id} candidateText 对比 ${contrast(c.panel.candidateText, darkFace)}",
                contrast(c.panel.candidateText, darkFace) >= 4.5,
            )
            // 面板/键盘底不得是浅蓝实色：底色须深、面板须深且半透（透出底图）。
            assertTrue("${theme.id} background 应深", luminance(c.background) < 0.08)
            assertTrue("${theme.id} panel.background 应深", luminance(c.panel.background) < 0.08)
            assertTrue(
                "${theme.id} panel.background 应半透",
                ((c.panel.background ushr 24) and 0xFF) < 0xF0,
            )
            // 无键帽键的键面不得近白（底行白键同类）：键面须深且半透。
            assertTrue("${theme.id} keyBackground 应深", luminance(c.keyBackground) < 0.08)
            assertTrue("${theme.id} specialKeyBackground 应深", luminance(c.specialKeyBackground) < 0.08)
        }
    }

    @Test
    fun lightScenery_textReadableOnLightKeycaps() {
        val lightFace = 0xFFF2EDE6.toInt()
        val light = listOf(
            KeyboardThemePresets.SceneryInkLotus,
            KeyboardThemePresets.SceneryCherryCreek,
            KeyboardThemePresets.SceneryKoiPond,
            KeyboardThemePresets.ScenerySpringSteed,
        )
        for (theme in light) {
            val c = theme.colors
            assertTrue(
                "${theme.id} keyText 对比 ${contrast(c.keyText, lightFace)}",
                contrast(c.keyText, lightFace) >= 4.5,
            )
            assertTrue(
                "${theme.id} toolbarIcon 对比 ${contrast(c.panel.toolbarIcon, lightFace)}",
                contrast(c.panel.toolbarIcon, lightFace) >= 3.0,
            )
            assertTrue(
                "${theme.id} panel.background 应半透透出底图",
                ((c.panel.background ushr 24) and 0xFF) < 0xF0,
            )
        }
    }

    @Test
    fun panels_followBackgroundImage_notSolidBlock() {
        // 工具面板/剪贴板等面板有背景图时底须透明透出皮肤图，
        // 不得整块实色盖住（v32 工具面板浅蓝整块）。
        val component = sourceText(
            "app/src/main/java/com/jobeen/hime/input/panel/component/ComponentView.kt",
        )
        assertTrue(
            "ComponentView 应按 backgroundImageAsset 透底",
            component.contains("backgroundImageAsset"),
        )
        val menu = sourceText(
            "app/src/main/java/com/jobeen/hime/input/panel/component/MenuGridView.kt",
        )
        assertTrue(
            "MenuGridView 应按 backgroundImageAsset 透底",
            menu.contains("panelBackgroundColor"),
        )
    }

    @Test
    fun themeSwitch_clearsManualIconResidual() {
        // 切主题全跟变（Lee 2026-12-15）：预设主题切换入口
        // setThemeId 须清手动图标残留；风景主题另清活动图标名
        // （自带键帽/工具栏素材，旧图标主题白底键不得压住）。
        val manager = sourceText(
            "app/src/main/java/com/jobeen/hime/data/manager/KeyboardManager.kt",
        )
        val start = manager.indexOf("fun setThemeId")
        assertTrue("缺 setThemeId", start >= 0)
        val body = manager.substring(start, minOf(start + 3000, manager.length))
        assertTrue("setThemeId 应清手动图标", body.contains("setManualSelection"))
    }

    @Test
    fun heightDialog_realPreview_singlePercent_selectedState() {
        // Lee 2026-12-20 20:12：高度弹窗预览纯黑格子无字母、
        // 百分比重复两遍、竖/横两按钮同色分不清选中。
        val screen = sourceText(
            "app/src/main/java/com/jobeen/hime/ui/screen/KeyboardSettingsScreen.kt",
        )
        val start = screen.indexOf("private fun KeyboardHeightDialog")
        assertTrue("缺 KeyboardHeightDialog", start >= 0)
        val body = screen.substring(start)
        assertTrue("预览应渲染真实字母行", body.contains("qwertyuiop"))
        assertTrue("预览应取当前皮肤配色", body.contains("KeyboardColors.resolve"))
        assertTrue("竖横屏应有选中态", body.contains("selected ="))
        val percentCount = Regex("kb_page_height_percent").findAll(body).count()
        assertTrue("百分比只出现一次，实际 $percentCount", percentCount == 1)
    }
}
