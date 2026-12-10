// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.keyboard.theme.KeyboardTheme
import com.jobeen.hime.data.keyboard.theme.MonetPalette
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.library.SkinColorMode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-A3 守门：单槽激活推广到莫奈／随机主题。
 * #330 只修了风景：activateMonetTheme 与 ThemeImport.apply（随机／
 * QR 导入／覆盖槽位三路）仍只写单槽 keyboard.theme；LIGHT/DARK
 * 模式下生效 id 只读浅／深槽位，点卡只写单槽、键盘保持旧主题，
 * Toast 却照常报“已切换”。
 *
 * 决策是纯函数 [KeyboardManager.Keyboard.resolveSingleThemeActivation]
 *（主机单测覆盖；#330 风景口同款，本批把它补进基底 KeyboardManager）；
 * 写盘侧接线（莫奈、ThemeImport.apply）用源码扫描钉死
 *（沿 BuiltinThemeScreenStringsTest 既有做法；无 Robolectric）。
 * 纯函数断言沿 SceneryBackgroundActivationTest 的口径：断言写回后的
 * 槽位值再经生效口径组合为目标主题 id。
 */
class SingleThemeActivationTest {

    private val monet = MonetPalette.ID // "monet"
    private val randomPack = "pack:baihu"
    private val light = KeyboardTheme.LIGHT_DEFAULT_ID // "light"
    private val dark = KeyboardTheme.DARK_DEFAULT_ID // "amoled"

    @Test
    fun lightMode_monetWritesIntoLightSlot() {
        val activation = KeyboardManager.Keyboard.resolveSingleThemeActivation(
            SkinColorMode.LIGHT, monet, light, dark,
        )
        assertEquals(monet, activation.themeId)
        assertEquals(monet, activation.lightThemeId)
        assertEquals(dark, activation.darkThemeId)
        assertEquals(
            monet,
            KeyboardColors.effectiveBuiltinThemeId(
                SkinColorMode.LIGHT, activation.themeId,
                activation.lightThemeId, activation.darkThemeId, false,
            ),
        )
    }

    @Test
    fun darkMode_monetWritesIntoDarkSlot() {
        val activation = KeyboardManager.Keyboard.resolveSingleThemeActivation(
            SkinColorMode.DARK, monet, light, dark,
        )
        assertEquals(monet, activation.themeId)
        assertEquals(light, activation.lightThemeId)
        assertEquals(monet, activation.darkThemeId)
        assertEquals(
            monet,
            KeyboardColors.effectiveBuiltinThemeId(
                SkinColorMode.DARK, activation.themeId,
                activation.lightThemeId, activation.darkThemeId, true,
            ),
        )
    }

    @Test
    fun darkMode_randomPackWritesIntoDarkSlot() {
        val activation = KeyboardManager.Keyboard.resolveSingleThemeActivation(
            SkinColorMode.DARK, randomPack, light, dark,
        )
        assertEquals(randomPack, activation.themeId)
        assertEquals(light, activation.lightThemeId)
        assertEquals(randomPack, activation.darkThemeId)
        assertEquals(
            randomPack,
            KeyboardColors.effectiveBuiltinThemeId(
                SkinColorMode.DARK, activation.themeId,
                activation.lightThemeId, activation.darkThemeId, true,
            ),
        )
    }

    @Test
    fun systemMode_writesNoSlot() {
        val activation = KeyboardManager.Keyboard.resolveSingleThemeActivation(
            SkinColorMode.SYSTEM, monet, light, dark,
        )
        assertEquals(monet, activation.themeId)
        assertEquals(light, activation.lightThemeId)
        assertEquals(dark, activation.darkThemeId)
    }

    @Test
    fun activateMonetThemeRoutesThroughResolve() {
        assertTrue(
            "activateMonetTheme 未走 resolveSingleThemeActivation（M-A3）：" +
                "莫奈激活仍只写单槽，LIGHT/DARK 下不生效",
            readMainSource(
                "src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt",
            ).contains("resolveSingleThemeActivation"),
        )
    }

    @Test
    fun themeImportApplyRoutesThroughResolve() {
        assertTrue(
            "ThemeImport.apply 未走 resolveSingleThemeActivation（M-A3）：" +
                "随机／QR 导入／覆盖槽位三路仍只写单槽，LIGHT/DARK 下不生效",
            readMainSource(
                "src/main/java/com/jobeen/hime/data/keyboard/theme/ThemeImport.kt",
            ).contains("resolveSingleThemeActivation"),
        )
    }

    private fun readMainSource(relativePath: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val file = File(dir, relativePath)
            if (file.isFile) return file.readText()
            val appFile = File(dir, "app/$relativePath")
            if (appFile.isFile) return appFile.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("$relativePath not found")
    }
}
