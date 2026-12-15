// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.jobeen.hime.skin.model.KeyboardHeightTiers

/**
 * 内置主题包解析与映射单测（F09b）：解析用随包发行的 16 套真实文件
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
        "Rose Dawn.json" to "pack:rose-dawn",
        "Rose Ember.json" to "pack:rose-ember",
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

    @Test fun allSixteenPacksParse() {
        val packs = parseAll()
        assertEquals(16, packs.size)
        assertEquals(
            listOf(
                "Caramel Dawn", "Caramel Ember", "Rose Dawn", "Rose Ember",
                "Chat Green Dark",
                "Minimal Dark", "Minimal Light", "Slate Dark Dim",
                "Industrial Orange Light", "Light Gray", "Sage Journey",
                "Chat Green Light", "森林集·write", "长日将烬", "普蓝", "水彩",
            ),
            packs.map { it.name },
        )
        assertEquals(
            listOf(
                false, true, false, true, true, true, false, true,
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

    @Test fun familiesGroupIntoTwelveWithFourPairs() {
        val families = groupFamilies(parseAll())
        assertEquals(12, families.size)
        val paired = families.filter { it.hasBothVariants }.map { it.familyId }.sorted()
        assertEquals(listOf("caramel", "chat-green", "minimal", "rose"), paired)
        val singleDark = families.filter { it.light == null }.map { it.familyId }
        assertEquals(listOf("slate"), singleDark)
        // 双变体家族按深浅取对应一侧；单变体家族取唯一一侧（不伪造变体）。
        val caramel = families.first { it.familyId == "caramel" }
        assertEquals("Caramel Dawn", caramel.packFor(false).name)
        assertEquals("Caramel Ember", caramel.packFor(true).name)
        val slate = families.first { it.familyId == "slate" }
        assertEquals("Slate Dark Dim", slate.packFor(false).name)
        assertEquals("Slate Dark Dim", slate.packFor(true).name)
        val rose = families.first { it.familyId == "rose" }
        assertEquals("Rose Dawn", rose.packFor(false).name)
        assertEquals("Rose Ember", rose.packFor(true).name)
    }

    @Test fun dualVariantFamiliesShowBaseNameNotLightVariantName() {
        val families = groupFamilies(parseAll())
        val names = families.associate { it.familyId to it.displayName }
        // 双变体家族：卡片名是基名，不谎称单侧（旧口径取浅色变体全名，
        // 深色模式下卡片激活深色变体却标着浅色变体名）。
        assertEquals("Caramel", names["caramel"])
        assertEquals("Chat Green", names["chat-green"])
        assertEquals("Minimal", names["minimal"])
        assertEquals("Rose", names["rose"])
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

    @Test fun caramelFamilyUsesNewEnterAndCandidateRoles() {
        // m9：Caramel 家族作新角色的回归锚——回车两档底色与首选候选文字色
        // 由包内角色出，不再回落缺省值；keySounds 无随包音频资产，
        // 不做声音锚（包内无音频文件，硬引会造死引用）。
        // 不用 Rose 作锚：Caramel 两变体的新角色齐全且无等式钉死，
        // 适合作回归锚。
        checkCaramelRoles("Caramel Dawn", neutral = -1802, accent = -7321023, preferred = -7321023)
        checkCaramelRoles("Caramel Ember", neutral = -12437707, accent = -19288, preferred = -19288)
    }

    private fun checkCaramelRoles(name: String, neutral: Int, accent: Int, preferred: Int) {
        val pack = parseAll().first { it.name == name }
        val scheme = pack.toColorScheme()
        assertEquals(neutral, scheme.enterKeyNeutralBackground)
        assertEquals(accent, scheme.enterKeyAccentBackground)
        assertEquals(neutral, scheme.resolvedEnterKeyNeutralBackground)
        assertEquals(accent, scheme.resolvedEnterKeyAccentBackground)
        assertEquals(preferred, scheme.panel.selectedCandidateText)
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

    // §3.2-7：8 个可选角色（副字/图标/空格独立配色）。可空 = 有且为整数时
    // 保留，缺失不报错；非法值忽略（与 waterRippleColor 同口径，不失败）。
    private val optionalEight = listOf(
        "keyAltTextColor" to -11,
        "keyIconColor" to -12,
        "altKeyIconColor" to -13,
        "accentKeyIconColor" to -14,
        "spaceKeyTextColor" to -15,
        "spaceKeyIconColor" to -16,
        "backspaceKeyTextColor" to -17,
        "backspaceKeyIconColor" to -18,
    )

    private fun packJsonWithOptional(extraRoles: List<Pair<String, String>>): String =
        buildString {
            append("""{"name": "X", "isDark": false""")
            for (role in ThemePackParser.REQUIRED_COLOR_ROLES) append(""", "$role": -1""")
            for ((role, value) in extraRoles) append(""", "$role": $value""")
            append("}")
        }

    @Test fun optionalEightRolesParseWhenPresent() {
        val result = ThemePackParser.parse(
            packJsonWithOptional(optionalEight.map { (r, v) -> r to v.toString() })
                .toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $result", result is ThemePackResult.Ok)
        val pack = (result as ThemePackResult.Ok).pack
        assertEquals(
            listOf(
                "keyAltTextColor", "keyIconColor", "altKeyIconColor", "accentKeyIconColor",
                "spaceKeyTextColor", "spaceKeyIconColor",
                "backspaceKeyTextColor", "backspaceKeyIconColor",
            ),
            ThemePackParser.OPTIONAL_COLOR_ROLES,
        )
        for ((role, value) in optionalEight) assertEquals(value, pack.color(role))
    }

    @Test fun optionalEightRolesAbsentKeepsParseOk() {
        // 16 套内置包均无 8 项：解析仍 Ok，角色缺失不报错。
        val packs = parseAll()
        for (pack in packs) {
            for ((role, _) in optionalEight) assertNull(pack.color(role))
        }
        val result = ThemePackParser.parse(
            packJsonWithOptional(emptyList()).toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $result", result is ThemePackResult.Ok)
    }

    @Test fun optionalEightRolesInvalidAreIgnoredNotFailed() {
        // 可选角色非法值（非整数）只忽略，不失败——与 waterRippleColor 同口径。
        val result = ThemePackParser.parse(
            packJsonWithOptional(listOf("keyAltTextColor" to """"red""""))
                .toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $result", result is ThemePackResult.Ok)
        assertNull((result as ThemePackResult.Ok).pack.color("keyAltTextColor"))
    }

    @Test fun toColorSchemeProjectsEightOptionalRoles() {
        val result = ThemePackParser.parse(
            packJsonWithOptional(optionalEight.map { (r, v) -> r to v.toString() })
                .toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        val scheme = (result as ThemePackResult.Ok).pack.toColorScheme()
        assertEquals(-11, scheme.keyAltText)
        assertEquals(-12, scheme.keyIcon)
        assertEquals(-13, scheme.altKeyIcon)
        assertEquals(-14, scheme.accentKeyIcon)
        assertEquals(-15, scheme.spaceKeyText)
        assertEquals(-16, scheme.spaceKeyIcon)
        assertEquals(-17, scheme.backspaceKeyText)
        assertEquals(-18, scheme.backspaceKeyIcon)
        // 显式值优先于回落。
        assertEquals(-11, scheme.resolvedKeyAltText)
        assertEquals(-12, scheme.resolvedKeyIcon)
        assertEquals(-15, scheme.resolvedSpaceKeyText)
        assertEquals(-17, scheme.resolvedBackspaceKeyText)
    }

    @Test fun toColorSchemeWithoutEightRolesFallsBack() {
        // 内置包无 8 项：原始字段为 null，解析值按回落链取既有字段。
        val pack = parseAll().first { it.name == "Chat Green Light" }
        val scheme = pack.toColorScheme()
        assertNull(scheme.keyAltText)
        assertNull(scheme.keyIcon)
        assertNull(scheme.altKeyIcon)
        assertNull(scheme.accentKeyIcon)
        assertNull(scheme.spaceKeyText)
        assertNull(scheme.spaceKeyIcon)
        assertNull(scheme.backspaceKeyText)
        assertNull(scheme.backspaceKeyIcon)
        // 回落链（来源仓同款语义，Hime 字段名映射）：
        // 副字/特殊键图标/退格字色回落特殊键字色（altKeyTextColor →
        // specialKeyText，不是候选栏副文字 altText）；图标回落主字色。
        assertEquals(scheme.specialKeyText, scheme.resolvedKeyAltText)
        assertEquals(scheme.keyText, scheme.resolvedKeyIcon)
        assertEquals(scheme.specialKeyText, scheme.resolvedAltKeyIcon)
        assertEquals(scheme.accentKeyText, scheme.resolvedAccentKeyIcon)
        assertEquals(scheme.keyText, scheme.resolvedSpaceKeyText)
        assertEquals(scheme.resolvedKeyIcon, scheme.resolvedSpaceKeyIcon)
        assertEquals(scheme.specialKeyText, scheme.resolvedBackspaceKeyText)
        assertEquals(scheme.resolvedAltKeyIcon, scheme.resolvedBackspaceKeyIcon)
    }

    @Test fun toSkinStyleKeepsEightOptionalRolesAsHex() {
        val result = ThemePackParser.parse(
            packJsonWithOptional(optionalEight.map { (r, v) -> r to v.toString() })
                .toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        val style = (result as ThemePackResult.Ok).pack.toSkinStyle()
        // 8 项原样进快照色表（#RRGGBB），快照层经 applySnapshotColors 接回方案。
        assertEquals("#FFFFF5", style.colors["keyAltTextColor"])
        assertEquals("#FFFFF4", style.colors["keyIconColor"])
        assertEquals("#FFFFEE", style.colors["backspaceKeyIconColor"])
    }

    // C1+C2：背景模糊半径 + 背景亮度（可选字段，缺失回落现行值）。
    // 口径勘查：16 套内置包均无此二键；外部模型用 blurRadius（0–25）
    // 与 brightness（0–100，默认 70），Hime 取同一半径范围、亮度
    // 改乘子语义（1.0 = 不变），旧包外观逐字节不变。
    private fun packJsonWithBlurBrightness(blur: String?, brightness: String?): String =
        buildString {
            append("""{"name": "X", "isDark": false""")
            for (role in ThemePackParser.REQUIRED_COLOR_ROLES) append(""", "$role": -1""")
            if (blur != null) append(""", "backgroundBlurRadius": $blur""")
            if (brightness != null) append(""", "backgroundBrightness": $brightness""")
            append("}")
        }

    private fun parseBlurBrightness(blur: String?, brightness: String?): ThemePack {
        val result = ThemePackParser.parse(
            packJsonWithBlurBrightness(blur, brightness).toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $result", result is ThemePackResult.Ok)
        return (result as ThemePackResult.Ok).pack
    }

    @Test fun bundledPacksDefaultToNoBlurFullBrightness() {
        for (pack in parseAll()) {
            assertEquals(0f, pack.backgroundBlurRadius, 0f)
            assertEquals(1f, pack.backgroundBrightness, 0f)
            val scheme = pack.toColorScheme()
            assertEquals(0f, scheme.backgroundBlurRadiusDp, 0f)
            assertEquals(1f, scheme.backgroundBrightness, 0f)
        }
    }

    @Test fun blurAndBrightnessParseWhenPresent() {
        val pack = parseBlurBrightness("10", "0.7")
        assertEquals(10f, pack.backgroundBlurRadius, 0f)
        assertEquals(0.7f, pack.backgroundBrightness, 0f)
        val scheme = pack.toColorScheme()
        assertEquals(10f, scheme.backgroundBlurRadiusDp, 0f)
        assertEquals(0.7f, scheme.backgroundBrightness, 0f)
    }

    // M-R5/M-Y3：主题包可选 keyboardHeight 四档百分比（与布局四档同语义）。
    private fun packJsonWithKeyboardHeight(heightJson: String?): String =
        buildString {
            append("""{"name": "X", "isDark": false""")
            for (role in ThemePackParser.REQUIRED_COLOR_ROLES) append(""", "$role": -1""")
            if (heightJson != null) append(""", "keyboardHeight": $heightJson""")
            append("}")
        }

    private fun parseKeyboardHeight(heightJson: String?): ThemePack {
        val result = ThemePackParser.parse(
            packJsonWithKeyboardHeight(heightJson).toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $result", result is ThemePackResult.Ok)
        return (result as ThemePackResult.Ok).pack
    }

    @Test fun keyboardHeightAbsent_defaultsNull() {
        val pack = parseKeyboardHeight(null)
        assertNull(pack.keyboardHeight)
        assertNull(pack.toColorScheme().keyboardHeight)
    }

    @Test fun keyboardHeightParsesAndProjectsToScheme() {
        val pack = parseKeyboardHeight(
            """{"heightPercent": 90, "heightPercentLandscape": 70,
               "heightPercentTablet": 130, "heightPercentTabletLandscape": 110}""",
        )
        assertEquals(
            KeyboardHeightTiers(90.0, 70.0, 130.0, 110.0),
            pack.keyboardHeight,
        )
        assertEquals(
            KeyboardHeightTiers(90.0, 70.0, 130.0, 110.0),
            pack.toColorScheme().keyboardHeight,
        )
    }

    @Test fun keyboardHeightOutOfDomain_ignored() {
        assertNull(parseKeyboardHeight("""{"heightPercent": 10}""").keyboardHeight)
        // 屏高百分比口径：33 是正常键盘高度，不得再被域下限吞掉。
        assertEquals(33.0, parseKeyboardHeight("""{"heightPercent": 33}""").keyboardHeight!!.portrait!!, 1e-9)
        assertNull(parseKeyboardHeight("""{"heightPercent": "90"}""").keyboardHeight)
        assertNull(parseKeyboardHeight(""""90"""").keyboardHeight)
    }

    @Test fun blurAndBrightnessClampedToRange() {
        val pack = parseBlurBrightness("30", "3")
        assertEquals(25f, pack.backgroundBlurRadius, 0f)
        assertEquals(2f, pack.backgroundBrightness, 0f)
        val dark = parseBlurBrightness("-5", "-1")
        assertEquals(0f, dark.backgroundBlurRadius, 0f)
        assertEquals(0f, dark.backgroundBrightness, 0f)
    }

    @Test fun blurAndBrightnessInvalidAreIgnoredNotFailed() {
        // 非数值只忽略、回落默认值，不失败（与点九开关同口径）。
        val pack = parseBlurBrightness("\"strong\"", "\"dim\"")
        assertEquals(0f, pack.backgroundBlurRadius, 0f)
        assertEquals(1f, pack.backgroundBrightness, 0f)
    }

    // E1：FMT-m1 / F-18 —— version 只读不验的旧口径作废。
    // 红（旧代码）：version "9.9" / 2.1（数字）与缺失三者行为一致，
    // 均解析成功；期望：未知版本拒收，缺失仍接受。
    @Test fun unknownVersionIsRejectedMissingVersionStillAccepted() {
        val base = packJsonWithOptional(emptyList())
        val future = ThemePackParser.parse(
            base.replace("}", """, "version": "9.9"}""").toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Failed, got $future", future is ThemePackResult.Failed)
        assertEquals("unsupported_version", (future as ThemePackResult.Failed).reason)
        val v3 = ThemePackParser.parse(
            base.replace("}", """, "version": "3.0"}""").toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue(v3 is ThemePackResult.Failed)
        assertEquals("unsupported_version", (v3 as ThemePackResult.Failed).reason)
        val ok21 = ThemePackParser.parse(
            base.replace("}", """, "version": "2.1"}""").toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $ok21", ok21 is ThemePackResult.Ok)
        assertEquals("2.1", (ok21 as ThemePackResult.Ok).pack.version)
        // 缺失 version：旧包兼容，仍接受，version 为 ""。
        val missing = ThemePackParser.parse(
            base.toByteArray(), "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $missing", missing is ThemePackResult.Ok)
        assertEquals("", (missing as ThemePackResult.Ok).pack.version)
        // CI round 4：version "1" 是已发行的旧格式（ThemeBindingTest
        // 既有夹具即用 "1"），按旧版接受；只拒未来版。
        val v1 = ThemePackParser.parse(
            base.replace("}", """, "version": "1"}""").toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $v1", v1 is ThemePackResult.Ok)
        assertEquals("1", (v1 as ThemePackResult.Ok).pack.version)
    }

    // E1：FMT-m2 —— isDark 只接受布尔节点，字符串 "true" 不再被接受。
    // 红（旧代码）：content 取值使字符串 "true" 也解析为 true。
    @Test fun stringIsDarkIsRejected() {
        val json = packJsonWithOptional(emptyList())
            .replace("\"isDark\": false", "\"isDark\": \"true\"")
        val result = ThemePackParser.parse(
            json.toByteArray(), "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Failed, got $result", result is ThemePackResult.Failed)
        assertEquals("missing_is_dark", (result as ThemePackResult.Failed).reason)
    }

    // E1：FMT-m3 —— backgroundImage 与 keySounds 同口径做路径安全校验。
    // 红（旧代码）：`..` 与绝对路径均可通过解析。
    @Test fun unsafeBackgroundImageIsRejected() {
        val base = packJsonWithOptional(emptyList())
        for (bad in listOf("../etc/passwd", "/abs/path.png", "a/../../b.png")) {
            val json = base.replace("}", """, "backgroundImage": "$bad"}""")
            val result = ThemePackParser.parse(
                json.toByteArray(), "pack:x", "skin/bundled/themes/x.json",
            )
            assertTrue("expected Failed for $bad, got $result", result is ThemePackResult.Failed)
            assertEquals(
                "invalid_background_image",
                (result as ThemePackResult.Failed).reason,
            )
        }
        val ok = ThemePackParser.parse(
            base.replace("}", """, "backgroundImage": "scenery/moyun.jpg"}""")
                .toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $ok", ok is ThemePackResult.Ok)
        assertEquals("scenery/moyun.jpg", (ok as ThemePackResult.Ok).pack.backgroundImage)
    }

    // E1：FMT-m4 —— 未知键记一条汇总 issue，不拒收；已知键不误报。
    // 红（旧代码）：未知键静默忽略，Ok 不带任何未知键记录。
    @Test fun unknownKeysAreReportedNotDropped() {
        val json = packJsonWithOptional(emptyList())
            .replace("}", """, "keyTextColour": -1, "bogusKey": 1}""")
        val result = ThemePackParser.parse(
            json.toByteArray(), "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $result", result is ThemePackResult.Ok)
        assertEquals(
            listOf("bogusKey", "keyTextColour"),
            (result as ThemePackResult.Ok).unknownKeys,
        )
        // 16 套内置包只含已知键：未知键表须全空（新解析字段须同步进
        // KNOWN_KEYS，否则此处先红）。
        for (pack in parseAll()) {
            val r = ThemePackParser.parse(
                resourceBytes(allFiles.first { it.second == pack.skinId }.first),
                pack.skinId, "skin/bundled/themes/x.json",
            )
            assertEquals(emptyList<String>(), (r as ThemePackResult.Ok).unknownKeys)
        }
    }
}
