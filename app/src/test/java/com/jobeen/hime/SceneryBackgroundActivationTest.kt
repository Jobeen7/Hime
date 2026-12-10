// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.keyboard.theme.KeyboardTheme
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.library.SkinColorMode
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.model.SkinStyle
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 风景背景激活断点 A（2026-12-10 真机不生效）：
 * 生效 id 在 LIGHT/DARK 模式下只读浅／深槽位（见
 * [KeyboardColors.effectiveBuiltinThemeId]），单槽激活须把主题 id
 * 同步写进当前模式对应的槽位，否则点卡只写单槽、键盘保持旧主题，
 * Toast 却照常报“已切换”。
 *
 * 决策是纯函数 [KeyboardManager.Keyboard.resolveSingleThemeActivation]
 *（主机单测覆盖，与已删内置主题迁移的 resolveRemovedBuiltinMigration
 * 同口径）；偏好读写只在 BuiltinThemeScreen.activateSceneryTheme 里。
 *
 * 注意：本文件不直接断言 effectiveBuiltinThemeId(DARK, scenery, light,
 * amoled) == scenery——该函数 LIGHT/DARK 强制槽位的口径是既有设计，
 * 由 KeyboardColorsEffectiveThemeTest.lightAndDark_forceSlotsEvenForFixedTheme
 * 锁定，不在本批改动；断点 A 的修法在写盘侧（槽位里须先有风景 id），
 * 故断言写回后的槽位值再经生效口径组合为风景 id。
 */
class SceneryBackgroundActivationTest {

    private val scenery = "scenery_black_gold"
    private val light = KeyboardTheme.LIGHT_DEFAULT_ID // "light"
    private val dark = KeyboardTheme.DARK_DEFAULT_ID // "amoled"

    @Test
    fun darkMode_activationWritesSceneryIntoDarkSlot() {
        val activation = KeyboardManager.Keyboard.resolveSingleThemeActivation(
            SkinColorMode.DARK, scenery, light, dark,
        )
        assertEquals(scenery, activation.themeId)
        assertEquals(light, activation.lightThemeId)
        assertEquals(scenery, activation.darkThemeId)
        // 写回后的槽位经生效口径即风景主题（基底：深槽仍是 amoled，生效即 amoled）。
        assertEquals(
            scenery,
            KeyboardColors.effectiveBuiltinThemeId(
                SkinColorMode.DARK, activation.themeId,
                activation.lightThemeId, activation.darkThemeId, true,
            ),
        )
    }

    @Test
    fun lightMode_activationWritesSceneryIntoLightSlot() {
        val activation = KeyboardManager.Keyboard.resolveSingleThemeActivation(
            SkinColorMode.LIGHT, scenery, light, dark,
        )
        assertEquals(scenery, activation.themeId)
        assertEquals(scenery, activation.lightThemeId)
        assertEquals(dark, activation.darkThemeId)
        assertEquals(
            scenery,
            KeyboardColors.effectiveBuiltinThemeId(
                SkinColorMode.LIGHT, activation.themeId,
                activation.lightThemeId, activation.darkThemeId, false,
            ),
        )
    }

    @Test
    fun systemMode_activationWritesNoSlot() {
        // 跟随系统下单槽本身即生效，两槽不动（基底行为已是如此，锁定不回归）。
        val activation = KeyboardManager.Keyboard.resolveSingleThemeActivation(
            SkinColorMode.SYSTEM, scenery, light, dark,
        )
        assertEquals(scenery, activation.themeId)
        assertEquals(light, activation.lightThemeId)
        assertEquals(dark, activation.darkThemeId)
        assertEquals(
            scenery,
            KeyboardColors.effectiveBuiltinThemeId(
                SkinColorMode.SYSTEM, activation.themeId,
                activation.lightThemeId, activation.darkThemeId, false,
            ),
        )
        assertEquals(
            scenery,
            KeyboardColors.effectiveBuiltinThemeId(
                SkinColorMode.SYSTEM, activation.themeId,
                activation.lightThemeId, activation.darkThemeId, true,
            ),
        )
    }

    @Test
    fun snapshotWithoutBackgroundKeepsSceneryPresetAsset() {
        // 回归护栏：快照无图时，风景预设的 backgroundImageAsset 不被
        // 快照／外观层丢弃（浅色与深色均保留基线值）。
        val base = sampleScheme().copy(backgroundImageAsset = "scenery/black_gold.png")
        val snapshot = snapshotWithStyle(SkinStyle())
        assertEquals(
            "scenery/black_gold.png",
            KeyboardColors.applySnapshotColors(base, snapshot, false).backgroundImageAsset,
        )
        assertEquals(
            "scenery/black_gold.png",
            KeyboardColors.applySnapshotColors(base, snapshot, true).backgroundImageAsset,
        )
    }

    private fun snapshotWithStyle(style: SkinStyle): SkinSnapshot = SkinSnapshot(
        skinId = "scenery-test",
        name = "scenery-test",
        source = SkinSource.LAYOUT_JSON,
        sourceHash = "00",
        generation = 1,
        layout = LayoutModel(layoutId = "test", name = "test", rows = emptyList()),
        style = style,
        assetDir = File("src/main/assets"),
    )

    /** 最小 ColorScheme（纯 Int，不触 android.graphics，与 SceneryBackgroundsTest 同口径）。 */
    private fun sampleScheme() = KeyboardColors.ColorScheme(
        keyBackground = 0xFFFFFFFF.toInt(),
        keyPressed = 0xFFE6E6E6.toInt(),
        keyBorderStroke = 0x00000000,
        specialKeyBackground = 0xFFFFFFFF.toInt(),
        specialKeyPressed = 0xFFE6E6E6.toInt(),
        specialKeyBorderStroke = 0x00000000,
        accentKeyBackground = 0xFF4682C8.toInt(),
        accentKeyPressed = 0xFF376EB4.toInt(),
        accentKeyBorderStroke = 0x00000000,
        keyText = 0xFF192D50.toInt(),
        specialKeyText = 0xFF28466E.toInt(),
        accentKeyText = 0xFFFFFFFF.toInt(),
        altText = 0xFF6482AA.toInt(),
        background = 0xFF78A0D2.toInt(),
        panel = KeyboardColors.ColorScheme.PanelColors(
            background = 0xAAE6F0FF.toInt(),
            toolbarText = 0xFF192D50.toInt(),
            toolbarActived = 0xFF4682C8.toInt(),
            toolbarIcon = 0xFF3C5A82.toInt(),
            candidateBackground = 0xD2FFFFFF.toInt(),
            candidateText = 0xFF192D50.toInt(),
            candidateIndex = 0xFF6482AA.toInt(),
            candidateDivider = 0x78A0BEDC.toInt(),
            toolbarPressed = 0xFF192D50.toInt(),
        ),
        pinner = KeyboardColors.ColorScheme.PinnerColors(
            background = 0xDCFFFFFF.toInt(),
            textColor = 0xFF192D50.toInt(),
            secondaryTextColor = 0xFF6482AA.toInt(),
        ),
    )
}
