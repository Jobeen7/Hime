// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat.cskin

import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * CskinConfigParser 行为测试：config.yaml、布局文档、v1/v2 状态归一、
 * bounds/size 维度，以及真实样本（空山素影 v9.3 / 牛仔）的无损解析核对。
 */
class CskinConfigParserTest {

    private fun sample(name: String): ByteArray? {
        val dir = System.getProperty("externalSkinSamplesDir")
        if (dir.isNullOrBlank()) return null
        val file = File(dir, name)
        if (!file.isFile) return null
        return file.readBytes()
    }

    private fun entries(bytes: ByteArray): Map<String, String> {
        val out = linkedMapOf<String, String>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                if (entry.name.endsWith(".yaml") || entry.name.endsWith(".yml")) {
                    val text = zip.readBytes().toString(Charsets.UTF_8)
                    out[entry.name] = text
                }
            }
        }
        return out
    }

    @Test fun parsesConfigWithDevicesFontsAndSound() {
        val cfg = CskinConfigParser.parseConfig(
            """
            schemaVersion: 2
            name: "测试皮肤"
            author: "tester"
            fontFace:
              - url: "PingFang-Regular.ttf"
                name: "PingFang"
                ranges:
                  - "0x4E00-0x9FFF"
            keySound:
              input: "key.wav"
              delete: "del.wav"
              actions:
                - action: "return"
                  sound: "enter.wav"
            pinyin:
              iPhone:
                portrait: pinyin_26_portrait
                landscape: pinyin_26_landscape
              iPad:
                portrait: pad_pinyin_portrait
            """.trimIndent(),
        )
        assertEquals(2, cfg.schemaVersion)
        assertEquals("测试皮肤", cfg.name)
        assertEquals("tester", cfg.author)
        assertEquals(1, cfg.fontFace.size)
        assertEquals("PingFang-Regular.ttf", cfg.fontFace[0].url)
        assertEquals(0x4E00..0x9FFF, cfg.fontFace[0].ranges.single())
        assertEquals("key.wav", cfg.keySound?.input)
        assertEquals("del.wav", cfg.keySound?.delete)
        assertEquals("enter.wav", cfg.keySound?.actions?.single()?.second)
        val pinyin = cfg.keyboards.getValue("pinyin")
        assertEquals("pinyin_26_portrait", pinyin.phone?.portrait)
        assertEquals("pinyin_26_landscape", pinyin.phone?.landscape)
        assertEquals("pad_pinyin_portrait", pinyin.pad?.portrait)
    }

    @Test fun convertsV1NotificationToStates() {
        val doc = CskinConfigParser.parseLayoutDocument(
            """
            preeditHeight: 21
            toolbarHeight: 45
            keyboardHeight: 216
            enterButton:
              action: "return"
              notification:
                - "preeditNotification"
                - "returnKeyNotification"
            preeditNotification:
              notificationType: "preeditChanged"
              backgroundStyle: "accentBg"
            returnKeyNotification:
              notificationType: "returnKeyType"
              returnKeyType: [0, 1]
              foregroundStyle: "accentFg"
            enterButtonForegroundStyle:
              buttonStyleType: "text"
              text: "${'$'}returnKeyType"
              normalColor: "#ffffff"
            """.trimIndent(),
            schemaVersion = 1,
        )
        val enter = doc.buttons.getValue("enterButton")
        assertEquals(2, enter.states.size)
        assertTrue(enter.states.any { it.whenCondition.preediting == true })
        val returnRule = enter.states.first { it.whenCondition.returnKeyTypes != null }
        assertEquals(setOf(0, 1), returnRule.whenCondition.returnKeyTypes)
        assertEquals(listOf("accentFg"), returnRule.overrideData.foregroundStyles)
        assertEquals(216f, doc.keyboardHeight, 0.01f)
        assertEquals(45f, doc.toolbarHeight, 0.01f)
        assertEquals(21f, doc.preeditHeight, 0.01f)
    }

    @Test fun parsesV2StatesAndPreEditingOverrides() {
        val doc = CskinConfigParser.parseLayoutDocument(
            """
            spaceButton:
              action: "space"
              backgroundStyle: "spaceBg"
              preediting:
                backgroundStyle: "spacePreeditBg"
              capsLocked:
                foregroundStyle: "capsFg"
              states:
                - when:
                    rimeOption: "zh_simp"
                    rimeOptionValue: true
                  foregroundStyle: "zhFg"
                - when:
                    hasText: true
                  action:
                    character: "，"
            spaceBg:
              buttonStyleType: "geometry"
              normalColor: "#112233"
            """.trimIndent(),
            schemaVersion = 2,
        )
        val space = doc.buttons.getValue("spaceButton")
        assertEquals("spacePreeditBg", space.preediting?.backgroundStyle)
        assertEquals(listOf("capsFg"), space.capsLocked?.foregroundStyles)
        assertEquals(2, space.states.size)
        val optionRule = space.states[0]
        assertEquals("zh_simp", optionRule.whenCondition.rimeOptionName)
        assertTrue(optionRule.whenCondition.rimeOptionValue)
        assertEquals(listOf("zhFg"), optionRule.overrideData.foregroundStyles)
        assertTrue(space.states[1].whenCondition.hasText == true)
        assertNotNull(space.states[1].overrideData.action)
    }

    @Test fun parsesBoundsDimensionsAndColors() {
        val doc = CskinConfigParser.parseLayoutDocument(
            """
            aButton:
              action:
                character: "a"
              bounds:
                alignment: "right"
                width: "112.5/168.75"
              size:
                width:
                  percentage: 0.15
            shiftButton:
              action: "shift"
              size:
                width: 45
                height: "50%"
            bgStyle:
              buttonStyleType: "geometry"
              normalColor: "#11223344"
              normalLowerEdgeColor: "#FF0000"
            """.trimIndent(),
            schemaVersion = 1,
        )
        val a = doc.buttons.getValue("aButton")
        val bounds = a.bounds!!
        assertEquals(CskinAlignment.RIGHT, bounds.alignment)
        val width = bounds.width as CskinDimension.Fraction
        assertEquals(112.5f / 168.75f, width.ratio, 0.0001f)
        assertEquals(CskinDimension.Fraction(0.15f), a.size.width)
        val shift = doc.buttons.getValue("shiftButton")
        assertEquals(CskinDimension.Fixed(45f), shift.size.width)
        assertEquals(CskinDimension.Fraction(0.5f), shift.size.height)
        // #RRGGBBAA：alpha 在末尾 → ARGB
        assertEquals(0x44112233, doc.styles.getValue("bgStyle").normalColor)
        assertEquals(0xFFFF0000.toInt(), doc.styles.getValue("bgStyle").normalLowerEdgeColor)
    }

    @Test fun parsesRealKongshanV93Sample() {
        val bytes = sample("空山素影v9.3.cskin")
        assumeTrue("空山素影v9.3.cskin not provided", bytes != null)
        val files = entries(bytes!!)
        val configEntry = files.entries.first { it.key.endsWith("config.yaml") }
        val config = CskinConfigParser.parseConfig(configEntry.value)
        assertEquals(1, config.schemaVersion)
        val pinyin = config.keyboards.getValue("pinyin")
        assertEquals("PinyinPortrait", pinyin.phone?.portrait)
        assertEquals("PinyinLandscape", pinyin.phone?.landscape)
        assertEquals("padPinyinPortrait", pinyin.pad?.portrait)
        assertEquals("PanelPortrait", config.keyboards.getValue("panel").phone?.portrait)

        val portraitEntry = files.entries.first { it.key.endsWith("light/PinyinPortrait.yaml") }
        val doc = CskinConfigParser.parseLayoutDocument(portraitEntry.value, 1)
        assertTrue("top-level keys=${doc.topLevelKeyCount}", doc.topLevelKeyCount >= 360)
        assertEquals(216f, doc.keyboardHeight, 0.01f)
        assertEquals(45f, doc.toolbarHeight, 0.01f)
        assertEquals(21f, doc.preeditHeight, 0.01f)
        assertTrue(doc.keyboardLayout.isNotEmpty())
        assertTrue(doc.toolbarLayout.isNotEmpty())
        assertTrue(doc.horizontalCandidatesLayout.isNotEmpty())

        val a = doc.buttons.getValue("aButton")
        assertEquals(CskinAlignment.RIGHT, a.bounds?.alignment)
        val bw = a.bounds?.width as CskinDimension.Fraction
        assertEquals(112.5f / 168.75f, bw.ratio, 0.0001f)
        assertEquals(listOf("aButtonForegroundStyle", "aButtonSwipeUpForegroundStyle"), a.base.foregroundStyles)
        assertEquals("aButtonLongPressSymbolsStyle", a.hintSymbolsStyle)
        assertEquals(listOf("scaleAnimation"), a.animations)
        assertEquals("A", (a.uppercased?.action as Map<*, *>)["character"])
        assertEquals("!", (a.base.swipeUpAction as Map<*, *>)["character"])
        assertEquals("#selectText", (a.base.swipeDownAction as Map<*, *>)["shortcut"])

        val enter = doc.buttons.getValue("enterButton")
        assertTrue(enter.states.any { it.whenCondition.preediting == true })
        assertTrue(enter.states.any { it.whenCondition.returnKeyTypes != null })

        val panelEntry = files.entries.first { it.key.endsWith("light/PanelPortrait.yaml") }
        val panel = CskinConfigParser.parseLayoutDocument(panelEntry.value, 1)
        assertEquals(0.8f, panel.floatTargetScaleX, 0.0001f)
        assertEquals(0.6f, panel.floatTargetScaleY, 0.0001f)
    }

    @Test fun parsesRealCowboyV2Sample() {
        val bytes = sample("cowboy.cskin")
        assumeTrue("cowboy.cskin not provided", bytes != null)
        val files = entries(bytes!!)
        val config = CskinConfigParser.parseConfig(
            files.entries.first { it.key.endsWith("config.yaml") }.value,
        )
        assertEquals(2, config.schemaVersion)
        assertEquals("牛仔", config.name)
        assertEquals("Elliot", config.author)
        assertEquals(2, config.fontFace.size)

        val doc = CskinConfigParser.parseLayoutDocument(
            files.entries.first { it.key.endsWith("light/numeric_portrait.yaml") }.value,
            2,
        )
        val space = doc.buttons.getValue("spaceButton")
        assertEquals("preeditSpaceButtonBackgroundStyle", space.preediting?.backgroundStyle)
        assertEquals("spaceButtonBackgroundStyle", space.base.backgroundStyle)
        assertTrue(doc.buttons.values.any { it.states.isNotEmpty() })
    }
}
