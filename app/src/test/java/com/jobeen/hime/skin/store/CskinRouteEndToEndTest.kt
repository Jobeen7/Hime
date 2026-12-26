// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.store

import com.jobeen.hime.input.keyboard.window.CskinHostRouting
import com.jobeen.hime.skin.compat.SkinArchiveSniffer
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.testsupport.tempDir
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 端到端路由：真实导入入口分流（SkinArchiveSniffer）→ SkinImporter
 * 登记 CSKIN 源 → 激活 → 键盘/菜单页渲染器分发。合成包复刻真包
 * 结构（单层目录前缀 + config.yaml + light/dark 布局 YAML），
 * 样本不进仓。CSKIN 路径失败必须报错，严禁回落生成 user:bundle。
 */
class CskinRouteEndToEndTest {

    private fun layoutYaml(keyBg: String): String = """
        keyboardHeight: 216
        toolbarHeight: 44
        keyboardStyle:
          backgroundStyle: "keyboardBackgroundStyle"
        keyboardBackgroundStyle:
          buttonStyleType: "geometry"
          normalColor: "#EEEEEE"
        alphabeticButtonBackgroundStyle:
          buttonStyleType: "geometry"
          normalColor: "$keyBg"
          cornerRadius: 8.5
        toolbarLayout:
          - HStack:
              subviews:
                - Cell: "toolbarMenuButton"
        toolbarMenuButton:
          action: {floatKeyboardType: "panel"}
          foregroundStyle: "toolbarMenuFg"
        toolbarMenuFg:
          buttonStyleType: "text"
          text: "menu"
          fontSize: 16
          normalColor: "#111111"
        horizontalCandidatesLayout:
          - HStack:
              subviews:
                - Cell: "horizontalCandidates"
        horizontalCandidates:
          type: "horizontalCandidates"
        keyboardLayout:
          - HStack:
              subviews:
                - Cell: "qButton"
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
          normalColor: "#111111"
        spaceButton:
          action: "space"
          backgroundStyle: "alphabeticButtonBackgroundStyle"
          foregroundStyle: "spaceFg"
          size: {width: {percentage: 0.3333}}
        spaceFg:
          buttonStyleType: "text"
          text: "space"
          fontSize: 16
          normalColor: "#111111"
        enterButton:
          action: "enter"
          backgroundStyle: "alphabeticButtonBackgroundStyle"
          foregroundStyle: "enterFg"
          size: {width: {percentage: 0.3333}}
        enterFg:
          buttonStyleType: "text"
          text: "enter"
          fontSize: 16
          normalColor: "#111111"
    """.trimIndent()

    private fun configYaml(): String = """
        name: "RouteSkin"
        author: "Tester"
        pinyin:
          phone: {portrait: "PinyinPortrait", landscape: "PinyinPortrait"}
        alphabetic:
          phone: {portrait: "PinyinPortrait", landscape: "PinyinPortrait"}
        numeric:
          phone: {portrait: "PinyinPortrait", landscape: "PinyinPortrait"}
        panel:
          phone: {portrait: "PanelPortrait", landscape: "PanelPortrait"}
    """.trimIndent()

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

    private fun cskinBytes(): ByteArray = zipBytes(
        mapOf(
            "RouteSkin/config.yaml" to configYaml(),
            "RouteSkin/light/PinyinPortrait.yaml" to layoutYaml("#FFFFFF"),
            "RouteSkin/dark/PinyinPortrait.yaml" to layoutYaml("#1D1D1D"),
            "RouteSkin/light/PanelPortrait.yaml" to layoutYaml("#FFFFFF"),
            "RouteSkin/dark/PanelPortrait.yaml" to layoutYaml("#1D1D1D"),
        ),
    )

    @Test fun importActivateDispatchesCskinRenderersNotLegacy() {
        val bytes = cskinBytes()
        // 真实导入入口第一环：中央目录嗅探必须分流到 CSKIN，
        // 不得再分流到旧外部包转换（user:bundle 生成路）。
        assertEquals(SkinArchiveSniffer.Kind.CSKIN, SkinArchiveSniffer.sniff(bytes))
        assertEquals(SkinSource.CSKIN, SkinImporter.sniffKind(bytes))

        val root = tempDir()
        try {
            val result = SkinImporter.import(root, bytes, "route.cskin")
            assertNotNull(result.snapshot)
            val skinId = result.skinId
            assertNotNull(skinId)
            skinId!!
            assertTrue("skinId 不得是 user:bundle 形态: $skinId", !skinId.startsWith("user:"))
            val entry = SkinCatalog.get(root, skinId)
            assertNotNull(entry)
            entry!!
            assertEquals(SkinSource.CSKIN.name, entry.source)
            assertEquals(SkinSource.CSKIN.name, entry.layoutKind)
            assertEquals("skin.cskin", entry.layoutSource)
            assertEquals("RouteSkin/light/PinyinPortrait.yaml", entry.sourceYamlPath)

            // 激活（与 MergeWiring.activateSkin 同一登记口）后
            // 快照激活非空且源为 CSKIN。
            assertTrue(SkinCatalog.setActivated(root, skinId))
            SkinSnapshotFactory.configure(root)
            val active = SkinSnapshotFactory.peekActive()
            assertNotNull(active)
            assertEquals(SkinSource.CSKIN, active!!.source)

            // 键盘与菜单页（PanelPortrait）分发均为 CSKIN 渲染器。
            val (keyboardRenderer, panelRenderer) =
                CskinHostRouting.rendererNames(active.source, "pinyin")
            assertEquals("CskinLayoutKeyboard", keyboardRenderer)
            assertEquals("CskinPanelRenderer", panelRenderer)
            val panelDoc = SkinSnapshotFactory.cskinDocumentFor(
                skinId, type = "panel",
            )
            assertNotNull(panelDoc)
            assertEquals("PanelPortrait", panelDoc!!.stem)
            // 非 CSKIN 原路径不变。
            assertEquals(
                "legacy" to "legacy",
                CskinHostRouting.rendererNames(SkinSource.BDS, "pinyin"),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun cskinFailureErrorsWithoutUserBundleFallback() {
        // 结构命中 CSKIN 但主布局无按键：导入必须报错（错误态），
        // 不得静默回落旧转换器生成 user:bundle 冒充成功。
        val bad = zipBytes(
            mapOf(
                "RouteSkin/config.yaml" to configYaml(),
                "RouteSkin/light/PinyinPortrait.yaml" to "keyboardLayout: []\n",
                "RouteSkin/dark/PinyinPortrait.yaml" to "keyboardLayout: []\n",
                "RouteSkin/light/PanelPortrait.yaml" to "keyboardLayout: []\n",
                "RouteSkin/dark/PanelPortrait.yaml" to "keyboardLayout: []\n",
            ),
        )
        assertEquals(SkinArchiveSniffer.Kind.CSKIN, SkinArchiveSniffer.sniff(bad))
        val root = tempDir()
        try {
            val result = SkinImporter.import(root, bad, "bad.cskin")
            assertNull(result.snapshot)
            assertNull(result.skinId)
            assertTrue(result.issues.isNotEmpty())
            val entries = SkinCatalog.load(root).entries
            assertTrue(
                "失败不得产生 user:bundle 回落: $entries",
                entries.none { it.id.startsWith("user:bundle") },
            )
            assertTrue(entries.isEmpty())
            assertNull(SkinCatalog.active(root))
        } finally {
            root.deleteRecursively()
        }
    }
}
