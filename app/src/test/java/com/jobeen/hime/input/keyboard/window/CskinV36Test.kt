// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.window

import com.jobeen.hime.input.keyboard.impl.CskinCellLayers
import com.jobeen.hime.input.keyboard.impl.CskinFloatType
import com.jobeen.hime.input.keyboard.impl.CskinFloatingSpec
import com.jobeen.hime.input.keyboard.impl.CskinLayoutGeometry
import com.jobeen.hime.skin.compat.ExternalSkinPackConverter
import com.jobeen.hime.skin.compat.cskin.CskinConfigParser
import com.jobeen.hime.input.panel.CskinPanelRenderer
import com.jobeen.hime.skin.runtime.CskinInputState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.0.1.36 收尾（合成文档镜像真包结构，标签全合成）：
 * 回车 $returnKeyType 非空白字、Panel 2×4 八格完整可见且
 * 不透明锁定、工具栏图标语义映射。
 */
class CskinV36Test {

    private fun doc(yaml: String) = CskinConfigParser.parseLayoutDocument(yaml, 1)

    private val enterYaml = """
        keyboardBackgroundStyle:
          buttonStyleType: "geometry"
          normalColor: "#D1D4D9"
        keyboardLayout:
          - HStack:
              subviews:
                - Cell: "enterButton"
        colorButtonBackgroundStyle:
          buttonStyleType: "geometry"
          normalColor: "#007AFF"
        enterButton:
          action: "enter"
          backgroundStyle: "colorButtonBackgroundStyle"
          foregroundStyle: ["enterFg"]
        enterFg:
          buttonStyleType: "text"
          fontSize: 16
          normalColor: "#ffffff"
          text: "${'$'}returnKeyType"
    """.trimIndent()

    @Test
    fun enterKeyReturnKeyTypeResolvesNonEmptyWhiteText() {
        val document = doc(enterYaml)
        for (label in listOf("发送", "换行", "搜索", "完成")) {
            val layers = CskinCellLayers.layersFor(
                document.buttons.getValue("enterButton"), document,
                CskinInputState(returnKeyLabel = label),
                schemeName = "", dark = false,
            )
            val texts = layers.mapNotNull { it.text }.filter { it.isNotEmpty() }
            assertTrue("enter blank for $label: $layers", texts.contains(label))
            val fg = layers.first { it.text == label }
            assertEquals("#FFFFFF", fg.normalColor?.uppercase())
        }
        // 无供给时也不许只画蓝底：回落「换行」。
        val fallback = CskinCellLayers.layersFor(
            document.buttons.getValue("enterButton"), document,
            CskinInputState(returnKeyLabel = ""),
            schemeName = "", dark = false,
        )
        assertTrue(
            "enter fallback blank: $fallback",
            fallback.mapNotNull { it.text }.contains("换行"),
        )
    }

    @Test
    fun panelEightCellsFullyVisibleOpaqueLocked() {
        val labels = listOf("甲", "乙", "丙", "丁", "戊", "己", "庚", "辛")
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
            appendLine("  normalColor: \"#FFFFFF\"")
            labels.forEachIndexed { i, label ->
                appendLine("cell$i:")
                appendLine("  action: \"settings\"")
                appendLine("  backgroundStyle: \"cellBg\"")
                appendLine("  foregroundStyle: [\"cell${i}Text\"]")
                appendLine("cell${i}Text:")
                appendLine("  buttonStyleType: \"text\"")
                appendLine("  center: {y: 0.7}")
                appendLine("  fontSize: 13")
                appendLine("  normalColor: \"#000000\"")
                appendLine("  text: \"$label\"")
            }
        }
        val document = doc(yaml)
        // 宿主按 0.8×0.6 给内容区，8 格须完整落在其内（第 2 行不裁切）。
        val spec = CskinFloatingSpec.fromDocument(document, CskinFloatType.PANEL)
        val w = spec.widthFor(400).toFloat()
        val h = spec.heightFor(300).toFloat()
        val placements = CskinLayoutGeometry.layout(
            document.keyboardLayout, document, width = w, height = h,
        )
        assertEquals(8, placements.size)
        for (p in placements) {
            assertTrue("cell clipped: $p in ${w}x$h", p.hitRect.left >= 0f)
            assertTrue("cell clipped: $p in ${w}x$h", p.hitRect.top >= 0f)
            assertTrue("cell clipped: $p in ${w}x$h", p.hitRect.right <= w + 0.01f)
            assertTrue("cell clipped: $p in ${w}x$h", p.hitRect.bottom <= h + 0.01f)
            assertTrue("cell empty: $p", p.hitRect.width > 0f && p.hitRect.height > 0f)
        }
        // 第 2 行四格底边恰达内容区底边。
        val row2 = placements.filter { it.hitRect.top > 0f }
        assertEquals(4, row2.size)
        row2.forEach { assertEquals(h, it.hitRect.bottom, 0.01f) }
        // 面板不透明 + 固定（防透字/误拖偏移）。
        assertEquals(1f, spec.alpha, 0.0001f)
        assertTrue("panel must be locked", spec.locked)
    }

    @Test
    fun toolbarIconSemanticsMapped() {
        assertEquals("download", ExternalSkinPackConverter.mapSystemImage("android:arrow_circle_down"))
        assertEquals("settings", ExternalSkinPackConverter.mapSystemImage("android:orbit"))
        assertEquals("upload", ExternalSkinPackConverter.mapSystemImage("android:wifi"))
        assertEquals("download", ExternalSkinPackConverter.mapSystemImage("arrow.down.circle"))
        assertEquals("settings", ExternalSkinPackConverter.mapSystemImage("atom"))
        assertEquals("palette", ExternalSkinPackConverter.mapSystemImage("android:apparel"))
        assertEquals("settings", ExternalSkinPackConverter.mapSystemImage("android:handyman"))
        assertEquals("edit", ExternalSkinPackConverter.mapSystemImage("android:edit_square"))
        assertEquals("keyboard", ExternalSkinPackConverter.mapSystemImage("android:keyboard_external_input"))
    }

    @Test
    fun toolbarSevenVectorIconKindsAligned() {
        val icons = listOf(
            "hexagon", "numbers", "toggle_on", "terminal",
            "favorite", "content_paste_search", "keyboard_arrow_down",
        )
        val yaml = buildString {
            appendLine("toolbarLayout:")
            appendLine("  - HStack:")
            appendLine("      subviews:")
            icons.indices.forEach { appendLine("        - Cell: \"tb$it\"") }
            icons.forEachIndexed { i, icon ->
                appendLine("tb$i:")
                appendLine("  action: \"settings\"")
                appendLine("  foregroundStyle: [\"tb${i}Fg\"]")
                appendLine("tb${i}Fg:")
                appendLine("  buttonStyleType: \"systemImage\"")
                appendLine("  normalColor: \"#FFFFFF\"")
                appendLine("  systemImageName: {android: \"$icon\"}")
            }
        }
        val chips = CskinPanelRenderer.toolbarChips(doc(yaml), CskinInputState(), dark = true)
        assertEquals(
            listOf(
                "hexagon", "hash", "toggle", "terminal",
                "heart", "clipboardSearch", "chevronDown",
            ),
            chips.map { it.iconKind },
        )
    }

    @Test
    fun keycapSoftAndMainLetterLighterSmaller() {
        val yaml = """
            keyboardLayout:
              - HStack:
                  subviews:
                    - Cell: "qButton"
            keyBg:
              buttonStyleType: "geometry"
              cornerRadius: 8.5
              insets: {top: 5, bottom: 5, left: 3, right: 3}
              normalColor: "#3A3A3C"
              normalLowerEdgeColor: "#1E1E1E"
            qButton:
              action: {character: "q"}
              backgroundStyle: "keyBg"
              foregroundStyle: ["qFg"]
            qFg:
              buttonStyleType: "text"
              center: {x: 0.5, y: 0.55}
              fontSize: 21.5
              normalColor: "#FFFFFF"
              text: "Q"
        """.trimIndent()
        val document = doc(yaml)
        val layers = CskinCellLayers.layersFor(
            document.buttons.getValue("qButton"), document,
            CskinInputState(), schemeName = "", dark = true,
        )
        val bg = layers.first { it.phase == "background" }
        assertTrue("corner too sharp: ${bg.cornerRadius}", bg.cornerRadius >= 10.0)
        assertTrue("no soft shadow", bg.shadowRadius > 0.0 && bg.shadowColor != null)
        val letter = layers.first { it.text == "Q" }
        assertTrue("letter too big: ${letter.fontSize}", (letter.fontSize ?: 99.0) < 21.5)
        assertTrue("letter too heavy: ${letter.fontWeight}", (letter.fontWeight ?: 400) <= 300)
    }
}
