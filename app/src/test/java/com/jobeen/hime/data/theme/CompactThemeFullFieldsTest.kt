// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.theme

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.keyboard.theme.FontChoice
import com.jobeen.hime.skin.pack.ThemeBinding
import com.jobeen.hime.skin.pack.ThemeKeySounds
import com.jobeen.hime.skin.pack.ThemePack
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-I6 守门：主题导出（ZIP 归档 / QR 共用 `CompactTheme`）不得静默丢字段。
 * `CompactTheme` 加可选字段（带默认值，兼容旧码）：8 个可选角色 +
 * 回车两档 + `keySounds` + `binding` + 模糊／亮度；`fromPack` 往返。
 * QR 分享保持颜色体，分享对话框须明确标注“仅颜色分享”。
 */
class CompactThemeFullFieldsTest {

    private val json = JsonUtil.lenient

    private fun samplePack() = ThemePack(
        skinId = "pack:mi6-test",
        assetPath = "skin/bundled/themes/mi6-test.json",
        name = "M-I6 测试",
        isDark = false,
        version = "2.1",
        colors = mapOf(
            "keyBackgroundColor" to 0xFF112233.toInt(),
            "keyPressHighlightColor" to 0xFF445566.toInt(),
            "altKeyBackgroundColor" to 0xFF778899.toInt(),
            "accentKeyBackgroundColor" to 0xFFAABBCC.toInt(),
            "keyTextColor" to 0xFFDDEEFF.toInt(),
            "altKeyTextColor" to 0xFF001122.toInt(),
            "accentKeyTextColor" to 0xFF334455.toInt(),
            "candidateLabelColor" to 0xFF667788.toInt(),
            "keyboardColor" to 0xFF99AABB.toInt(),
            "backgroundColor" to 0xFFCCDDEE.toInt(),
            "keyAltTextColor" to 0xFF010203.toInt(),
            "keyIconColor" to 0xFF040506.toInt(),
            "altKeyIconColor" to 0xFF070809.toInt(),
            "accentKeyIconColor" to 0xFF0A0B0C.toInt(),
            "spaceKeyTextColor" to 0xFF0D0E0F.toInt(),
            "spaceKeyIconColor" to 0xFF101112.toInt(),
            "backspaceKeyTextColor" to 0xFF131415.toInt(),
            "backspaceKeyIconColor" to 0xFF161718.toInt(),
            "enterKeyNeutralBackgroundColor" to 0xFF192021.toInt(),
            "enterKeyAccentBackgroundColor" to 0xFF222324.toInt(),
            "preferredCandidateTextColor" to 0xFF252627.toInt(),
            "barColor" to 0xFF28292A.toInt(),
            "genericActiveBackgroundColor" to 0xFF2B2C2D.toInt(),
            "popupBackgroundColor" to 0xFF2E2F30.toInt(),
            "candidateTextColor" to 0xFF313233.toInt(),
            "dividerColor" to 0xFF343536.toInt(),
            "candidateCommentColor" to 0xFF373839.toInt(),
            "popupTextColor" to 0xFF3A3B3C.toInt(),
        ),
        backgroundImage = null,
        binding = ThemeBinding(
            font = FontChoice.System("sans-serif"),
            fontSet = "fengchuihe",
            sound = com.jobeen.hime.skin.pack.ThemeSoundBinding(setName = "pop-set"),
        ),
        backgroundBlurRadius = 10f,
        backgroundBrightness = 1.5f,
        keySounds = ThemeKeySounds(
            click = "sounds/click.wav", actions = mapOf("space" to "sounds/space.wav"),
        ),
    )

    @Test fun fromPack_carriesFullFields() {
        val compact = CompactTheme.fromPack(samplePack())
        val c = compact.colors
        assertEquals(0xFF010203.toInt(), c.keyAltText)
        assertEquals(0xFF040506.toInt(), c.keyIcon)
        assertEquals(0xFF070809.toInt(), c.altKeyIcon)
        assertEquals(0xFF0A0B0C.toInt(), c.accentKeyIcon)
        assertEquals(0xFF0D0E0F.toInt(), c.spaceKeyText)
        assertEquals(0xFF101112.toInt(), c.spaceKeyIcon)
        assertEquals(0xFF131415.toInt(), c.backspaceKeyText)
        assertEquals(0xFF161718.toInt(), c.backspaceKeyIcon)
        assertEquals(0xFF192021.toInt(), c.enterKeyNeutralBackground)
        assertEquals(0xFF222324.toInt(), c.enterKeyAccentBackground)
        assertEquals(10f, c.backgroundBlurRadiusDp, 0.001f)
        assertEquals(1.5f, c.backgroundBrightness, 0.001f)
        assertEquals("sounds/click.wav", compact.keySounds?.click)
        assertEquals(mapOf("space" to "sounds/space.wav"), compact.toThemeKeySounds().actions)
        assertEquals("sans", compact.binding?.font)
        assertEquals("fengchuihe", compact.binding?.fontSet)
        assertEquals("pop-set", compact.binding?.soundSet)
        assertEquals("fengchuihe", compact.toThemeBinding().fontSet)
        assertEquals("pop-set", compact.toThemeBinding().sound?.setName)
    }

    @Test fun jsonRoundTrip_preservesFullFields() {
        val compact = CompactTheme.fromPack(samplePack())
        val decoded = json.decodeFromString<CompactTheme>(json.encodeToString(compact))
        assertEquals(compact, decoded)
    }

    @Test fun toKeyboardTheme_roundTripsSchemeFields() {
        val theme = CompactTheme.fromPack(samplePack()).toKeyboardTheme()
        assertEquals(0xFF010203.toInt(), theme.colors.keyAltText)
        assertEquals(0xFF192021.toInt(), theme.colors.enterKeyNeutralBackground)
        assertEquals(0xFF222324.toInt(), theme.colors.enterKeyAccentBackground)
        assertEquals(10f, theme.colors.backgroundBlurRadiusDp, 0.001f)
        assertEquals(1.5f, theme.colors.backgroundBrightness, 0.001f)
    }

    @Test fun oldCode_withoutNewFields_defaults() {
        val minimal = """{"i":"old","n":"旧码","c":{
            "kb":-15654349,"kp":-12345678,"kbs":0,"skb":-15654349,"skp":-12345678,"skbs":0,
            "akb":-5592406,"akp":-12345678,"akbs":-5592406,"kt":-2236962,"skt":-15654349,
            "akt":-15654349,"alt":-15654349,"bg":-6710887,
            "p":{"bg":-6710887,"tt":-2236962,"ta":-5592406,"ti":-15654349,"cb":-15654349,
            "ct":-2236962,"ci":-15654349,"cd":-15654349,"tp":-12345678},
            "pn":{"bg":-15654349,"tc":-2236962,"stc":-15654349}}}"""
        val decoded = json.decodeFromString<CompactTheme>(minimal)
        assertNull(decoded.colors.keyAltText)
        assertNull(decoded.colors.enterKeyNeutralBackground)
        assertEquals(0f, decoded.colors.backgroundBlurRadiusDp, 0.001f)
        assertEquals(1f, decoded.colors.backgroundBrightness, 0.001f)
        assertNull(decoded.keySounds)
        assertNull(decoded.binding)
    }

    @Test fun qrDialog_labelsColorsOnly() {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt")
            if (candidate.isFile) {
                assertTrue(
                    "QR 分享对话框须标注“仅颜色分享”",
                    candidate.readText().contains("theme_qr_colors_only"),
                )
                return
            }
            dir = dir.parentFile
        }
        throw IllegalStateException("BuiltinThemeScreen.kt not found")
    }
}
