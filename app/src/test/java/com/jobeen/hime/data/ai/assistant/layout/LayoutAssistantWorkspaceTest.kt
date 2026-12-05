/* SPDX-License-Identifier: Apache-2.0 */

package com.jobeen.hime.data.ai.assistant.layout

import com.jobeen.hime.R
import com.jobeen.hime.data.merge.JsPluginApp
import com.jobeen.hime.data.merge.JsPluginCatalog
import com.jobeen.hime.skin.layout.LayoutEditorDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 布局助手工作区测试（来源 LayoutAssistantWorkspaceTest 的 Hime 版）。
 *
 * 来源用 Robolectric＋主线程泵；Hime 单测无 Robolectric，故
 * 工作区把调度器与资产读口做成可注入参数（生产走主构造的
 * Context 入口），这里用 Unconfined 调度器＋假目录直测同一
 * 批状态机口径：预览不碰实时草稿、应用一次一撤销步、失活
 * 判定、目录变化吊销、恢复不冲编辑器。
 */
class LayoutAssistantWorkspaceTest {

    private fun strings(id: Int): String = when (id) {
        R.string.layout_assistant_finish_key -> "finish"
        R.string.layout_assistant_unavailable -> "unavailable"
        R.string.layout_assistant_stale -> "stale"
        R.string.layout_assistant_context_large -> "too-large"
        R.string.layout_assistant_no_changes -> "no-changes"
        R.string.layout_assistant_proposal -> "proposal"
        R.string.layout_assistant_applied -> "applied"
        else -> "string:$id"
    }

    private fun initial(): LayoutAssistantState = LayoutAssistantState(
        layoutId = "test-layout",
        selectedKey = 0 to 0,
        orientation = "portrait",
        draft = LayoutEditorDraft(twoRowModel()),
        availableLayouts = listOf("test-layout"),
    )

    private inner class Harness(
        var current: LayoutAssistantState = initial(),
        var finishEditingResult: Boolean = true,
        var catalog: LayoutAssistantJsAppCatalog = LayoutAssistantJsAppCatalog(emptyList()) { true },
        var assets: Map<String, String> = emptyMap(),
        var renders: Int = 0,
        var applies: Int = 0,
    ) {
        val workspace = LayoutAssistantWorkspace(
            strings = ::strings,
            finishEditing = { finishEditingResult },
            currentState = { current },
            renderPreview = { _, _ -> renders++; {} },
            applyDocument = { _, model ->
                applies++
                current = current.copy(draft = LayoutEditorDraft(model, current.draft.sourceTree))
            },
            currentJsApps = { catalog },
            assetText = { assets[it] },
            assetList = { path ->
                assets.keys.filter { it.startsWith("$path/") }.map { it.removePrefix("$path/") }
            },
            mainDispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.Unconfined,
            defaultDispatcher = Dispatchers.Unconfined,
        )
    }

    private fun response() = opJson(
        """{"message":"update action","operations":[
            {"type":"update_key","row":0,"column":0,"set":{"tap":{"kind":"text","value":"new action"}}}
        ]}""",
    )

    private fun changedJsonLines(diff: String) = diff.lines().filter {
        (it.startsWith('-') && !it.startsWith("--- ")) || (it.startsWith('+') && !it.startsWith("+++ "))
    }

    @Test
    fun previewKeepsLiveDraftUntouchedAndExplicitApplyCreatesOneUndoStep() = runBlocking {
        val h = Harness()
        val baseline = h.current
        val snapshot = h.workspace.capture()
        val proposal = h.workspace.propose(response(), snapshot)!!
        assertEquals(1, h.renders)
        assertEquals(0, h.applies)
        assertEquals(baseline.draft.model, h.current.draft.model)
        assertEquals("proposal", proposal.summary)
        assertTrue(proposal.diff.startsWith("--- before.json\n+++ after.json\n@@ "))
        assertTrue(changedJsonLines(proposal.diff).any { it.startsWith('-') && it.contains("\"value\": \"a\"") })
        assertTrue(changedJsonLines(proposal.diff).any { it.startsWith('+') && it.contains("\"value\": \"new action\"") })
        assertEquals("applied", proposal.apply())
        assertEquals(1, h.applies)
        assertEquals("new action", (h.current.draft.model.rows[0][0].tap as com.jobeen.hime.skin.model.SkinAction.Text).value)
        assertFalse(h.workspace.isCurrent(snapshot))
        assertTrue(runCatching { proposal.apply() }.isFailure)
        assertEquals(1, h.applies)
    }

    @Test
    fun sparseReviewOnlyIncludesChangedJsonFields() = runBlocking {
        val h = Harness()
        val snapshot = h.workspace.capture()
        val proposal = h.workspace.propose(
            opJson(
                """{"message":"rename","operations":[
                    {"type":"update_key","row":1,"column":0,"set":{"label":"C"}}
                ]}""",
            ),
            snapshot,
        )!!
        val changed = changedJsonLines(proposal.diff)
        assertTrue(changed.isNotEmpty())
        assertTrue(changed.all { it.contains("\"label\"") || it.contains("\"text\"") })
        assertFalse(changed.any { it.contains("\"heightPercent\"") })
    }

    @Test
    fun heightReviewComparesHeightPercent() = runBlocking {
        val h = Harness()
        val snapshot = h.workspace.capture()
        val proposal = h.workspace.propose(
            opJson(
                """{"message":"taller","operations":[
                    {"type":"set_height","orientation":"portrait","value":150}
                ]}""",
            ),
            snapshot,
        )!!
        assertTrue(changedJsonLines(proposal.diff).any { it.startsWith('-') && it.contains("\"heightPercent\": null") })
        assertTrue(changedJsonLines(proposal.diff).any { it.startsWith('+') && it.contains("\"heightPercent\": 150") })
    }

    @Test
    fun targetAndDocumentChangesRejectOldProposalsEvenIfTheSourceLaterReturns() = runBlocking {
        val h = Harness()
        val source = h.current
        val snapshot = h.workspace.capture()
        val proposal = h.workspace.propose(response(), snapshot)!!
        h.current = source.copy(selectedKey = 1 to 0)
        assertTrue(h.workspace.invalidateIfChanged())
        assertTrue(runCatching { proposal.apply() }.isFailure)
        h.current = source
        assertTrue(runCatching { proposal.apply() }.isFailure)
        assertEquals(0, h.applies)
    }

    @Test
    fun exactUndoAllowsTheSameDetachedCandidateAgainAndRejectsConsecutiveApply() = runBlocking {
        val h = Harness()
        val source = h.current
        val snapshot = h.workspace.capture()
        val proposal = h.workspace.propose(response(), snapshot)!!
        assertEquals("applied", proposal.apply())
        // 编辑器撤销把草稿恢复到应用前：同一份提案可再应用一次。
        h.current = source
        assertTrue(proposal.canReapply?.invoke() == true)
        assertEquals("applied", proposal.apply())
        assertEquals(2, h.applies)
        assertTrue(runCatching { proposal.apply() }.isFailure)
        assertEquals(2, h.applies)
    }

    @Test
    fun historyMayRestoreTheSelectionClearedByThisApplyOnlyAtTheCompleteSource() = runBlocking {
        val h = Harness()
        val source = h.current
        val snapshot = h.workspace.capture()
        val proposal = h.workspace.propose(response(), snapshot)!!
        proposal.apply()
        h.current = source
        assertNotNull(h.workspace.sourceForHistoryRestore())
        assertEquals(0 to 0, h.workspace.sourceForHistoryRestore()?.selectedKey)
        h.current = source.copy(selectedKey = 1 to 0)
        assertNull(h.workspace.sourceForHistoryRestore())
    }

    @Test
    fun anotherDraftEditRejectsTheReviewedCandidateUntilTheEntireSourceReturns() = runBlocking {
        val h = Harness()
        val source = h.current
        val snapshot = h.workspace.capture()
        val proposal = h.workspace.propose(response(), snapshot)!!
        h.current = source.copy(draft = LayoutEditorDraft(source.draft.model.copy(name = "Edited")))
        assertTrue(runCatching { proposal.apply() }.isFailure)
        h.current = source
        assertEquals("applied", proposal.apply())
    }

    @Test
    fun switchingAnyTargetContextPermanentlyRevokesTheLastCandidate() = runBlocking {
        val h = Harness()
        val source = h.current
        val snapshot = h.workspace.capture()
        val proposal = h.workspace.propose(response(), snapshot)!!
        h.current = source.copy(selectedKey = 1 to 0)
        assertTrue(h.workspace.invalidateIfChanged())
        assertFalse(h.workspace.hasCurrentTarget())
        h.current = source
        assertTrue(runCatching { proposal.apply() }.isFailure)
    }

    @Test
    fun restoringDoesNotFlushAnInspectorAndOnlyItsEphemeralSelectionIsExcludedFromTheRecoveryFingerprint() = runBlocking {
        val h = Harness(finishEditingResult = false)
        // 恢复不要求先完成按键编辑。
        val restored = h.workspace.captureForRestore()
        val selected = h.current
        val unselected = selected.copy(selectedKey = null)
        assertEquals(unselected.fingerprint(), restored.recoveryFingerprint)
        assertNotEquals(selected.fingerprint(), restored.recoveryFingerprint)
        // 正常捕获仍要求先完成编辑。
        try {
            h.workspace.capture()
            fail("capture with unfinished editing must fail")
        } catch (_: IllegalStateException) {
        }
    }

    @Test
    fun invalidOrUnavailableInlineDraftCannotBeCapturedAndBadProposalNeverRenders() = runBlocking {
        val h = Harness(finishEditingResult = false)
        assertTrue(runCatching { h.workspace.capture() }.isFailure)
        h.finishEditingResult = true
        val snapshot = h.workspace.capture()
        // 无变化的提案直接拒绝，不渲染。
        assertTrue(
            runCatching {
                h.workspace.propose(
                    opJson(
                        """{"message":"noop","operations":[
                            {"type":"update_key","row":0,"column":0,"set":{"label":"a"}}
                        ]}""",
                    ),
                    snapshot,
                )
            }.isFailure,
        )
        assertEquals(0, h.renders)
        // 空操作也不渲染。
        assertNull(h.workspace.propose(opJson("""{"message":"nothing"}"""), snapshot))
        assertEquals(0, h.renders)
    }

    @Test
    fun currentAppActionsExposeOnlyStableIdsLabelsAndSourceHashes() = runBlocking {
        val spec = JsPluginCatalog.Spec(
            id = "formatter", label = "Text tools", version = "1",
            hosts = emptySet(), apps = listOf(JsPluginApp("format", "Format text", emptySet())),
            sourceName = "imported:formatter", importedAt = 0L,
        )
        val catalog = LayoutAssistantJsAppCatalog.capture(
            providers = { listOf(spec) },
            readScript = { "script-body" },
        )
        val h = Harness(catalog = catalog)
        val snapshot = h.workspace.capture()
        val actions = snapshot.context["jsAppActions"]!!.jsonArray
        assertEquals(1, actions.size)
        val action = actions[0].jsonObject
        assertEquals("js.format", action["id"]?.jsonPrimitive?.content)
        assertEquals("formatter", action["pluginId"]?.jsonPrimitive?.content)
        assertEquals("Format text", action["label"]?.jsonPrimitive?.content)
        assertTrue(action["sourceFingerprint"]?.jsonPrimitive?.content?.matches(Regex("[0-9a-f]{64}")) == true)
        assertFalse("script" in action)
    }

    @Test
    fun appCatalogChangesRejectReviewedApplyPermanently() = runBlocking {
        val spec = JsPluginCatalog.Spec(
            id = "formatter", label = "Text tools", version = "1",
            hosts = emptySet(), apps = listOf(JsPluginApp("format", "Format text", emptySet())),
            sourceName = "imported:formatter", importedAt = 0L,
        )
        var specs = listOf(spec)
        val catalog = { LayoutAssistantJsAppCatalog.capture(providers = { specs }, readScript = { "script-body" }) }
        val h = Harness(catalog = catalog())
        val snapshot = h.workspace.capture()
        val proposal = h.workspace.propose(response(), snapshot)!!
        specs = emptyList()
        h.catalog = catalog()
        assertTrue(runCatching { proposal.apply() }.isFailure)
        specs = listOf(spec)
        h.catalog = catalog()
        assertTrue(runCatching { proposal.apply() }.isFailure)
        assertEquals(0, h.applies)
    }

    @Test
    fun appCatalogChangesRejectContextReadsAndNewProposalsBeforeRendering() = runBlocking {
        val spec = JsPluginCatalog.Spec(
            id = "formatter", label = "Text tools", version = "1",
            hosts = emptySet(), apps = listOf(JsPluginApp("format", "Format text", emptySet())),
            sourceName = "imported:formatter", importedAt = 0L,
        )
        var specs = listOf(spec)
        val catalog = { LayoutAssistantJsAppCatalog.capture(providers = { specs }, readScript = { "script-body" }) }
        val h = Harness(catalog = catalog())
        val snapshot = h.workspace.capture()
        specs = emptyList()
        h.catalog = catalog()
        assertTrue(runCatching { h.workspace.read(opJson("""{"type":"context"}""").let { kotlinx.serialization.json.JsonArray(listOf(it)) }, snapshot) }.isFailure)
        assertTrue(runCatching { h.workspace.propose(response(), snapshot) }.isFailure)
        assertEquals(0, h.renders)
    }

    @Test
    fun earlierSlowCatalogCaptureCannotReplaceANewerSnapshot() = runBlocking {
        val h = Harness()
        val first = h.workspace.capture()
        h.current = h.current.copy(selectedKey = 1 to 0)
        val second = h.workspace.capture()
        assertTrue(runCatching { h.workspace.propose(response(), first) }.isFailure)
        assertNotNull(h.workspace.propose(response(), second))
    }

    @Test
    fun sourceSwitchDuringTheFinalEditorFlushCannotApply() = runBlocking {
        val h = Harness()
        val snapshot = h.workspace.capture()
        val proposal = h.workspace.propose(response(), snapshot)!!
        h.finishEditingResult = false
        assertTrue(runCatching { proposal.apply() }.isFailure)
        assertEquals(0, h.applies)
    }

    @Test
    fun systemPromptFallsBackToInlineSchemaWithoutBundledAssets() = runBlocking {
        val h = Harness()
        val prompt = h.workspace.systemPrompt()
        assertTrue(prompt.contains("update_key"))
        assertTrue(prompt.contains("switch_layout"))
        val bundled = Harness(
            assets = mapOf(
                "assistants/layout/system.md" to "SYSTEM",
                "assistants/layout/SKILL.md" to "SKILL",
                "assistants/layout/references/format.md" to "FORMAT",
                "assistants/layout/references/keys.md" to "KEYS",
                "assistants/layout/references/actions.md" to "ACTIONS",
            ),
        )
        val bundledPrompt = bundled.workspace.systemPrompt()
        assertTrue(bundledPrompt.contains("[Bundled document: system.md; chars=6]"))
        assertTrue(bundledPrompt.contains("SKILL"))
    }

    @Test
    fun readRequestsCannotTraverseTheFilesystem() = runBlocking {
        val h = Harness(
            assets = mapOf("assistants/layout/references/format.md" to "FORMAT"),
        )
        val snapshot = h.workspace.capture()
        assertTrue(
            runCatching {
                h.workspace.read(
                    kotlinx.serialization.json.JsonArray(
                        listOf(opJson("""{"type":"document","name":"../secret"}""")),
                    ),
                    snapshot,
                )
            }.isFailure,
        )
        assertTrue(
            runCatching {
                h.workspace.read(
                    kotlinx.serialization.json.JsonArray(
                        listOf(opJson("""{"type":"document","name":"format"}""")),
                    ),
                    snapshot,
                )
            }.isSuccess,
        )
    }
}
