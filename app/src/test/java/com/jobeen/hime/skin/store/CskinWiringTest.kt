// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.store

import com.jobeen.hime.input.keyboard.impl.CskinActionResolver
import com.jobeen.hime.input.keyboard.impl.CskinFloatingSpec
import com.jobeen.hime.input.keyboard.impl.CskinKeyAction
import com.jobeen.hime.input.keyboard.impl.CskinLayoutGeometry
import com.jobeen.hime.input.keyboard.impl.CskinRect
import com.jobeen.hime.input.keyboard.impl.isAllowedCskinOpenUrl
import com.jobeen.hime.input.panel.CskinPanelRenderer
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.runtime.CskinInputState
import com.jobeen.hime.testsupport.tempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CSKIN 接线行为测试：合成 ZIP 复刻真包结构（单层目录前缀 +
 * config.yaml 路由 + light/dark 各 16 布局），样本不进仓。
 */
class CskinWiringTest {

    private val stems = listOf(
        "PinyinPortrait", "PinyinLandscape", "AlphabeticPortrait", "AlphabeticLandscape",
        "NumericPortrait", "NumericLandscape", "PanelPortrait", "PanelLandscape",
        "padPinyinPortrait", "padPinyinLandscape", "padAlphabeticPortrait",
        "padAlphabeticLandscape", "padNumericPortrait", "padNumericLandscape",
        "padPanelPortrait", "padPanelLandscape",
    )

    private fun layoutYaml(keyBg: String, keyText: String, panel: Boolean = false): String = """
        keyboardHeight: 216
        toolbarHeight: 44
        preeditHeight: 20
        ${if (panel) "floatTargetScale: {x: 0.8, y: 0.6}" else ""}
        keyboardStyle:
          backgroundStyle: "keyboardBackgroundStyle"
        keyboardBackgroundStyle:
          buttonStyleType: "geometry"
          normalColor: "#EEEEEE"
        alphabeticButtonBackgroundStyle:
          buttonStyleType: "geometry"
          normalColor: "$keyBg"
          highlightColor: "#DDDDDD"
          cornerRadius: 8.5
          insets: {top: 5, bottom: 5, left: 3, right: 3}
        systemButtonBackgroundStyle:
          buttonStyleType: "geometry"
          normalColor: "#CCCCCC"
          cornerRadius: 8.5
        toolbarLayout:
          - HStack:
              subviews:
                - Cell: "toolbarMenuButton"
                - Cell: "toolbarSlideButtons"
        toolbarMenuButton:
          action: {floatKeyboardType: "panel"}
          foregroundStyle: "toolbarMenuFg"
        toolbarMenuFg:
          buttonStyleType: "text"
          text: "menu"
          fontSize: 16
          normalColor: "$keyText"
        toolbarSlideButtons:
          type: "horizontalSymbols"
          dataSource: "toolbarSlideButtonsDataSource"
        toolbarSlideButtonsDataSource:
          - action: {openURL: "https://example.com/docs"}
            label: "docsButton"
            styleName: "docsStyle"
          - action: {openURL: "examplescheme://open"}
            label: "blockedButton"
            styleName: "blockedStyle"
        horizontalCandidatesLayout:
          - HStack:
              subviews:
                - Cell: "horizontalCandidates"
        horizontalCandidates:
          type: "horizontalCandidates"
        candidateContextMenu:
          - action: {sendKeys: "Control+Shift+dollar"}
            name: "toggleScript"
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
        qButton:
          action: {character: "q"}
          backgroundStyle: "alphabeticButtonBackgroundStyle"
          foregroundStyle: "qFg"
          size: {width: {percentage: 0.3333}}
        qFg:
          buttonStyleType: "text"
          text: "q"
          fontSize: 22
          normalColor: "$keyText"
        wButton:
          action: {character: "w"}
          backgroundStyle: "alphabeticButtonBackgroundStyle"
          foregroundStyle: "wFg"
          size: {width: {percentage: 0.3333}}
        wFg:
          buttonStyleType: "text"
          text: "w"
          fontSize: 22
          normalColor: "$keyText"
        backspaceButton:
          action: "backspace"
          backgroundStyle: "systemButtonBackgroundStyle"
          foregroundStyle: "backspaceFg"
          size: {width: {percentage: 0.3333}}
        backspaceFg:
          buttonStyleType: "text"
          text: "del"
          fontSize: 16
          normalColor: "$keyText"
        shiftButton:
          action: "shift"
          backgroundStyle: "systemButtonBackgroundStyle"
          foregroundStyle: "shiftFg"
          bounds:
            alignment: "left"
            width: "151/168.75"
          size: {width: {percentage: 0.15}}
        shiftFg:
          buttonStyleType: "text"
          text: "shift"
          fontSize: 16
          normalColor: "$keyText"
        spaceButton:
          action: "space"
          backgroundStyle: "alphabeticButtonBackgroundStyle"
          foregroundStyle: "spaceFg"
          size: {width: {percentage: 0.6}}
        spaceFg:
          buttonStyleType: "text"
          text: "space"
          fontSize: 16
          normalColor: "$keyText"
        enterButton:
          action: "enter"
          backgroundStyle: "systemButtonBackgroundStyle"
          foregroundStyle: "enterFg"
          size: {width: {percentage: 0.25}}
        enterFg:
          buttonStyleType: "text"
          text: "enter"
          fontSize: 16
          normalColor: "$keyText"
    """.trimIndent()

    private fun configYaml(): String = """
        name: "SyntheticSkin"
        author: "Tester"
        pinyin:
          phone: {portrait: "PinyinPortrait", landscape: "PinyinLandscape"}
          pad: {portrait: "padPinyinPortrait", landscape: "padPinyinLandscape", floating: "PinyinPortrait"}
        alphabetic:
          phone: {portrait: "AlphabeticPortrait", landscape: "AlphabeticLandscape"}
          pad: {portrait: "padAlphabeticPortrait", landscape: "padAlphabeticLandscape", floating: "AlphabeticPortrait"}
        numeric:
          phone: {portrait: "NumericPortrait", landscape: "NumericLandscape"}
          pad: {portrait: "padNumericPortrait", landscape: "padNumericLandscape", floating: "NumericPortrait"}
        panel:
          phone: {portrait: "PanelPortrait", landscape: "PanelLandscape"}
          pad: {portrait: "padPanelPortrait", landscape: "padPanelLandscape", floating: "PanelPortrait"}
    """.trimIndent()

    private fun cskinBytes(prefix: String = "SyntheticSkin/"): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put(prefix + "config.yaml", configYaml())
            for (stem in stems) {
                put(
                    prefix + "light/$stem.yaml",
                    layoutYaml("#FFFFFF", "#111111", panel = stem == "PanelPortrait"),
                )
                put(
                    prefix + "dark/$stem.yaml",
                    layoutYaml("#1D1D1D", "#EEEEEE", panel = stem == "PanelPortrait"),
                )
            }
        }
        return out.toByteArray()
    }

    private fun zipBytes(entries: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test fun sniffRecognizesPrefixedCskinAndNotPlainBdsZip() {
        assertEquals(SkinSource.CSKIN, SkinImporter.sniffKind(cskinBytes()))
        assertEquals(SkinSource.CSKIN, SkinImporter.sniffKind(cskinBytes(prefix = "")))
        // 普通 BDS 形态 ZIP（无 config/light/dark 结构）不误判。
        val bds = zipBytes(mapOf("skin.ini" to "[skin]\nname=x", "key.png" to "png"))
        assertEquals(SkinSource.BDS, SkinImporter.sniffKind(bds))
        // 只有 config.yaml、无 light/dark 布局：不命中 CSKIN。
        val configOnly = zipBytes(mapOf("pkg/config.yaml" to configYaml()))
        assertEquals(SkinSource.BDS, SkinImporter.sniffKind(configOnly))
        // config 与 light 不同根：不命中。
        val mismatched = zipBytes(
            mapOf(
                "a/config.yaml" to configYaml(),
                "b/light/PinyinPortrait.yaml" to layoutYaml("#FFFFFF", "#111111"),
            ),
        )
        assertEquals(SkinSource.BDS, SkinImporter.sniffKind(mismatched))
    }

    @Test fun importCskinProducesSnapshotWithDualModeMainKeyColors() {
        val root = tempDir()
        try {
            val result = SkinImporter.import(root, cskinBytes(), "synthetic.cskin", hintId = "synthetic1")
            assertEquals("synthetic1", result.skinId)
            val snapshot = result.snapshot
            assertNotNull(snapshot)
            snapshot!!
            assertEquals(SkinSource.CSKIN, snapshot.source)
            assertTrue(snapshot.layout.rows.isNotEmpty())
            assertTrue(snapshot.layout.rows.flatten().isNotEmpty())
            assertEquals("#FFFFFF", snapshot.style.colors["key"])
            assertEquals("#1D1D1D", snapshot.style.darkColors["key"])
            assertNotEquals(snapshot.style.colors["key"], snapshot.style.darkColors["key"])
            assertTrue(File(SkinCatalog.skinDir(root, "synthetic1"), "skin.cskin").isFile)
            assertEquals(
                SkinSource.CSKIN.name,
                SkinCatalog.get(root, "synthetic1")?.layoutKind,
            )
            // 工厂按登记源文件重建（缓存失效后）。
            SkinSnapshotFactory.invalidate("synthetic1")
            val rebuilt = SkinSnapshotFactory.peek("synthetic1")
            assertNotNull(rebuilt)
            assertEquals("#FFFFFF", rebuilt!!.style.colors["key"])
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun failedCskinImportKeepsInstalledSkin() {
        val root = tempDir()
        try {
            val good = SkinImporter.import(root, cskinBytes(), "good.cskin", hintId = "keep1")
            assertNotNull(good.snapshot)
            val hashBefore = SkinCatalog.get(root, "keep1")?.hash
            // 结构命中 CSKIN 但主布局不可用（无按键）：probe 失败。
            val bad = zipBytes(
                mapOf(
                    "pkg/config.yaml" to configYaml(),
                    "pkg/light/PinyinPortrait.yaml" to "keyboardLayout: []\n",
                    "pkg/dark/PinyinPortrait.yaml" to "keyboardLayout: []\n",
                ),
            )
            assertEquals(SkinSource.CSKIN, SkinImporter.sniffKind(bad))
            val result = SkinImporter.import(root, bad, "bad.cskin", hintId = "keep1")
            assertNull(result.snapshot)
            assertNull(result.skinId)
            assertEquals(hashBefore, SkinCatalog.get(root, "keep1")?.hash)
            SkinSnapshotFactory.invalidate("keep1")
            val stillThere = SkinSnapshotFactory.peek("keep1")
            assertNotNull(stillThere)
            assertEquals("#FFFFFF", stillThere!!.style.colors["key"])
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun lazyLoadRoutesByDeviceOrientationAndMode() {
        val bytes = cskinBytes()
        val phoneLight = SkinSnapshotFactory.loadCskinDocument(bytes)
        assertNotNull(phoneLight)
        assertEquals("PinyinPortrait", phoneLight!!.stem)
        assertFalse(phoneLight.dark)
        assertEquals(
            0xFFFFFFFF.toInt(),
            phoneLight.document.styles["alphabeticButtonBackgroundStyle"]?.normalColor,
        )
        val phoneDark = SkinSnapshotFactory.loadCskinDocument(bytes, dark = true)
        assertNotNull(phoneDark)
        assertTrue(phoneDark!!.dark)
        assertEquals(
            0xFF1D1D1D.toInt(),
            phoneDark.document.styles["alphabeticButtonBackgroundStyle"]?.normalColor,
        )
        val padLandscape = SkinSnapshotFactory.loadCskinDocument(
            bytes, device = "pad", orientation = "landscape",
        )
        assertEquals("padPinyinLandscape", padLandscape?.stem)
        val floatingPanel = SkinSnapshotFactory.loadCskinDocument(
            bytes, device = "pad", orientation = "floating", type = "panel",
        )
        assertEquals("PanelPortrait", floatingPanel?.stem)
        val spec = CskinFloatingSpec.fromDocument(floatingPanel!!.document)
        assertEquals(0.8f, spec.scaleX, 0.001f)
        assertEquals(0.6f, spec.scaleY, 0.001f)
    }

    @Test fun shiftBoundsVisualNarrowerThanHitRectLeftAligned() {
        val loaded = SkinSnapshotFactory.loadCskinDocument(cskinBytes())!!
        val placements = CskinLayoutGeometry.layout(
            loaded.document.keyboardLayout, loaded.document, 375f, 216f,
        )
        val shift = placements.first { it.buttonName == "shiftButton" }
        assertTrue(
            "visual ${shift.visualRect.width} < hit ${shift.hitRect.width}",
            shift.visualRect.width < shift.hitRect.width,
        )
        assertEquals(shift.hitRect.left, shift.visualRect.left, 0.01f)
        assertEquals(
            151f / 168.75f,
            shift.visualRect.width / shift.hitRect.width,
            0.01f,
        )
        // 热区右缘（视觉外）仍命中 shift。
        val hit = CskinLayoutGeometry.hitTest(
            placements, shift.hitRect.right - 0.5f,
            (shift.hitRect.top + shift.hitRect.bottom) / 2f,
        )
        assertEquals("shiftButton", hit?.buttonName)
        // 无 bounds 的键视觉=热区。
        val q = placements.first { it.buttonName == "qButton" }
        assertEquals(q.hitRect, q.visualRect)
        // 直接 placement 口径一致。
        val direct = CskinLayoutGeometry.placement(
            "shiftButton", loaded.document, CskinRect(0f, 0f, 168.75f, 54f),
        )
        assertEquals(151f, direct.visualRect.width, 0.5f)
    }

    @Test fun openUrlHttpsAllowedOthersBlocked() {
        assertTrue(isAllowedCskinOpenUrl("https://example.com/docs"))
        assertFalse(isAllowedCskinOpenUrl("http://example.com/docs"))
        assertFalse(isAllowedCskinOpenUrl("examplescheme://open"))
        assertFalse(isAllowedCskinOpenUrl("https://"))
        assertEquals(
            CskinKeyAction.OpenUrl("https://example.com/docs"),
            CskinActionResolver.resolveRaw(mapOf("openURL" to "https://example.com/docs")),
        )
        assertTrue(
            CskinActionResolver.resolveRaw(mapOf("openURL" to "examplescheme://open"))
                is CskinKeyAction.Blocked,
        )
        assertTrue(
            CskinActionResolver.resolveRaw(mapOf("openURL" to "http://example.com"))
                is CskinKeyAction.Blocked,
        )
    }

    @Test fun panelAndFloatingHelpers() {
        val loaded = SkinSnapshotFactory.loadCskinDocument(cskinBytes())!!
        assertEquals(
            listOf("toolbarMenuButton", "toolbarSlideButtons"),
            CskinPanelRenderer.toolbarCellNames(loaded.document),
        )
        assertTrue(CskinPanelRenderer.hasHorizontalCandidates(loaded.document))
        assertEquals(3, CskinPanelRenderer.defaultCandidateMenuItems().size)
        // floatKeyboardType: panel 归一。
        val menuButton = loaded.document.buttons["toolbarMenuButton"]!!
        val action = CskinActionResolver.resolve(menuButton, CskinInputState())
        assertEquals(
            com.jobeen.hime.input.keyboard.impl.CskinFloatType.PANEL,
            CskinFloatingSpec.typeForAction(action),
        )
        val spec = CskinFloatingSpec(scaleX = 0.8f, scaleY = 0.6f, alpha = 0.9f, locked = true)
        assertEquals(800, spec.widthFor(1000))
        assertEquals(600, spec.heightFor(1000))
    }
}
