/* SPDX-License-Identifier: Apache-2.0 */

package com.jobeen.hime.data.ai.assistant.layout

import android.content.Context
import androidx.compose.runtime.Composable
import com.jobeen.hime.R
import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.data.ai.assistant.AssistantProposal
import com.jobeen.hime.data.ai.assistant.AssistantSnapshot
import com.jobeen.hime.data.ai.assistant.AssistantUnifiedDiff
import com.jobeen.hime.data.ai.assistant.AssistantWorkspace
import com.jobeen.hime.data.merge.BundledJsApps
import com.jobeen.hime.data.merge.JsPluginCatalog
import com.jobeen.hime.data.merge.JsPluginStore
import com.jobeen.hime.skin.layout.LayoutEditorDraft
import com.jobeen.hime.skin.layout.LayoutModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 一条可绑定的 JS 工具栏应用：命令即工具栏既有命令 `js.<appId>`。 */
data class LayoutAssistantJsAppAction(
    val id: String,
    val pluginId: String,
    val appId: String,
    val label: String,
    val pluginLabel: String,
    val sourceFingerprint: String,
) {
    fun json(): JsonObject = buildJsonObject {
        put("id", id); put("pluginId", pluginId); put("appId", appId)
        put("label", label); put("pluginLabel", pluginLabel); put("sourceFingerprint", sourceFingerprint)
    }
}

/**
 * JS 应用目录（来源 JsApp 目录的 Hime 版）。
 *
 * 来源按语音插件 Spec（JsVoiceProviders）取应用；Hime 的同一
 * 批插件走 [JsPluginCatalog.Spec]（已导入＋内置预设已并好），
 * 脚本由 [JsPluginStore]／[BundledJsApps] 读。安全口径与来源
 * 相同：只有脚本可读、应用 id 全局唯一的条目才进目录；指纹含
 * 脚本 SHA-256，身份检查不重读脚本；id 撞车（两插件同 appId）
 * 的条目直接丢弃，绝不授权一次含糊的绑定。
 *
 * 注意：目录只出现在上下文与失活判定里——Hime 键动作没有调
 * JS 工具栏应用的一路（见 [LayoutAssistantPatch]），补丁不接
 * 受 app 动作；目录存在的意义是让模型知道有哪些工具栏应用、
 * 以及插件集变化时提案失活。
 */
class LayoutAssistantJsAppCatalog(
    val actions: List<LayoutAssistantJsAppAction>,
    val isCurrent: () -> Boolean,
) {
    companion object {
        fun capture(
            providers: () -> List<JsPluginCatalog.Spec> = { JsPluginCatalog.cached() },
            readScript: (JsPluginCatalog.Spec) -> String? = { null },
        ): LayoutAssistantJsAppCatalog {
            val specs = providers().toList()
            val actions = specs.flatMap { spec ->
                val apps = spec.apps.map { app -> app.command to app }
                if (apps.isEmpty()) return@flatMap emptyList()
                val script = readScript(spec)?.takeIf { it.isNotBlank() } ?: return@flatMap emptyList()
                val fingerprint = DigestUtil.sha256Hex(
                    buildJsonObject {
                        put("source", spec.sourceName); put("script", DigestUtil.sha256Hex(script.toByteArray(Charsets.UTF_8)))
                        put("id", spec.id); put("label", spec.label); put("version", spec.version)
                        put("hosts", JsonArray(spec.hosts.sorted().map(::JsonPrimitive)))
                        put("apps", JsonArray(spec.apps.sortedBy { it.id }.map { it.toJson() }))
                    }.toString().toByteArray(Charsets.UTF_8),
                )
                apps.map { (id, app) ->
                    LayoutAssistantJsAppAction(id, spec.id, app.id, app.label, spec.label, fingerprint)
                }
            }.sortedBy { it.id }
            // 含糊的目录绝不能授权一次新的绑定。
            val unique = actions.groupBy { it.id }.filterValues { it.size == 1 }.values.map { it.single() }
            return LayoutAssistantJsAppCatalog(unique) { specs == providers() }
        }
    }
}

/** 编辑器在某一刻的脱离快照：草稿是值，选键与朝向只影响上下文。 */
data class LayoutAssistantState(
    val layoutId: String,
    val selectedKey: Pair<Int, Int>?,
    val orientation: String,
    val draft: LayoutEditorDraft,
    val availableLayouts: List<String> = emptyList(),
) {
    fun sameSource(other: LayoutAssistantState?): Boolean {
        if (other == null) return false
        return layoutId == other.layoutId && selectedKey == other.selectedKey &&
            orientation == other.orientation && draft.model == other.draft.model &&
            draft.sourceTree == other.draft.sourceTree
    }

    fun sameTarget(other: LayoutAssistantState?): Boolean {
        if (other == null) return false
        return copy(draft = other.draft).sameSource(other)
    }

    fun context(jsAppActions: List<LayoutAssistantJsAppAction> = emptyList()): JsonObject {
        val tree = LayoutAssistantPatch.toJson(draft.model, draft.sourceTree)
        return buildJsonObject {
            put("jsAppActions", JsonArray(jsAppActions.map { it.json() }))
            put("layoutId", layoutId)
            put("name", draft.model.name)
            put("rows", tree["rows"] ?: JsonNull)
            put("heightPercent", draft.model.heightPercent?.let(::JsonPrimitive) ?: JsonNull)
            put("selectedKey", selectedKey?.let { (row, column) ->
                buildJsonObject { put("row", row); put("column", column) }
            } ?: JsonNull)
            put("orientation", orientation)
            put("availableLayouts", JsonArray(availableLayouts.sorted().map(::JsonPrimitive)))
        }
    }

    /** SHA-256：整份草稿（含 sourceTree 未知节点）＋可用 JS 应用。 */
    fun fingerprint(jsAppActions: List<LayoutAssistantJsAppAction> = emptyList()): String {
        val full = buildJsonObject {
            put("context", context(jsAppActions))
            put("tree", LayoutAssistantPatch.toJson(draft.model, draft.sourceTree))
            put("availableLayouts", JsonArray(availableLayouts.sorted().map(::JsonPrimitive)))
        }
        fun canonical(value: JsonElement): JsonElement = when (value) {
            is JsonObject -> JsonObject(value.toSortedMap().mapValues { canonical(it.value) })
            is JsonArray -> JsonArray(value.map(::canonical))
            else -> value
        }
        return DigestUtil.sha256Hex(canonical(full).toString().toByteArray(Charsets.UTF_8))
    }
}

/**
 * 布局助手工作区：实现 S1 的同一 [AssistantWorkspace] 契约，
 * 不另起对话层（kind "layout"，历史与待提案按 kind 分开存）。
 *
 * 编辑器拥有实时数据：本类只留脱离的、不可变的源草稿快照；
 * 提案是脱离的预览，只有用户在面板里明确点“应用”后，[apply]
 * 才把结果写回编辑器草稿（文件仍由编辑器保存按钮写）。
 * 撤销不经过这里：编辑器在应用前留一份旧草稿，面板的撤销
 * 按钮经 [AssistantConversationState.setUndoAction] 调回它
 * （来源的编辑器历史管线不移植；语音／打字账本是输入连接上
 * 的文本段账本，装不下布局草稿，故也不复用）。
 */
class LayoutAssistantWorkspace(
    private val strings: (Int) -> String,
    private val finishEditing: () -> Boolean,
    private val currentState: () -> LayoutAssistantState?,
    private val renderPreview: (LayoutAssistantState, LayoutModel) -> (@Composable () -> Unit),
    private val applyDocument: (LayoutAssistantState, LayoutModel) -> Unit,
    private val currentJsApps: () -> LayoutAssistantJsAppCatalog = { LayoutAssistantJsAppCatalog(emptyList()) { true } },
    private val assetText: (String) -> String? = { null },
    private val assetList: (String) -> List<String> = { emptyList() },
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AssistantWorkspace {
    /**
     * 生产入口：文案走 Context 资源、资产走 Context assets、JS
     * 目录走已导入＋内置预设；单测走主构造（Hime 单测无 Robolectric，
     * 见 S1 的 AssistantConfigStoreTest 同款假实现口径）。
     */
    constructor(
        context: Context,
        finishEditing: () -> Boolean,
        currentState: () -> LayoutAssistantState?,
        renderPreview: (LayoutAssistantState, LayoutModel) -> (@Composable () -> Unit),
        applyDocument: (LayoutAssistantState, LayoutModel) -> Unit,
    ) : this(
        strings = context::getString,
        finishEditing = finishEditing,
        currentState = currentState,
        renderPreview = renderPreview,
        applyDocument = applyDocument,
        currentJsApps = {
            LayoutAssistantJsAppCatalog.capture(
                providers = { JsPluginCatalog.ensureLoaded(JsPluginStore(context.filesDir), context) },
                readScript = { spec ->
                    JsPluginStore(context.filesDir).readScript(spec.id)
                        ?: BundledJsApps.readScript(context, spec.id)
                },
            )
        },
        assetText = { path ->
            runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull()
        },
        assetList = { path -> context.assets.list(path).orEmpty().toList() },
    )
    override val kind = "layout"
    private data class Bound(val snapshot: AssistantSnapshot, val state: LayoutAssistantState, val jsApps: LayoutAssistantJsAppCatalog, val epoch: Long)
    private var bound: Bound? = null
    private var proposalEpoch = 0L
    private var appliedTarget: LayoutAssistantState? = null

    override suspend fun capture(): AssistantSnapshot = captureState(finishEdits = true)

    override suspend fun captureForRestore(): AssistantSnapshot = captureState(finishEdits = false)

    private suspend fun captureState(finishEdits: Boolean): AssistantSnapshot = withContext(mainDispatcher) {
        if (finishEdits) check(finishEditing()) { strings(R.string.layout_assistant_finish_key) }
        val state = checkNotNull(currentState()) { strings(R.string.layout_assistant_unavailable) }
        revoke()
        val epoch = proposalEpoch
        val jsApps = withContext(ioDispatcher) { currentJsApps() }
        check(epoch == proposalEpoch && state.sameSource(currentState()) && jsApps.isCurrent()) {
            strings(R.string.layout_assistant_stale)
        }
        val payload = state.context(jsApps.actions)
        require(payload.toString().length <= 256 * 1024) { strings(R.string.layout_assistant_context_large) }
        val snapshot = AssistantSnapshot(
            state.layoutId + " / " + state.draft.model.name,
            state.fingerprint(jsApps.actions), payload,
            recoveryFingerprint = state.copy(selectedKey = null).fingerprint(jsApps.actions),
        )
        bound = Bound(snapshot, state, jsApps, epoch)
        appliedTarget = null
        snapshot
    }

    private fun checked(snapshot: AssistantSnapshot): Bound = checkNotNull(bound?.takeIf { it.snapshot == snapshot }) {
        strings(R.string.layout_assistant_stale)
    }

    private fun revoke() {
        bound = null
        appliedTarget = null
        proposalEpoch++
    }

    private fun catalogIsCurrent(value: Bound): Boolean {
        if (bound !== value) return false
        if (value.jsApps.isCurrent()) return true
        revoke()
        return false
    }

    private suspend fun appsAreCurrent(value: Bound): Boolean {
        val current = withContext(ioDispatcher) { currentJsApps() }
        val matches = catalogIsCurrent(value) && current.isCurrent() && value.jsApps.actions == current.actions
        if (!matches && bound === value) revoke()
        return matches
    }

    private suspend fun requireCurrent(snapshot: AssistantSnapshot): Bound {
        val value = checked(snapshot)
        check(appsAreCurrent(value) && bound === value && value.state.sameSource(currentState())) {
            strings(R.string.layout_assistant_stale)
        }
        return value
    }

    override suspend fun isCurrent(snapshot: AssistantSnapshot): Boolean = withContext(mainDispatcher) {
        val value = bound?.takeIf { it.snapshot == snapshot } ?: return@withContext false
        appsAreCurrent(value) && bound === value && value.state.sameSource(currentState())
    }

    /** 草稿可经撤销回到这份精确基准；切换目标则永久失活。 */
    fun invalidateIfChanged(restoredHistory: Boolean = false): Boolean {
        val value = bound ?: return false
        val current = currentState()
        // 只有编辑器自己的同步历史恢复才能认领它自己的选键恢复。
        if (restoredHistory && value.state.sameSource(current)) appliedTarget = null
        if (!value.jsApps.isCurrent() || !(appliedTarget ?: value.state).sameTarget(current)) {
            revoke()
            return true
        }
        return !value.state.sameSource(current)
    }

    fun hasCurrentTarget(): Boolean =
        bound?.let { catalogIsCurrent(it) && (appliedTarget ?: it.state).sameTarget(currentState()) } == true

    /** 只读：恢复被应用清掉的选键时，用完整源草稿与目标双重核对。 */
    fun sourceForHistoryRestore(): LayoutAssistantState? {
        val value = bound ?: return null
        if (!catalogIsCurrent(value)) return null
        val expected = appliedTarget ?: return null
        val current = currentState() ?: return null
        return value.state.takeIf { expected.sameTarget(current) && it.copy(selectedKey = current.selectedKey).sameSource(current) }
    }

    override suspend fun systemPrompt(): String = withContext(ioDispatcher) {
        val paths = listOf("system.md", "SKILL.md", "references/format.md", "references/keys.md", "references/actions.md")
        val docs = paths.mapNotNull { name ->
            assetText("assistants/layout/$name")?.let { name to it }
        }
        // S4 资产未落地前用内置的操作提纲顶着，不让布局助手没法用；
        // 资产一到就读资产（与校验任务同一份来源）。
        if (docs.size == paths.size && docs.sumOf { it.second.length } <= 96 * 1024) {
            docs.joinToString("\n\n") { (name, text) -> "[Bundled document: $name; chars=${text.length}]\n$text" }
        } else {
            LAYOUT_SYSTEM_PROMPT
        }
    }

    override suspend fun read(requests: JsonArray, snapshot: AssistantSnapshot): JsonObject {
        withContext(mainDispatcher) { requireCurrent(snapshot) }
        require(requests.size in 1..4) { "Expected 1–4 read requests" }
        val capturedContext = withContext(mainDispatcher) { checked(snapshot).snapshot.context }
        val payload = withContext(ioDispatcher) {
            val documents = mapOf("skill" to "SKILL.md") +
                listOf("format", "keys", "actions", "configuration", "special-layouts", "troubleshooting", "verification", "sources")
                    .associateWith { "references/$it.md" }
            val examples = assetList("assistants/layout/examples")
                .filter { Regex("[A-Za-z0-9_.-]+[.]json").matches(it) }.toSet()
            var remaining = 64 * 1024
            JsonArray(requests.map { raw ->
                val req = raw as? JsonObject ?: error("A read request must be an object")
                val type = (req["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: error("Missing read type")
                require(req.keys.all { it == "type" || it == "name" }) { "Unknown read field" }
                if (type == "context") {
                    require(req.keys == setOf("type")) { "context has no parameters" }
                    buildJsonObject { put("type", "context"); put("context", capturedContext) }
                } else {
                    val name = (req["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: error("Missing document name")
                    val path = when (type) {
                        "document" -> documents[name] ?: error("Unknown layout document")
                        "example" -> {
                            require(name in examples) { "Unknown bundled example" }
                            "examples/$name"
                        }
                        else -> error("Unknown layout read type")
                    }
                    val text = assetText("assistants/layout/$path")
                        ?: error("Missing bundled layout document: $path")
                    val limit = minOf(32 * 1024, remaining).coerceAtLeast(0)
                    val excerpt = text.take(limit)
                    remaining -= excerpt.length
                    buildJsonObject {
                        put("type", type); put("name", name); put("text", excerpt)
                        put("totalChars", text.length); put("truncated", text.length > excerpt.length)
                    }
                }
            })
        }
        withContext(mainDispatcher) { requireCurrent(snapshot) }
        return buildJsonObject { put("results", payload) }
    }

    private fun reviewDocument(model: LayoutModel): String {
        val tree = LayoutAssistantPatch.toJson(model, null)
        val value = buildJsonObject {
            put("layoutId", model.layoutId)
            put("name", model.name)
            put("rows", tree["rows"] ?: JsonNull)
            put("heightPercent", model.heightPercent?.let(::JsonPrimitive) ?: JsonNull)
        }
        return AssistantUnifiedDiff.stableJson(value)
    }

    override suspend fun propose(response: JsonObject, snapshot: AssistantSnapshot): AssistantProposal? {
        val binding = withContext(mainDispatcher) { requireCurrent(snapshot) }
        val source = binding.state
        require(response.keys.all { it in setOf("message", "read", "operations") }) { "Unknown response field" }
        val operations = response["operations"] as? JsonArray
        require(response["operations"] == null || operations != null) { "operations must be an array" }
        if (operations.isNullOrEmpty()) return null
        val result = withContext(defaultDispatcher) {
            LayoutAssistantPatch.apply(source.draft.model, operations)
        }
        check(result.model != source.draft.model) { strings(R.string.layout_assistant_no_changes) }
        val reviewDiff = withContext(defaultDispatcher) {
            AssistantUnifiedDiff.diff(
                reviewDocument(source.draft.model),
                reviewDocument(result.model),
            )
        }
        val preview = withContext(mainDispatcher) {
            requireCurrent(snapshot)
            renderPreview(source, result.model)
        }
        return AssistantProposal(
            summary = strings(R.string.layout_assistant_proposal),
            diff = reviewDiff,
            preview = preview,
            canReapply = {
                withContext(mainDispatcher) { bound === binding && isCurrent(snapshot) }
            },
            apply = {
                withContext(mainDispatcher) {
                    requireCurrent(snapshot) // 最后一次主线程门禁前先在 IO 重读当前脚本集。
                    // 最后一次比对与单次恢复之间不许挂起。
                    check(finishEditing()) { strings(R.string.layout_assistant_finish_key) }
                    check(catalogIsCurrent(binding) && proposalEpoch == binding.epoch && source.sameSource(currentState())) {
                        strings(R.string.layout_assistant_stale)
                    }
                    applyDocument(source, result.model)
                    appliedTarget = currentState()
                    strings(R.string.layout_assistant_applied)
                }
            },
        )
    }

    companion object {
        /**
         * S4 布局 Skill 资产未落地时的内置操作提纲：只写补丁接受的
         * 操作与字段口径，不复述 Skill 全文；资产落地后 systemPrompt
         * 改读资产，这里不再用。
         */
        const val LAYOUT_SYSTEM_PROMPT = """
            You edit one Hime custom keyboard layout. Reply with exactly one JSON object; operations are proposals, never executed actions.
            Operations (1-64, each an object with "type"):
            - {"type":"update_key","row":0,"column":0,"set":{...},"remove":[...]}: change one key. set fields: "label" (text), "width" (0,1], "rowSpan" (int >= 1), "alignSpanEnd" (bool), "spanCol"/"spanColEnd" (ints, spanCol < spanColEnd), "landscapeWidthWeight" ((0,1] or null), "styleRef" (text or null), "tap"/"swipeUp"/"swipeDown" (action object or null), "longPress" (array of at most one action, or null). remove lists fields to clear: tap, swipeUp, swipeDown, longPress, landscapeWidthWeight, styleRef, spanCol, spanColEnd, alignSpanEnd, rowSpan.
            - {"type":"insert_key","row":0,"column":0,"key":{...}}: insert a new key; omit "width" to split the row evenly. A new key needs "tap" or a non-empty "label" (label defaults to typing its own text).
            - {"type":"delete_key","row":0,"column":0}, {"type":"move_key","fromRow":0,"fromColumn":0,"toRow":0,"toColumn":0}
            - {"type":"replace_row","row":0,"keys":[...]}, {"type":"insert_row","row":0,"keys":[...]}, {"type":"delete_row","row":0}, {"type":"replace_rows","rows":[[...]]}: each row needs 1-64 keys; keys keep their identity when replaced at the same position.
            - {"type":"set_height","orientation":"portrait","value":50-200 or null}: layout height percent; landscape height is not supported.
            Actions (one object per slot): {"kind":"text","value":"..."}; {"kind":"command","action":"<whitelist name>","value":"..."} (value only for commands that need one; "switch_layout" targets are built-in layout names or "custom:<layoutId>"; "open_url" needs an http(s) URL); {"kind":"rime_option","name":"..."}; {"kind":"snippet","template":"..."}; {"kind":"keyboard_type","type":"..."}; {"kind":"delay","ms":0-1000}; {"kind":"combine","actions":[...]} (1-64 parts); {"kind":"send_keys","keys":[{"code":<Android keycode 1-304>,"mods":["Control","Alt","Shift","Meta"]}]}; {"kind":"send_key_event","code":<1-304>,"ctrl":false,"shift":false,"alt":false,"meta":false}.
            Limits: at most 64 rows, 64 keys per row, 1024 keys total; each row's widths sum to at most 1.0; every key needs a tap action; longPress holds at most one action. Never invent fields, key types, layer targets, or app actions.
        """.trimIndent()
    }
}
