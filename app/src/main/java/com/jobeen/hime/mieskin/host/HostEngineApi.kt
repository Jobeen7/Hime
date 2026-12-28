package com.jobeen.hime.mieskin.host

import android.view.KeyEvent
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.mieskin.hostcore.CandidateProto
import com.jobeen.hime.mieskin.hostcore.CompositionProto
import com.jobeen.hime.mieskin.hostcore.KeyModifiers
import com.jobeen.hime.mieskin.hostcore.KeyValue
import com.jobeen.hime.mieskin.hostcore.RimeApi
import com.jobeen.hime.mieskin.hostcore.RimeMessage
import com.jobeen.hime.mieskin.hostcore.RimeSchema
import com.jobeen.hime.mieskin.hostcore.SchemaItem
import com.jobeen.hime.mieskin.hostcore.StatusProto
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Host implementation of the transplanted RimeApi surface, backed by
 * Hime's engine through SkinHost callbacks/state. Key presses become
 * Hime KeyboardActions; candidates/schema/options are fed by the
 * keyboard window. This is the interface adaptation layer.
 */
class HostEngineApi : RimeApi {
    private val flow = MutableSharedFlow<RimeMessage<*>>(extraBufferCapacity = 64)
    override val messageFlow: SharedFlow<RimeMessage<*>> = flow
    override val isReady: Boolean = true
    override val schemaCached: RimeSchema get() = RimeSchema(SkinHost.schemaId)
    override val statusCached: StatusProto
        get() = StatusProto(
            schemaId = SkinHost.schemaId,
            schemaName = SkinHost.schemaName,
            isDisabled = false,
            isComposing = SkinHost.composing.isNotEmpty() || SkinHost.candidates.isNotEmpty(),
            isAsciiMode = SkinHost.asciiMode,
        )
    override val compositionCached: CompositionProto
        get() = CompositionProto(SkinHost.composing)
    override val hasMenu: Boolean get() = SkinHost.candidates.isNotEmpty()
    override val paging: Boolean = true

    fun emit(message: RimeMessage<*>) { flow.tryEmit(message) }

    override suspend fun isEmpty(): Boolean =
        SkinHost.composing.isEmpty() && SkinHost.candidates.isEmpty()
    override suspend fun deploy() = Unit
    override suspend fun updateConfig() = Unit
    override suspend fun deployThemeConfig(themeId: String, force: Boolean): Boolean = true
    override suspend fun syncUserData(): Boolean = false

    override suspend fun processKey(value: Int, modifiers: UInt, isVirtual: Boolean): Boolean {
        val shift = KeyModifiers(modifiers).shift
        val action: KeyboardAction = when {
            value == KeyEvent.KEYCODE_DEL -> KeyboardAction.BackspaceAction
            value == KeyEvent.KEYCODE_SPACE -> KeyboardAction.SpaceAction
            value == KeyEvent.KEYCODE_ENTER -> KeyboardAction.ReturnAction()
            value in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z ||
                value in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 ->
                KeyboardAction.KeyCodeAction(value)
            value in 0x20..0x7e -> {
                val mapped = com.jobeen.hime.mieskin.hostcore.RimeKeyMapping
                    .valToKeyCode(value)
                if (mapped != KeyEvent.KEYCODE_UNKNOWN) {
                    KeyboardAction.KeyCodeAction(mapped)
                } else {
                    KeyboardAction.CommitAction(value.toChar().toString())
                }
            }
            else -> KeyboardAction.AppKeyEventAction(value, shift = shift)
        }
        SkinHost.dispatch(action)
        return true
    }

    override suspend fun processKey(
        value: KeyValue,
        modifiers: KeyModifiers,
        isVirtual: Boolean,
    ): Boolean = processKey(value.keyCode, modifiers.modifiers, isVirtual)

    override suspend fun simulateKeySequence(sequence: String): Boolean {
        SkinHost.dispatch(KeyboardAction.KeySequenceAction(sequence))
        return true
    }

    override suspend fun selectCandidate(idx: Int, global: Boolean): Boolean {
        SkinHost.onCandidateIndex?.invoke(idx)
        return true
    }

    override suspend fun deleteCandidate(idx: Int, global: Boolean): Boolean = false
    override suspend fun customizeCandidate(
        idx: Int, text: String, global: Boolean, action: String, value: String,
    ): Boolean = false

    override suspend fun changeCandidatePage(backward: Boolean): Boolean {
        SkinHost.dispatch(KeyboardAction.PageCandidatesAction(backward))
        return true
    }

    override suspend fun moveCursorPos(position: Int) = Unit
    override suspend fun availableSchemata(): Array<SchemaItem> =
        SkinHost.schemas.toTypedArray()
    override suspend fun enabledSchemata(): Array<SchemaItem> =
        SkinHost.schemas.toTypedArray()
    override suspend fun setEnabledSchemata(schemaIds: Array<String>): Boolean = false
    override suspend fun selectedSchemata(): Array<SchemaItem> =
        SkinHost.schemas.toTypedArray()
    override suspend fun selectedSchemaId(): String = SkinHost.schemaId
    override suspend fun selectSchema(schemaId: String): Boolean {
        SkinHost.onSelectSchema?.invoke(schemaId)
        return true
    }
    override suspend fun currentSchema(): RimeSchema = RimeSchema(SkinHost.schemaId)
    override suspend fun commitComposition(): Boolean {
        SkinHost.dispatch(KeyboardAction.SpaceAction)
        return true
    }
    override suspend fun commitLiteralText(text: String) {
        SkinHost.onCommitText?.invoke(text)
    }
    override suspend fun completeSentence(
        data: RimeMessage.SentenceCompletionMessage.Data,
    ) = Unit
    override suspend fun clearComposition() {
        SkinHost.dispatch(KeyboardAction.ClearAction)
    }
    override suspend fun getRawInput(): String = SkinHost.composing
    override suspend fun setRuntimeOption(option: String, value: Boolean) {
        SkinHost.onToggleOption?.invoke(option, value)
    }
    override suspend fun getRuntimeOption(option: String): Boolean =
        SkinHost.options[option] ?: false
    override suspend fun setNullInputType(value: Boolean) = Unit
    override suspend fun getCandidates(
        startIndex: Int,
        limit: Int,
    ): Array<CandidateProto> =
        SkinHost.candidates.drop(startIndex).take(limit).toTypedArray()
    override suspend fun setCandidatePagingMode(enabled: Boolean) = Unit
}
