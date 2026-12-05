/* SPDX-License-Identifier: Apache-2.0 */

package com.jobeen.hime.data.ai.assistant.layout

import com.jobeen.hime.R
import com.jobeen.hime.skin.layout.LayoutEditorDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 布局助手预览测试（来源 LayoutAssistantViewportTest 的 Hime 版）。
 *
 * 来源是 Robolectric 的 View 视口测试（页签滚动、预览画布、
 * 键盘渲染）；Hime 编辑器与面板都是 Compose，视口滚动由
 * Compose 负责，这里改测预览契约本身：提案带改前／改后预览、
 * 审阅差异只含改动字段附近的行、含转义字符的标签不造假 hunk。
 */
class LayoutAssistantViewportTest {

    private fun strings(id: Int): String = when (id) {
        R.string.layout_assistant_proposal -> "proposal"
        R.string.layout_assistant_applied -> "applied"
        R.string.layout_assistant_stale -> "stale"
        R.string.layout_assistant_no_changes -> "no-changes"
        R.string.layout_assistant_finish_key -> "finish"
        R.string.layout_assistant_unavailable -> "unavailable"
        R.string.layout_assistant_context_large -> "too-large"
        else -> "string:$id"
    }

    private fun workspace(current: () -> LayoutAssistantState): LayoutAssistantWorkspace =
        LayoutAssistantWorkspace(
            strings = ::strings,
            finishEditing = { true },
            currentState = current,
            renderPreview = { _, _ -> {} },
            applyDocument = { _, _ -> },
            currentJsApps = { LayoutAssistantJsAppCatalog(emptyList()) { true } },
            assetText = { null },
            assetList = { emptyList() },
            mainDispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.Unconfined,
            defaultDispatcher = Dispatchers.Unconfined,
        )

    private fun initial(): LayoutAssistantState = LayoutAssistantState(
        layoutId = "test-layout",
        selectedKey = 0 to 0,
        orientation = "portrait",
        draft = LayoutEditorDraft(twoRowModel()),
        availableLayouts = listOf("test-layout"),
    )

    private fun changedJsonLines(diff: String) = diff.lines().filter {
        (it.startsWith('-') && !it.startsWith("--- ")) || (it.startsWith('+') && !it.startsWith("+++ "))
    }

    @Test
    fun proposalCarriesABeforeAfterPreviewAndASparseDiff() = runBlocking {
        var current = initial()
        val ws = workspace { current }
        val snapshot = ws.capture()
        val proposal = ws.propose(
            opJson(
                """{"message":"rename","operations":[
                    {"type":"update_key","row":0,"column":0,"set":{"label":"A"}}
                ]}""",
            ),
            snapshot,
        )
        assertNotNull(proposal)
        assertNotNull(proposal!!.preview)
        assertTrue(proposal.diff.startsWith("--- before.json\n+++ after.json\n@@ "))
        val changed = changedJsonLines(proposal.diff)
        // 只改 label 一行（及派生的 text 行）：差异不含其它键。
        assertTrue(changed.isNotEmpty())
        assertTrue(changed.all { it.contains("\"label\"") || it.contains("\"text\"") })
        assertTrue(changed.any { it.startsWith('-') && it.contains("\"label\": \"a\"") })
        assertTrue(changed.any { it.startsWith('+') && it.contains("\"label\": \"A\"") })
    }

    @Test
    fun escapedLabelsStayOnOneJsonDiffLineAndCannotCreateFakeHunks() = runBlocking {
        var current = initial()
        val ws = workspace { current }
        val snapshot = ws.capture()
        val proposal = ws.propose(
            opJson(
                """{"message":"escape","operations":[
                    {"type":"update_key","row":0,"column":0,"set":{"label":"a\nb\\u2028c"}}
                ]}""",
            ),
            snapshot,
        )
        assertNotNull(proposal)
        val changed = changedJsonLines(proposal!!.diff)
        assertEquals(2, changed.size)
        assertTrue(changed.single { it.startsWith('+') }.contains("\\n"))
        assertTrue(changed.none { it.contains('\n') })
    }

    @Test
    fun heightOnlyChangeKeepsRowLinesOutOfTheDiff() = runBlocking {
        var current = initial()
        val ws = workspace { current }
        val snapshot = ws.capture()
        val proposal = ws.propose(
            opJson(
                """{"message":"taller","operations":[
                    {"type":"set_height","orientation":"portrait","value":150}
                ]}""",
            ),
            snapshot,
        )
        assertNotNull(proposal)
        val changed = changedJsonLines(proposal!!.diff)
        assertEquals(2, changed.size)
        assertTrue(changed.all { it.contains("heightPercent") })
    }
}
