package com.jobeen.hime.mieskin.host

import android.content.Context
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.mieskin.hostcore.CandidateProto
import com.jobeen.hime.mieskin.hostcore.SchemaItem

/**
 * Host registry: the transplanted skin system talks to Hime through
 * here. KeyboardWindowView feeds state (candidates/schema/options)
 * and receives actions; nothing in mieskin touches Hime internals
 * except through this object and SkinInputMethodService wrapper.
 */
object SkinHost {
    @Volatile var appContext: Context? = null
    @Volatile var onAction: ((KeyboardAction) -> Unit)? = null
    @Volatile var onCandidateIndex: ((Int) -> Unit)? = null
    @Volatile var onCommitText: ((String) -> Unit)? = null
    @Volatile var onSelectSchema: ((String) -> Unit)? = null
    @Volatile var onToggleOption: ((String, Boolean) -> Unit)? = null
    @Volatile var onOpenSettings: ((String) -> Unit)? = null
    @Volatile var onShowMenu: (() -> Unit)? = null
    @Volatile var onHideKeyboard: (() -> Unit)? = null
    @Volatile var onVoice: (() -> Unit)? = null

    @Volatile var candidates: List<CandidateProto> = emptyList()
    @Volatile var highlighted: Int = 0
    @Volatile var hasNextPage: Boolean = false
    @Volatile var hasPrevPage: Boolean = false
    @Volatile var composing: String = ""
    @Volatile var schemaId: String = ""
    @Volatile var schemaName: String = ""
    @Volatile var schemas: List<SchemaItem> = emptyList()
    @Volatile var options: Map<String, Boolean> = emptyMap()
    @Volatile var asciiMode: Boolean = false
    /** schemaId -> switches (name to states) fed by host. */
    @Volatile var schemaSwitches: Map<String, List<Pair<String, List<String>>>> = emptyMap()
    @Volatile var alphabet: String = "abcdefghijklmnopqrstuvwxyz"

    fun dispatch(action: KeyboardAction) { onAction?.invoke(action) }

    fun configString(configId: String, key: String): String? {
        // switches/@i/name | switches/@i/states/@j | speller/alphabet
        if (key == "speller/alphabet") return alphabet
        val parts = key.split("/")
        if (parts.size >= 3 && parts[0] == "switches") {
            val idx = parts[1].removePrefix("@").toIntOrNull() ?: return null
            val sw = schemaSwitches[configId]?.getOrNull(idx)
                ?: schemaSwitches.values.firstOrNull()?.getOrNull(idx) ?: return null
            return when {
                parts[2] == "name" -> sw.first
                parts[2] == "states" && parts.size >= 4 ->
                    sw.second.getOrNull(parts[3].removePrefix("@").toIntOrNull() ?: -1)
                parts[2] == "options" && parts.size >= 4 ->
                    sw.second.getOrNull(parts[3].removePrefix("@").toIntOrNull() ?: -1)
                else -> null
            }
        }
        return null
    }

    fun configInt(configId: String, key: String): Int? =
        if (key.endsWith("/reset")) -1 else null

    fun configListSize(configId: String, key: String): Int {
        val parts = key.split("/")
        return when {
            key == "switches" ->
                (schemaSwitches[configId] ?: schemaSwitches.values.firstOrNull())?.size ?: 0
            parts.size == 3 && parts[0] == "switches" && (parts[2] == "states" || parts[2] == "options") -> {
                val idx = parts[1].removePrefix("@").toIntOrNull() ?: return 0
                val sw = schemaSwitches[configId]?.getOrNull(idx)
                    ?: schemaSwitches.values.firstOrNull()?.getOrNull(idx)
                sw?.second?.size ?: 0
            }
            else -> 0
        }
    }

    fun configSetBool(configId: String, key: String, value: Boolean) = Unit
}
