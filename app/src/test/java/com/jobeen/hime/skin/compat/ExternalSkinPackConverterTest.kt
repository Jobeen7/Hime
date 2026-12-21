// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.pack.toColorScheme
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.editor.KeyLayoutGeometry
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 外部皮肤包（config.yaml + light/dark 布局 YAML）转换层行为测试：
 * 内容嗅探、双模主题、主布局、图标映射、动作对应、悬空引用容错，
 * 产物走整套包 validate→import 漏斗。
 */
class ExternalSkinPackConverterTest {

    private fun layoutYaml(bg: String, keyBg: String, keyText: String, accent: String): String = """
        keyboardHeight: 216
        toolbarHeight: 44
        preeditHeight: 20
        keyboardStyle:
          backgroundStyle: "keyboardBackgroundStyle"
        keyboardBackgroundStyle:
          buttonStyleType: "geometry"
          normalColor: "$bg"
        keyBackgroundStyle:
          buttonStyleType: "geometry"
          normalColor: "$keyBg"
          highlightColor: "$bg"
          cornerRadius: 12
          borderSize: 1
          insets: {top: 5, bottom: 5, left: 2, right: 2}
          normalBorderColor: "#D6B86A"
          normalLowerEdgeColor: "$keyText"
        sysBackgroundStyle:
          buttonStyleType: "geometry"
          normalColor: "$bg"
          highlightColor: "$keyBg"
        enterBackgroundStyle:
          buttonStyleType: "geometry"
          normalColor: "$accent"
          highlightColor: "$accent"
        horizontalCandidatesStyle:
          backgroundStyle: "keyboardBackgroundStyle"
        candidateStyle:
          textColor: "$keyText"
          commentColor: "$keyText"
          indexColor: "$keyText"
          preferredTextColor: "#FFFFFF"
          preferredBackgroundColor: "$accent"
          preferredCommentColor: "#FFFFFF"
          preferredIndexColor: "#FFFFFF"
          highlightBackgroundColor: "$accent"
          separatorColor: "$keyText"
          textFontSize: 18
        toolbarLayout:
          - HStack:
              subviews:
                - Cell: "toolbarMenuButton"
                - Cell: "toolbarSlideButtons"
                - Cell: "toolbarDismissButton"
        toolbarMenuButton:
          action: {floatKeyboardType: "panel"}
          foregroundStyle: "toolbarMenuFg"
        toolbarMenuFg:
          buttonStyleType: "systemImage"
          systemImageName: "square.grid.2x2"
          fontSize: 22
          normalColor: "#8A6A24"
        toolbarSlideButtons:
          type: "horizontalSymbols"
          dataSource: "toolbarSlideButtonsDataSource"
        toolbarSlideButtonsDataSource:
          - action: {keyboardType: "emojis"}
            label: "toolbarEmojiButton"
            styleName: "toolbarEmojiSlideStyle"
          - action: {shortcut: "#copy"}
            label: "toolbarCopyButton"
            styleName: "toolbarCopySlideStyle"
        toolbarEmojiButton:
          action: {keyboardType: "emojis"}
          foregroundStyle: "toolbarEmojiFg"
        toolbarEmojiFg:
          buttonStyleType: "systemImage"
          systemImageName: "face.smiling"
          fontSize: 22
          normalColor: "#8A6A24"
        toolbarEmojiSlideStyle:
          foregroundStyle: "toolbarEmojiFg"
        toolbarCopyButton:
          action: {shortcut: "#copy"}
          foregroundStyle: "toolbarCopyFg"
        toolbarCopyFg:
          buttonStyleType: "systemImage"
          systemImageName: "doc.on.doc"
          fontSize: 22
          normalColor: "#8A6A24"
        toolbarCopySlideStyle:
          foregroundStyle: "toolbarCopyFg"
        toolbarDismissButton:
          action: "dismissKeyboard"
          foregroundStyle: "toolbarDismissFg"
        toolbarDismissFg:
          buttonStyleType: "systemImage"
          systemImageName: "chevron.down"
          fontSize: 22
          normalColor: "#8A6A24"
        keyboardLayout:
          - HStack:
              subviews:
                - Cell: "qButton"
                - Cell: "wButton"
                - Cell: "backspaceButton"
          - HStack:
              subviews:
                - Cell: "shiftButton"
                - Cell: "spaceButton"
                - Cell: "enterButton"
                - Cell: "ghostButton"
        qButton:
          action: {character: "q"}
          backgroundStyle: "keyBackgroundStyle"
          foregroundStyle: ["qFg", "qUpFg"]
          size: {width: {percentage: 0.3333}}
          swipeUpAction: {symbol: "1"}
          uppercasedStateAction: {character: "Q"}
          uppercasedStateForegroundStyle: "qUpperFg"
        qFg:
          buttonStyleType: "text"
          text: "q"
          fontSize: 22
          normalColor: "$keyText"
        qUpperFg:
          buttonStyleType: "text"
          text: "Q"
          fontSize: 22
          normalColor: "$keyText"
        qUpFg:
          buttonStyleType: "text"
          text: "1"
          fontSize: 10
          normalColor: "$keyText"
        wButton:
          action: {character: "w"}
          backgroundStyle: "keyBackgroundStyle"
          foregroundStyle: "wFg"
          size: {width: "1/3"}
        wFg:
          buttonStyleType: "text"
          text: "w"
          fontSize: 22
          normalColor: "$keyText"
        backspaceButton:
          action: "backspace"
          repeatAction: "backspace"
          backgroundStyle: "sysBackgroundStyle"
          foregroundStyle: "backspaceFg"
          size: {width: {percentage: 0.3333}}
        backspaceFg:
          buttonStyleType: "systemImage"
          systemImageName: "delete.left"
          fontSize: 20
          normalColor: "$keyText"
        shiftButton:
          action: "shift"
          backgroundStyle: "sysBackgroundStyle"
          foregroundStyle: "shiftFg"
          size: {width: {percentage: 0.25}}
          states:
            - when: {rimeOption: "ascii_mode", value: true}
              foregroundStyle: "shiftLockFg"
        shiftFg:
          buttonStyleType: "systemImage"
          systemImageName: "shift"
          fontSize: 20
          normalColor: "$keyText"
        shiftLockFg:
          buttonStyleType: "systemImage"
          systemImageName: "capslock.fill"
          fontSize: 20
          normalColor: "$accent"
        spaceButton:
          action: "space"
          backgroundStyle: "keyBackgroundStyle"
          foregroundStyle: "spaceFg"
          size: {width: {percentage: 0.5}}
        spaceFg:
          buttonStyleType: "systemImage"
          systemImageName: "space"
          fontSize: 20
          normalColor: "$keyText"
        enterButton:
          action: "enter"
          backgroundStyle: "sysBackgroundStyle"
          foregroundStyle: "enterFg"
          size: {width: {percentage: 0.25}}
          notification:
            - notificationType: "returnKeyType"
              returnKeyType: [1, 4]
              backgroundStyle: "enterBackgroundStyle"
              foregroundStyle: "enterAccentFg"
        enterFg:
          buttonStyleType: "systemImage"
          systemImageName: "return"
          fontSize: 20
          normalColor: "$keyText"
        enterAccentFg:
          buttonStyleType: "systemImage"
          systemImageName: "return"
          fontSize: 20
          normalColor: "#FFFFFF"
    """.trimIndent()

    private fun packBytes(schemaV2: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put(
                "DemoSkin/config.yaml",
                """
                name: "DemoSkin"
                author: "Tester"
                ${if (schemaV2) "schemaVersion: 2" else ""}
                pinyin:
                  phone:
                    portrait: "pinyin_26_portrait"
                    landscape: "pinyin_26_landscape"
                alphabetic:
                  phone:
                    portrait: "alphabetic_26_portrait"
                numeric:
                  phone:
                    portrait: "numeric_9_portrait"
                """.trimIndent(),
            )
            put(
                "DemoSkin/light/pinyin_26_portrait.yaml",
                layoutYaml("#EEEEEE", "#FFFFFF", "#111111", "#3366FF"),
            )
            put(
                "DemoSkin/dark/pinyin_26_portrait.yaml",
                layoutYaml("#111111", "#222222", "#EEEEEE", "#88AAFF"),
            )
            put("DemoSkin/light/alphabetic_26_portrait.yaml", layoutYaml("#EEEEEE", "#FFFFFF", "#111111", "#3366FF"))
            put("DemoSkin/dark/alphabetic_26_portrait.yaml", layoutYaml("#111111", "#222222", "#EEEEEE", "#88AAFF"))
            put("DemoSkin/demo.png", "not-a-png")
        }
        return out.toByteArray()
    }

    @Test fun nestedStackWidthsMeasureRecursively() {
        val layout = """{"keyboardLayout":[{"HStack":{"subviews":[{"HStack":{"style":"halfStyle","subviews":[{"Cell":"aButton"},{"Cell":"bButton"}]}},{"Cell":"cButton"}]}}],
          "halfStyle":{"size":{"width":{"percentage":0.5}}},
          "aButton":{"action":{"character":"a"}},"bButton":{"action":{"character":"b"}},
          "cButton":{"action":{"character":"c"}}}"""
        val result = ExternalSkinPackConverter.convert(packWithLayout(
            config = """{"name":"Nested","pinyin":{"phone":{"portrait":"pinyin_26_portrait"}}}""",
            light = layout, dark = layout,
        ))!!
        val skin = com.jobeen.hime.skin.pack.KeyboardSkinDocument.decode(result.components.keyboardSkinJson!!)!!
        val row = skin.layoutModel(skin.defaultPage)!!.rows.single()
        assertEquals(3, row.size)
        assertEquals(0.25, row[0].widthWeight, 0.001)
        assertEquals(0.25, row[1].widthWeight, 0.001)
        assertEquals(0.5, row[2].widthWeight, 0.001)
    }

    @Test fun sniffByContentNotExtension() {
        assertTrue(ExternalSkinPackConverter.isExternalPack(packBytes()))
        assertFalse(ExternalSkinPackConverter.isExternalPack(byteArrayOf(1, 2, 3)))
        assertFalse(ExternalSkinPackConverter.isExternalPack(ByteArray(0)))
    }

    @Test fun duplicateArchiveEntriesAreRejectedBeforeConversion() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(path: String, text: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("DemoSkin/config.yaml", "name: Demo\npinyin:\n  phone:\n    portrait: pinyin\n")
            put("DemoSkin/CONFIG.YAML", "name: Shadow\npinyin:\n  phone:\n    portrait: pinyin\n")
            put("DemoSkin/light/pinyin.yaml", "keyboardLayout: []\n")
            put("DemoSkin/dark/pinyin.yaml", "keyboardLayout: []\n")
        }
        assertNull(ExternalSkinPackConverter.convert(out.toByteArray()))
    }

    @Test fun convertsDualModeThroughBundleFunnel() {
        val result = ExternalSkinPackConverter.convert(packBytes())
        assertNotNull(result)
        result!!
        assertEquals("DemoSkin", result.components.name)
        // 产物必须过整套包校验漏斗（export 内部 validateComponents）。
        val exported = SkinBundleArchive.export(result.components)
        assertNotNull(exported)
        val bundle = SkinBundleArchive.import(exported!!)
        assertNotNull(bundle)
        bundle!!
        assertEquals(false, bundle.lightTheme?.isDark)
        assertEquals(true, bundle.darkTheme?.isDark)
        assertTrue(
            bundle.lightTheme!!.colors["backgroundColor"] !=
                bundle.darkTheme!!.colors["backgroundColor"],
        )
        assertEquals(0xFF3366FF.toInt(), bundle.lightTheme.colors["accentKeyBackgroundColor"])
        assertEquals(0xFF88AAFF.toInt(), bundle.darkTheme.colors["accentKeyBackgroundColor"])
        // 主布局：2 行，悬空 ghostButton 容错为占位键不崩。
        val rows = bundle.layout!!.model.rows
        assertEquals(2, rows.size)
        assertEquals(3, rows[0].size)
        assertEquals(4, rows[1].size)
        assertEquals("q", rows[0][0].label)
        assertEquals("1", rows[0][0].secondaryLabel)
        // 图标：delete.left/shift/space/return 映射到自有图标槽位。
        val icons = bundle.iconTheme!!.icons
        assertEquals("backspace", icons["keys.backspace"])
        assertEquals("space_bar", icons["keys.space"])
        assertTrue(icons.values.all { it.isNotBlank() })
        // Declared keyboard pages now travel with the complete skin document.
        assertNotNull(bundle.keyboardSkin)
        assertTrue(bundle.keyboardSkin!!.routes.keys.any { it.endsWith(":alphabetic") })
        assertTrue(result.issues.any { it.contains("demo") })
    }

    @Test fun v2SchemaStatesAccepted() {
        val result = ExternalSkinPackConverter.convert(packBytes(schemaV2 = true))
        assertNotNull(result)
        assertNotNull(SkinBundleArchive.export(result!!.components))
    }

    /**
     * 前景数组里排在字形样式前的装饰几何层（云母V2 系样本的
     * micaTapRim／micaTapCore，buttonStyleType=geometry，normalColor 是
     * 近透明光晕色 #8ED8FF18）不承载字色/图标色。字色众数、回车普通档
     * 字色、回车重音档字色与图标色都必须跳过几何层取真实字形色；否则
     * 云母V2·气浪键字、云母V2·折光回车图标在真机上被染成近透明色。
     */
    @Test fun decorativeGeometryForegroundsDoNotPolluteGlyphColors() {
        val glow = """
            micaTapRim:
              buttonStyleType: "geometry"
              normalColor: "#8ED8FF18"
              highlightColor: "#8ED8FF18"
              cornerRadius: 7
            micaTapCore:
              buttonStyleType: "geometry"
              normalColor: ["#E4F6FF52", "#7AD6FF2C", "#5AC8FA12", "#5AC8FA00"]
              highlightColor: ["#E4F6FF52", "#7AD6FF2C", "#5AC8FA12", "#5AC8FA00"]
        """.trimIndent()
        fun withGlow(bg: String, keyBg: String, keyText: String, accent: String): String {
            // 每个键只留一个真实字形样式（与样本一致），并把两个几何
            // 装饰层排在字形样式最前：众数出现平票，只有跳过几何层
            // 才能稳定取到字形色。
            val yaml = layoutYaml(bg, keyBg, keyText, accent)
                .replace(
                    "foregroundStyle: [\"qFg\", \"qUpFg\"]",
                    "foregroundStyle: [\"micaTapRim\", \"micaTapCore\", \"qFg\"]",
                )
                .replace(
                    "foregroundStyle: \"wFg\"",
                    "foregroundStyle: [\"micaTapRim\", \"micaTapCore\", \"wFg\"]",
                )
                .replace(
                    "foregroundStyle: \"enterFg\"",
                    "foregroundStyle: [\"micaTapRim\", \"micaTapCore\", \"enterFg\"]",
                )
                .replace(
                    "foregroundStyle: \"enterAccentFg\"",
                    "foregroundStyle: [\"micaTapRim\", \"micaTapCore\", \"enterAccentFg\"]",
                )
            assertTrue(yaml.contains("micaTapRim"))
            return yaml + "\n" + glow
        }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put(
                "DemoSkin/config.yaml",
                """
                name: "DemoSkin"
                pinyin:
                  phone:
                    portrait: "pinyin_26_portrait"
                alphabetic:
                  phone:
                    portrait: "alphabetic_26_portrait"
                """.trimIndent(),
            )
            val lightYaml = withGlow("#EEEEEE", "#FFFFFF", "#111111", "#3366FF")
            val darkYaml = withGlow("#111111", "#222222", "#EEEEEE", "#88AAFF")
            put("DemoSkin/light/pinyin_26_portrait.yaml", lightYaml)
            put("DemoSkin/dark/pinyin_26_portrait.yaml", darkYaml)
            put("DemoSkin/light/alphabetic_26_portrait.yaml", lightYaml)
            put("DemoSkin/dark/alphabetic_26_portrait.yaml", darkYaml)
        }
        val result = ExternalSkinPackConverter.convert(out.toByteArray())
        assertNotNull(result)
        val exported = SkinBundleArchive.export(result!!.components)
        assertNotNull(exported)
        val bundle = SkinBundleArchive.import(exported!!)
        assertNotNull(bundle)
        val light = bundle!!.lightTheme!!.colors
        val dark = bundle.darkTheme!!.colors
        // 键字/副字取字形色，不取几何光晕色。
        assertEquals(0xFF111111.toInt(), light["keyTextColor"])
        assertEquals(0xFFEEEEEE.toInt(), dark["keyTextColor"])
        assertEquals(0xFF111111.toInt(), light["altKeyTextColor"])
        assertEquals(0xFFEEEEEE.toInt(), dark["altKeyTextColor"])
        // 回车普通档（非蓝档）字色取 enterFg。
        assertEquals(0xFF111111.toInt(), light["enterKeyNeutralTextColor"])
        assertEquals(0xFFEEEEEE.toInt(), dark["enterKeyNeutralTextColor"])
        // 回车重音档字色/图标色取 enterAccentFg（#FFFFFF），不是光晕色。
        assertEquals(0xFFFFFFFF.toInt(), light["accentKeyTextColor"])
        assertEquals(0xFFFFFFFF.toInt(), dark["accentKeyTextColor"])
        assertEquals(0xFFFFFFFF.toInt(), light["accentKeyIconColor"])
        assertEquals(0xFFFFFFFF.toInt(), dark["accentKeyIconColor"])
        // 光晕色的半透明蓝不能再出现在任何字形角色上。
        for (colors in listOf(light, dark)) {
            for (role in listOf(
                "keyTextColor", "altKeyTextColor", "accentKeyTextColor",
                "enterKeyNeutralTextColor", "enterKeyAccentTextColor",
                "accentKeyIconColor", "keyIconColor", "toolbarIconColor",
            )) {
                assertEquals("role=$role", 0xFF, ((colors[role]!! ushr 24) and 0xFF).toLong())
            }
        }
    }


    @Test fun iconMappingCoversKnownNames() {
        // 映射表须覆盖样本实测的系统图标名全集（前缀变体归一后）。
        val names = ExternalSkinPackConverter.knownSystemImageNames()
        assertTrue(names.size >= 100)
        for (name in names) {
            val mapped = ExternalSkinPackConverter.mapSystemImage(name)
            assertNotNull("unmapped: $name", mapped)
        }
        assertEquals("backspace", ExternalSkinPackConverter.mapSystemImage("delete.left"))
        assertEquals(
            ExternalSkinPackConverter.mapSystemImage("delete.left"),
            ExternalSkinPackConverter.mapSystemImage("ios:delete.left"),
        )
        assertNull(ExternalSkinPackConverter.mapSystemImage("no.such.icon.zzz"))
    }

    /**
     * 回归（2026-12-15 真机导入失败）：布局文件是整份 JSON 形
     * YAML（单行 flow 文档）时，行式块解析曾把整树吞掉，
     * keyboardLayout 为空 → 校验漏斗拒绝 →「归档文件无效」。
     */
    @Test fun jsonFormLayoutAndConfigConvertThroughFunnel() {
        val layout = """{"keyboardHeight": 216, "keyboardLayout": [{"HStack": {"subviews": [{"Cell": "qButton"}, {"Cell": "wButton"}, {"Cell": "backspaceButton"}]}}, {"HStack": {"subviews": [{"Cell": "shiftButton"}, {"Cell": "spaceButton"}, {"Cell": "enterButton"}]}}], "qButton": {"action": {"character": "q"}, "foregroundStyle": "qFg"}, "qFg": {"buttonStyleType": "text", "text": "q", "normalColor": "#111111"}, "wButton": {"action": {"character": "w"}, "foregroundStyle": "wFg"}, "wFg": {"buttonStyleType": "text", "text": "w", "normalColor": "#111111"}, "backspaceButton": {"action": "backspace", "foregroundStyle": "bsFg"}, "bsFg": {"buttonStyleType": "systemImage", "systemImageName": "delete.left", "normalColor": "#111111"}, "shiftButton": {"action": "shift"}, "spaceButton": {"action": "space"}, "enterButton": {"action": "enter"}}"""
        val bytes = packWithLayout(
            config = """{"name": "JsonSkin", "pinyin": {"phone": {"portrait": "pinyin_26_portrait"}}}""",
            light = layout,
            dark = layout,
        )
        assertTrue(ExternalSkinPackConverter.isExternalPack(bytes))
        val result = ExternalSkinPackConverter.convert(bytes)
        assertNotNull(result)
        assertTrue("rows=${result!!.rowCount}", result.rowCount >= 2)
        assertTrue("keys=${result.keyCount}", result.keyCount >= 6)
        assertNotNull(SkinBundleArchive.export(result.components))
    }

    /**
     * 回归（同上）：引号键 + 块序列与父键同缩进（合法 YAML）
     * 曾被误判为空标量，keyboardLayout 整段丢失。
     */
    @Test fun quotedKeysSameIndentSequenceConvertThroughFunnel() {
        val layout = """
            "keyboardHeight": 216
            "keyboardLayout":
            - "HStack":
                "subviews":
                - "Cell": "qButton"
                - "Cell": "wButton"
                - "Cell": "backspaceButton"
            - "HStack":
                "subviews":
                - "Cell": "shiftButton"
                - "Cell": "spaceButton"
                - "Cell": "enterButton"
            "qButton":
              "action": {"character": "q"}
              "foregroundStyle": "qFg"
            "qFg":
              "buttonStyleType": "text"
              "text": "q"
              "normalColor": "#111111"
            "wButton":
              "action": {"character": "w"}
              "foregroundStyle": "wFg"
            "wFg":
              "buttonStyleType": "text"
              "text": "w"
              "normalColor": "#111111"
            "backspaceButton":
              "action": "backspace"
            "shiftButton":
              "action": "shift"
            "spaceButton":
              "action": "space"
            "enterButton":
              "action": "enter"
        """.trimIndent()
        val bytes = packWithLayout(
            config = """
                name: "QuotedSkin"
                pinyin:
                  phone:
                    portrait: "pinyin_26_portrait"
            """.trimIndent(),
            light = layout,
            dark = layout,
        )
        val result = ExternalSkinPackConverter.convert(bytes)
        assertNotNull(result)
        assertTrue("rows=${result!!.rowCount}", result.rowCount >= 2)
        assertTrue("keys=${result.keyCount}", result.keyCount >= 6)
        assertNotNull(SkinBundleArchive.export(result.components))
    }

    @Test fun wrappedColumnLayoutKeepsSharedRowsAndSchemeSwitchAction() {
        // Mimics Cskin T9 pages: an outer VStack wraps one HStack of
        // Unequal fractions (thirds and quarters) require nonuniform parent
        // row heights; integer rowSpan alone cannot align these source bounds.
        val layout = """{"keyboardLayout":[{"VStack":{"subviews":[{"HStack":{"subviews":[{"VStack":{"style":"leftColumn","subviews":[{"Cell":"collection"},{"Cell":"switchButton"},{"Cell":"symbolButton"}]}},{"VStack":{"style":"middleColumn","subviews":[{"HStack":{"subviews":[{"Cell":"number2"},{"Cell":"number3"}]}},{"HStack":{"subviews":[{"Cell":"number5"},{"Cell":"number6"}]}},{"HStack":{"subviews":[{"Cell":"number8"},{"Cell":"number9"}]}},{"HStack":{"subviews":[{"Cell":"number0"},{"Cell":"spaceButton"}]}}]}},{"VStack":{"style":"rightColumn","subviews":[{"Cell":"backspaceButton"},{"Cell":"enterButton"}]}}]}}]}}],"leftColumn":{"size":{"width":"1/5"}},"middleColumn":{"size":{"width":"3/5"}},"rightColumn":{"size":{"width":"1/5"}},"collection":{"size":{"height":"1/3"},"action":{"character":"a"}},"switchButton":{"action":{"shortcut":"#方案切换"}},"symbolButton":{"action":{"character":"."}},"number2":{"action":{"character":"2"}},"number3":{"action":{"character":"3"}},"number5":{"action":{"character":"5"}},"number6":{"action":{"character":"6"}},"number8":{"action":{"character":"8"}},"number9":{"action":{"character":"9"}},"number0":{"action":{"character":"0"}},"spaceButton":{"action":"space"},"backspaceButton":{"size":{"height":"1/2"},"action":"backspace"},"enterButton":{"size":{"height":"1/2"},"action":"enter"}}"""
        val result = ExternalSkinPackConverter.convert(
            packWithLayout(
                config = """{"name":"WrappedColumns","pinyin":{"phone":{"portrait":"pinyin_26_portrait"}}}""",
                light = layout,
                dark = layout,
            ),
        )
        assertNotNull(result)
        val model = LayoutModelJson.decode(
            result!!.components.layoutJson!!.toString(Charsets.UTF_8), "regression",
        )!!.model
        assertEquals(6, model.rows.size)
        val expectedHeights = listOf(0.25, 1.0 / 12.0, 1.0 / 6.0, 1.0 / 6.0, 1.0 / 12.0, 0.25)
        expectedHeights.forEachIndexed { index, height ->
            assertEquals(height, model.rowHeightWeights!![index], 1e-6)
        }
        val collection = model.rows[0].single { it.stableId == "collection" }
        assertEquals(2, collection.rowSpan)
        assertEquals(0, collection.spanCol)
        assertEquals(1, collection.spanColEnd)
        assertEquals(0.0, collection.spanStart!!, 1e-6)
        assertEquals("switchButton", model.rows[2].first { it.stableId == "switchButton" }.stableId)
        val backspace = model.rows[0].single { it.stableId == "backspaceButton" }
        assertEquals(3, backspace.rowSpan)
        assertTrue("right-column span should remain right aligned", backspace.alignSpanEnd)
        assertEquals(0.8, backspace.spanStart!!, 1e-6)

        val runtimeRows = LayoutKeyDefBuilder.toKeyDefs(model)
        val rowWidth = runtimeRows[0].filter { it.appearance.rowSpan <= 1 }
            .sumOf { it.appearance.percentWidth.toDouble() } +
            runtimeRows[0].filter { it.appearance.rowSpan > 1 }
                .sumOf { it.appearance.percentWidth.toDouble() }
        assertEquals(1.0, rowWidth, 0.001)
        val switch = runtimeRows[2].first { it.id?.endsWith(":K-switchButton") == true }
        val press = switch.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single()
        assertEquals(KeyboardAction.RotateSchema, press.action)
        assertEquals(0.8f, runtimeRows[0].single { it.id?.endsWith(":K-backspaceButton") == true }
            .appearance.spanStart!!, 1e-6f)
    }

    @Test fun rowStackHeightDeclarationsSurviveConversion() {
        val layout = """{"keyboardLayout":[{"HStack":{"style":"shortRow","subviews":[{"Cell":"aButton"}]}},{"HStack":{"style":"tallRow","subviews":[{"Cell":"bButton"}]}}],"shortRow":{"size":{"height":"1/3"}},"tallRow":{"size":{"height":"2/3"}},"aButton":{"action":{"character":"a"}},"bButton":{"action":{"character":"b"}}}"""
        val result = ExternalSkinPackConverter.convert(
            packWithLayout(
                config = """{"name":"UnequalRows","pinyin":{"phone":{"portrait":"pinyin_26_portrait"}}}""",
                light = layout,
                dark = layout,
            ),
        )!!
        val model = LayoutModelJson.decode(
            result.components.layoutJson!!.toString(Charsets.UTF_8), "row-heights",
        )!!.model
        assertEquals(listOf(1.0 / 3.0, 2.0 / 3.0), model.rowHeightWeights)
    }

    @Test fun asciiModeActionKeepsDedicatedIconSlot() {
        val layout = """{"keyboardLayout":[{"HStack":{"subviews":[{"Cell":"languageButton"}]}}],"languageButton":{"action":{"shortcut":"toggle_ascii_mode"},"foregroundStyle":"languageFg"},"languageFg":{"buttonStyleType":"systemImage","systemImageName":"globe"}}"""
        val result = ExternalSkinPackConverter.convert(
            packWithLayout(
                config = """{"name":"AsciiIcon","pinyin":{"phone":{"portrait":"pinyin_26_portrait"}}}""",
                light = layout,
                dark = layout,
            ),
        )!!
        val model = LayoutModelJson.decode(result.components.layoutJson!!.toString(Charsets.UTF_8), "ascii")!!.model
        assertEquals("keys.language_ascii", model.rows.single().single().iconSlot)
        val icons = result.components.iconThemeJson!!.toString(Charsets.UTF_8)
        assertTrue(icons.contains("keys.language_ascii"))
        assertFalse(icons.contains("\"keys.language\""))
    }

    @Test fun compiledJsonnetPackageRetainsFloatingPageWithoutMissingVariantWarning() {
        val layout = """{"keyboardLayout":[{"HStack":{"subviews":[{"Cell":"aButton"}]}}],"aButton":{"action":{"character":"a"}}}"""
        val result = ExternalSkinPackConverter.convert(
            packWithLayout(
                config = """{"name":"CompiledTemplates","pinyin":{"phone":{"portrait":"pinyin_26_portrait"},"pad":{"portrait":"pinyin_26_portrait","floating":"floating"}}}""",
                light = layout,
                dark = layout,
                extraFiles = mapOf(
                    "jsonnet/main.jsonnet" to "local source = import 'keyboard/main.libsonnet'; source",
                    "light/floating.yaml" to layout,
                    "dark/floating.yaml" to layout,
                ),
            ),
        )!!
        val skin = com.jobeen.hime.skin.pack.KeyboardSkinDocument.decode(result.components.keyboardSkinJson!!)
        assertNotNull(skin)
        assertEquals(2, skin!!.pages.size)
        assertFalse(result.issues.any { it.contains("缺少编译布局输出") })
        assertFalse(result.issues.any { it.contains("未编译的布局变体拿不到") })

        val missing = ExternalSkinPackConverter.convert(
            packWithLayout(
                config = """{"name":"MissingCompiledVariant","pinyin":{"phone":{"portrait":"pinyin_26_portrait"}},"alphabetic":{"phone":{"portrait":"alphabetic_missing"}}}""",
                light = layout,
                dark = layout,
                extraFiles = mapOf("jsonnet/main.jsonnet" to "function() {}"),
            ),
        )!!
        assertTrue(missing.issues.any { it.contains("缺少编译布局输出") && it.contains("alphabetic_missing") })
    }

    private fun packWithLayout(
        config: String,
        light: String,
        dark: String,
        extraFiles: Map<String, String> = emptyMap(),
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("DemoSkin/config.yaml", config)
            put("DemoSkin/light/pinyin_26_portrait.yaml", light)
            put("DemoSkin/dark/pinyin_26_portrait.yaml", dark)
            for ((path, text) in extraFiles) put("DemoSkin/$path", text)
        }
        return out.toByteArray()
    }

    @Test fun rejectsNonPackZip() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("a.txt"))
            zip.write("hi".toByteArray())
            zip.closeEntry()
        }
        assertFalse(ExternalSkinPackConverter.isExternalPack(out.toByteArray()))
        assertNull(ExternalSkinPackConverter.convert(out.toByteArray()))
    }

    /**
     * 回归（2026-12-15 真机效果对照）：配色生效但工具栏图标/
     * 回车/候选/几何不跟皮肤、键盘铺满全屏。断言转换产物：
     * 工具栏图标进槽位、工具栏图标色/候选首选底/边框色进主题
     * 角色、几何进 geometry 段、高度为屏高百分比（约 33 而非
     * 97），且经整套包漏斗后投影到 ColorScheme 仍在。
     */
    @Test fun effectDeclarationsConvertAndProject() {
        val result = ExternalSkinPackConverter.convert(packBytes())
        assertNotNull(result)
        val bundle = SkinBundleArchive.import(
            SkinBundleArchive.export(result!!.components)!!,
        )!!
        val icons = bundle.iconTheme!!.icons
        assertEquals("grid_view", icons["toolbar.more"])
        assertEquals("sentiment_satisfied", icons["keys.emoji"])
        assertEquals("content_copy", icons["text_editor.copy"])
        assertEquals("expand_more", icons["system.hide_keyboard"])
        val light = bundle.lightTheme!!
        assertEquals(0xFF8A6A24.toInt(), light.colors["toolbarIconColor"])
        assertEquals(0xFF3366FF.toInt(), light.colors["preferredCandidateBackgroundColor"])
        assertEquals(0xFFD6B86A.toInt(), light.colors["keyBorderColor"])
        assertEquals(12f, light.cornerRadiusDp!!, 0.01f)
        assertEquals(1f, light.keyBorderWidthDp!!, 0.01f)
        assertEquals(2f, light.keyHMarginDp!!, 0.01f)
        assertEquals(5f, light.keyVMarginDp!!, 0.01f)
        // 总高 (216+44+20)/844 ≈ 33.2% 屏高，绝不铺满。
        val pct = light.keyboardHeight!!.portrait!!
        assertTrue("heightPercent=$pct", pct in 30.0..36.0)
        assertTrue(
            "layout heightPercent=${bundle.layout!!.model.heightPercent}",
            bundle.layout.model.heightPercent!! in 30.0..36.0,
        )
        val scheme = light.toColorScheme()
        assertEquals(0xFF8A6A24.toInt(), scheme.panel.toolbarIcon)
        assertEquals(0xFF3366FF.toInt(), scheme.panel.preferredBackground)
        assertEquals(0xFFFFFFFF.toInt(), scheme.panel.preferredText)
        assertEquals(0xFFD6B86A.toInt(), scheme.keyBorderStroke)
        assertEquals(12f, scheme.cornerRadiusOverride!!, 0.01f)
        assertEquals(2f, scheme.keyHMarginOverride!!, 0.01f)
        assertEquals(5f, scheme.keyVMarginOverride!!, 0.01f)
    }

    /**
     * 外部样本逐个导入验收：样本目录经系统属性
     * `externalSkinSamplesDir` 注入（样本不进仓库）；未注入时
     * 跳过。逐个解析→转换→整套包校验漏斗必须通过。
     */
    @Test fun providedSamplesConvertEveryPageThroughFunnel() {
        val dir = System.getProperty("externalSkinSamplesDir")
        assumeTrue("samples dir not provided", !dir.isNullOrBlank())
        val samples = File(dir).listFiles()
            ?.filter { it.isFile && it.length() > 0 }
            ?.sortedBy { it.name }
            .orEmpty()
        assertTrue("expected at least one sample", samples.isNotEmpty())
        for (file in samples) {
            val name = file.name
            val bytes = file.readBytes()
            assertTrue("$name sniff", ExternalSkinPackConverter.isExternalPack(bytes))
            val result = ExternalSkinPackConverter.convert(bytes)
            assertNotNull("$name convert", result)
            val exported = SkinBundleArchive.export(result!!.components)
            assertNotNull("$name validate funnel", exported)
            val bundle = SkinBundleArchive.import(exported!!)
            assertNotNull("$name import", bundle)
            assertNotNull("$name complete keyboard skin: ${result.issues.joinToString()}", bundle!!.keyboardSkin)
            assertTrue("$name named pages", bundle.keyboardSkin!!.pages.size > 1)
            assertTrue("$name device routes", bundle.keyboardSkin.routes.isNotEmpty())
            for (pageId in bundle.keyboardSkin.pages.keys) {
                val page = bundle.keyboardSkin.layoutModel(pageId)
                assertNotNull("$name page=$pageId", page)
                val pageHeight = page!!.heightPercent
                assertTrue("$name page=$pageId height=$pageHeight", pageHeight == null || pageHeight in 20.0..50.0)
                val pageDefs = LayoutKeyDefBuilder.toKeyDefs(page)
                val geometry = KeyLayoutGeometry.layout(
                    layoutId = page.layoutId,
                    keyLayout = pageDefs,
                    widthPx = 1080f,
                    heightPx = 1200f,
                    hMarginDp = 0f,
                    vMarginDp = 0f,
                    density = 1f,
                    rowHeightWeights = page.rowHeightWeights?.map { it.toFloat() },
                )
                assertTrue("$name page=$pageId geometry empty", geometry.rects.isNotEmpty())
                geometry.rects.forEach { rect ->
                    val desc = "$name page=$pageId key=${rect.def.id} bounds=" +
                        "(${rect.left},${rect.top})-(${rect.right},${rect.bottom})"
                    assertTrue("$desc width", rect.width.isFinite() && rect.width > 0f)
                    assertTrue("$desc height", rect.height.isFinite() && rect.height > 0f)
                    assertTrue("$desc within board", rect.left >= -0.01f && rect.top >= -0.01f &&
                        rect.right <= 1080.01f && rect.bottom <= 1200.01f)
                }
            }
            assertTrue("$name rows", result.rowCount >= 4)
            val pct = bundle!!.lightTheme!!.keyboardHeight?.portrait
            assertTrue("$name heightPercent=$pct", pct == null || pct in 20.0..50.0)
            val layoutPct = bundle.layout?.model?.heightPercent
            assertTrue(
                "$name layoutHeightPercent=$layoutPct",
                layoutPct == null || layoutPct in 20.0..50.0,
            )
            assertTrue("$name keys", result.keyCount >= 16)
            println(
                "SAMPLE $name name=${result.name} stem=${result.mainStem} " +
                    "rows=${result.rowCount} keys=${result.keyCount} " +
                    "icons=${result.iconCount} issues=${result.issues.size} pct=$pct " +
                    "pages=${bundle.keyboardSkin.pages.size} routes=${bundle.keyboardSkin.routes.size} " +
                    "images=${bundle.keyboardSkinAssets.size}",
            )
            result.issues.forEach { println("SAMPLE $name ISSUE $it") }
        }
    }
}
