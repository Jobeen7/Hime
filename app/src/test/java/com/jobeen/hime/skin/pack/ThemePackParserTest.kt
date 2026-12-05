// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 内置主题包解析与映射单测（F09b）：解析用随包发行的 14 套真实文件
 *（`src/test/resources/bundled-themes/`，与 assets 内文件同字节）。
 */
class ThemePackParserTest {

    private fun resourceBytes(name: String): ByteArray {
        val stream = ThemePackParserTest::class.java
            .getResourceAsStream("/bundled-themes/$name")
        assertNotNull("missing test resource: $name", stream)
        return stream!!.readBytes()
    }

    private val allFiles = listOf(
        "Caramel Dawn.json" to "pack:caramel-dawn",
        "Caramel Ember.json" to "pack:caramel-ember",
        "Chat Green Dark.json" to "pack:chat-green-dark",
        "minimal-dark.json" to "pack:minimal-dark",
        "minimal-light.json" to "pack:minimal-light",
        "slate-dark-dim.json" to "pack:slate-dark-dim",
        "industrial-orange-light.json" to "pack:industrial-orange-light",
        "light-gray.json" to "pack:light-gray",
        "sage-journey.json" to "pack:sage-journey",
        "chat-green-light.json" to "pack:chat-green-light",
        "senlinji-write.json" to "pack:senlinji-write",
        "changri-jiangjin.json" to "pack:changri-jiangjin",
        "pulan.json" to "pack:pulan",
        "shuicai.json" to "pack:shuicai",
    )

    private fun parseAll(): List<ThemePack> = allFiles.map { (file, skinId) ->
        val result = ThemePackParser.parse(resourceBytes(file), skinId, "skin/bundled/themes/$file")
        assertTrue("expected Ok for $file, got $result", result is ThemePackResult.Ok)
        (result as ThemePackResult.Ok).pack
    }

    @Test fun allFourteenPacksParse() {
        val packs = parseAll()
        assertEquals(14, packs.size)
        assertEquals(
            listOf(
                "Caramel Dawn", "Caramel Ember", "Chat Green Dark",
                "Minimal Dark", "Minimal Light", "Slate Dark Dim",
                "Industrial Orange Light", "Light Gray", "Sage Journey",
                "Chat Green Light", "森林集·write", "长日将烬", "普蓝", "水彩",
            ),
            packs.map { it.name },
        )
        assertEquals(
            listOf(
                false, true, true, true, false, true,
                false, false, false, false, false, false, false, false,
            ),
            packs.map { it.isDark },
        )
        // 每套 21 个必填色角色 + 普蓝/水彩多一个 waterRippleColor。
        for (pack in packs) {
            assertTrue(pack.colors.keys.containsAll(ThemePackParser.REQUIRED_COLOR_ROLES))
            assertEquals("2.1", pack.version)
            assertNull(pack.backgroundImage)
        }
        val withRipple = packs.filter { "waterRippleColor" in it.colors }.map { it.name }
        assertEquals(listOf("普蓝", "水彩"), withRipple)
    }

    @Test fun familiesGroupIntoElevenWithThreePairs() {
        val families = groupFamilies(parseAll())
        assertEquals(11, families.size)
        val paired = families.filter { it.hasBothVariants }.map { it.familyId }.sorted()
        assertEquals(listOf("caramel", "chat-green", "minimal"), paired)
        val singleDark = families.filter { it.light == null }.map { it.familyId }
        assertEquals(listOf("slate"), singleDark)
        // 双变体家族按深浅取对应一侧；单变体家族取唯一一侧（不伪造变体）。
        val caramel = families.first { it.familyId == "caramel" }
        assertEquals("Caramel Dawn", caramel.packFor(false).name)
        assertEquals("Caramel Ember", caramel.packFor(true).name)
        val slate = families.first { it.familyId == "slate" }
        assertEquals("Slate Dark Dim", slate.packFor(false).name)
        assertEquals("Slate Dark Dim", slate.packFor(true).name)
    }

    @Test fun dualVariantFamiliesShowBaseNameNotLightVariantName() {
        val families = groupFamilies(parseAll())
        val names = families.associate { it.familyId to it.displayName }
        // 双变体家族：卡片名是基名，不谎称单侧（旧口径取浅色变体全名，
        // 深色模式下卡片激活深色变体却标着浅色变体名）。
        assertEquals("Caramel", names["caramel"])
        assertEquals("Chat Green", names["chat-green"])
        assertEquals("Minimal", names["minimal"])
        // 单变体家族：仍用唯一那套的原名，不动。
        assertEquals("Slate Dark Dim", names["slate"])
        assertEquals("Industrial Orange Light", names["industrial-orange"])
        assertEquals("Light Gray", names["light-gray"])
        assertEquals("长日将烬", names["长日将烬"])
        assertEquals("普蓝", names["普蓝"])
        assertEquals("Sage Journey", names["sage-journey"])
        assertEquals("森林集·write", names["森林集-write"])
        assertEquals("水彩", names["水彩"])
    }

    @Test fun familyIdNormalization() {
        assertEquals("caramel", familyIdFor("Caramel Dawn"))
        assertEquals("caramel", familyIdFor("Caramel Ember"))
        assertEquals("slate", familyIdFor("Slate Dark Dim"))
        assertEquals("industrial-orange", familyIdFor("Industrial Orange Light"))
        assertEquals("森林集-write", familyIdFor("森林集·write"))
        assertEquals("长日将烬", familyIdFor("长日将烬"))
    }

    @Test fun variantMarkersOnlyStrippedAtEnd() {
        // 词首/词中的同形词是基名的一部分，不动；只有末尾的变体标记词去掉。
        assertEquals("light-gray", familyIdFor("Light Gray"))
        assertEquals("light-gray", familyIdFor("Light Gray Dark"))
        assertEquals("dark-chocolate", familyIdFor("Dark Chocolate Light"))
        assertEquals("Light Gray", familyBaseDisplayName("Light Gray Dark"))
        assertEquals("Dark Chocolate", familyBaseDisplayName("Dark Chocolate Light"))
        // 末尾连续多个标记词一并去掉；含标记词子串的普通词不动。
        assertEquals("slate", familyIdFor("Slate Dark Dim"))
        assertEquals("Slate", familyBaseDisplayName("Slate Dark Dim"))
        assertEquals("Moonlight", familyBaseDisplayName("Moonlight"))
        assertEquals("moonlight", familyIdFor("Moonlight"))
        // 末尾全是标记词时不产空基名，原样保留。
        assertEquals("dark", familyIdFor("Dark"))
        assertEquals("Dark", familyBaseDisplayName("Dark"))
    }

    @Test fun corruptJsonFailsHonestly() {
        val notJson = ThemePackParser.parse(
            "this is not json".toByteArray(), "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue(notJson is ThemePackResult.Failed)
        assertEquals("not_json", (notJson as ThemePackResult.Failed).reason)

        val missingName = ThemePackParser.parse(
            """{"isDark": false}""".toByteArray(), "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue(missingName is ThemePackResult.Failed)
        assertEquals("missing_name", (missingName as ThemePackResult.Failed).reason)

        val missingColors = ThemePackParser.parse(
            """{"name": "X", "isDark": false, "backgroundColor": -1}""".toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue(missingColors is ThemePackResult.Failed)
        assertEquals("missing_colors", (missingColors as ThemePackResult.Failed).reason)
        assertTrue((missingColors as ThemePackResult.Failed).detail.contains("barColor"))

        val roles = ThemePackParser.REQUIRED_COLOR_ROLES
        val fullButOneBad = buildString {
            append("""{"name": "X", "isDark": false""")
            for (role in roles) {
                if (role == "barColor") append(""", "barColor": "red"""") else append(""", "$role": -1""")
            }
            append("}")
        }
        val invalidColor = ThemePackParser.parse(
            fullButOneBad.toByteArray(), "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue(invalidColor is ThemePackResult.Failed)
        assertEquals("invalid_color", (invalidColor as ThemePackResult.Failed).reason)
        assertTrue((invalidColor as ThemePackResult.Failed).detail.contains("barColor"))

        val tooLarge = ThemePackParser.parse(
            ByteArray(ThemePackParser.MAX_THEME_BYTES + 1), "pack:x",
            "skin/bundled/themes/x.json",
        )
        assertTrue(tooLarge is ThemePackResult.Failed)
        assertEquals("too_large", (tooLarge as ThemePackResult.Failed).reason)
    }

    @Test fun compositeColorsMatchesSrcOver() {
        // 0x46000000（70/255 黑）叠 0xFFF7F7F7：分量 247*185/255 = 179。
        assertEquals(0xFFB3B3B3.toInt(), compositeColors(0x46000000, 0xFFF7F7F7.toInt()))
        // 不透明前景直接取前景；全透明前景取背景。
        assertEquals(0xFF112233.toInt(), compositeColors(0xFF112233.toInt(), 0xFF445566.toInt()))
        assertEquals(0xFF445566.toInt(), compositeColors(0x00445566, 0xFF445566.toInt()))
    }

    @Test fun toColorSchemeProjectsRoles() {
        val pack = parseAll().first { it.name == "Chat Green Light" }
        val scheme = pack.toColorScheme()
        // 键盘底 = keyboardColor 叠 backgroundColor（非直接取任一原值）。
        assertEquals(
            compositeColors(pack.color("keyboardColor")!!, pack.color("backgroundColor")!!),
            scheme.background,
        )
        assertEquals(pack.color("keyBackgroundColor"), scheme.keyBackground)
        assertEquals(pack.color("keyTextColor"), scheme.keyText)
        assertEquals(pack.color("altKeyBackgroundColor"), scheme.specialKeyBackground)
        assertEquals(pack.color("accentKeyBackgroundColor"), scheme.accentKeyBackground)
        assertEquals(pack.color("barColor"), scheme.panel.background)
        assertEquals(pack.color("candidateTextColor"), scheme.panel.candidateText)
        assertEquals(pack.color("candidateCommentColor"), scheme.panel.candidateComment)
        assertEquals(pack.color("popupBackgroundColor"), scheme.toastBackground)
        assertEquals(pack.color("popupTextColor"), scheme.toastText)
        // 描边三项取透明（Hime 内置口径）。
        assertEquals(0, scheme.keyBorderStroke)
        assertEquals(0, scheme.specialKeyBorderStroke)
        assertEquals(0, scheme.accentKeyBorderStroke)
        assertFalse(scheme.glassEnabled)
    }

    @Test fun toSkinStyleKeepsAllRolesAsHex() {
        val pack = parseAll().first { it.name == "普蓝" }
        val style = pack.toSkinStyle()
        assertEquals(22, style.colors.size)
        assertTrue(style.darkColors.isEmpty())
        assertEquals("#E9EAEE", style.colors["backgroundColor"])
        assertEquals("#FFFFFF", style.colors["keyBackgroundColor"])
        assertNull(style.backgroundImage)
        // 家族深色槽由双变体家族补：浅色包 + 深色包拼出的 SkinStyle。
        val family = groupFamilies(parseAll()).first { it.familyId == "chat-green" }
        val lightStyle = family.light!!.toSkinStyle()
        val darkStyle = family.dark!!.toSkinStyle()
        val merged = lightStyle.copy(darkColors = darkStyle.colors)
        assertEquals(lightStyle.colors["backgroundColor"], merged.colors["backgroundColor"])
        assertEquals(darkStyle.colors["backgroundColor"], merged.darkColors["backgroundColor"])
        assertTrue(merged.colors["backgroundColor"] != merged.darkColors["backgroundColor"])
    }
}
