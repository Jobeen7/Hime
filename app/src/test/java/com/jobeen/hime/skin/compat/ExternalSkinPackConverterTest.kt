// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.pack.toColorScheme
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

    @Test fun sniffByContentNotExtension() {
        assertTrue(ExternalSkinPackConverter.isExternalPack(packBytes()))
        assertFalse(ExternalSkinPackConverter.isExternalPack(byteArrayOf(1, 2, 3)))
        assertFalse(ExternalSkinPackConverter.isExternalPack(ByteArray(0)))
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
        // 未绑定的键盘面与 demo 图登记为 issue，不静默。
        assertTrue(result.issues.any { it.contains("alphabetic") })
        assertTrue(result.issues.any { it.contains("demo") })
    }

    @Test fun v2SchemaStatesAccepted() {
        val result = ExternalSkinPackConverter.convert(packBytes(schemaV2 = true))
        assertNotNull(result)
        assertNotNull(SkinBundleArchive.export(result!!.components))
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

    private fun packWithLayout(config: String, light: String, dark: String): ByteArray {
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
     * 九样本逐个导入验收：样本目录经系统属性
     * `externalSkinSamplesDir` 注入（样本不进仓库）；未注入时
     * 跳过。逐个解析→转换→整套包校验漏斗必须通过。
     */
    @Test fun nineSamplesConvertThroughFunnelWhenProvided() {
        val dir = System.getProperty("externalSkinSamplesDir")
        assumeTrue("samples dir not provided", !dir.isNullOrBlank())
        val samples = File(dir).listFiles()
            ?.filter { it.isFile && it.length() > 0 }
            ?.sortedBy { it.name }
            .orEmpty()
        assertTrue("expected at least 9 samples", samples.size >= 9)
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
                    "icons=${result.iconCount} issues=${result.issues.size} pct=$pct",
            )
            result.issues.forEach { println("SAMPLE $name ISSUE $it") }
        }
    }
}
