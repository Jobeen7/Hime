// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.util.ToastUtil
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.compat.CustomLayoutStore
import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.skin.compat.LayoutYamlCodec
import com.jobeen.hime.skin.layout.ExtraLayouts
import com.jobeen.hime.skin.layout.LayoutEditorDraft
import com.jobeen.hime.skin.pack.LayoutPackStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * 自定义布局列表（F06 可视化布局编辑器入口）。
 *
 * 对应参考实现的布局管理页（新建／重命名／删除／设为当前／
 * 导出／导入）：新建写入即为校验通过的成品（空白 = 1 行 1 键
 * 示例键，26 键 = 标准三行种子），不留“存了却保存不了”的
 * 半成品文件；导入的 YAML／JSON 逐项记 issue 并展示，非法
 * 文件整单拒绝、不静默丢布局。
 */
/** 列表页通知：只存参数，文案在组合期用 stringResource 解析（lint 禁 LocalContext 读资源）。 */
private sealed interface EditorNotice {
    data object CreateFailed : EditorNotice
    data object RenameFailed : EditorNotice
    data class ExportFailed(val text: String) : EditorNotice
    data class Exported(val name: String) : EditorNotice
    data class Imported(val count: Int, val issues: List<String>) : EditorNotice
    data class ImportFailed(val issues: List<String>) : EditorNotice
    data class Renamed(val name: String) : EditorNotice
    data object Deactivated : EditorNotice
    data class Activated(val name: String) : EditorNotice
}

@Composable
fun LayoutEditorScreen(onBack: () -> Unit, onEdit: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<LayoutEntry>>(emptyList()) }
    var extraEntries by remember { mutableStateOf<List<LayoutEntry>>(emptyList()) }
    var activeId by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var showCreate by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<LayoutEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<LayoutEntry?>(null) }
    var entryMenu by remember { mutableStateOf<LayoutEntry?>(null) }
    // C21 附加布局预设的菜单：只给设为当前／取消，不给编辑／导出／
    // 重命名／删除（预设不可改，见 extraMenu 对话框）。
    var extraMenu by remember { mutableStateOf<LayoutEntry?>(null) }
    var notice by remember { mutableStateOf<EditorNotice?>(null) }
    var noticeSeq by remember { mutableStateOf(0) }
    val noticeText = when (val n = notice) {
        null -> null
        EditorNotice.CreateFailed -> stringResource(R.string.layout_editor_create_failed)
        EditorNotice.RenameFailed -> stringResource(R.string.layout_editor_rename_failed)
        is EditorNotice.ExportFailed -> n.text
        is EditorNotice.Exported -> stringResource(R.string.layout_editor_exported, n.name)
        is EditorNotice.Imported -> stringResource(R.string.layout_editor_imported, n.count) +
            if (n.issues.isNotEmpty()) "\n" + n.issues.take(5).joinToString("\n") else ""
        is EditorNotice.ImportFailed -> stringResource(R.string.layout_editor_import_failed) +
            if (n.issues.isNotEmpty()) "\n" + n.issues.take(5).joinToString("\n") else ""
        is EditorNotice.Renamed -> stringResource(R.string.layout_editor_renamed, n.name)
        EditorNotice.Deactivated -> stringResource(R.string.layout_editor_deactivated)
        is EditorNotice.Activated -> stringResource(R.string.layout_editor_activated, n.name)
    }
    // 弹 Toast 的类型与原行为一致：导出成功、导入（成败都弹）、切换当前布局弹；
    // 新建/重命名失败只在页内展示，不弹。
    LaunchedEffect(noticeSeq) {
        val n = notice
        if (noticeSeq > 0 && (n is EditorNotice.Exported || n is EditorNotice.Imported ||
                n is EditorNotice.ImportFailed || n is EditorNotice.Activated ||
                n is EditorNotice.Deactivated)
        ) {
            noticeText?.let { ToastUtil.showToast(context, it) }
        }
    }

    fun reload() {
        scope.launch {
            loading = true
            val loaded = withContext(Dispatchers.IO) {
                val mine = CustomLayoutStore.listIds(context).mapNotNull { id ->
                    val decoded = CustomLayoutStore.loadModel(context, id) ?: return@mapNotNull null
                    LayoutEntry(
                        id = id,
                        name = decoded.model.name,
                        rows = decoded.model.rows.size,
                        keys = decoded.model.keyCount,
                        issues = decoded.issues,
                    )
                }.sortedBy { it.name }
                // F05b 预置布局包：内置包只读列出（不可编辑／重命名／删除／导出），
                // 与自创布局走同一“设为当前布局”入口切换。
                val presets = LayoutPackStore.ensureLoaded(context).packs.map { pack ->
                    LayoutEntry(
                        id = pack.layoutId,
                        name = pack.name,
                        rows = pack.model.rows.size,
                        keys = pack.model.keyCount,
                        issues = emptyList(),
                        isPreset = true,
                    )
                }.sortedBy { it.name }
                mine + presets
            }
            entries = loaded
            // C21 附加布局预设：内置，不落盘、不走文件校验，行／键数
            // 直接取模型值；与用户布局分开展示（见附加布局组）。
            extraEntries = ExtraLayouts.all.map { model ->
                LayoutEntry(
                    id = model.layoutId,
                    name = model.name,
                    rows = model.rows.size,
                    keys = model.keyCount,
                    issues = emptyList(),
                )
            }
            activeId = KeyboardManager.Keyboard.getActiveCustomLayoutId(context)
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/yaml"),
    ) { uri: Uri? ->
        val target = entryMenu ?: return@rememberLauncherForActivityResult
        entryMenu = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val decoded = CustomLayoutStore.loadModel(context, target.id)
                        ?: return@runCatching "布局文件不存在或已损坏"
                    val text = LayoutYamlCodec.encode(mapOf(target.id to decoded.model))
                    context.contentResolver.openOutputStream(uri, "wt")?.use {
                        it.write(text.toByteArray(Charsets.UTF_8))
                    } ?: return@runCatching "无法写入所选文件"
                    null
                }.getOrElse { it.message ?: "导出失败" }
            }
            notice = if (result == null) EditorNotice.Exported(target.name)
            else EditorNotice.ExportFailed(result)
            noticeSeq++
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { importLayoutFile(context, uri) }.getOrElse { e ->
                    ImportOutcome(0, listOf(e.message ?: "导入失败"))
                }
            }
            notice = if (outcome.imported > 0) EditorNotice.Imported(outcome.imported, outcome.issues)
            else EditorNotice.ImportFailed(outcome.issues)
            noticeSeq++
            reload()
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.layout_editor_title),
        onBack = onBack,
        actions = {
            TextButton(onClick = { importLauncher.launch(arrayOf("application/yaml", "text/yaml", "text/plain", "application/json", "*/*")) }) {
                Text(stringResource(R.string.layout_editor_import))
            }
        },
    ) {
        if (noticeText != null) {
            ScreenComponent.WarningCard {
                Text(noticeText)
            }
            Spacer(Modifier.height(SettingsMetrics.Spacing.rowGap))
        }
        val myEntries = entries.filter { !it.isPreset }
        val presetEntries = entries.filter { it.isPreset }
        ScreenComponent.SettingsGroup(title = stringResource(R.string.layout_editor_my_layouts)) {
            if (loading) {
                Text(stringResource(R.string.layout_editor_loading))
            } else if (myEntries.isEmpty()) {
                Text(stringResource(R.string.layout_editor_empty))
            } else {
                myEntries.forEach { entry ->
                    ScreenComponent.NavRow(
                        title = entry.name,
                        subtitle = stringResource(
                            R.string.layout_editor_meta,
                            entry.rows,
                            entry.keys,
                        ) + if (entry.id == activeId) " · " + stringResource(R.string.layout_editor_in_use) else "" +
                            if (entry.issues.isNotEmpty()) " · " + stringResource(
                                R.string.layout_editor_file_issues,
                                entry.issues.size,
                            ) else "",
                        onClick = { entryMenu = entry },
                    )
                }
            }
        }
        if (presetEntries.isNotEmpty()) {
            ScreenComponent.SettingsGroup(title = stringResource(R.string.layout_editor_preset_layouts)) {
                presetEntries.forEach { entry ->
                    ScreenComponent.NavRow(
                        title = entry.name,
                        subtitle = stringResource(
                            R.string.layout_editor_meta,
                            entry.rows,
                            entry.keys,
                        ) + " · " + stringResource(R.string.layout_editor_preset) +
                            if (entry.id == activeId) " · " + stringResource(R.string.layout_editor_in_use) else "",
                        onClick = { entryMenu = entry },
                    )
                }
            }
        }
        ScreenComponent.SettingsGroup(title = stringResource(R.string.layout_editor_extra_layouts)) {
            if (loading) {
                Text(stringResource(R.string.layout_editor_loading))
            } else {
                extraEntries.forEach { entry ->
                    ScreenComponent.NavRow(
                        title = entry.name,
                        subtitle = stringResource(
                            R.string.layout_editor_meta,
                            entry.rows,
                            entry.keys,
                        ) + if (entry.id == activeId) " · " + stringResource(R.string.layout_editor_in_use) else "",
                        onClick = { extraMenu = entry },
                    )
                }
            }
        }
        Spacer(Modifier.height(SettingsMetrics.Spacing.rowGap))
        Text(stringResource(R.string.layout_editor_extra_hint))
        Spacer(Modifier.height(SettingsMetrics.Spacing.rowGap))
        Button(
            onClick = { showCreate = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.layout_editor_new))
        }
        Spacer(Modifier.height(SettingsMetrics.Spacing.touchSpacing))
        Text(stringResource(R.string.layout_editor_active_hint))
    }

    if (showCreate) {
        CreateLayoutDialog(
            onDismiss = { showCreate = false },
            onCreate = { name, seed26 ->
                showCreate = false
                scope.launch {
                    val id = "layout-" + UUID.randomUUID().toString().replace("-", "").take(8)
                    val ok = withContext(Dispatchers.IO) {
                        val seeded = if (seed26) LayoutEditorDraft.newSeeded26(id, name) else null
                        // 空白起点：示例键 a（点按即输入 a），使新建文件即为合法成品；
                        // 种子生成失败时同样回落到该起点，不留“存了却保存不了”的半成品。
                        val model = seeded?.model ?: LayoutEditorDraft.newBlank(id, name).model.copy(
                            rows = listOf(
                                listOf(
                                    LayoutEditorDraft.newKey(
                                        label = "a",
                                        tap = com.jobeen.hime.skin.model.SkinAction.Text("a"),
                                        widthWeight = 1.0,
                                    ),
                                ),
                            ),
                        )
                        CustomLayoutStore.saveModel(context, model)
                    }
                    if (ok) {
                        reload()
                        onEdit(id)
                    } else {
                        notice = EditorNotice.CreateFailed
                        noticeSeq++
                    }
                }
            },
        )
    }

    renameTarget?.let { target ->
        RenameLayoutDialog(
            oldName = target.name,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        val decoded = CustomLayoutStore.loadModel(context, target.id)
                            ?: return@withContext false
                        val renamed = LayoutEditorDraft(decoded.model, decoded.sourceTree)
                            .rename(newName) ?: return@withContext false
                        CustomLayoutStore.saveModel(context, renamed.model, renamed.sourceTree)
                    }
                    notice = if (ok) EditorNotice.Renamed(newName) else EditorNotice.RenameFailed
                    noticeSeq++
                    reload()
                }
            },
        )
    }

    deleteTarget?.let { target ->
        // 单项删除：Popconfirm（Vibe §十.4），确认按钮写动词“删除”。
        ScreenComponent.PopconfirmDialog(
            title = stringResource(R.string.layout_editor_delete),
            text = stringResource(R.string.layout_editor_delete_confirm, target.name),
            confirmText = stringResource(R.string.layout_editor_delete),
            onConfirm = {
                deleteTarget = null
                scope.launch {
                    withContext(Dispatchers.IO) {
                        CustomLayoutStore.delete(context, target.id)
                        if (KeyboardManager.Keyboard.getActiveCustomLayoutId(context) == target.id) {
                            KeyboardManager.Keyboard.setActiveCustomLayoutId(context, null)
                        }
                    }
                    reload()
                }
            },
            onDismissRequest = { deleteTarget = null },
            dismissText = stringResource(android.R.string.cancel),
        )
    }

    entryMenu?.let { target ->
        val isActive = target.id == activeId
        // 条目菜单：多动作菜单走 SettingsDialog，动作放正文列（操作字行只留取消，
        // 5 个动作挤一行放不下）；删除仍走自己的 Popconfirm 二次确认。
        SettingsDialog(
            onDismissRequest = { entryMenu = null },
            title = target.name,
            body = {
                Column {
                    if (target.issues.isNotEmpty()) {
                        Text(stringResource(R.string.layout_editor_file_issues_title))
                        target.issues.take(5).forEach { Text("· $it") }
                        Spacer(Modifier.height(SettingsMetrics.Spacing.touchSpacing))
                    }
                    Text(stringResource(R.string.layout_editor_meta, target.rows, target.keys))
                    Spacer(Modifier.height(SettingsMetrics.Spacing.touchSpacing))
                    // 预置包只读：只留设为当前／取消，不给编辑／导出／重命名／删除。
                    if (!target.isPreset) {
                        TextButton(onClick = { entryMenu = null; onEdit(target.id) }) {
                            Text(stringResource(R.string.layout_editor_edit))
                        }
                    }
                    TextButton(onClick = {
                        entryMenu = null
                        KeyboardManager.Keyboard.setActiveCustomLayoutId(
                            context,
                            if (isActive) null else target.id,
                        )
                        activeId = if (isActive) "" else target.id
                        notice = if (isActive) EditorNotice.Deactivated
                        else EditorNotice.Activated(target.name)
                        noticeSeq++
                    }) {
                        Text(
                            if (isActive) stringResource(R.string.layout_editor_deactivate)
                            else stringResource(R.string.layout_editor_activate),
                        )
                    }
                    if (!target.isPreset) {
                        TextButton(onClick = {
                            exportLauncher.launch("${target.name}.yaml")
                        }) {
                            Text(stringResource(R.string.layout_editor_export_yaml))
                        }
                        TextButton(onClick = { renameTarget = target; entryMenu = null }) {
                            Text(stringResource(R.string.layout_editor_rename))
                        }
                        TextButton(onClick = { deleteTarget = target; entryMenu = null }) {
                            Text(
                                stringResource(R.string.layout_editor_delete),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(android.R.string.cancel),
                    onClick = { entryMenu = null },
                ),
            ),
        )
    }
    // C21 附加布局预设菜单：只有设为当前／取消使用。预设不可编辑、
    // 重命名、删除或导出，故不复用 entryMenu 的对话框。
    extraMenu?.let { target ->
        val isActive = target.id == activeId
        SettingsDialog(
            onDismissRequest = { extraMenu = null },
            title = target.name,
            body = {
                Column {
                    Text(stringResource(R.string.layout_editor_meta, target.rows, target.keys))
                    Spacer(Modifier.height(SettingsMetrics.Spacing.touchSpacing))
                    Text(stringResource(R.string.layout_editor_extra_hint))
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(android.R.string.cancel),
                    onClick = { extraMenu = null },
                ),
                SettingsDialogAction(
                    text = if (isActive) stringResource(R.string.layout_editor_deactivate)
                    else stringResource(R.string.layout_editor_activate),
                    onClick = {
                        extraMenu = null
                        KeyboardManager.Keyboard.setActiveCustomLayoutId(
                            context,
                            if (isActive) null else target.id,
                        )
                        activeId = if (isActive) "" else target.id
                        notice = if (isActive) EditorNotice.Deactivated
                        else EditorNotice.Activated(target.name)
                        noticeSeq++
                    },
                ),
            ),
        )
    }
}

private data class LayoutEntry(
    val id: String,
    val name: String,
    val rows: Int,
    val keys: Int,
    val issues: List<String>,
    /** 预置布局包（F05b）：只读，不可编辑／重命名／删除／导出。 */
    val isPreset: Boolean = false,
)

private data class ImportOutcome(val imported: Int, val issues: List<String>)

private fun importLayoutFile(context: android.content.Context, uri: Uri): ImportOutcome {
    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            require(out.size() + n <= 1024 * 1024) { "布局文件超过 1MB" }
            out.write(buf, 0, n)
        }
        out.toByteArray()
    } ?: throw IllegalArgumentException("无法读取所选文件")
    val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
    val issues = mutableListOf<String>()
    var imported = 0
    if (text.trimStart().startsWith("{")) {
        val name = uri.lastPathSegment
            ?.substringAfterLast('/')
            ?.removeSuffix(".json")
            ?.takeIf { CustomLayoutStore.isValidId(it) }
            ?: ("layout-" + UUID.randomUUID().toString().replace("-", "").take(8))
        val decoded = LayoutModelJson.decode(text, name)
            ?: throw IllegalArgumentException("不是有效的布局 JSON 文件")
        issues += decoded.issues
        val id = if (CustomLayoutStore.loadModel(context, name) == null) name
        else "layout-" + UUID.randomUUID().toString().replace("-", "").take(8)
        val model = decoded.model.copy(layoutId = id)
        if (!CustomLayoutStore.saveModel(context, model, decoded.sourceTree)) {
            throw IllegalArgumentException("布局保存失败，请检查剩余存储空间")
        }
        imported = 1
    } else {
        val decoded = LayoutYamlCodec.decode(text)
        issues += decoded.issues.map { it.message }
        for ((id, model) in decoded.layouts) {
            val targetId = if (CustomLayoutStore.loadModel(context, id) == null) id
            else "layout-" + UUID.randomUUID().toString().replace("-", "").take(8)
            val target = model.copy(layoutId = targetId)
            val problems = com.jobeen.hime.skin.layout.LayoutEditorValidator.validate(target)
            if (problems.isNotEmpty()) {
                issues += "布局“${target.name}”有 ${problems.size} 个问题未导入：${problems.first().message}"
                continue
            }
            if (!CustomLayoutStore.saveModel(context, target)) {
                issues += "布局“${target.name}”保存失败"
                continue
            }
            imported++
        }
        if (imported == 0 && issues.isEmpty()) throw IllegalArgumentException("未找到可导入的布局")
    }
    return ImportOutcome(imported, issues)
}

@Composable
private fun CreateLayoutDialog(onDismiss: () -> Unit, onCreate: (String, Boolean) -> Unit) {
    var name by remember { mutableStateOf("") }
    var seed26 by remember { mutableStateOf(true) }
    SettingsDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.layout_editor_new),
        body = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.layout_editor_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(SettingsMetrics.Spacing.rowGap))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(SettingsMetrics.Spacing.touchSpacing),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    OutlinedButton(onClick = { seed26 = true }) {
                        Text(
                            stringResource(R.string.layout_editor_seed_26) +
                                if (seed26) " ✓" else "",
                        )
                    }
                    OutlinedButton(onClick = { seed26 = false }) {
                        Text(
                            stringResource(R.string.layout_editor_seed_blank) +
                                if (!seed26) " ✓" else "",
                        )
                    }
                }
                Spacer(Modifier.height(SettingsMetrics.Spacing.touchSpacing))
                Text(stringResource(R.string.layout_editor_seed_hint))
            }
        },
        actions = listOf(
            SettingsDialogAction(
                text = stringResource(android.R.string.cancel),
                onClick = onDismiss,
            ),
            SettingsDialogAction(
                text = stringResource(android.R.string.ok),
                onClick = { onCreate(name.trim(), seed26) },
                enabled = name.trim().isNotEmpty(),
            ),
        ),
    )
}

@Composable
private fun RenameLayoutDialog(oldName: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(oldName) }
    SettingsDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.layout_editor_rename),
        body = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.layout_editor_name_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        actions = listOf(
            SettingsDialogAction(
                text = stringResource(android.R.string.cancel),
                onClick = onDismiss,
            ),
            SettingsDialogAction(
                text = stringResource(android.R.string.ok),
                onClick = { onConfirm(name.trim()) },
                enabled = name.trim().isNotEmpty(),
            ),
        ),
    )
}
