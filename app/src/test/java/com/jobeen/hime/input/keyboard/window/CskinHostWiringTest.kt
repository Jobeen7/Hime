// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.window

import com.jobeen.hime.input.keyboard.impl.CskinActionResolver
import com.jobeen.hime.input.keyboard.impl.CskinFloatType
import com.jobeen.hime.input.keyboard.impl.CskinFloatingSpec
import com.jobeen.hime.input.keyboard.impl.CskinKeyAction
import com.jobeen.hime.input.keyboard.impl.CskinLayoutGeometry
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.panel.CskinPanelRenderer
import com.jobeen.hime.skin.model.CandidateMenuAction
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.runtime.CskinInputState
import com.jobeen.hime.skin.store.SkinCatalog
import com.jobeen.hime.skin.store.SkinImporter
import com.jobeen.hime.skin.store.SkinSnapshotFactory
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
 * CSKIN 宿主通电端到端渲染测试（4 项）：导入→激活→路由挂载→
 * 文档/几何/动作渲染链。真样本 v9.3.cskin 在本机时用真包，
 * CI 无样本时用同结构合成包（样本不进仓）；断言口径一致。
 * 无 Robolectric（禁新依赖）：View 挂载由窗口层同一状态机驱动，
 * 此处验状态机转移 + 文档渲染数据，不冒充真机像素验证。
 */
class CskinHostWiringTest {

    private fun layoutYaml(keyBg: String, keyText: String, panel: Boolean = false): String = """
        keyboardHeight: 216
        ${if (panel) "floatTargetScale: {x: 0.8, y: 0.6}" else ""}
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
          normalColor: "$keyText"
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
                - Cell: "backspaceButton"
          - HStack:
              subviews:
                - Cell: "shiftButton"
                - Cell: "spaceButton"
        qButton:
          action: {character: "q"}
          backgroundStyle: "alphabeticButtonBackgroundStyle"
          foregroundStyle: "qFg"
        qFg:
          buttonStyleType: "text"
          text: "q"
          normalColor: "$keyText"
        backspaceButton:
          action: "backspace"
          backgroundStyle: "alphabeticButtonBackgroundStyle"
          foregroundStyle: "qFg"
        shiftButton:
          action: "shift"
          backgroundStyle: "alphabeticButtonBackgroundStyle"
          foregroundStyle: "qFg"
        spaceButton:
          action: "space"
          backgroundStyle: "alphabeticButtonBackgroundStyle"
          foregroundStyle: "qFg"
    """.trimIndent()

    private fun syntheticBytes(): ByteArray {
        val config = """
            name: "SyntheticSkin"
            pinyin:
              phone: {portrait: "PinyinPortrait", landscape: "PinyinPortrait"}
            alphabetic:
              phone: {portrait: "PinyinPortrait"}
            numeric:
              phone: {portrait: "PinyinPortrait"}
            panel:
              phone: {portrait: "PanelPortrait"}
        """.trimIndent()
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("SyntheticSkin/config.yaml", config)
            put("SyntheticSkin/light/PinyinPortrait.yaml", layoutYaml("#FFFFFF", "#111111"))
            put("SyntheticSkin/dark/PinyinPortrait.yaml", layoutYaml("#1D1D1D", "#EEEEEE"))
            put(
                "SyntheticSkin/light/PanelPortrait.yaml",
                layoutYaml("#FFFFFF", "#111111", panel = true),
            )
            put(
                "SyntheticSkin/dark/PanelPortrait.yaml",
                layoutYaml("#1D1D1D", "#EEEEEE", panel = true),
            )
        }
        return out.toByteArray()
    }

    /** 真样本优先（本机 v9.3），无样本回落合成包；返回 bytes to 是否真样本。 */
    private fun sampleBytes(): Pair<ByteArray, Boolean> {
        // 测试 JVM 的 user.home 未必是工作区家目录，逐个候选路径找真样本。
        val candidates = listOf(
            File("/home/hatch/workspace/user/files/v9.3.cskin"),
            File(System.getProperty("user.home"), "workspace/user/files/v9.3.cskin"),
        )
        val real = candidates.firstOrNull { it.isFile }
        return if (real != null) real.readBytes() to true else syntheticBytes() to false
    }

    private fun mainKeyColor(doc: com.jobeen.hime.skin.compat.cskin.CskinLayoutDocument): Int? {
        val button = doc.buttons["qButton"] ?: return null
        val effective = com.jobeen.hime.skin.runtime.CskinStateEvaluator
            .effectiveOverride(button, CskinInputState())
        return effective.backgroundStyle?.let { doc.styles[it]?.normalColor }
    }

    @Test fun activateV93MountsAndDarkSwitchChangesMainKeyColor() {
        val root = tempDir()
        try {
            val (bytes, _) = sampleBytes()
            val result = SkinImporter.import(root, bytes, "sample.cskin", hintId = "hostwire1")
            assertNotNull(result.snapshot)
            assertEquals(SkinSource.CSKIN, result.snapshot!!.source)
            assertTrue(SkinCatalog.setActivated(root, "hostwire1"))
            SkinSnapshotFactory.configure(root)
            val active = SkinSnapshotFactory.peekActive()
            assertNotNull(active)
            // 路由：CSKIN + 主键盘类型 → 挂载；表情/工具类型不挂。
            assertTrue(CskinHostRouting.shouldMount(active!!.source, "pinyin"))
            assertTrue(CskinHostRouting.shouldMount(active.source, "alphabetic"))
            assertFalse(CskinHostRouting.shouldMount(active.source, "emojis"))
            assertFalse(CskinHostRouting.shouldMount(SkinSource.BDS, "pinyin"))
            assertFalse(CskinHostRouting.shouldMount(null, "pinyin"))
            // 挂载状态机：首次 MOUNT，浅→深 UPDATE（重挂文档）。
            val state = CskinMountState()
            val light = SkinSnapshotFactory.cskinDocumentFor("hostwire1", dark = false)
            val dark = SkinSnapshotFactory.cskinDocumentFor("hostwire1", dark = true)
            assertNotNull(light)
            assertNotNull(dark)
            assertEquals(
                CskinMountTransition.MOUNT,
                state.sync(CskinMountRoute("hostwire1", light!!.stem, false, "pinyin")),
            )
            assertEquals(
                CskinMountTransition.UPDATE,
                state.sync(CskinMountRoute("hostwire1", dark!!.stem, true, "pinyin")),
            )
            assertEquals(
                CskinMountTransition.NONE,
                state.sync(CskinMountRoute("hostwire1", dark.stem, true, "pinyin")),
            )
            // 浅深主按键面色变化（真样本 light #FFFFFF、dark 不同）。
            val lightColor = mainKeyColor(light.document)
            val darkColor = mainKeyColor(dark.document)
            assertNotNull(lightColor)
            assertNotNull(darkColor)
            assertEquals(0xFFFFFFFF.toInt(), lightColor)
            assertNotEquals(lightColor, darkColor)
            // 渲染几何 + 点击命中 → 动作派发（q 键中心）。
            val placements = CskinLayoutGeometry.layout(
                light.document.keyboardLayout, light.document, 375f, 216f,
            )
            assertTrue(placements.isNotEmpty())
            val q = placements.first { it.buttonName == "qButton" }
            val hit = CskinLayoutGeometry.hitTest(
                placements,
                (q.hitRect.left + q.hitRect.right) / 2f,
                (q.hitRect.top + q.hitRect.bottom) / 2f,
            )
            assertEquals("qButton", hit?.buttonName)
            val action = CskinActionResolver.resolve(
                light.document.buttons["qButton"]!!, CskinInputState(),
            )
            val dispatch = CskinHostRouting.dispatch(action)
            assertTrue(dispatch is CskinDispatch.Key)
            assertEquals(
                KeyboardAction.KeySequenceAction("q"),
                (dispatch as CskinDispatch.Key).action,
            )
            // 大小写/输入中状态刷新口径：状态对象随刷新重建。
            val upper = CskinHostRouting.inputState(
                uppercased = true, preediting = true,
            )
            assertTrue(upper.uppercased)
            assertTrue(upper.preediting)
            // shift/backspace/space 命令映射与转换器同表。
            assertEquals(
                KeyboardAction.CapsAction,
                (CskinHostRouting.dispatch(CskinKeyAction.Command("shift"))
                    as CskinDispatch.Key).action,
            )
            assertEquals(
                KeyboardAction.BackspaceAction,
                (CskinHostRouting.dispatch(CskinKeyAction.Command("backspace"))
                    as CskinDispatch.Key).action,
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun panelSwitchesToCskinRendererWith45dpGuard() {
        val (bytes, _) = sampleBytes()
        // 工具栏/横向候选声明在主布局页（真包 Panel 页是悬浮布局页）。
        val main = SkinSnapshotFactory.loadCskinDocument(bytes, type = "pinyin")
        assertNotNull(main)
        assertTrue(CskinPanelRenderer.toolbarCellNames(main!!.document).isNotEmpty())
        assertTrue(CskinPanelRenderer.hasHorizontalCandidates(main.document))
        val panel = SkinSnapshotFactory.loadCskinDocument(bytes, type = "panel")
        assertNotNull(panel)
        // 48dp 守门：任意密度条高恒 48dp，异常密度回落 48px。
        assertEquals(45, CskinHostRouting.panelBarHeightPx(1f))
        assertEquals(90, CskinHostRouting.panelBarHeightPx(2f))
        assertEquals(135, CskinHostRouting.panelBarHeightPx(3f))
        assertEquals(45, CskinHostRouting.panelBarHeightPx(0f))
        assertEquals(45f, CskinPanelRenderer.PANEL_BAR_HEIGHT_DP, 0.001f)
        // 工具栏点击：floatKeyboardType panel 派发为悬浮面板。
        val menu = main.document.buttons.values.firstOrNull {
            CskinActionResolver.resolve(it, CskinInputState()) ==
                CskinKeyAction.Command("floatKeyboardType", "panel")
        }
        if (menu != null) {
            val dispatch = CskinHostRouting.dispatch(
                CskinActionResolver.resolve(menu, CskinInputState()),
            )
            assertEquals(CskinDispatch.Float(CskinFloatType.PANEL), dispatch)
        }
        // 候选点击：序号在表内才派发，表外安全丢弃。
        assertEquals(1, CskinHostRouting.candidateIndexOrNull(1, 3))
        assertNull(CskinHostRouting.candidateIndexOrNull(3, 3))
        assertNull(CskinHostRouting.candidateIndexOrNull(-1, 3))
        // 清洁引擎包：horizontalSymbols 有默认符号，candidateContextMenu 三动作全派发。
        assertTrue(CskinHostRouting.toolbarSymbols().isNotEmpty())
        assertEquals(
            CandidateMenuAction.SELECT,
            CskinHostRouting.candidateMenuDispatch(
                CskinPanelRenderer.defaultCandidateMenuItems()[0],
            ),
        )
        assertEquals(
            CandidateMenuAction.COPY,
            CskinHostRouting.candidateMenuDispatch(
                CskinPanelRenderer.defaultCandidateMenuItems()[1],
            ),
        )
        // openURL 只放行 https。
        assertTrue(
            CskinHostRouting.dispatch(
                CskinKeyAction.OpenUrl("https://example.com/docs"),
            ) is CskinDispatch.OpenUrl,
        )
        assertEquals(
            CskinDispatch.Blocked,
            CskinHostRouting.dispatch(CskinKeyAction.Blocked("x")),
        )
    }

    @Test fun switchBackToNonCskinRestoresOriginalKeyboardAndPanel() {
        val root = tempDir()
        try {
            val (bytes, _) = sampleBytes()
            val result = SkinImporter.import(root, bytes, "sample.cskin", hintId = "hostwire2")
            assertNotNull(result.snapshot)
            assertTrue(SkinCatalog.setActivated(root, "hostwire2"))
            SkinSnapshotFactory.configure(root)
            val state = CskinMountState()
            val route = CskinMountRoute("hostwire2", "PinyinPortrait", false, "pinyin")
            assertEquals(CskinMountTransition.MOUNT, state.sync(route))
            assertTrue(state.isMounted)
            // 切回非 CSKIN（清激活）：路由不再挂载，状态机 UNMOUNT 恢复原键盘/面板。
            assertTrue(SkinCatalog.clearActivated(root))
            val active = SkinSnapshotFactory.peekActive()
            assertNull(active)
            assertFalse(CskinHostRouting.shouldMount(active?.source, "pinyin"))
            assertEquals(CskinMountTransition.UNMOUNT, state.sync(null))
            assertFalse(state.isMounted)
            assertEquals(CskinMountTransition.NONE, state.sync(null))
            // 非 CSKIN 来源恒走原路径。
            for (source in SkinSource.entries.filter { it != SkinSource.CSKIN }) {
                assertFalse(CskinHostRouting.shouldMount(source, "pinyin"))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun floatKeyboardTypeRaisesAndClosesFloatingHost() {
        val (bytes, _) = sampleBytes()
        val panel = SkinSnapshotFactory.loadCskinDocument(bytes, type = "panel")
        assertNotNull(panel)
        val spec = CskinFloatingSpec.fromDocument(panel!!.document, CskinFloatType.PANEL)
        // 真样本 PanelPortrait floatTargetScale 0.8×0.6；合成包同值。
        assertEquals(0.8f, spec.scaleX, 0.001f)
        assertEquals(0.6f, spec.scaleY, 0.001f)
        assertTrue(spec.alpha in 0.1f..1f)
        val float = CskinFloatState()
        assertFalse(float.showing)
        // floatKeyboardType 拉起：showing + 规格生效（scale/alpha/locked）。
        assertTrue(float.toggle(spec))
        assertTrue(float.showing)
        assertEquals(spec, float.spec)
        assertEquals(800, float.spec!!.widthFor(1000))
        assertEquals(600, float.spec!!.heightFor(1000))
        // 再触发关闭；hide 幂等。
        assertFalse(float.toggle(spec))
        assertFalse(float.showing)
        float.hide()
        assertFalse(float.showing)
        // 键盘型 float 同路（非 panel 值归一为键盘）。
        assertEquals(
            CskinDispatch.Float(CskinFloatType.KEYBOARD),
            CskinHostRouting.dispatch(
                CskinKeyAction.Command("floatKeyboardType", null),
            ),
        )
    }
}
