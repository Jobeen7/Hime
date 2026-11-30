// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jobeen.hime.ui.screen.LayoutEditScreen
import com.jobeen.hime.ui.screen.LayoutEditorScreen

/**
 * 自定义布局编辑器页宿主（F06）：列表与单布局编辑在同一
 * Activity 内切换（与键盘设置页的分类内导航同款，不另起
 * Activity）；返回键先回列表，再退出。
 */
class LayoutEditorActivity : ImeActivity() {
    private var editingId by mutableStateOf<String?>(null)

    @Composable
    override fun Content() {
        val editing = editingId
        BackHandler(enabled = editing != null) { editingId = null }
        if (editing == null) {
            LayoutEditorScreen(
                onBack = { finish() },
                onEdit = { editingId = it },
            )
        } else {
            LayoutEditScreen(
                layoutId = editing,
                onBack = { editingId = null },
            )
        }
    }
}
