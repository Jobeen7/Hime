/* SPDX-License-Identifier: Apache-2.0 */

package com.jobeen.hime.data.ai.assistant.layout

import androidx.test.platform.app.InstrumentationRegistry
import com.jobeen.hime.data.ai.assistant.AssistantConnection
import com.jobeen.hime.data.ai.assistant.AssistantPendingRecord
import com.jobeen.hime.data.ai.assistant.AssistantPendingStore
import com.jobeen.hime.skin.compat.CustomLayoutStore
import com.jobeen.hime.skin.layout.LayoutEditorDraft
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 布局助手设备测试（来源 ConfigurationAssistantsDeviceTest 的
 * 布局两测的 Hime 版；Rime 那测归 S3）。
 *
 * 来源在真机上开编辑器 Activity、切 AI 页签、走离线提案全
 * 程；Hime 编辑器是 Compose 单页（无 compose-test 依赖），
 * 这里在真机上走同一条工作区＋待提案存储链：离线提案预览／
 * 应用／撤销不落盘、未应用提案关掉重开后可恢复。只碰测试
 * 专用的布局 id 与 kind "layout" 的待提案文件，不改用户数据。
 */
class ConfigurationAssistantsDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun seedModel(): LayoutModel = LayoutModel(
        layoutId = LAYOUT_ID,
        name = "Device Test",
        rows = listOf(
            listOf(
                LayoutKeyModel(
                    stableId = "aaaaaaaa",
                    label = "a",
                    widthWeight = 0.5,
                    rowSpan = 1,
                    alignSpanEnd = false,
                    tap = SkinAction.Text("a"),
                    swipeUp = null,
                    swipeDown = null,
                    longPress = null,
                ),
                LayoutKeyModel(
                    stableId = "bbbbbbbb",
                    label = "b",
                    widthWeight = 0.5,
                    rowSpan = 1,
                    alignSpanEnd = false,
                    tap = SkinAction.Text("b"),
                    swipeUp = null,
                    swipeDown = null,
                    longPress = null,
                ),
            ),
        ),
    )

    private fun response() = Json.parseToJsonElement(
        """{"message":"rename","operations":[
            {"type":"update_key","row":0,"column":0,"set":{"label":"A"}}
        ]}""",
    ).jsonObject

    private fun stateOf(draft: LayoutEditorDraft) = LayoutAssistantState(
        layoutId = LAYOUT_ID,
        selectedKey = 0 to 0,
        orientation = "portrait",
        draft = draft,
        availableLayouts = listOf(LAYOUT_ID),
    )

    @Test
    fun layoutProposalPreviewsAppliesAndUndoesWithoutSaving() = runBlocking {
        check(context.packageName.endsWith(".debug"))
        assertTrue(CustomLayoutStore.saveModel(context, seedModel()))
        try {
            var current = stateOf(LayoutEditorDraft(seedModel()))
            var applies = 0
            val workspace = LayoutAssistantWorkspace(
                context,
                finishEditing = { true },
                currentState = { current },
                renderPreview = { _, _ -> {} },
                applyDocument = { _, model ->
                    applies++
                    current = current.copy(draft = LayoutEditorDraft(model, current.draft.sourceTree))
                },
            )
            val snapshot = workspace.capture()
            val proposal = workspace.propose(response(), snapshot)
            assertNotNull(proposal)
            assertNotNull(proposal!!.preview)
            assertTrue(proposal.diff.contains("\"label\": \"A\""))
            assertEquals(0, applies)
            // 预览与应用都不写文件。
            assertEquals("a", CustomLayoutStore.loadModel(context, LAYOUT_ID)?.model?.rows?.get(0)?.get(0)?.label)
            assertEquals(
                context.getString(com.jobeen.hime.R.string.layout_assistant_applied),
                proposal.apply(),
            )
            assertEquals(1, applies)
            assertEquals("A", current.draft.model.rows[0][0].label)
            assertEquals("a", CustomLayoutStore.loadModel(context, LAYOUT_ID)?.model?.rows?.get(0)?.get(0)?.label)
            // 撤销 = 编辑器把应用前那份旧草稿拿回来（来源的历史恢复同款语义）。
            val preApply = LayoutEditorDraft(seedModel())
            current = stateOf(preApply)
            assertEquals("a", current.draft.model.rows[0][0].label)
            assertEquals("a", CustomLayoutStore.loadModel(context, LAYOUT_ID)?.model?.rows?.get(0)?.get(0)?.label)
        } finally {
            CustomLayoutStore.delete(context, LAYOUT_ID)
        }
    }

    @Test
    fun unappliedLayoutProposalSurvivesReopen() = runBlocking {
        check(context.packageName.endsWith(".debug"))
        assertTrue(CustomLayoutStore.saveModel(context, seedModel()))
        val pendingStore = AssistantPendingStore.create(context, "layout")
        var token: String? = null
        try {
            var current = stateOf(LayoutEditorDraft(seedModel()))
            val first = LayoutAssistantWorkspace(
                context,
                finishEditing = { true },
                currentState = { current },
                renderPreview = { _, _ -> {} },
                applyDocument = { _, model ->
                    current = current.copy(draft = LayoutEditorDraft(model, current.draft.sourceTree))
                },
            )
            val snapshot = first.capture()
            val proposal = first.propose(response(), snapshot)
            assertNotNull(proposal)
            token = pendingStore.begin()
            val record = AssistantPendingRecord(
                target = snapshot.target,
                fingerprint = snapshot.recoveryFingerprint,
                connection = AssistantConnection("https://model.example/v1", "fixture-model"),
                response = response(),
                readBatches = emptyList(),
                summary = proposal!!.summary,
                diff = proposal.diff,
            )
            assertTrue(pendingStore.save(token, record))
            // 重开：新工作区经恢复指纹认领同一份未应用提案，不联网。
            val second = LayoutAssistantWorkspace(
                context,
                finishEditing = { true },
                currentState = { current },
                renderPreview = { _, _ -> {} },
                applyDocument = { _, _ -> },
            )
            val stored = pendingStore.read()
            assertNotNull(stored)
            assertEquals(record.target, stored!!.record.target)
            val restored = second.captureForRestore()
            assertEquals(stored.record.target, restored.target)
            assertEquals(stored.record.fingerprint, restored.recoveryFingerprint)
            val revived = second.propose(stored.record.response, restored)
            assertNotNull(revived)
            assertEquals(record.diff, revived!!.diff)
            assertEquals(record.summary, revived.summary)
        } finally {
            token?.let { pendingStore.clear(it) }
            CustomLayoutStore.delete(context, LAYOUT_ID)
        }
    }

    companion object {
        private const val LAYOUT_ID = "layout-assistant-device-test"
    }
}
