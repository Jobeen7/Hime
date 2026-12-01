// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

import android.os.Bundle
import android.os.Handler
import android.view.KeyEvent
import android.view.inputmethod.CompletionInfo
import android.view.inputmethod.CorrectionInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 上屏回退（E01）：账本记账／按实删量扣账，以及回退删除本身。
 *
 * 删除的计量用本文件内的 FakeInputConnection 测——Fake 的方法全是
 * 测试代码自身的实现，不调 Android 框架方法；真实编辑器连接的行为
 * （deleteSurroundingTextInCodePoints 返回值口径、回读时延等）
 * 仍属 device-verify，不由本文件证明。
 */
class CommitRollbackTest {

    @After
    fun tearDown() {
        CommitRollbackLedger.clear()
    }

    // ---- 账本 ----

    @Test
    fun record_emptyIgnored() {
        CommitRollbackLedger.record("")
        assertEquals(0, CommitRollbackLedger.size())
        assertEquals("", CommitRollbackLedger.lastText())
        assertEquals(0, CommitRollbackLedger.lastCodePoints())
    }

    @Test
    fun record_emojiCountsAsOneCodePoint() {
        CommitRollbackLedger.record("a\uD83D\uDE00")
        assertEquals(2, CommitRollbackLedger.lastCodePoints())
        assertEquals("a\uD83D\uDE00", CommitRollbackLedger.lastText())
    }

    @Test
    fun consume_exactEntryRemovesIt() {
        CommitRollbackLedger.record("你好")
        CommitRollbackLedger.record("世界")
        CommitRollbackLedger.consume(2)
        assertEquals(1, CommitRollbackLedger.size())
        assertEquals("你好", CommitRollbackLedger.lastText())
    }

    @Test
    fun consume_partialTruncatesTail() {
        CommitRollbackLedger.record("你好世界")
        CommitRollbackLedger.consume(1)
        assertEquals("你好世", CommitRollbackLedger.lastText())
        assertEquals(3, CommitRollbackLedger.lastCodePoints())
    }

    @Test
    fun consume_acrossEntries() {
        CommitRollbackLedger.record("甲")
        CommitRollbackLedger.record("乙丙")
        CommitRollbackLedger.consume(3)
        assertEquals(0, CommitRollbackLedger.size())
    }

    @Test
    fun consume_moreThanTotalEmptiesLedger() {
        CommitRollbackLedger.record("甲")
        CommitRollbackLedger.consume(99)
        assertEquals(0, CommitRollbackLedger.size())
    }

    @Test
    fun record_capsAtFiftyEntries() {
        repeat(55) { CommitRollbackLedger.record("段$it") }
        assertEquals(50, CommitRollbackLedger.size())
        assertEquals("段54", CommitRollbackLedger.lastText())
    }

    // ---- 回退删除 ----

    @Test
    fun revert_deletesLatestEntryAndConsumes() = runBlocking {
        CommitRollbackLedger.record("你好")
        CommitRollbackLedger.record("世界")
        val ic = FakeInputConnection("前文你好世界")
        val done = CommitRollback.revert(ic)
        assertEquals(2, done)
        assertEquals("前文你好", ic.text)
        assertEquals(1, CommitRollbackLedger.size())
        assertEquals("你好", CommitRollbackLedger.lastText())
    }

    @Test
    fun revert_twiceWalksBackwards() = runBlocking {
        CommitRollbackLedger.record("你好")
        CommitRollbackLedger.record("世界")
        val ic = FakeInputConnection("你好世界")
        assertEquals(2, CommitRollback.revert(ic))
        assertEquals(2, CommitRollback.revert(ic))
        assertEquals("", ic.text)
        assertEquals(0, CommitRollbackLedger.size())
        // 账本空了再退不动，也不碰编辑器
        assertEquals(0, CommitRollback.revert(ic))
        assertEquals("", ic.text)
    }

    @Test
    fun revert_capsAtMaxCodePoints() = runBlocking {
        CommitRollbackLedger.record("一二三四五六七八九十")
        val ic = FakeInputConnection("一二三四五六七八九十")
        val done = CommitRollback.revert(ic, maxCodePoints = 3)
        assertEquals(3, done)
        assertEquals("一二三四五六七", ic.text)
        assertEquals(7, CommitRollbackLedger.lastCodePoints())
        assertEquals("一二三四五六七", CommitRollbackLedger.lastText())
    }

    @Test
    fun revert_partialDeleteConsumesOnlyActual() = runBlocking {
        // 账本记了 4 字，编辑器里只剩条目的尾字 1 字（别处被改过）：
        // 只删掉实际存在的 1 字、只扣 1 字账，不多删不少扣。
        CommitRollbackLedger.record("你好世界")
        val ic = FakeInputConnection("界")
        val done = CommitRollback.revert(ic)
        assertEquals(1, done)
        assertEquals("", ic.text)
        assertEquals(3, CommitRollbackLedger.lastCodePoints())
    }

    @Test
    fun deleteCodePoints_fallsBackToUtf16Length() = runBlocking {
        // 编辑器不支持按码点删：删 1 个码点的 emoji 应按其
        // 2 个 UTF-16 单元删，不留半截代理对。
        val ic = FakeInputConnection("a\uD83D\uDE00", supportCodePoints = false)
        val done = CommitRollback.deleteCodePoints(ic, 1)
        assertEquals(1, done)
        assertEquals("a", ic.text)
    }

    @Test
    fun deleteCodePoints_blindDeleteWhenNoBeforeText() = runBlocking {
        // 编辑器不提供光标前文本：删指令仍有效，按请求量记账。
        val ic = FakeInputConnection("abc", beforeTextNull = true)
        val done = CommitRollback.deleteCodePoints(ic, 2)
        assertEquals(2, done)
        assertEquals("a", ic.text)
    }

    @Test
    fun deleteCodePoints_zeroCountIsNoop() = runBlocking {
        val ic = FakeInputConnection("abc")
        assertEquals(0, CommitRollback.deleteCodePoints(ic, 0))
        assertEquals("abc", ic.text)
    }
}

/**
 * 以字符串为全文、光标恒在文末的编辑器桩。
 * [supportCodePoints] 为 false 时模拟不支持按码点删除的编辑器；
 * [beforeTextNull] 为 true 时模拟不提供光标前文本的编辑器。
 */
private class FakeInputConnection(
    initial: String,
    private val supportCodePoints: Boolean = true,
    private val beforeTextNull: Boolean = false,
) : InputConnection {
    private val buffer = StringBuilder(initial)

    val text: String get() = buffer.toString()

    override fun getSelectedText(flags: Int): CharSequence? = null
    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? =
        if (beforeTextNull) null else buffer.toString().takeLast(n)
    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? = null
    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? = null
    override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean = false

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        val take = minOf(beforeLength, buffer.length)
        buffer.delete(buffer.length - take, buffer.length)
        return true
    }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        if (!supportCodePoints) return false
        val cps = Character.codePointCount(buffer, 0, buffer.length)
        val take = minOf(beforeLength, cps)
        val start =
            if (take > 0) Character.offsetByCodePoints(buffer, buffer.length, -take)
            else buffer.length
        buffer.delete(start, buffer.length)
        return true
    }

    override fun beginBatchEdit(): Boolean = true
    override fun clearMetaKeyStates(states: Int): Boolean = false
    override fun closeConnection() = Unit
    override fun commitCompletion(text: CompletionInfo): Boolean = false
    override fun commitContent(info: InputContentInfo, flags: Int, opts: Bundle?): Boolean = false
    override fun commitCorrection(info: CorrectionInfo): Boolean = false
    override fun endBatchEdit(): Boolean = true
    override fun finishComposingText(): Boolean = false
    override fun getCursorCapsMode(reqModes: Int): Int = 0
    override fun getHandler(): Handler? = null
    override fun performContextMenuAction(id: Int): Boolean = false
    override fun performEditorAction(editorAction: Int): Boolean = false
    override fun performPrivateCommand(action: String, data: Bundle): Boolean = false
    override fun reportFullscreenMode(enabled: Boolean): Boolean = false
    override fun requestCursorUpdates(cursorUpdateMode: Int): Boolean = false
    override fun sendKeyEvent(event: KeyEvent): Boolean = false
    override fun setComposingRegion(start: Int, end: Int): Boolean = false
    override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean = false
    override fun setSelection(start: Int, end: Int): Boolean = false
}
