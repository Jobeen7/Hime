// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.jobeen.hime.R
import com.jobeen.hime.base.util.ToastUtil
import com.jobeen.hime.data.ai.assistant.AssistantConversationState
import com.jobeen.hime.data.ai.assistant.layout.LayoutAssistantState
import com.jobeen.hime.data.ai.assistant.layout.LayoutAssistantWorkspace
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.compat.CustomLayoutStore
import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.input.panel.AssistantConversationPanel
import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.icon.KeyIconResolver
import com.jobeen.hime.skin.layout.LayoutEditorDraft
import com.jobeen.hime.skin.layout.DraftHistory
import com.jobeen.hime.skin.layout.LayoutIssue
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.layout.withEqualWidths
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.PrismWideButton
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismRadio
import com.jobeen.hime.ui.theme.prism.GlassListCard
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 单布局可视化编辑器（F06）。
 *
 * 对应参考实现的单键盘编辑页（行卡片＋键条＋键编辑对话框＋
 * 底部实时预览）：改 label／宽度／动作后点保存，校验通过才
 * 落盘；行宽和 > 1.0 等问题逐条展示、拒绝保存，绝不静默丢键。
 * 预览与键盘用同一组行宽占比，所见即所得。
 *
 * 不做的事（网页编辑器是二期）：本页只做 App 内编辑；单键
 * 样式引用／覆盖（styleRef／styleOverrides）只随文件往返，
 * 不在本页编辑（归 E11 的覆盖层机制）。
 */
/** 编辑页通知：只存参数，文案在组合期用 stringResource 解析（lint 禁 LocalContext 读资源）。 */
private sealed interface EditNotice {
    data object NameEmpty : EditNotice
    data object HeightNotNumber : EditNotice
    data object HeightRange : EditNotice
    data object SaveFailed : EditNotice
    data class Blocked(val count: Int) : EditNotice
    data class Saved(val name: String, val activated: Boolean) : EditNotice
}

@Composable
fun LayoutEditScreen(layoutId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // G3-P2-1：草稿＋读入诊断＋自创布局表进 ViewModel——remember 在
    // Activity 重建（旋转）时即丢；nameText／heightText 是 String，
    // 改 rememberSaveable。路子照抄 N-P2-1 的 RimeAssistantViewModel。
    val activity = context as? ComponentActivity
    val editVm = remember(activity) {
        activity?.let { ViewModelProvider(it)[LayoutEditViewModel::class.java] }
            ?: LayoutEditViewModel()
    }
    var draft by editVm.draftState
    var loadIssues by editVm.loadIssuesState
    var customLayouts by editVm.customLayoutsState
    var loadError by remember { mutableStateOf<String?>(null) }
    // 组合期预取的文案（回调里只用这些 val，不直接读资源）。
    val msgLoadFailed = stringResource(R.string.layout_editor_load_failed, layoutId)
    var notice by remember { mutableStateOf<EditNotice?>(null) }
    var noticeSeq by remember { mutableStateOf(0) }
    val noticeText = when (val n = notice) {
        null -> null
        EditNotice.NameEmpty -> stringResource(R.string.layout_editor_name_empty)
        EditNotice.HeightNotNumber -> stringResource(R.string.layout_editor_height_not_number)
        EditNotice.HeightRange -> stringResource(R.string.layout_editor_height_range)
        EditNotice.SaveFailed -> stringResource(R.string.layout_editor_save_failed)
        is EditNotice.Blocked -> stringResource(R.string.layout_editor_save_blocked, n.count)
        is EditNotice.Saved -> if (n.activated) stringResource(R.string.layout_editor_saved_activated, n.name)
        else stringResource(R.string.layout_editor_saved, n.name)
    }
    // 保存成功才弹 Toast（与原行为一致：校验失败只在页内展示）。
    LaunchedEffect(noticeSeq) {
        if (noticeSeq > 0 && notice is EditNotice.Saved) {
            noticeText?.let { ToastUtil.showToast(context, it) }
        }
    }
    var issues by remember { mutableStateOf<List<LayoutIssue>>(emptyList()) }
    var editingKey by rememberSaveable { mutableStateOf<Pair<Int, Int>?>(null) }
    var editingAux by rememberSaveable { mutableStateOf<Int?>(null) }
    // 整页预览选中键（检查器对象）；编码进 rememberSaveable 防旋转丢失。
    var selectedCode by rememberSaveable { mutableStateOf<String?>(null) }
    val selected: LayoutPreviewSelection? = selectedCode?.let { code ->
        when {
            code.startsWith("aux:") -> code.removePrefix("aux:").toIntOrNull()
                ?.let { LayoutPreviewSelection.Aux(it) }
            code.startsWith("grid:") -> code.removePrefix("grid:").split(":")
                .takeIf { it.size == 2 }
                ?.let {
                    val row = it[0].toIntOrNull()
                    val col = it[1].toIntOrNull()
                    if (row != null && col != null) {
                        LayoutPreviewSelection.Grid(row, col)
                    } else {
                        null
                    }
                }
            else -> null
        }
    }
    fun selectKey(selection: LayoutPreviewSelection) {
        selectedCode = when (selection) {
            is LayoutPreviewSelection.Grid -> "grid:${selection.row}:${selection.column}"
            is LayoutPreviewSelection.Aux -> "aux:${selection.index}"
        }
    }
    // 预览配色与真机同一决议（当前生效主题/皮肤快照）。
    val previewScheme = remember { KeyboardColors.resolve(context) }
    var heightText by rememberSaveable { mutableStateOf("") }
    var nameText by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }

    // AI 助手（S2）：来源是 View 页签＋独立面板；Hime 编辑器是
    // Compose 单页，故用页内切换（助手页／编辑页）而不是 View 页签。
    // 撤销不走来源的编辑器历史管线：应用前留一份旧草稿，面板的
    // 撤销按钮经 setUndoAction 调回它（语音／打字账本是输入连接上
    // 的文本段账本，装不下布局草稿）。
    // 手动编辑撤销/重做全程历史（此前只有助手应用一步撤销）：
    // 草稿每次变化入栈（同模型不重复），撤销/重做写回草稿时
    // 以 applyingHistory 标记避免把恢复值当新编辑再入栈。
    val draftHistory = remember { DraftHistory<LayoutEditorDraft>() }
    var historyVersion by remember { mutableStateOf(0) }
    var applyingHistory by remember { mutableStateOf(false) }
    LaunchedEffect(draft) {
        val current = draft ?: return@LaunchedEffect
        if (applyingHistory) {
            applyingHistory = false
            return@LaunchedEffect
        }
        if (draftHistory.current?.model != current.model) {
            draftHistory.push(current)
            historyVersion++
        }
    }
    var showAssistant by remember { mutableStateOf(false) }
    var undoDraft by remember { mutableStateOf<LayoutEditorDraft?>(null) }
    var applyingAssistant by remember { mutableStateOf(false) }
    // 朝向经 LocalConfiguration 取（lint 禁经 Context 读 Configuration）；
    // rememberUpdatedState 让工作区闭包总读到最新值。
    val layoutOrientation by rememberUpdatedState(
        if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            "landscape"
        } else {
            "portrait"
        },
    )
    val msgUndone = stringResource(R.string.layout_assistant_undone)
    val layoutAssistantWorkspace = remember {
        LayoutAssistantWorkspace(
            context,
            finishEditing = { editingKey = null; true },
            currentState = {
                val current = draft ?: return@LayoutAssistantWorkspace null
                LayoutAssistantState(
                    layoutId = layoutId,
                    selectedKey = editingKey,
                    orientation = layoutOrientation,
                    draft = current,
                    availableLayouts = customLayouts.map { it.first },
                )
            },
            renderPreview = { source, candidate -> { LayoutAssistantPreview(source, candidate) } },
            applyDocument = { _, model ->
                applyingAssistant = true
                undoDraft = draft
                draft = draft?.let { LayoutEditorDraft(model, it.sourceTree) }
                    ?: LayoutEditorDraft(model)
                applyingAssistant = false
            },
        )
    }
    val layoutAssistantConversation = remember {
        AssistantConversationState.create(context, scope, layoutAssistantWorkspace)
    }
    LaunchedEffect(undoDraft) {
        layoutAssistantConversation.setUndoAction(
            canUndo = { undoDraft != null },
            undo = {
                withContext(Dispatchers.Main.immediate) {
                    val prev = undoDraft
                    if (prev != null) {
                        draft = prev
                        undoDraft = null
                        layoutAssistantWorkspace.sourceForHistoryRestore()?.selectedKey
                            ?.let { editingKey = it }
                    }
                }
                msgUndone
            },
        )
    }
    LaunchedEffect(draft, editingKey) {
        if (applyingAssistant) return@LaunchedEffect
        if (layoutAssistantWorkspace.invalidateIfChanged()) {
            if (layoutAssistantWorkspace.hasCurrentTarget()) {
                layoutAssistantConversation.refreshProposals()
            } else {
                layoutAssistantConversation.invalidateRequest()
            }
        }
    }

    LaunchedEffect(layoutId) {
        // G3-P2-1：旋转重建后本 effect 会重跑；同一 layoutId 已加载过
        // 就不再从盘重读，否则未保存的编辑会被盘上旧内容覆盖。
        if (editVm.isLoaded(layoutId)) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            CustomLayoutStore.loadModel(context, layoutId) to
                CustomLayoutStore.listIds(context).mapNotNull { id ->
                    CustomLayoutStore.loadModel(context, id)?.model?.let { id to it.name }
                }
        }
        val decoded = loaded.first
        if (decoded == null) {
            loadError = msgLoadFailed
        } else {
            editVm.setLoaded(
                layoutId,
                LayoutEditorDraft(decoded.model, decoded.sourceTree),
                decoded.issues,
                loaded.second.filter { it.first != layoutId },
            )
            heightText = decoded.model.heightPercent?.let { trimNumber(it) } ?: ""
            nameText = decoded.model.name
        }
    }

    fun save(activate: Boolean) {
        val current = draft ?: return
        if (nameText.trim().isEmpty()) {
            notice = EditNotice.NameEmpty
            return
        }
        val trimmed = heightText.trim()
        if (trimmed.isNotEmpty() && trimmed.toDoubleOrNull() == null) {
            notice = EditNotice.HeightNotNumber
            return
        }
        val renamed = current.rename(nameText.trim()) ?: run {
            notice = EditNotice.NameEmpty
            return
        }
        val withHeight = renamed.setHeightPercent(trimmed.toDoubleOrNull())
        if (withHeight == null) {
            notice = EditNotice.HeightRange
            return
        }
        val problems = withHeight.validate()
        if (problems.isNotEmpty()) {
            issues = problems
            notice = EditNotice.Blocked(problems.size)
            return
        }
        saving = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                CustomLayoutStore.saveModel(context, withHeight.model, withHeight.sourceTree)
            }
            saving = false
            if (!ok) {
                notice = EditNotice.SaveFailed
                return@launch
            }
            draft = withHeight
            issues = emptyList()
            if (activate) {
                KeyboardManager.Keyboard.setActiveCustomLayoutId(context, layoutId)
            }
            notice = EditNotice.Saved(withHeight.model.name, activate)
            noticeSeq++
        }
    }

    SettingsPageScaffold(
        title = draft?.model?.name ?: stringResource(R.string.layout_editor_title),
        onBack = onBack,
        actions = {
            PrismTextButton(
                text = stringResource(R.string.layout_editor_save),
                onClick = { save(false) },
                enabled = draft != null && !saving,
            )
        },
    ) {
        if (draft != null) {
            ScreenComponent.GroupCard {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // historyVersion 读取保证入栈/撤销后按钮可用态刷新。
                    if (historyVersion >= 0) {
                        PrismSmallButton(
                            text = stringResource(R.string.layout_editor_undo),
                            onClick = {
                                draftHistory.undo()?.let { restored ->
                                    applyingHistory = true
                                    draft = restored
                                    historyVersion++
                                }
                            },
                            enabled = draftHistory.canUndo,
                        )
                        PrismSmallButton(
                            text = stringResource(R.string.layout_editor_redo),
                            onClick = {
                                draftHistory.redo()?.let { restored ->
                                    applyingHistory = true
                                    draft = restored
                                    historyVersion++
                                }
                            },
                            enabled = draftHistory.canRedo,
                        )
                    }
                    PrismSmallButton(
                        text = stringResource(R.string.layout_assistant_tab),
                        onClick = {
                            if (showAssistant) {
                                showAssistant = false
                                layoutAssistantConversation.invalidateRequest()
                            } else {
                                showAssistant = true
                            }
                        },
                        enabled = draft != null,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        when {
            loadError != null -> {
                ScreenComponent.WarningCard { Text(loadError!!) }
            }
            draft == null -> {
                Text(stringResource(R.string.layout_editor_loading))
            }
            showAssistant -> {
                AssistantConversationPanel(
                    holder = layoutAssistantConversation,
                    onBack = {
                        showAssistant = false
                        layoutAssistantConversation.invalidateRequest()
                    },
                )
            }
            else -> {
                val model = draft!!.model
                if (noticeText != null) {
                    ScreenComponent.WarningCard { Text(noticeText) }
                    Spacer(Modifier.height(12.dp))
                }
                if (loadIssues.isNotEmpty()) {
                    ScreenComponent.WarningCard {
                        Column {
                            Text(stringResource(R.string.layout_editor_file_issues_title))
                            loadIssues.take(5).forEach {
                                Text("· " + stringResource(it.template, *it.args.toTypedArray()))
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (issues.isNotEmpty()) {
                    ScreenComponent.WarningCard {
                        Column {
                            Text(stringResource(R.string.layout_editor_save_blocked, issues.size))
                            issues.take(8).forEach { Text("· " + it.format(context.resources)) }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                // 整页真键盘预览：左栏+全部行同屏，点选进检查器。
                ScreenComponent.SettingsGroup(title = stringResource(R.string.layout_editor_preview)) {
                    LayoutFullPreview(
                        model = model,
                        scheme = previewScheme,
                        selected = selected,
                        onSelect = { selectKey(it) },
                    )
                }
                // 按键检查器：选中键的标签/宽度/动作摘要 + 编辑/移动/删除，
                // 编辑走既有键编辑对话框（不另造第二套编辑入口）。
                ScreenComponent.SettingsGroup(title = stringResource(R.string.layout_editor_inspector)) {
                    val inspectedKey = when (val sel = selected) {
                        is LayoutPreviewSelection.Grid ->
                            model.rows.getOrNull(sel.row)?.getOrNull(sel.column)
                        is LayoutPreviewSelection.Aux ->
                            model.auxBar?.keys?.getOrNull(sel.index)
                        null -> null
                    }
                    if (selected == null || inspectedKey == null) {
                        Text(stringResource(R.string.layout_editor_inspector_hint))
                    } else {
                        Text(
                            when (val sel = selected) {
                                is LayoutPreviewSelection.Grid -> stringResource(
                                    R.string.layout_editor_inspector_grid,
                                    sel.row + 1, sel.column + 1,
                                )
                                is LayoutPreviewSelection.Aux -> stringResource(
                                    R.string.layout_editor_inspector_aux, sel.index + 1,
                                )
                            } + " · " + inspectedKey.label.ifEmpty { "·" },
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.layout_editor_width) + " " +
                                trimNumber(inspectedKey.widthWeight) + " · " +
                                stringResource(R.string.layout_editor_tap) + " " +
                                describeAction(inspectedKey.tap.toEdit()),
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PrismSmallButton(
                                text = stringResource(R.string.layout_editor_edit_key),
                                onClick = {
                                    when (val sel = selected) {
                                        is LayoutPreviewSelection.Grid ->
                                            editingKey = sel.row to sel.column
                                        is LayoutPreviewSelection.Aux -> editingAux = sel.index
                                    }
                                },
                            )
                            when (val sel = selected) {
                                is LayoutPreviewSelection.Grid -> {
                                    PrismSmallButton(
                                        text = stringResource(R.string.layout_editor_move_left),
                                        onClick = {
                                            val moved = draft!!.moveKey(
                                                sel.row, sel.column, sel.column - 1,
                                            )
                                            if (moved != null) {
                                                draft = moved
                                                selectKey(
                                                    LayoutPreviewSelection.Grid(
                                                        sel.row, sel.column - 1,
                                                    ),
                                                )
                                            }
                                        },
                                        enabled = sel.column > 0,
                                    )
                                    PrismSmallButton(
                                        text = stringResource(R.string.layout_editor_move_right),
                                        onClick = {
                                            val moved = draft!!.moveKey(
                                                sel.row, sel.column, sel.column + 1,
                                            )
                                            if (moved != null) {
                                                draft = moved
                                                selectKey(
                                                    LayoutPreviewSelection.Grid(
                                                        sel.row, sel.column + 1,
                                                    ),
                                                )
                                            }
                                        },
                                        enabled = sel.column <
                                            (model.rows.getOrNull(sel.row)?.size ?: 0) - 1,
                                    )
                                    PrismSmallButton(
                                        text = stringResource(R.string.layout_editor_delete_key),
                                        onClick = {
                                            val removed = draft!!.removeKey(sel.row, sel.column)
                                                ?.withEqualWidths(sel.row)
                                            if (removed != null) {
                                                draft = removed
                                                selectedCode = null
                                            }
                                        },
                                        enabled = (model.rows.getOrNull(sel.row)?.size ?: 0) > 1,
                                    )
                                }
                                is LayoutPreviewSelection.Aux -> {
                                    PrismSmallButton(
                                        text = stringResource(R.string.layout_editor_move_up),
                                        onClick = {
                                            val moved = draft!!.moveAuxKey(sel.index, -1)
                                            if (moved != null) {
                                                draft = moved
                                                selectKey(
                                                    LayoutPreviewSelection.Aux(sel.index - 1),
                                                )
                                            }
                                        },
                                        enabled = sel.index > 0,
                                    )
                                    PrismSmallButton(
                                        text = stringResource(R.string.layout_editor_move_down),
                                        onClick = {
                                            val moved = draft!!.moveAuxKey(sel.index, 1)
                                            if (moved != null) {
                                                draft = moved
                                                selectKey(
                                                    LayoutPreviewSelection.Aux(sel.index + 1),
                                                )
                                            }
                                        },
                                        enabled = sel.index <
                                            (model.auxBar?.keys?.size ?: 0) - 1,
                                    )
                                    PrismSmallButton(
                                        text = stringResource(R.string.layout_editor_delete_key),
                                        onClick = {
                                            val removed = draft!!.removeAuxKey(sel.index)
                                            if (removed != null) {
                                                draft = removed
                                                selectedCode = null
                                            }
                                        },
                                        enabled = (model.auxBar?.keys?.size ?: 0) > 1,
                                    )
                                }
                            }
                        }
                    }
                }
                // 布局名与高度。
                ScreenComponent.SettingsGroup(title = stringResource(R.string.layout_editor_layout)) {
                    PrismTextField(
                        value = nameText,
                        onValueChange = { nameText = it },
                        label = { Text(stringResource(R.string.layout_editor_name_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    PrismTextField(
                        value = heightText,
                        onValueChange = { heightText = it },
                        label = { Text(stringResource(R.string.layout_editor_height_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.layout_editor_height_desc))
                }
                // 行卡片。
                // 安全：导入布局行/键数无上限时只渲染前若干行防组合爆炸
                // （草稿数据本身不截断，保存仍保留全量）。
                model.rows.take(MAX_RENDER_ROWS).forEachIndexed { rowIdx, row ->
                    val sum = row.sumOf { it.widthWeight }
                    ScreenComponent.SettingsGroup(
                        title = stringResource(R.string.layout_editor_row_title, rowIdx + 1) +
                            " · " + stringResource(R.string.layout_editor_row_sum, trimNumber(sum)),
                    ) {
                        // 行操作三个小胶囊：整宽按钮（primary=false）没有横向内边距、
                        // 也没有最小宽，塞进 Row 会缩成「贴字玻璃块」，换 PrismSmallButton。
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PrismSmallButton(
                                text = stringResource(R.string.layout_editor_move_up),
                                onClick = { draft = draft!!.moveRow(rowIdx, -1) ?: draft },
                                enabled = rowIdx > 0,
                            )
                            PrismSmallButton(
                                text = stringResource(R.string.layout_editor_move_down),
                                onClick = { draft = draft!!.moveRow(rowIdx, 1) ?: draft },
                                enabled = rowIdx < model.rows.size - 1,
                            )
                            PrismSmallButton(
                                text = stringResource(R.string.layout_editor_delete_row),
                                onClick = { draft = draft!!.removeRow(rowIdx) ?: draft },
                                enabled = model.rows.size > 1,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            row.take(MAX_RENDER_KEYS_PER_ROW).forEachIndexed { colIdx, key ->
                                PrismSmallButton(
                                    text = (key.label.ifEmpty { "·" }) +
                                            " " + trimNumber(key.widthWeight),
                                    onClick = { editingKey = rowIdx to colIdx },
                                )
                            }
                            PrismSmallButton(
                                text = stringResource(R.string.layout_editor_add_key),
                                onClick = {
                                    val added = draft!!.addKey(rowIdx)
                                    draft = added?.withEqualWidths(rowIdx) ?: draft
                                },
                            )
                        }
                        if (sum > 1.0 + 1e-6) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.layout_editor_row_over),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                PrismWideButton(
                    text = stringResource(R.string.layout_editor_add_row),
                    onClick = { draft = draft!!.addRow() },
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                PrismWideButton(
                    text = stringResource(R.string.layout_editor_save_activate),
                    onClick = { save(true) },
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.layout_editor_save_hint))
            }
        }
    }

    editingKey?.let { (rowIdx, colIdx) ->
        val key = draft?.model?.rows?.getOrNull(rowIdx)?.getOrNull(colIdx) ?: run {
            editingKey = null
            return@let
        }
        KeyEditorDialog(
            key = key,
            customLayouts = customLayouts,
            viewModel = editVm,
            onDismiss = { editVm.clearDialogActions(); editingKey = null },
            onConfirm = { updated ->
                val updatedDraft = draft!!.updateKey(rowIdx, colIdx, updated)
                if (updatedDraft != null) draft = updatedDraft
                editVm.clearDialogActions()
                editingKey = null
            },
            onDelete = {
                val updatedDraft = draft!!.removeKey(rowIdx, colIdx)?.withEqualWidths(rowIdx)
                if (updatedDraft != null) draft = updatedDraft
                editVm.clearDialogActions()
                editingKey = null
            },
            onMove = { delta ->
                val target = colIdx + delta
                val moved = draft!!.moveKey(rowIdx, colIdx, target)
                if (moved != null) {
                    draft = moved
                    editingKey = rowIdx to target
                }
            },
        )
    }

    editingAux?.let { auxIdx ->
        val key = draft?.model?.auxBar?.keys?.getOrNull(auxIdx) ?: run {
            editingAux = null
            return@let
        }
        KeyEditorDialog(
            key = key,
            customLayouts = customLayouts,
            viewModel = editVm,
            onDismiss = { editVm.clearDialogActions(); editingAux = null },
            onConfirm = { updated ->
                val updatedDraft = draft!!.updateAuxKey(auxIdx, updated)
                if (updatedDraft != null) draft = updatedDraft
                editVm.clearDialogActions()
                editingAux = null
            },
            onDelete = {
                val updatedDraft = draft!!.removeAuxKey(auxIdx)
                if (updatedDraft != null) {
                    draft = updatedDraft
                    selectedCode = null
                }
                editVm.clearDialogActions()
                editingAux = null
            },
            onMove = { delta ->
                val moved = draft!!.moveAuxKey(auxIdx, delta)
                if (moved != null) {
                    draft = moved
                    editingAux = auxIdx + delta
                    selectKey(LayoutPreviewSelection.Aux(auxIdx + delta))
                }
            },
        )
    }
}

/**
 * 编辑页的状态持有者（G3-P2-1）。
 *
 * 草稿＋读入诊断＋自创布局表活在 ViewModel 里，旋转（Activity 重建）
 * 不丢；只有进程死亡才从盘重读。nameText／heightText 是 String，走
 * rememberSaveable（见屏内）。[isLoaded] 是读入守门：旋转重建后
 * LaunchedEffect(layoutId) 会重跑，同一 layoutId 已加载过就不再从
 * 盘重读，否则未保存的编辑会被盘上旧内容覆盖；换布局或加载失败时
 * （draft 为 null）才重读。
 */
/** 键编辑对话框的动作编辑态（ActionEdit 不可进 Bundle，活在 ViewModel 里，旋转不丢）。 */
internal data class KeyDialogActions(
    val stableId: String,
    val tap: ActionEdit,
    val swipeUp: ActionEdit,
    val swipeDown: ActionEdit,
    val longPress: ActionEdit,
) {
    companion object {
        fun fromKey(key: LayoutKeyModel) = KeyDialogActions(
            stableId = key.stableId,
            tap = key.tap.toEdit(),
            swipeUp = key.swipeUp.toEdit(),
            swipeDown = key.swipeDown.toEdit(),
            longPress = key.longPress?.firstOrNull().toEdit() ?: ActionEdit.None,
        )
    }
}

internal class LayoutEditViewModel : ViewModel() {
    val draftState = mutableStateOf<LayoutEditorDraft?>(null)
    val dialogActionsState = mutableStateOf<KeyDialogActions?>(null)

    /** 取当前键的动作编辑态：已有同键草稿用草稿，否则按键的现值初始化（不写态）。 */
    fun dialogActionsFor(key: LayoutKeyModel): KeyDialogActions =
        dialogActionsState.value?.takeIf { it.stableId == key.stableId }
            ?: KeyDialogActions.fromKey(key)

    fun updateDialogActions(actions: KeyDialogActions) {
        dialogActionsState.value = actions
    }

    fun clearDialogActions() {
        dialogActionsState.value = null
    }
    val loadIssuesState = mutableStateOf<List<LayoutModelJson.LayoutDecodeIssue>>(emptyList())
    val customLayoutsState = mutableStateOf<List<Pair<String, String>>>(emptyList())
    private var loadedLayoutId: String? = null

    fun isLoaded(layoutId: String): Boolean =
        loadedLayoutId == layoutId && draftState.value != null

    fun setLoaded(
        layoutId: String,
        draft: LayoutEditorDraft,
        issues: List<LayoutModelJson.LayoutDecodeIssue>,
        layouts: List<Pair<String, String>>,
    ) {
        draftState.value = draft
        loadIssuesState.value = issues
        customLayoutsState.value = layouts
        loadedLayoutId = layoutId
    }
}

/** 布局预览行：编辑器实时预览与助手提案改前／改后共用同一组渲染。 */
@Composable
private fun LayoutPreviewRows(model: LayoutModel) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(prismColors.inset)
            .padding(8.dp),
    ) {
        model.rows.take(MAX_RENDER_ROWS).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                row.take(MAX_RENDER_KEYS_PER_ROW).forEach { key ->
                    Box(
                        modifier = Modifier
                            .weight(key.widthWeight.toFloat().coerceAtLeast(0.01f))
                            .height(44.dp)
                            .padding(1.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surface),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = key.label.ifEmpty { "·" },
                            style = prismType.footnote,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

/** 助手提案的改前／改后预览：与编辑器实时预览同一组渲染，不另起一套。 */
@Composable
private fun LayoutAssistantPreview(source: LayoutAssistantState, candidate: LayoutModel) {
    Column {
        Text(stringResource(R.string.layout_assistant_before))
        Spacer(Modifier.height(4.dp))
        LayoutPreviewRows(source.draft.model)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.layout_assistant_after))
        Spacer(Modifier.height(4.dp))
        LayoutPreviewRows(candidate)
    }
}

private fun trimNumber(v: Double): String {
    val s = "%.4f".format(v).trimEnd('0').trimEnd('.')
    return s.ifEmpty { "0" }
}

/** 对话框里的动作编辑态（点按／上滑／下滑／长按共用）。 */
internal sealed interface ActionEdit {
    data object None : ActionEdit
    data class Text(val value: String) : ActionEdit
    data class Command(val action: WhitelistAction, val value: String?) : ActionEdit
    data class RimeOption(val name: String) : ActionEdit
    data class Snippet(val template: String) : ActionEdit
    data class KeyboardType(val type: String) : ActionEdit
    /** 组合／按键序列／延时：编辑器不改，保存时原样保留。 */
    data class Unsupported(val original: SkinAction) : ActionEdit
}

private fun SkinAction?.toEdit(): ActionEdit = when (this) {
    null -> ActionEdit.None
    is SkinAction.Text -> ActionEdit.Text(value)
    is SkinAction.Command -> ActionEdit.Command(action, value)
    is SkinAction.RimeOption -> ActionEdit.RimeOption(name)
    is SkinAction.Snippet -> ActionEdit.Snippet(template)
    is SkinAction.KeyboardType -> ActionEdit.KeyboardType(type)
    else -> ActionEdit.Unsupported(this)
}

private fun ActionEdit.toAction(): SkinAction? = when (this) {
    ActionEdit.None -> null
    is ActionEdit.Text -> SkinAction.Text(value)
    is ActionEdit.Command -> SkinAction.Command(action, value)
    is ActionEdit.RimeOption -> SkinAction.RimeOption(name)
    is ActionEdit.Snippet -> SkinAction.Snippet(template)
    is ActionEdit.KeyboardType -> SkinAction.KeyboardType(type)
    is ActionEdit.Unsupported -> original
}

@Composable
private fun describeAction(edit: ActionEdit): String = when (edit) {
    ActionEdit.None -> stringResource(R.string.layout_editor_action_none)
    is ActionEdit.Text -> stringResource(R.string.layout_editor_action_text, edit.value)
    is ActionEdit.Command -> if (edit.value != null) {
        stringResource(
            R.string.layout_editor_action_command_value,
            edit.action.commandNameRes()?.let { stringResource(it) } ?: edit.action.formatName,
            edit.value,
        )
    } else {
        edit.action.commandNameRes()?.let { stringResource(it) } ?: edit.action.formatName
    }
    is ActionEdit.RimeOption -> stringResource(R.string.layout_editor_action_option, edit.name)
    is ActionEdit.Snippet -> stringResource(R.string.layout_editor_action_snippet)
    is ActionEdit.KeyboardType -> stringResource(R.string.layout_editor_action_keyboard_type, edit.type)
    is ActionEdit.Unsupported -> stringResource(R.string.layout_editor_action_unsupported)
}

@Composable
private fun KeyEditorDialog(
    key: LayoutKeyModel,
    customLayouts: List<Pair<String, String>>,
    viewModel: LayoutEditViewModel,
    onDismiss: () -> Unit,
    onConfirm: (LayoutKeyModel) -> Unit,
    onDelete: () -> Unit,
    onMove: (Int) -> Unit,
) {
    var label by rememberSaveable(key.stableId) { mutableStateOf(key.label) }
    var widthText by rememberSaveable(key.stableId) { mutableStateOf(trimNumber(key.widthWeight)) }
    var widthError by rememberSaveable(key.stableId) { mutableStateOf<String?>(null) }
    // 动作编辑态不可进 Bundle，活在 ViewModel 里（旋转不丢）；对话框只读
    // 快照、经 updateDialogActions 写回，关闭时由调用方 clearDialogActions。
    val dialogActions = viewModel.dialogActionsFor(key)
    val tap = dialogActions.tap
    val swipeUp = dialogActions.swipeUp
    val swipeDown = dialogActions.swipeDown
    val longPress = dialogActions.longPress
    val longPressNote = (key.longPress?.size ?: 0) > 1
    var picking by rememberSaveable(key.stableId) { mutableStateOf<String?>(null) }
    var iconSlot by rememberSaveable(key.stableId) { mutableStateOf(key.iconSlot) }
    // 组合期预取的文案（回调里只用这些 val，不直接读资源）。
    val widthRangeError = stringResource(R.string.layout_editor_width_range)

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (key.label.isEmpty()) stringResource(R.string.layout_editor_edit_key)
                else stringResource(R.string.layout_editor_edit_key_named, key.label),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                GlassListCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        PrismTextField(
                            value = label,
                            onValueChange = { label = it },
                            label = { Text(stringResource(R.string.layout_editor_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        PrismTextField(
                            value = widthText,
                            onValueChange = { widthText = it; widthError = null },
                            label = { Text(stringResource(R.string.layout_editor_width)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            isError = widthError != null,
                            supportingText = widthError?.let { { Text(it) } },
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.layout_editor_width_desc),
                            style = prismType.footnote,
                            color = prismColors.secondaryLabel,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                GlassListCard {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                        ActionField(stringResource(R.string.layout_editor_tap), tap) { picking = "tap" }
                        ScreenComponent.GroupDivider()
                        ActionField(stringResource(R.string.layout_editor_swipe_up), swipeUp) { picking = "swipeUp" }
                        ScreenComponent.GroupDivider()
                        ActionField(stringResource(R.string.layout_editor_swipe_down), swipeDown) { picking = "swipeDown" }
                        ScreenComponent.GroupDivider()
                        ActionField(stringResource(R.string.layout_editor_long_press), longPress) { picking = "longPress" }
                        // Explicit icon slots override action-based icon lookup.
                        ScreenComponent.GroupDivider()
                        ScreenComponent.NavRow(
                            title = stringResource(R.string.layout_editor_icon_slot),
                            subtitle = iconSlot ?: stringResource(R.string.layout_editor_icon_slot_none),
                            onClick = { picking = "iconSlot" },
                        )
                    }
                }
                if (longPressNote) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.layout_editor_long_press_truncated),
                        style = prismType.footnote,
                        color = prismColors.secondaryLabel,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrismSmallButton(
                        text = stringResource(R.string.layout_editor_move_left),
                        onClick = { onMove(-1) },
                    )
                    PrismSmallButton(
                        text = stringResource(R.string.layout_editor_move_right),
                        onClick = { onMove(1) },
                    )
                    PrismSmallButton(
                        text = stringResource(R.string.layout_editor_delete_key),
                        onClick = onDelete,
                    )
                }
            }
        },
        confirmButton = {
            PrismTextButton(
                text = stringResource(android.R.string.ok),
                onClick = {
                    val width = widthText.trim().toDoubleOrNull()
                    if (width == null || width <= 0.0 || width > 1.0) {
                        widthError = widthRangeError
                        return@PrismTextButton
                    }
                    // 点按未设时默认输入标签文字（对话框里可见的规则）；
                    // 标签与动作都空时留给保存校验报 missing_tap。
                    val tapAction = when (val t = tap) {
                        ActionEdit.None -> if (label.isNotBlank()) SkinAction.Text(label) else null
                        else -> t.toAction()
                    }
                    onConfirm(
                        key.copy(
                            label = label,
                            widthWeight = width,
                            tap = tapAction,
                            swipeUp = swipeUp.toAction(),
                            swipeDown = swipeDown.toAction(),
                            longPress = longPress.toAction()?.let { listOf(it) },
                            iconSlot = iconSlot,
                        ),
                    )
                },
            )
        },
        dismissButton = {
            PrismTextButton(
                text = stringResource(android.R.string.cancel),
                onClick = onDismiss,
            )
        },
    )

    when (picking) {
        "tap" -> ActionPickerDialog(
            title = stringResource(R.string.layout_editor_tap),
            initial = tap,
            dialogKey = key.stableId + ":tap",
            customLayouts = customLayouts,
            onDismiss = { picking = null },
            onConfirm = { viewModel.updateDialogActions(dialogActions.copy(tap = it)); picking = null },
        )
        "swipeUp" -> ActionPickerDialog(
            title = stringResource(R.string.layout_editor_swipe_up),
            initial = swipeUp,
            dialogKey = key.stableId + ":swipeUp",
            customLayouts = customLayouts,
            onDismiss = { picking = null },
            onConfirm = { viewModel.updateDialogActions(dialogActions.copy(swipeUp = it)); picking = null },
        )
        "swipeDown" -> ActionPickerDialog(
            title = stringResource(R.string.layout_editor_swipe_down),
            initial = swipeDown,
            dialogKey = key.stableId + ":swipeDown",
            customLayouts = customLayouts,
            onDismiss = { picking = null },
            onConfirm = { viewModel.updateDialogActions(dialogActions.copy(swipeDown = it)); picking = null },
        )
        "longPress" -> ActionPickerDialog(
            title = stringResource(R.string.layout_editor_long_press),
            initial = longPress,
            dialogKey = key.stableId + ":longPress",
            customLayouts = customLayouts,
            onDismiss = { picking = null },
            onConfirm = { viewModel.updateDialogActions(dialogActions.copy(longPress = it)); picking = null },
        )
        "iconSlot" -> IconSlotPickerDialog(
            current = iconSlot,
            onDismiss = { picking = null },
            onPick = { iconSlot = it; picking = null },
        )
        else -> Unit
    }
}

@Composable
private fun ActionField(label: String, edit: ActionEdit, onPick: () -> Unit) {
    ScreenComponent.NavRow(
        title = label,
        subtitle = describeAction(edit),
        onClick = onPick,
    )
}

/**
 * 图标槽位选择器：无（按动作）+ 键槽位词表逐项列出，带当前图标
 * 主题的槽位预览图（无图槽只显槽名）；已选槽打勾。当前值不在词表
 * 内（如 text_editor.*）时单列一行保留，不静默丢弃。
 */
@Composable
private fun IconSlotPickerDialog(
    current: String?,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
) {
    val context = LocalContext.current
    val resolver = remember(context) { KeyIconResolver.forActiveTheme(context) }
    val slots = remember(current) {
        val base = HimeIconTheme.KEY_SLOTS
        if (current != null && current !in base) listOf(current) + base else base
    }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.layout_editor_icon_slot)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                IconSlotRow(
                    label = stringResource(R.string.layout_editor_icon_slot_none),
                    selected = current == null,
                    drawable = null,
                    onClick = { onPick(null) },
                )
                for (slot in slots) {
                    val drawable = remember(slot) {
                        resolver.drawableForSlot(slot, baseWidthPx = 72, baseHeightPx = 72)
                    }
                    IconSlotRow(
                        label = slot,
                        selected = current == slot,
                        drawable = drawable,
                        onClick = { onPick(slot) },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            PrismTextButton(
                text = stringResource(android.R.string.cancel),
                onClick = onDismiss,
            )
        },
    )
}

@Composable
private fun IconSlotRow(
    label: String,
    selected: Boolean,
    drawable: android.graphics.drawable.Drawable?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (drawable != null) {
            androidx.compose.foundation.Image(
                bitmap = remember(drawable) {
                    val bmp = android.graphics.Bitmap.createBitmap(
                        72, 72, android.graphics.Bitmap.Config.ARGB_8888,
                    )
                    val canvas = android.graphics.Canvas(bmp)
                    drawable.setBounds(0, 0, 72, 72)
                    drawable.draw(canvas)
                    bmp.asImageBitmap()
                },
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(12.dp))
        }
        Text(label, modifier = Modifier.weight(1f))
        if (selected) {
            Text("✓", color = MaterialTheme.colorScheme.primary)
        }
    }
}

private val PICKABLE_COMMANDS: List<Pair<WhitelistAction, Int>> = listOf(
    WhitelistAction.DELETE to R.string.layout_editor_command_delete,
    WhitelistAction.SPACE to R.string.layout_editor_command_space,
    WhitelistAction.ENTER to R.string.layout_editor_command_enter,
    WhitelistAction.CAPS to R.string.layout_editor_command_caps,
    WhitelistAction.TOGGLE_ASCII_MODE to R.string.layout_editor_command_toggle_ascii_mode,
    WhitelistAction.SWITCH_SYSTEM_IME to R.string.layout_editor_command_switch_system_ime,
    WhitelistAction.HIDE_KEYBOARD to R.string.layout_editor_command_hide_keyboard,
    WhitelistAction.VOICE_INPUT to R.string.layout_editor_command_voice_input,
    WhitelistAction.UNDO to R.string.layout_editor_command_undo,
    WhitelistAction.REDO to R.string.layout_editor_command_redo,
    WhitelistAction.CLEAR to R.string.layout_editor_command_clear,
    WhitelistAction.CURSOR_LEFT to R.string.layout_editor_command_cursor_left,
    WhitelistAction.CURSOR_RIGHT to R.string.layout_editor_command_cursor_right,
    WhitelistAction.TAB to R.string.layout_editor_command_tab,
    WhitelistAction.ESCAPE to R.string.layout_editor_command_escape,
    WhitelistAction.ROTATE_SCHEMA to R.string.layout_editor_command_rotate_schema,
    WhitelistAction.OPEN_SCHEMA_PICKER to R.string.layout_editor_command_open_schema_picker,
    WhitelistAction.SWITCH_LAYOUT to R.string.layout_editor_command_switch_layout,
    WhitelistAction.SWITCH_SCHEMA to R.string.layout_editor_command_switch_schema,
    WhitelistAction.COMMIT_DIRECT to R.string.layout_editor_command_commit_direct,
    WhitelistAction.SYMBOL to R.string.layout_editor_command_symbol,
    WhitelistAction.OPEN_URL to R.string.layout_editor_command_open_url,
)

/** 动作名资源：动作选择器与 describeAction 共用同一组键；未进选择器的动作回落 wire 格式名。 */
private fun WhitelistAction.commandNameRes(): Int? =
    PICKABLE_COMMANDS.firstOrNull { it.first == this }?.second

@Composable
private fun ActionPickerDialog(
    title: String,
    initial: ActionEdit,
    dialogKey: String,
    customLayouts: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onConfirm: (ActionEdit) -> Unit,
) {
    var kind by rememberSaveable(dialogKey) {
        mutableStateOf(
            when (initial) {
                ActionEdit.None -> 0
                is ActionEdit.Text -> 1
                is ActionEdit.Command -> 2
                is ActionEdit.RimeOption -> 3
                is ActionEdit.Snippet -> 4
                is ActionEdit.KeyboardType -> 5
                is ActionEdit.Unsupported -> 6
            },
        )
    }
    var textValue by rememberSaveable(dialogKey) { mutableStateOf((initial as? ActionEdit.Text)?.value ?: "") }
    var commandIndex by rememberSaveable(dialogKey) {
        mutableStateOf(
            (initial as? ActionEdit.Command)?.let { c ->
                PICKABLE_COMMANDS.indexOfFirst { it.first == c.action }.takeIf { it >= 0 }
            } ?: 0,
        )
    }
    var commandValue by rememberSaveable(dialogKey) { mutableStateOf((initial as? ActionEdit.Command)?.value ?: "") }
    var optionName by rememberSaveable(dialogKey) { mutableStateOf((initial as? ActionEdit.RimeOption)?.name ?: "") }
    var snippet by rememberSaveable(dialogKey) { mutableStateOf((initial as? ActionEdit.Snippet)?.template ?: "") }
    var keyboardType by rememberSaveable(dialogKey) { mutableStateOf((initial as? ActionEdit.KeyboardType)?.type ?: "") }
    // G3-P2-2：动作种类的单选标签同样是界面文案，进 strings（无动作／
    // 片段复用 describeAction 的同义词键，其余四项单立 kind 键）。
    val kinds = listOf(
        stringResource(R.string.layout_editor_action_none),
        stringResource(R.string.layout_editor_kind_text),
        stringResource(R.string.layout_editor_kind_command),
        stringResource(R.string.layout_editor_kind_option),
        stringResource(R.string.layout_editor_action_snippet),
        stringResource(R.string.layout_editor_kind_keyboard_type),
    )
    val command = PICKABLE_COMMANDS.getOrNull(commandIndex)?.first
    val needsValue = command != null &&
        command.valueRule == WhitelistAction.ValueRule.REQUIRED

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (initial is ActionEdit.Unsupported) {
                    Text(stringResource(R.string.layout_editor_unsupported_note))
                    Spacer(Modifier.height(8.dp))
                }
                kinds.forEachIndexed { index, kindLabel ->
                    PrismRow(
                        title = kindLabel,
                        onClick = { kind = index },
                        horizontalPadding = 0.dp,
                        showChevron = false,
                        trailing = { PrismRadio(selected = kind == index, onClick = { kind = index }) },
                    )
                }
                Spacer(Modifier.height(8.dp))
                when (kind) {
                    1 -> PrismTextField(
                        value = textValue,
                        onValueChange = { textValue = it },
                        label = { Text(stringResource(R.string.layout_editor_action_value)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    2 -> {
                        Column {
                            PICKABLE_COMMANDS.forEachIndexed { index, (_, labelRes) ->
                                PrismRow(
                                    title = stringResource(labelRes),
                                    onClick = { commandIndex = index },
                                    horizontalPadding = 0.dp,
                                    showChevron = false,
                                    trailing = {
                                        PrismRadio(
                                            selected = commandIndex == index,
                                            onClick = { commandIndex = index },
                                        )
                                    },
                                )
                            }
                            if (needsValue) {
                                Spacer(Modifier.height(8.dp))
                                PrismTextField(
                                    value = commandValue,
                                    onValueChange = { commandValue = it },
                                    label = {
                                        Text(
                                            stringResource(
                                                when (command) {
                                                    WhitelistAction.SWITCH_LAYOUT -> R.string.layout_editor_value_target_layout
                                                    WhitelistAction.SWITCH_SCHEMA -> R.string.layout_editor_value_scheme_id
                                                    WhitelistAction.OPEN_URL -> R.string.layout_editor_value_url
                                                    else -> R.string.layout_editor_action_value
                                                },
                                            ),
                                        )
                                    },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                if (command == WhitelistAction.SWITCH_LAYOUT && customLayouts.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(stringResource(R.string.layout_editor_existing_custom_layouts))
                                    customLayouts.forEach { (id, name) ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { commandValue = "custom:$id" }
                                                .padding(vertical = 4.dp),
                                        ) {
                                            Text("custom:$id（$name）")
                                        }
                                    }
                                }
                            }
                        }
                    }
                    3 -> PrismTextField(
                        value = optionName,
                        onValueChange = { optionName = it },
                        label = { Text(stringResource(R.string.layout_editor_option_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    4 -> PrismTextField(
                        value = snippet,
                        onValueChange = { snippet = it },
                        label = { Text(stringResource(R.string.layout_editor_snippet_template)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    5 -> PrismTextField(
                        value = keyboardType,
                        onValueChange = { keyboardType = it },
                        label = { Text(stringResource(R.string.layout_editor_keyboard_type_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            PrismTextButton(
                text = stringResource(android.R.string.ok),
                onClick = {
                    val result: ActionEdit = when (kind) {
                        0 -> ActionEdit.None
                        1 -> ActionEdit.Text(textValue)
                        2 -> {
                            val action = PICKABLE_COMMANDS.getOrNull(commandIndex)?.first
                                ?: WhitelistAction.DELETE
                            ActionEdit.Command(
                                action,
                                if (action.valueRule == WhitelistAction.ValueRule.REQUIRED) {
                                    commandValue.trim().ifEmpty { null }
                                } else {
                                    null
                                },
                            )
                        }
                        3 -> ActionEdit.RimeOption(optionName.trim())
                        4 -> ActionEdit.Snippet(snippet)
                        5 -> ActionEdit.KeyboardType(keyboardType.trim())
                        else -> initial
                    }
                    onConfirm(result)
                },
            )
        },
        dismissButton = {
            PrismTextButton(
                text = stringResource(android.R.string.cancel),
                onClick = onDismiss,
            )
        },
    )
}

private const val MAX_RENDER_ROWS = 32
private const val MAX_RENDER_KEYS_PER_ROW = 64
