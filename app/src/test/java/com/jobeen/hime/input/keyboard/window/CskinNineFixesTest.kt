// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.window

import com.jobeen.hime.input.keyboard.impl.CskinActionResolver
import com.jobeen.hime.input.keyboard.impl.CskinCellLayers
import com.jobeen.hime.input.keyboard.impl.CskinFloatType
import com.jobeen.hime.input.keyboard.impl.CskinFloatingSpec
import com.jobeen.hime.input.keyboard.impl.CskinKeyAction
import com.jobeen.hime.input.keyboard.impl.CskinLayoutGeometry
import com.jobeen.hime.input.keyboard.impl.CskinVisuals
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.panel.CskinPanelRenderer
import com.jobeen.hime.skin.compat.ExternalSkinPackConverter
import com.jobeen.hime.skin.compat.cskin.CskinConfigParser
import com.jobeen.hime.skin.icon.MaterialSymbols
import com.jobeen.hime.skin.model.formatSkinHexColor
import com.jobeen.hime.skin.runtime.CskinInputState
import com.jobeen.hime.skin.runtime.SkinColorMode
import com.jobeen.hime.skin.store.SkinSnapshotFactory
import com.jobeen.hime.ui.screen.PreviewIsDarkState
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CSKIN 9 项修复必跑 8 项（Lee 2026-12-21）：工具栏图标/英文叠画、
 * 空格方案名、深色 dark/、数字返回、菜单 8 格、方案/收起映射、
 * 低透明垫灰、预览太阳月亮不改全局。合成文档镜像真包结构
 * （v9.3 空山素影 light/dark），不冒充真机像素验证。
 */
class CskinNineFixesTest {

    private fun doc(yaml: String) = CskinConfigParser.parseLayoutDocument(yaml, 1)

    private val toolbarYaml = """
        keyboardBackgroundStyle:
          buttonStyleType: "geometry"
          normalColor: "#ffffff03"
        toolbarLayout:
          - HStack:
              subviews:
                - Cell: "toolbarMenuButton"
                - Cell: "toolbarSlideButtons"
                - Cell: "toolbarDismissButton"
        toolbarMenuButton:
          action: {floatKeyboardType: "panel"}
          foregroundStyle: "menuFg"
        menuFg:
          buttonStyleType: "systemImage"
          normalColor: "#000000"
          systemImageName: {android: "hexagon", ios: "hexagon.righthalf.filled"}
        toolbarSlideButtons:
          type: "horizontalSymbols"
          dataSource: "horizontalSymbolsToolbarButtonsDataSource"
          maxColumns: 5
        horizontalSymbolsToolbarButtonsDataSource:
          - action: {keyboardType: "symbolic"}
            label: "toolbarKeyboardSymbolicButton"
            styleName: "symbolicStyle"
          - action: {shortcut: "#RimeSwitcher"}
            label: "toolbarRimeSwitcherButton"
            styleName: "switcherStyle"
          - action: {shortcut: "#toggleScriptView"}
            label: "toolbarScriptButton"
            styleName: "scriptStyle"
          - action: {shortcut: "#showPhraseView"}
            label: "toolbarPhraseButton"
            styleName: "phraseStyle"
          - action: {shortcut: "#showPasteboardView"}
            label: "toolbarClipboardButton"
            styleName: "clipboardStyle"
          - action: {shortcut: "#keyboardPerformance"}
            label: "toolbarPerformanceButton"
            styleName: "performanceStyle"
          - action: {shortcut: "#toggleFloatingKeyboard"}
            label: "toolbarRightHandButton"
            styleName: "rightHandStyle"
        symbolicStyle:
          foregroundStyle: "symbolicFg"
        symbolicFg:
          buttonStyleType: "systemImage"
          normalColor: "#000000"
          systemImageName: {android: "numbers", ios: "number"}
        switcherStyle:
          foregroundStyle: "switcherFg"
        switcherFg:
          buttonStyleType: "systemImage"
          normalColor: "#000000"
          systemImageName: {android: "toggle_on", ios: "switch.2"}
        scriptStyle:
          foregroundStyle: "scriptFg"
        scriptFg:
          buttonStyleType: "systemImage"
          normalColor: "#000000"
          systemImageName: {android: "terminal", ios: "terminal"}
        phraseStyle:
          foregroundStyle: "phraseFg"
        phraseFg:
          buttonStyleType: "systemImage"
          normalColor: "#000000"
          systemImageName: {android: "favorite", ios: "heart"}
        clipboardStyle:
          foregroundStyle: "clipboardFg"
        clipboardFg:
          buttonStyleType: "systemImage"
          normalColor: "#000000"
          systemImageName: {android: "content_paste_search", ios: "clipboard"}
        rightHandStyle:
          foregroundStyle: "rightHandFg"
        rightHandFg:
          buttonStyleType: "systemImage"
          normalColor: "#000000"
          systemImageName: {android: "mobile_hand", ios: "keyboard.onehanded.right"}
        performanceStyle:
          foregroundStyle: "performanceFg"
        performanceFg:
          buttonStyleType: "systemImage"
          normalColor: "#000000"
          systemImageName: {android: "swap_driving_apps_wheel", ios: "speedometer"}
        toolbarDismissButton:
          action: "dismissKeyboard"
          foregroundStyle: "dismissFg"
        dismissFg:
          buttonStyleType: "systemImage"
          normalColor: "#000000"
          systemImageName: {android: "keyboard_arrow_down", ios: "chevron.down"}
        unknownButton:
          action: "settings"
          foregroundStyle: "unknownFg"
        unknownFg:
          buttonStyleType: "systemImage"
          normalColor: "#000000"
          systemImageName: {android: "no_such_icon_xyz", ios: "no.such.icon"}
        keyboardLayout:
          - HStack:
              subviews:
                - Cell: "spaceButton"
                - Cell: "gotoPrimaryKeyboardButton"
                - Cell: "langButton"
                - Cell: "langEnButton"
                - Cell: "qButton"
                - Cell: "shiftButton"
        spaceButton:
          action: "space"
          backgroundStyle: "keyBg"
          foregroundStyle: ["spaceFg", "spaceSchemaFg"]
        spaceFg:
          buttonStyleType: "systemImage"
          center: {x: 0.5, y: 0.5}
          normalColor: "#000000"
          systemImageName: {android: "space_bar", ios: "space"}
        spaceSchemaFg:
          buttonStyleType: "text"
          center: {x: 0.2, y: 0.7}
          fontSize: 9
          normalColor: "#8a8a8a"
          text: "${'$'}rimeSchemaName"
        keyBg:
          buttonStyleType: "geometry"
          cornerRadius: 8.5
          insets: {top: 5, bottom: 5, left: 3, right: 3}
          normalColor: "#FFFFFF"
          normalLowerEdgeColor: "#898A8D"
          highlightLowerEdgeColor: "#898A8D"
        gotoPrimaryKeyboardButton:
          action: "returnPrimaryKeyboard"
          backgroundStyle: "colorBg"
          foregroundStyle: "gotoFg"
        colorBg:
          buttonStyleType: "geometry"
          cornerRadius: 8.5
          insets: {top: 5, bottom: 5, left: 3, right: 3}
          normalColor: "#2E7CF6"
          normalLowerEdgeColor: "#1B4F9C"
        gotoFg:
          buttonStyleType: "systemImage"
          normalColor: "#ffffff"
          systemImageName: {android: "arrow_back", ios: "arrow.backward"}
        langButton:
          action: {keyboardType: "alphabetic"}
          backgroundStyle: "keyBg"
          foregroundStyle: "langFg"
        langFg:
          assetImageName: "chineseState2"
          buttonStyleType: "assetImage"
          normalColor: "#000000"
        langEnButton:
          action: {keyboardType: "pinyin"}
          backgroundStyle: "keyBg"
          foregroundStyle: "langEnFg"
        langEnFg:
          assetImageName: "englishState2"
          buttonStyleType: "assetImage"
          normalColor: "#000000"
        qButton:
          action: {character: "q"}
          backgroundStyle: "keyBg"
          foregroundStyle: "qFg"
          swipeUpForegroundStyle: "qSwipeFg"
        qFg:
          buttonStyleType: "text"
          center: {x: 0.5, y: 0.55}
          fontSize: 21.5
          normalColor: "#000000"
          text: "Q"
        qSwipeFg:
          buttonStyleType: "text"
          center: {y: 0.23}
          fontSize: 10
          normalColor: "#8a8a8a"
          text: "1"
        shiftButton:
          action: "shift"
          backgroundStyle: "systemBg"
          foregroundStyle: "shiftFg"
        systemBg:
          buttonStyleType: "geometry"
          cornerRadius: 8.5
          insets: {top: 5, bottom: 5, left: 3, right: 3}
          normalColor: "#E6E6E6"
          normalLowerEdgeColor: "#898A8D"
        shiftFg:
          buttonStyleType: "systemImage"
          normalColor: "#000000"
          systemImageName: {android: "shift_lock", ios: "shift.fill"}
    """.trimIndent()

    @Test
    fun toolbarIconsMappedAndNoEnglishInternalOverlay() {
        for (name in listOf(
            "hexagon", "numbers", "toggle_on", "terminal", "favorite",
            "content_paste_search", "keyboard_arrow_down",
            "swap_driving_apps_wheel", "mobile_hand", "arrow_back",
        )) {
            val mapped = ExternalSkinPackConverter.mapSystemImage(name)
            assertTrue("$name unmapped", mapped != null && MaterialSymbols.isKnown(mapped))
        }
        val document = doc(toolbarYaml)
        val chips = CskinPanelRenderer.toolbarChips(document, CskinInputState())
        // 严格 7 个图标单行：菜单 + dataSource 前 5（maxColumns）+ 收起。
        assertEquals(7, chips.size)
        assertTrue(chips.all { it.isIcon && (it.label.isNotEmpty() || it.iconKind != null) })
        val darkChips = CskinPanelRenderer.toolbarChips(
            document, CskinInputState(), dark = true,
        )
        assertTrue(darkChips.all { it.colorArgb == 0xFFFFFFFF.toInt() })
        for (chip in chips) {
            assertFalse(chip.label.contains("schema_settings"))
            assertFalse(chip.label.contains("performance"))
            assertFalse(chip.label.contains("toolbar"))
        }
        // 图标格渲染为字形而非英文名；未知图标为空，不叠画内部名。
        assertTrue(chips.any { it.isIcon && (it.label.isNotEmpty() || it.iconKind != null) })
        val unknown = CskinPanelRenderer.toolbarChip(
            document, "unknownButton", CskinInputState(),
        )
        assertEquals("", unknown.label)
        val layers = CskinCellLayers.layersFor(
            document.buttons.getValue("unknownButton"), document,
            CskinInputState(), schemeName = "", dark = false,
        )
        assertTrue(layers.none { (it.text ?: "").contains("no_such") })
    }

    @Test
    fun spaceSchemaNameReplacedWithDisplayName() {
        val document = doc(toolbarYaml)
        val layers = CskinCellLayers.layersFor(
            document.buttons.getValue("spaceButton"), document,
            CskinInputState(), schemeName = "万象14键", dark = false,
        )
        val texts = layers.mapNotNull { it.text }
        assertTrue(texts.contains("万象14键"))
        assertTrue(texts.none { it.contains("rimeSchemaName") })
        // 兜底空串：严禁原样占位符。
        val fallback = CskinCellLayers.layersFor(
            document.buttons.getValue("spaceButton"), document,
            CskinInputState(), schemeName = "", dark = false,
        )
        assertTrue(fallback.mapNotNull { it.text }.none { it.contains("$") })
    }

    @Test
    fun darkModeLoadsDarkDocumentAndValues() {
        assertTrue(SkinColorMode.isDark(SkinColorMode.Mode.SYSTEM, systemNight = true))
        assertTrue(SkinColorMode.isDark(SkinColorMode.Mode.DARK, systemNight = false))
        assertFalse(SkinColorMode.isDark(SkinColorMode.Mode.LIGHT, systemNight = true))
        fun page(bg: String, edge: String) = """
            keyboardLayout:
              - HStack:
                  subviews: [{Cell: "qButton"}]
            qButton:
              action: {character: "q"}
              backgroundStyle: "keyBg"
              foregroundStyle: "qFg"
            keyBg:
              buttonStyleType: "geometry"
              normalColor: "$bg"
              normalLowerEdgeColor: "$edge"
            qFg:
              buttonStyleType: "text"
              text: "q"
              normalColor: "#111111"
        """.trimIndent()
        val config = """
            name: "SyntheticSkin"
            pinyin:
              phone: {portrait: "PinyinPortrait"}
        """.trimIndent()
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("SyntheticSkin/config.yaml", config)
            put("SyntheticSkin/light/PinyinPortrait.yaml", page("#FFFFFF", "#898A8D"))
            put("SyntheticSkin/dark/PinyinPortrait.yaml", page("#D1D1D165", "#1E1E1E"))
        }
        val bytes = out.toByteArray()
        val dark = SkinSnapshotFactory.loadCskinDocument(bytes, dark = true)
        assertTrue(dark != null && dark.dark)
        val bg = dark!!.document.styles.getValue("keyBg")
        assertEquals("#65D1D1D1", formatSkinHexColor(bg.normalColor!!))
        assertEquals("#1E1E1E", formatSkinHexColor(bg.normalLowerEdgeColor!!))
        val light = SkinSnapshotFactory.loadCskinDocument(bytes, dark = false)
        assertTrue(light != null && !light.dark)
    }

    @Test
    fun numericReturnKeyHasWhiteArrowOrFallbackText() {
        val document = doc(toolbarYaml)
        val layers = CskinCellLayers.layersFor(
            document.buttons.getValue("gotoPrimaryKeyboardButton"), document,
            CskinInputState(), schemeName = "", dark = false,
        )
        val glyph = MaterialSymbols.glyphFor("arrow_back")
        val icon = layers.firstOrNull { it.text == glyph }
        assertTrue("arrow_back glyph missing: $layers", icon != null)
        assertEquals("#FFFFFF", icon!!.normalColor?.uppercase())
        // 图标缺失时兜底「返回」。
        val noIcon = doc(
            toolbarYaml.replace(
                "systemImageName: {android: \"arrow_back\", ios: \"arrow.backward\"}",
                "systemImageName: {android: \"no_such_icon_xyz\"}",
            ),
        )
        val fallback = CskinCellLayers.layersFor(
            noIcon.buttons.getValue("gotoPrimaryKeyboardButton"), noIcon,
            CskinInputState(), schemeName = "", dark = false,
        )
        assertTrue(fallback.mapNotNull { it.text }.contains("返回"))
    }

    @Test
    fun panelEightCellsEqualWidthIconAboveTextCenteredHighContrast() {
        val cells = listOf(
            "设置", "按键", "震动", "更新", "皮肤", "微调", "传输", "内嵌",
        )
        val yaml = buildString {
            appendLine("floatTargetScale: {x: 0.8, y: 0.6}")
            appendLine("keyboardBackgroundStyle:")
            appendLine("  buttonStyleType: \"geometry\"")
            appendLine("  normalColor: \"#ffffff03\"")
            appendLine("keyboardLayout:")
            for (row in 0..1) {
                appendLine("  - HStack:")
                appendLine("      subviews:")
                for (col in 0..3) appendLine("        - Cell: \"cell${row * 4 + col}\"")
            }
            appendLine("cellBg:")
            appendLine("  buttonStyleType: \"geometry\"")
            appendLine("  cornerRadius: 8.5")
            appendLine("  insets: {top: 6, bottom: 6, left: 3, right: 3}")
            appendLine("  normalColor: \"#FFFFFF\"")
            appendLine("  normalLowerEdgeColor: \"#898A8D\"")
            cells.forEachIndexed { i, label ->
                appendLine("cell$i:")
                appendLine("  action: \"settings\"")
                appendLine("  backgroundStyle: \"cellBg\"")
                appendLine("  foregroundStyle: [\"cell${i}Icon\", \"cell${i}Text\"]")
                appendLine("cell${i}Icon:")
                appendLine("  buttonStyleType: \"systemImage\"")
                appendLine("  center: {y: 0.4}")
                appendLine("  fontSize: 20")
                appendLine("  normalColor: \"#000000\"")
                appendLine("  systemImageName: {android: \"hexagon\"}")
                appendLine("cell${i}Text:")
                appendLine("  buttonStyleType: \"text\"")
                appendLine("  center: {y: 0.7}")
                appendLine("  fontSize: 13")
                appendLine("  normalColor: \"#000000\"")
                appendLine("  text: \"$label\"")
            }
        }
        val document = doc(yaml)
        val placements = CskinLayoutGeometry.layout(
            document.keyboardLayout, document, width = 400f, height = 200f,
        )
        assertEquals(8, placements.size)
        val widths = placements.map { it.hitRect.width }.distinct()
        assertEquals("cells not equal width: $widths", 1, widths.size)
        assertEquals(100f, widths.single(), 0.01f)
        // 图标 y=0.4 在文字 y=0.7 上方，不重叠。
        val layers = CskinCellLayers.layersFor(
            document.buttons.getValue("cell0"), document,
            CskinInputState(), schemeName = "", dark = false,
        )
        val icon = layers.first { kotlin.math.abs(it.biasY - 0.4) < 0.01 }
        val text = layers.first { it.text == "设置" }
        assertEquals(0.7, text.biasY, 0.01)
        assertTrue(icon.biasY < text.biasY)
        // 0.8×0.6 居中规格。
        val spec = CskinFloatingSpec.fromDocument(document, CskinFloatType.PANEL)
        assertEquals(0.8f, spec.scaleX, 0.0001f)
        assertEquals(0.6f, spec.scaleY, 0.0001f)
        assertEquals(320, spec.widthFor(400))
        assertEquals(120, spec.heightFor(200))
        // 底栏高对比：浅底深色 / 深底浅色，低对比自动翻转。
        assertEquals(
            0xFF000000.toInt(),
            CskinVisuals.ensureContrast(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()),
        )
        assertEquals(
            0xFFFFFFFF.toInt(),
            CskinVisuals.ensureContrast(0xFF000000.toInt(), 0xFF1C1C1E.toInt()),
        )
        assertNotEquals(
            CskinVisuals.ensureContrast(0xFF000000.toInt(), 0xFFFFFFFF.toInt()),
            0xFFFFFFFF.toInt(),
        )
    }

    @Test
    fun rimeSwitcherAndDismissKeyboardMapped() {
        fun dispatch(action: Any?) =
            CskinHostRouting.dispatch(CskinActionResolver.resolveRaw(action))
        val switcher = dispatch(mapOf("shortcut" to "#RimeSwitcher"))
        assertEquals(
            CskinDispatch.Key(KeyboardAction.ShowInputMethodPickerAction), switcher,
        )
        assertEquals(
            switcher, dispatch(mapOf("shortcut" to "#方案切换")),
        )
        assertEquals(switcher, dispatch("#RimeSwitcher"))
        val hide = CskinDispatch.Key(KeyboardAction.HideKeyboardAction)
        assertEquals(hide, dispatch("dismissKeyboard"))
        assertEquals(hide, dispatch(mapOf("shortcut" to "#收起键盘")))
        assertEquals(hide, dispatch("#收起键盘"))
    }

    @Test
    fun lowAlphaBackgroundPaddedWithStandardGray() {
        assertEquals(
            0xFFD1D4D9.toInt(),
            CskinVisuals.padColor(0x03FFFFFF, dark = false),
        )
        assertEquals(
            0xFF1C1C1E.toInt(),
            CskinVisuals.padColor(0x03000000, dark = true),
        )
        // 不透明底不垫灰，原样保留。
        assertEquals(
            0xFFFFFFFF.toInt(),
            CskinVisuals.padColor(0xFFFFFFFF.toInt(), dark = false),
        )
        val document = doc(toolbarYaml)
        val layers = CskinCellLayers.layersFor(
            document.buttons.getValue("spaceButton"), document,
            CskinInputState(), schemeName = "万象14键", dark = false,
        )
        val bg = layers.first { it.phase == "background" }
        assertTrue("soft corner >=10: ${bg.cornerRadius}", bg.cornerRadius >= 10.0)
        assertEquals(5.0, bg.insetTop, 0.0001)
        assertEquals(5.0, bg.insetBottom, 0.0001)
        assertEquals(3.0, bg.insetLeft, 0.0001)
        assertEquals(3.0, bg.insetRight, 0.0001)
        assertTrue(bg.lowerEdgeColor != null)
        // 中/En 清晰渲染。
        val zh = CskinCellLayers.layersFor(
            document.buttons.getValue("langButton"), document,
            CskinInputState(), schemeName = "", dark = false,
        )
        assertTrue(zh.mapNotNull { it.text }.contains("中"))
        assertTrue(zh.mapNotNull { it.text }.contains("En"))
        val zhMain = zh.first { it.text == "中" }
        val zhAlt = zh.first { it.text == "En" }
        assertTrue(zhMain.biasX != zhAlt.biasX && zhMain.biasY != zhAlt.biasY)
        val en = CskinCellLayers.layersFor(
            document.buttons.getValue("langEnButton"), document,
            CskinInputState(), schemeName = "", dark = false,
        )
        assertTrue(en.mapNotNull { it.text }.contains("En"))
        assertTrue(en.mapNotNull { it.text }.contains("中"))
    }

    @Test
    fun previewSunMoonOnlyChangesLocalState() {
        val state = PreviewIsDarkState(initialDark = false)
        state.select(dark = true)
        assertTrue(state.isDark)
        state.select(dark = false)
        assertFalse(state.isDark)
        // 本地状态不触碰全局颜色模式存储口径（纯状态，无 prefs 写入面）。
        assertEquals(
            SkinColorMode.Mode.SYSTEM,
            SkinColorMode.fromStored("system"),
        )
    }

    @Test
    fun functionKeyGrayDistinctAndSwipeHintAboveMain() {
        val document = doc(toolbarYaml)
        val letterBg = CskinCellLayers.layersFor(
            document.buttons.getValue("qButton"), document,
            CskinInputState(), schemeName = "", dark = false,
        ).first { it.phase == "background" }
        val functionBg = CskinCellLayers.layersFor(
            document.buttons.getValue("shiftButton"), document,
            CskinInputState(), schemeName = "", dark = false,
        ).first { it.phase == "background" }
        assertNotEquals(letterBg.normalColor, functionBg.normalColor)
        val qLayers = CskinCellLayers.layersFor(
            document.buttons.getValue("qButton"), document,
            CskinInputState(), schemeName = "", dark = false,
        )
        val main = qLayers.first { it.text == "Q" }
        val hint = qLayers.first { it.text == "1" }
        assertEquals(0.5, hint.biasX, 0.0001)
        assertTrue(hint.biasY < main.biasY - 0.2)
    }

    @Test
    fun panelToolbarSchemaPlaceholderResolvesToSchemeName() {
        // 面板工具栏文字格含 $rimeSchemaName：替换方案名，不得跳过/原文。
        val document = doc(
            """
            toolbarLayout:
              - HStack:
                  subviews:
                    - Cell: "schemaButton"
                    - Cell: "schemaButton"
            schemaButton:
              action: {shortcut: "#RimeSwitcher"}
              foregroundStyle: "schemaFg"
            schemaFg:
              buttonStyleType: "text"
              text: "${'$'}rimeSchemaName"
              fontSize: 14
              normalColor: "#111111"
            keyboardLayout:
              - HStack:
                  subviews:
                    - Cell: "schemaButton"
            """.trimIndent(),
        )
        val chips = CskinPanelRenderer.toolbarChips(
            document, CskinInputState(), dark = false, schemeName = "万象拼音",
        )
        assertEquals(listOf("万象拼音"), chips.map { it.label })
    }
}
