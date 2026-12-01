// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech

import android.view.inputmethod.InputConnection
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.skin.runtime.KeyActionMapping
import java.lang.reflect.Proxy
import kotlin.math.min
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * E10 语音发 AI 单测：三档发送时机、纠错提示词叠加、太短／太长、
 * 上屏与账本（原文进回退账本、撤销整段删）、失败补屏、单飞、
 * 换框丢弃。Android 侧（InputConnection）用动态代理假实现，
 * 不依赖 Robolectric；AI 调用与模式源用假实现注入。
 */
class VoiceToAiTest {

    private val mode = VoiceAiMode("ai;", "AI", "请处理下面文本：")
    private val defaultMode = VoiceAiMode("ai;", "AI", "请处理下面文本：")

    private val armedModes = object : VoiceAiModeSource {
        override fun currentMode() = mode
        override fun defaultMode() = defaultMode
    }
    private val noModesWithDefault = object : VoiceAiModeSource {
        override fun currentMode() = null
        override fun defaultMode() = defaultMode
    }
    private val noModes = object : VoiceAiModeSource {
        override fun currentMode() = null
        override fun defaultMode() = null
    }

    /** 假输入连接：已提交文本＋组字态，行为与真实连接同款（提交／组字／删除）。 */
    private class FakeIc(initialText: String = "") {
        val committed = StringBuilder(initialText)
        var composing: String? = null
        val ic: InputConnection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getSelectedText" -> null
                "getTextBeforeCursor" -> {
                    val n = (args?.getOrNull(0) as? Int) ?: 0
                    val full = committed.toString() + (composing ?: "")
                    if (n <= 0) full else full.takeLast(n)
                }
                "getTextAfterCursor" -> ""
                "deleteSurroundingText", "deleteSurroundingTextInCodePoints" -> {
                    val before = (args?.getOrNull(0) as? Int) ?: 0
                    val len = min(before, committed.length)
                    if (len > 0) committed.delete(committed.length - len, committed.length)
                    true
                }
                "setComposingText" -> {
                    composing = (args?.getOrNull(0) as? CharSequence)?.toString().orEmpty()
                    true
                }
                "finishComposingText" -> {
                    composing?.let { committed.append(it) }
                    composing = null
                    true
                }
                "commitText" -> {
                    committed.append((args?.getOrNull(0) as? CharSequence)?.toString().orEmpty())
                    true
                }
                "setComposingRegion", "setSelection", "beginBatchEdit", "endBatchEdit",
                "sendKeyEvent", "clearMetaKeyStates", "performEditorAction",
                "performContextMenuAction", "commitCompletion", "commitCorrection",
                "performPrivateCommand", "requestCursorUpdates", "commitContent",
                -> true
                "getCursorCapsMode" -> 0
                else -> defaultFor(method.returnType)
            }
        } as InputConnection

        val text: String get() = committed.toString() + (composing ?: "")

        companion object {
            fun defaultFor(type: Class<*>): Any? = when (type) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                Long::class.javaPrimitiveType -> 0L
                Float::class.javaPrimitiveType -> 0f
                Double::class.javaPrimitiveType -> 0.0
                Short::class.javaPrimitiveType -> 0.toShort()
                Byte::class.javaPrimitiveType -> 0.toByte()
                Char::class.javaPrimitiveType -> '\u0000'
                else -> null
            }
        }
    }

    private val neverCalledCaller = VoiceAiCaller { _, _, _ ->
        throw AssertionError("should not call AI")
    }

    @Before
    fun setUp() {
        VoiceUndoLedger.clearAll()
    }

    @After
    fun tearDown() {
        VoiceUndoLedger.clearAll()
    }

    /** 等本作用域内 VoiceToAi 起的请求协程跑完（单飞旗标随之复位）。 */
    private suspend fun awaitVoiceAi(scope: CoroutineScope) {
        scope.coroutineContext[Job]?.children?.forEach { it.join() }
    }

    private fun testScope() = CoroutineScope(Dispatchers.Unconfined + Job())

    // ---- decide：三档发送时机 ----

    @Test
    fun decide_armedMode_sendsToCurrentMode() {
        val decision = VoiceToAi.decide("你好世界", VoiceToAiSettings(), armedModes)
        assertEquals(VoiceToAi.Decision.Send(mode, "你好世界"), decision)
    }

    @Test
    fun decide_whenArmedWithoutMode_commitsOnly() {
        val decision = VoiceToAi.decide("你好世界", VoiceToAiSettings(), noModesWithDefault)
        assertEquals(VoiceToAi.Decision.CommitOnly, decision)
    }

    @Test
    fun decide_alwaysWithoutMode_sendsToDefaultMode() {
        val settings = VoiceToAiSettings(sendMode = VoiceToAiPrefs.SEND_ALWAYS)
        val decision = VoiceToAi.decide("你好世界", settings, noModesWithDefault)
        assertEquals(VoiceToAi.Decision.Send(defaultMode, "你好世界"), decision)
    }

    @Test
    fun decide_alwaysWithoutDefaultMode_commitsOnly() {
        val settings = VoiceToAiSettings(sendMode = VoiceToAiPrefs.SEND_ALWAYS)
        val decision = VoiceToAi.decide("你好世界", settings, noModes)
        assertEquals(VoiceToAi.Decision.CommitOnly, decision)
    }

    @Test
    fun decide_neverEvenWhenArmed_commitsOnly() {
        val settings = VoiceToAiSettings(sendMode = VoiceToAiPrefs.SEND_NEVER)
        val decision = VoiceToAi.decide("你好世界", settings, armedModes)
        assertEquals(VoiceToAi.Decision.CommitOnly, decision)
    }

    @Test
    fun decide_tooShort_commitsOnly_boundaryTwoSends() {
        val settings = VoiceToAiSettings(minChars = 2)
        assertEquals(
            VoiceToAi.Decision.CommitOnly,
            VoiceToAi.decide("嗯", settings, armedModes),
        )
        assertEquals(
            VoiceToAi.Decision.Send(mode, "你好"),
            VoiceToAi.decide("你好", settings, armedModes),
        )
    }

    @Test
    fun decide_tooLong_truncatesToMaxChars() {
        val settings = VoiceToAiSettings(maxChars = 500)
        val long = "啊".repeat(600)
        val decision = VoiceToAi.decide(long, settings, armedModes)
        assertEquals(VoiceToAi.Decision.Send(mode, "啊".repeat(500)), decision)
    }

    @Test
    fun decide_empty_commitsOnly() {
        assertEquals(
            VoiceToAi.Decision.CommitOnly,
            VoiceToAi.decide("   ", VoiceToAiSettings(), armedModes),
        )
    }

    // ---- stackPrompt：纠错提示词叠加 ----

    @Test
    fun stackPrompt_stacksFixBeforeModePrompt() {
        val settings = VoiceToAiSettings(fixPrompt = "先纠错。")
        assertEquals(
            "先纠错。\n\n请处理下面文本：",
            VoiceToAi.stackPrompt(mode, settings),
        )
    }

    @Test
    fun stackPrompt_disabled_returnsModePromptOnly() {
        val settings = VoiceToAiSettings(stackFixPrompt = false, fixPrompt = "先纠错。")
        assertEquals("请处理下面文本：", VoiceToAi.stackPrompt(mode, settings))
    }

    @Test
    fun stackPrompt_blankFix_returnsModePromptOnly() {
        val settings = VoiceToAiSettings(fixPrompt = "   ")
        assertEquals("请处理下面文本：", VoiceToAi.stackPrompt(mode, settings))
    }

    @Test
    fun stackPrompt_blankModePrompt_returnsFixOnly() {
        val blankMode = VoiceAiMode("ai;", "AI", "   ")
        assertEquals("先纠错。", VoiceToAi.stackPrompt(blankMode, VoiceToAiSettings(fixPrompt = "先纠错。")))
    }

    // ---- handleFinal：只上屏＋账本 ----

    @Test
    fun handleFinal_commitOnly_commitsAndRecordsLedger() = runBlocking {
        val fake = FakeIc("前面。")
        val scope = testScope()
        val sent = VoiceToAi.handleFinal(
            ic = fake.ic,
            text = "你好世界",
            settings = VoiceToAiSettings(),
            modeSource = noModesWithDefault,
            caller = neverCalledCaller,
            scope = scope,
            mainDispatcher = Dispatchers.Unconfined,
        )
        assertFalse(sent)
        assertEquals("前面。你好世界", fake.text)
        // 原文进回退账本：一次撤销整段删掉（退格上滑／#undo 同一账本）。
        assertTrue(VoiceUndoLedger.tryUndo(fake.ic))
        assertEquals("前面。", fake.text)
    }

    @Test
    fun handleFinal_empty_clearsComposing() = runBlocking {
        val fake = FakeIc("前面。")
        fake.ic.setComposingText("草稿", 1)
        val scope = testScope()
        val sent = VoiceToAi.handleFinal(
            ic = fake.ic,
            text = "   ",
            settings = VoiceToAiSettings(),
            modeSource = armedModes,
            caller = neverCalledCaller,
            scope = scope,
            mainDispatcher = Dispatchers.Unconfined,
        )
        assertFalse(sent)
        assertEquals("前面。", fake.text)
        assertEquals(null, fake.composing)
    }

    // ---- handleFinal：发 AI 成功 ----

    @Test
    fun handleFinal_sendSuccess_appendsResultAndRecordsBoth() = runBlocking {
        val fake = FakeIc("前面。")
        val scope = testScope()
        val toasts = mutableListOf<String>()
        val sent = VoiceToAi.handleFinal(
            ic = fake.ic,
            text = "你好世界",
            settings = VoiceToAiSettings(),
            modeSource = armedModes,
            caller = VoiceAiCaller { _, _, _ -> Result.success("处理结果") },
            scope = scope,
            mainDispatcher = Dispatchers.Unconfined,
            showToast = { toasts += it },
        )
        assertTrue(sent)
        awaitVoiceAi(scope)
        assertEquals("前面。你好世界处理结果", fake.text)
        assertTrue(toasts.any { it.contains("AI") && it.contains("处理中") })
        // 原文＋结果连续两段：一次撤销全删。
        assertTrue(VoiceUndoLedger.tryUndo(fake.ic))
        assertEquals("前面。", fake.text)
    }

    @Test
    fun handleFinal_sendSuccess_withoutCommitSource_keepsOnlyResult() = runBlocking {
        val fake = FakeIc("前面。")
        fake.ic.setComposingText("你好世界", 1)
        val scope = testScope()
        val settings = VoiceToAiSettings(commitSource = false)
        val sent = VoiceToAi.handleFinal(
            ic = fake.ic,
            text = "你好世界",
            settings = settings,
            modeSource = armedModes,
            caller = VoiceAiCaller { _, _, _ -> Result.success("处理结果") },
            scope = scope,
            mainDispatcher = Dispatchers.Unconfined,
        )
        assertTrue(sent)
        // 不同时上屏：组字态已清，屏上只剩前缀；结果回来追加。
        // （不中断言中间态：请求回填跑在 IO 线程，可能抢在断言前完成。）
        awaitVoiceAi(scope)
        assertEquals("前面。处理结果", fake.text)
        // 账本只有结果一段：撤销删结果，不动原文（原文没上屏）。
        assertTrue(VoiceUndoLedger.tryUndo(fake.ic))
        assertEquals("前面。", fake.text)
    }

    @Test
    fun handleFinal_sendSuccess_emptyResult_keepsSource() = runBlocking {
        val fake = FakeIc("前面。")
        val scope = testScope()
        val sent = VoiceToAi.handleFinal(
            ic = fake.ic,
            text = "你好世界",
            settings = VoiceToAiSettings(),
            modeSource = armedModes,
            caller = VoiceAiCaller { _, _, _ -> Result.success("") },
            scope = scope,
            mainDispatcher = Dispatchers.Unconfined,
        )
        assertTrue(sent)
        awaitVoiceAi(scope)
        assertEquals("前面。你好世界", fake.text)
    }

    // ---- handleFinal：发 AI 失败 ----

    @Test
    fun handleFinal_sendFailure_commitOnFail_restoresSourceOnce() = runBlocking {
        val fake = FakeIc("前面。")
        fake.ic.setComposingText("你好世界", 1)
        val scope = testScope()
        val settings = VoiceToAiSettings(commitSource = false, commitOnFail = true)
        val sent = VoiceToAi.handleFinal(
            ic = fake.ic,
            text = "你好世界",
            settings = settings,
            modeSource = armedModes,
            caller = VoiceAiCaller { _, _, _ -> Result.failure(IllegalStateException("boom")) },
            scope = scope,
            mainDispatcher = Dispatchers.Unconfined,
        )
        assertTrue(sent)
        // （不中断言中间态：请求回填跑在 IO 线程，可能抢在断言前完成。）
        awaitVoiceAi(scope)
        // 失败补一遍原文（原文之前没上屏）。
        assertEquals("前面。你好世界", fake.text)
        assertTrue(VoiceUndoLedger.tryUndo(fake.ic))
        assertEquals("前面。", fake.text)
    }

    @Test
    fun handleFinal_sendFailure_commitSourceAlreadyOnScreen_noDuplicate() = runBlocking {
        val fake = FakeIc("前面。")
        val scope = testScope()
        val settings = VoiceToAiSettings(commitSource = true, commitOnFail = true)
        val sent = VoiceToAi.handleFinal(
            ic = fake.ic,
            text = "你好世界",
            settings = settings,
            modeSource = armedModes,
            caller = VoiceAiCaller { _, _, _ -> Result.failure(IllegalStateException("boom")) },
            scope = scope,
            mainDispatcher = Dispatchers.Unconfined,
        )
        assertTrue(sent)
        awaitVoiceAi(scope)
        // 原文已在屏上：失败不再补第二遍。
        assertEquals("前面。你好世界", fake.text)
    }

    @Test
    fun handleFinal_sendFailure_noCommitOnFail_leavesNothing() = runBlocking {
        val fake = FakeIc("前面。")
        fake.ic.setComposingText("你好世界", 1)
        val scope = testScope()
        val settings = VoiceToAiSettings(commitSource = false, commitOnFail = false)
        val sent = VoiceToAi.handleFinal(
            ic = fake.ic,
            text = "你好世界",
            settings = settings,
            modeSource = armedModes,
            caller = VoiceAiCaller { _, _, _ -> Result.failure(IllegalStateException("boom")) },
            scope = scope,
            mainDispatcher = Dispatchers.Unconfined,
        )
        assertTrue(sent)
        awaitVoiceAi(scope)
        assertEquals("前面。", fake.text)
        assertFalse(VoiceUndoLedger.tryUndo(fake.ic))
    }

    // ---- handleFinal：单飞与换框 ----

    @Test
    fun handleFinal_secondWhileInFlight_fallsBackToCommitOnly() = runBlocking {
        val deferred = CompletableDeferred<Result<String>>()
        val caller = VoiceAiCaller { _, _, _ -> deferred.await() }
        val fake = FakeIc()
        val scope = testScope()
        val toasts = mutableListOf<String>()
        val first = VoiceToAi.handleFinal(
            ic = fake.ic,
            text = "第一句",
            settings = VoiceToAiSettings(),
            modeSource = armedModes,
            caller = caller,
            scope = scope,
            mainDispatcher = Dispatchers.Unconfined,
            showToast = { toasts += it },
        )
        assertTrue(first)
        val second = VoiceToAi.handleFinal(
            ic = fake.ic,
            text = "第二句",
            settings = VoiceToAiSettings(),
            modeSource = armedModes,
            caller = caller,
            scope = scope,
            mainDispatcher = Dispatchers.Unconfined,
            showToast = { toasts += it },
        )
        assertFalse(second)
        assertTrue(toasts.any { it.contains("正在处理上一条") })
        assertEquals("第一句第二句", fake.text)
        deferred.complete(Result.success("第一句结果"))
        awaitVoiceAi(scope)
        assertEquals("第一句第二句第一句结果", fake.text)
    }

    @Test
    fun handleFinal_editorChanged_dropsResult() = runBlocking {
        val fake = FakeIc("前面。")
        val scope = testScope()
        val sent = VoiceToAi.handleFinal(
            ic = fake.ic,
            text = "你好世界",
            settings = VoiceToAiSettings(),
            modeSource = armedModes,
            caller = VoiceAiCaller { _, _, _ -> Result.success("处理结果") },
            scope = scope,
            mainDispatcher = Dispatchers.Unconfined,
            isEditorCurrent = { false },
        )
        assertTrue(sent)
        awaitVoiceAi(scope)
        // 换框：结果丢弃，只剩原文。
        assertEquals("前面。你好世界", fake.text)
    }

    // ---- 动作名接线：出厂空格长按＝voice_to_ai，旧皮肤 voice_input 仍是纯语音 ----

    @Test
    fun skinMapping_voiceToAi_mapsToVoiceToAiAction() {
        assertEquals(
            KeyboardAction.VoiceToAiAction(),
            KeyActionMapping.toRuntime(SkinAction.Command(WhitelistAction.VOICE_TO_AI)),
        )
    }

    @Test
    fun skinMapping_voiceInputStillMapsToPlainVoiceInput() {
        // 旧主题兼容：绑 voice_input 的皮肤仍是纯语音录音，不交 AI。
        assertEquals(
            KeyboardAction.VoiceInputAction(),
            KeyActionMapping.toRuntime(SkinAction.Command(WhitelistAction.VOICE_INPUT)),
        )
    }

    @Test
    fun skinActionNames_areDistinct() {
        assertEquals("voice_to_ai", WhitelistAction.VOICE_TO_AI.formatName)
        assertEquals("voice_input", WhitelistAction.VOICE_INPUT.formatName)
    }
}
