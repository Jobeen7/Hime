// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import android.view.SurfaceControlViewHost

/**
 * 面板防泄漏门的回归套件：密码框与无编辑器时关门、读/写有上限、
 * 拒绝时给有类型的原因而不是静默放行或抛异常。
 */
class AddonPanelGateTest {
    private class FakeEditor(
        override var hasEditor: Boolean = true,
        override var isSecureEntry: Boolean = false,
        var selection: String? = "选中文本",
        var beforeCursor: String? = "光标前文本",
        var applyResult: Boolean = true,
        var lastWrite: AddonTextWrite? = null,
    ) : AddonEditorAccess {
        override fun readSelection(maxUnits: Int): Pair<String?, Boolean> {
            val text = selection ?: return null to false
            return if (text.length <= maxUnits) text to false else text.substring(0, maxUnits) to true
        }

        override fun readBeforeCursor(maxUnits: Int): Pair<String?, Boolean> {
            val text = beforeCursor ?: return null to false
            return if (text.length <= maxUnits) text to false else text.substring(text.length - maxUnits) to true
        }

        override fun applyEdit(write: AddonTextWrite): Boolean {
            lastWrite = write
            return applyResult
        }
    }

    private fun gate(editor: FakeEditor): AddonPanelGate =
        AddonPanelGate(
            editorAccess = editor,
            contextProvider = { AddonPanelContext(widthPx = 1080, heightPx = 400) },
            onRequestPanelSize = { width, height -> AddonPanelContext(widthPx = width, heightPx = height) },
            onClosePanel = {},
            onSurfaceReady = { _, _, _ -> },
        )

    @Test
    fun secureEntryBlocksReadsAndWrites() {
        val editor = FakeEditor(isSecureEntry = true)
        val g = gate(editor)
        assertEquals(
            AddonReadBlockReason.SECURE_ENTRY,
            g.readText(AddonTextQuery(AddonTextScope.SELECTION)).blockReason,
        )
        assertEquals(
            AddonReadBlockReason.SECURE_ENTRY,
            g.readText(AddonTextQuery(AddonTextScope.BEFORE_CURSOR)).blockReason,
        )
        assertEquals(
            AddonWriteBlockReason.SECURE_ENTRY,
            g.insertText(AddonTextWrite("x")).blockReason,
        )
        assertFalse(g.insertText(AddonTextWrite("x")).applied)
        assertEquals(null, editor.lastWrite)
    }

    @Test
    fun noEditorBlocksReadsAndWrites() {
        val editor = FakeEditor(hasEditor = false)
        val g = gate(editor)
        assertEquals(
            AddonReadBlockReason.NO_EDITOR,
            g.readText(AddonTextQuery(AddonTextScope.SELECTION)).blockReason,
        )
        assertEquals(
            AddonWriteBlockReason.NO_EDITOR,
            g.insertText(AddonTextWrite("x")).blockReason,
        )
        assertEquals(null, editor.lastWrite)
    }

    @Test
    fun readsReturnTextWithTruncationFlag() {
        val editor = FakeEditor(selection = "abcdefghij", beforeCursor = "0123456789")
        val g = gate(editor)
        val selection = g.readText(AddonTextQuery(AddonTextScope.SELECTION, maxUnits = 4))
        assertEquals("abcd", selection.text)
        assertEquals(AddonTextScope.SELECTION, selection.scope)
        assertTrue(selection.isTruncated)
        val before = g.readText(AddonTextQuery(AddonTextScope.BEFORE_CURSOR, maxUnits = 4))
        assertEquals("6789", before.text)
        assertTrue(before.isTruncated)
        val whole = g.readText(AddonTextQuery(AddonTextScope.SELECTION, maxUnits = 2000))
        assertEquals("abcdefghij", whole.text)
        assertFalse(whole.isTruncated)
    }

    @Test
    fun readsCapAtTheGateLimit() {
        val editor = FakeEditor(selection = "x".repeat(5000))
        val g = gate(editor)
        val result = g.readText(AddonTextQuery(AddonTextScope.SELECTION, maxUnits = 99999))
        assertEquals(AddonPanelGate.MAX_READ_UNITS, result.text?.length)
        assertTrue(result.isTruncated)
    }

    @Test
    fun noTextReadsAsNoTextNotAsEmptyString() {
        val editor = FakeEditor(selection = null, beforeCursor = null)
        val g = gate(editor)
        assertEquals(
            AddonReadBlockReason.NO_TEXT,
            g.readText(AddonTextQuery(AddonTextScope.SELECTION)).blockReason,
        )
        assertEquals(
            AddonReadBlockReason.NO_TEXT,
            g.readText(AddonTextQuery(AddonTextScope.BEFORE_CURSOR)).blockReason,
        )
    }

    @Test
    fun oversizedWritesAreRejectedBeforeTouchingTheEditor() {
        val editor = FakeEditor()
        val g = gate(editor)
        assertEquals(
            AddonWriteBlockReason.INVALID_REQUEST,
            g.insertText(AddonTextWrite("x".repeat(AddonPanelGate.MAX_WRITE_CHARS + 1))).blockReason,
        )
        assertEquals(
            AddonWriteBlockReason.INVALID_REQUEST,
            g.insertText(AddonTextWrite("", AddonPanelGate.MAX_DELETE_BEFORE + 1)).blockReason,
        )
        assertEquals(null, editor.lastWrite)
    }

    @Test
    fun aRefusedEditReportsNotApplied() {
        val editor = FakeEditor(applyResult = false)
        val g = gate(editor)
        val result = g.insertText(AddonTextWrite("x", 1))
        assertFalse(result.applied)
        assertEquals(AddonWriteBlockReason.NOT_APPLIED, result.blockReason)
    }

    @Test
    fun aGoodEditReachesTheEditor() {
        val editor = FakeEditor()
        val g = gate(editor)
        assertEquals(AddonWriteResult.APPLIED, g.insertText(AddonTextWrite("你好", 2)))
        assertEquals(AddonTextWrite("你好", 2), editor.lastWrite)
    }

    @Test
    fun panelSizeRequestsAreClamped() {
        val g = gate(FakeEditor())
        val applied = g.requestPanelSize(99999, -5)
        assertEquals(AddonPanelGate.MAX_PANEL_WIDTH_PX, applied.widthPx)
        assertEquals(1, applied.heightPx)
    }

    @Test
    fun surfaceReadyAndCloseAreForwarded() {
        var closed = false
        var surfaced: SurfaceControlViewHost.SurfacePackage? = null
        val g =
            AddonPanelGate(
                editorAccess = FakeEditor(),
                contextProvider = { AddonPanelContext() },
                onRequestPanelSize = { w, h -> AddonPanelContext(widthPx = w, heightPx = h) },
                onClosePanel = { closed = true },
                onSurfaceReady = { surface, _, _ -> surfaced = surface },
            )
        g.closePanel()
        assertTrue(closed)
        assertEquals(null, surfaced)
    }
}
