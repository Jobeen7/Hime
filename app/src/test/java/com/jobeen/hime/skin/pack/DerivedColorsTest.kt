// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 衍生色运算层单测（E 项 Jsonnet 运算层，最小可用）：
 *
 * 期望值全部取自对照皮肤编译后 YAML 的已解析色值（地面真值），
 * 不是手算猜测——复现脚本逐项核对过：
 * - 玫红字色 `#EB4F77`（浅色键面字）、按下字色 `#B73E5D`、
 *   淡彩底 `#FBE7EE`、彩色下边缘 `#F8BACC`，均见编译后浅色 YAML；
 * - 其余档位由同一组函数复现，与 YAML 一致（见报告评估一节）。
 *
 * 口径：运算只做三件事——线性混色、按亮度压字色、按下加重；
 * 不做完整解释器（评估结论见 [DerivedColors] 头注）。
 */
class DerivedColorsTest {

    // 玫红原色（浅 / 深），与对照皮肤十档色相第一档同值。
    private val roseLight = 0xFFF2517A.toInt()
    private val roseDark = 0xFFB84B68.toInt()
    private val cloudLight = 0xFFFCFBFE.toInt()
    private val cloudDark = 0xFF272430.toInt()
    private val graphiteLight = 0xFF332E40.toInt()
    private val graphiteDark = 0xFF443E56.toInt()

    @Test fun mixEndpointsAreIdentity() {
        assertEquals(roseLight, DerivedColors.mix(roseLight, 0xFF000000.toInt(), 0.0))
        assertEquals(0xFF000000.toInt(), DerivedColors.mix(roseLight, 0xFF000000.toInt(), 1.0))
        // 黑白对半混：127.5 按半值进位取 128。
        assertEquals(0xFF808080.toInt(), DerivedColors.mix(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5))
    }

    @Test fun mixMatchesCompiledRainbowValues() {
        // 按下加重（浅向黑 / 深向白，各 0.12）。
        assertEquals(0xFFD5476B.toInt(), DerivedColors.mix(roseLight, 0xFF000000.toInt(), 0.12))
        assertEquals(0xFFC1617A.toInt(), DerivedColors.mix(roseDark, 0xFFFFFFFF.toInt(), 0.12))
        // 淡彩底 / 下边缘 / 透出淡彩（云白里掺色相 0.20 / 0.38 / 0.12）。
        assertEquals(0xFFFAD9E4.toInt(), DerivedColors.mix(cloudLight, roseLight, 0.20))
        assertEquals(0xFFF8BACC.toInt(), DerivedColors.mix(cloudLight, roseLight, 0.38))
        assertEquals(0xFFFBE7EE.toInt(), DerivedColors.mix(cloudLight, roseLight, 0.12))
        // 墨色功能键底（墨里掺色相 0.15）。
        assertEquals(0xFF503349.toInt(), DerivedColors.mix(graphiteLight, roseLight, 0.15))
    }

    @Test fun lumaUsesSrgbWeights() {
        assertEquals(255.0, DerivedColors.luma(0xFFFFFFFF.toInt()), 0.001)
        assertEquals(0.0, DerivedColors.luma(0xFF000000.toInt()), 0.001)
        // 0.299*R + 0.587*G + 0.114*B（不是 WCAG 线性化亮度，见头注）。
        val expected = 0.299 * 0xF2 + 0.587 * 0x51 + 0.114 * 0x7A
        assertEquals(expected, DerivedColors.luma(roseLight), 0.001)
    }

    @Test fun setLumaMatchesCompiledRainbowInk() {
        // 玫红字色：浅压到 130，深提到 170（编译后 YAML 地面真值）。
        assertEquals(0xFFEB4F77.toInt(), DerivedColors.setLuma(roseLight, 130.0))
        assertEquals(0xFFD595A6.toInt(), DerivedColors.setLuma(roseDark, 170.0))
        // 亮色向黑压、暗色向白提：柠檬亮（192）压到 130，靛蓝暗（122）提到 130。
        assertEquals(0xFFA1832B.toInt(), DerivedColors.setLuma(0xFFEDC13F.toInt(), 130.0))
        assertEquals(0xFF7774E4.toInt(), DerivedColors.setLuma(0xFF6E6BE2.toInt(), 130.0))
        // 边界：纯黑（亮度 0）向白提 130/255；纯白向黑压到 130。
        assertEquals(0xFF828282.toInt(), DerivedColors.setLuma(0xFF000000.toInt(), 130.0))
        assertEquals(0xFF828282.toInt(), DerivedColors.setLuma(0xFFFFFFFF.toInt(), 130.0))
    }

    @Test fun pressDarkensLightAndLightensDark() {
        val (lightPressed, darkPressed) = DerivedColors.press(roseLight, roseDark)
        assertEquals(0xFFD5476B.toInt(), lightPressed)
        assertEquals(0xFFC1617A.toInt(), darkPressed)
    }

    @Test fun deriveHuePairMatchesCompiledRainbowSlots() {
        val (light, dark) = DerivedColors.deriveHuePair(
            roseLight, roseDark, cloudLight, cloudDark, graphiteLight, graphiteDark,
        )
        // 浅色档（编译后 YAML 地面真值）。
        assertEquals(roseLight, light.base)
        assertEquals(0xFFD5476B.toInt(), light.basePressed)
        assertEquals(0xFFFAD9E4.toInt(), light.pale)
        assertEquals(0xFFF9C5D4.toInt(), light.palePressed)
        assertEquals(0xFFF8BACC.toInt(), light.rim)
        assertEquals(0xFFFBE7EE.toInt(), light.face)
        assertEquals(0xFFEB4F77.toInt(), light.chroma)
        assertEquals(0xFFEB4F77.toInt(), light.ink)
        assertEquals(0xFFB73E5D.toInt(), light.inkDeep)
        assertEquals(0xFF503349.toInt(), light.stone)
        // 深色档（同一组函数，深色参数：向白提、rim 0.52、face 0.26、stone 0.22）。
        assertEquals(roseDark, dark.base)
        assertEquals(0xFFC1617A.toInt(), dark.basePressed)
        assertEquals(0xFF72384D.toInt(), dark.rim)
        assertEquals(0xFF4D2E3F.toInt(), dark.face)
        assertEquals(0xFFD595A6.toInt(), dark.chroma)
        assertEquals(0xFFDDA8B6.toInt(), dark.inkDeep)
        assertEquals(0xFF5E415A.toInt(), dark.stone)
        assertEquals(0xFF71586E.toInt(), dark.stonePressed)
    }

    /**
     * Rose 家族的中性色（与对照皮肤的中性色表同值；见 [DerivedColors.ThemeNeutrals]）。
     * 供 [deriveThemeRolesCoversAllRequiredRoles] 与
     * [roseThemeJsonEqualsDerivedRoles] 共用。
     */
    private fun roseNeutrals() = DerivedColors.ThemeNeutrals(
        weaveLight = 0xFFE9E6EF.toInt(), weaveDark = 0xFF15141A.toInt(),
        cloudLight = cloudLight, cloudDark = cloudDark,
        paperLight = 0xFFF5F3F9.toInt(), paperDark = 0xFF2E2A38.toInt(),
        graphiteLight = graphiteLight, graphiteDark = graphiteDark,
        dividerLight = 0xFFDDD9E7.toInt(), dividerDark = 0xFF211E2A.toInt(),
        inkFaceLight = 0xFF413B4F.toInt(), inkFaceDark = 0xFFE4DFEE.toInt(),
        inkQuietLight = 0xFF7A7391.toInt(), inkQuietDark = 0xFFA9A2BC.toInt(),
        inkFaintLight = 0xFFA49CB6.toInt(), inkFaintDark = 0xFF8B84A0.toInt(),
        inkOnColorLight = 0xFFFFFFFF.toInt(), inkOnColorDark = 0xFFF6F2FB.toInt(),
    )

    @Test fun deriveThemeRolesCoversAllRequiredRoles() {
        for (isDark in listOf(false, true)) {
            val roles = DerivedColors.deriveThemeRoles(
                isDark, roseLight, roseDark, roseNeutrals(),
            )
            assertEquals(
                "roles must cover every required role",
                ThemePackParser.REQUIRED_COLOR_ROLES.sorted(),
                roles.keys.sorted(),
            )
            // 键面字 = 运算出的色相字色，不是手写值。
            val expectedInk = if (isDark) 0xFFD595A6.toInt() else 0xFFEB4F77.toInt()
            assertEquals(expectedInk, roles["keyTextColor"])
            // 强调键底 = 原色本身；功能键底 = 运算出的墨色掺色。
            val expectedBase = if (isDark) roseDark else roseLight
            assertEquals(expectedBase, roles["accentKeyBackgroundColor"])
            assertEquals(expectedBase, roles["genericActiveBackgroundColor"])
            val expectedStone = if (isDark) 0xFF5E415A.toInt() else 0xFF503349.toInt()
            assertEquals(expectedStone, roles["altKeyBackgroundColor"])
        }
    }

    /**
     * 入库的 Rose 主题 JSON 与运算器输出逐项一致：手写色值已被运算层替代，
     * 渲染读到的就是运算值（渲染一致性的凭证；渲染本身仍走既有
     * [ThemePack.toColorScheme] 投影，零改动）。
     */
    @Test fun roseThemeJsonEqualsDerivedRoles() {
        for ((file, isDark, skinId) in listOf(
            Triple("Rose Dawn.json", false, "pack:rose-dawn"),
            Triple("Rose Ember.json", true, "pack:rose-ember"),
        )) {
            val stream = DerivedColorsTest::class.java
                .getResourceAsStream("/bundled-themes/$file")
            assertNotNull("missing test resource: $file", stream)
            val result = ThemePackParser.parse(
                stream!!.readBytes(), skinId, "skin/bundled/themes/$file",
            )
            assertTrue("expected Ok for $file, got $result", result is ThemePackResult.Ok)
            val pack = (result as ThemePackResult.Ok).pack
            assertEquals(
                DerivedColors.deriveThemeRoles(isDark, roseLight, roseDark, roseNeutrals()),
                pack.colors,
            )
            // 投影后渲染取到的也是同一组值（键面字 = 运算字色，强调键底 = 原色）。
            val scheme = pack.toColorScheme()
            val expectedInk = if (isDark) 0xFFD595A6.toInt() else 0xFFEB4F77.toInt()
            assertEquals(expectedInk, scheme.keyText)
            assertEquals(if (isDark) roseDark else roseLight, scheme.accentKeyBackground)
        }
    }
}
