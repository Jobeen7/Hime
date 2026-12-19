// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.util.ToastUtil
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.data.merge.AutoLayoutGenerator
import com.jobeen.hime.data.merge.AutoLayoutTiers
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.data.merge.SchemePresets
import com.jobeen.hime.skin.compat.CrossDeviceJson
import com.jobeen.hime.skin.compat.CustomLayoutStore
import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.skin.compat.LayoutYamlCodec
import com.jobeen.hime.skin.layout.ExtraLayouts
import com.jobeen.hime.skin.layout.LayoutEditorDraft
import com.jobeen.hime.skin.layout.LayoutEditorValidator
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.pack.LayoutPackStore
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismWideButton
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
    /** G06：按方案生成布局成功（生成名已含“自动·方案名·档位”前缀）。 */
    data class Generated(val name: String) : EditorNotice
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
    // G06：按方案生成布局的“添加键盘”对话框目标方案（空＝未打开）。
    var generateScheme by remember { mutableStateOf<SchemePresets.Preset?>(null) }
    // G11：跨端 JSON 导入暂存（解码成功后等确认对话框点保存才落盘）。
    var pendingCrossDevice by remember { mutableStateOf<CrossDeviceJson.CrossDeviceLayout?>(null) }
    // 组合期预取的文案（lint 禁 LocalContext 读资源；回调里只用此 val）。
    val msgCrossDeviceTypeMismatch =
        stringResource(R.string.layout_editor_import_cross_device_type_mismatch)
    val msgCrossDeviceSaveFailed =
        stringResource(R.string.layout_editor_import_cross_device_save_failed)
    val msgImportFailed = stringResource(R.string.layout_editor_import_failed)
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
        is EditorNotice.Generated -> stringResource(R.string.layout_generate_generated, n.name)
    }
    // 弹 Toast 的类型与原行为一致：导出成功、导入（成败都弹）、切换当前布局弹；
    // 新建/重命名失败只在页内展示，不弹。
    LaunchedEffect(noticeSeq) {
        val n = notice
        if (noticeSeq > 0 && (n is EditorNotice.Exported || n is EditorNotice.Imported ||
                n is EditorNotice.ImportFailed || n is EditorNotice.Activated ||
                n is EditorNotice.Deactivated || n is EditorNotice.Generated)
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
            val result = writeLayoutExport(context, uri, target.id) { model ->
                LayoutYamlCodec.encode(mapOf(target.id to model))
            }
            notice = if (result == null) EditorNotice.Exported(target.name)
            else EditorNotice.ExportFailed(result)
            noticeSeq++
        }
    }

    // G11：导出跨端 JSON（与导出 YAML 并列的 CreateDocument 启动器，
    // 内容改调 CrossDeviceJson 编码；schemaID 取现行方案映射）。
    val crossDeviceExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        val target = entryMenu ?: return@rememberLauncherForActivityResult
        entryMenu = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val schemaId = CrossDeviceImport.wireSchemaIdForScheme(
                MergeWiring.currentScheme(context),
            )
            val result = writeLayoutExport(context, uri, target.id) { model ->
                CrossDeviceJson.layoutFromModel(
                    model,
                    CrossDeviceJson.WireInput(schemaID = schemaId),
                ).encode()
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
            // G11：先按 CrossDeviceJson 解码（wire format），失败再走现有
            // YAML/JSON 导入口；跨端布局解码成功只暂存，等确认对话框点
            // 保存才落盘；类型不符（外观文档）给警告，不静默走 legacy。
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = readImportText(context, uri)
                    when (val decision = CrossDeviceImport.decide(text)) {
                        is CrossDeviceImport.Decision.CrossDevice ->
                            LayoutImportResult.CrossDevice(decision.layout)
                        CrossDeviceImport.Decision.AppearanceMismatch ->
                            LayoutImportResult.AppearanceMismatch
                        CrossDeviceImport.Decision.Legacy ->
                            LayoutImportResult.Legacy(importLayoutText(context, uri, text))
                    }
                }.getOrElse { e ->
                    val message = (e as? LayoutYamlCodec.YamlException)?.format(context.resources)
                        ?: e.message ?: msgImportFailed
                    LayoutImportResult.Legacy(ImportOutcome(0, listOf(message)))
                }
            }
            when (result) {
                is LayoutImportResult.CrossDevice -> pendingCrossDevice = result.layout
                LayoutImportResult.AppearanceMismatch -> {
                    notice = EditorNotice.ImportFailed(listOf(msgCrossDeviceTypeMismatch))
                    noticeSeq++
                }
                is LayoutImportResult.Legacy -> {
                    notice = if (result.outcome.imported > 0) {
                        EditorNotice.Imported(result.outcome.imported, result.outcome.issues)
                    } else {
                        EditorNotice.ImportFailed(result.outcome.issues)
                    }
                    noticeSeq++
                    reload()
                }
            }
        }
    }

    // G06：档位表只在“添加键盘”对话框打开时、对当方案算一次
    // （Dispatchers.Default 上算，算好前显示“加载中…”）；
    // 首开不全算 9 个方案的 45 个 LayoutModel。
    var generateOptions by remember { mutableStateOf<List<AutoLayoutTiers.TierOption>?>(null) }
    LaunchedEffect(generateScheme) {
        val preset = generateScheme ?: return@LaunchedEffect
        generateOptions = null
        generateOptions = withContext(Dispatchers.Default) {
            AutoLayoutTiers.optionsFor(preset.id)
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.layout_editor_title),
        onBack = onBack,
        actions = {
            PrismTextButton(
                text = stringResource(R.string.layout_editor_import),
                onClick = { importLauncher.launch(arrayOf("application/yaml", "text/yaml", "text/plain", "application/json", "*/*")) },
            )
        },
    ) {
        PrismWideButton(
            text = stringResource(R.string.layout_editor_new),
            onClick = { showCreate = true },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        if (noticeText != null) {
            ScreenComponent.WarningCard {
                Text(noticeText)
            }
            Spacer(Modifier.height(12.dp))
        }
        val myEntries = entries.filter { !it.isPreset }
        val presetEntries = entries.filter { it.isPreset }
        val myIds = myEntries.map { it.id }.toSet()
        ScreenComponent.SettingsGroup(title = stringResource(R.string.layout_editor_my_layouts)) {
            if (loading) {
                Text(
                    stringResource(R.string.layout_editor_loading),
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else if (myEntries.isEmpty()) {
                Text(
                    stringResource(R.string.layout_editor_empty),
                    color = prismColors.secondaryLabel,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                myEntries.forEachIndexed { index, entry ->
                    PrismRow(
                        horizontalPadding = 0.dp,
                        title = entry.name,
                        modifier = Modifier.rowAnchor(entry.name),
                        subtitle = stringResource(
                            R.string.layout_editor_meta,
                            entry.rows,
                            entry.keys,
                        ) + (if (entry.id == activeId) " · " + stringResource(R.string.layout_editor_in_use) else "") +
                            (if (entry.issues.isNotEmpty()) " · " + stringResource(
                                R.string.layout_editor_file_issues,
                                entry.issues.size,
                            ) else ""),
                        onClick = { entryMenu = entry },
                    )
                    if (index < myEntries.lastIndex) ScreenComponent.GroupDivider()
                }
            }
        }
        // G06：按方案生成布局（按方案入口：每方案一行，点行开“添加键盘”
        // 对话框，列出该方案可配的全部档位；不要顶部孤立按钮）。
        ScreenComponent.SettingsGroup(title = stringResource(R.string.layout_generate_title)) {
            SchemePresets.all.forEachIndexed { index, preset ->
                // 已添加数只按生成布局 id 算（纯字符串拼接，不建 LayoutModel）：
                // 生成 id 由方案 id 唯一确定（auto.<schema>.keys26／.strokes／
                // .folded9／14／18），未生成的档位不可能已安装，故不调 optionsFor。
                val addedCount = AutoLayoutGenerator.generatedIdsForPreset(preset.id)
                    .count { it in myIds }
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = preset.name,
                    modifier = Modifier.rowAnchor(preset.name),
                    subtitle = stringResource(
                        R.string.layout_generate_added_count,
                        addedCount,
                        AutoLayoutTiers.Tier.entries.size,
                    ),
                    onClick = { generateScheme = preset },
                )
                if (index < SchemePresets.all.lastIndex) ScreenComponent.GroupDivider()
            }
        }
        if (presetEntries.isNotEmpty()) {
            ScreenComponent.SettingsGroup(title = stringResource(R.string.layout_editor_preset_layouts)) {
                presetEntries.forEachIndexed { index, entry ->
                    PrismRow(
                        horizontalPadding = 0.dp,
                        title = entry.name,
                        modifier = Modifier.rowAnchor(entry.name),
                        subtitle = stringResource(
                            R.string.layout_editor_meta,
                            entry.rows,
                            entry.keys,
                        ) + " · " + stringResource(R.string.layout_editor_preset) +
                            if (entry.id == activeId) " · " + stringResource(R.string.layout_editor_in_use) else "",
                        onClick = { entryMenu = entry },
                    )
                    if (index < presetEntries.lastIndex) ScreenComponent.GroupDivider()
                }
            }
        }
        ScreenComponent.SettingsGroup(title = stringResource(R.string.layout_editor_extra_layouts)) {
            if (loading) {
                Text(stringResource(R.string.layout_editor_loading))
            } else {
                extraEntries.forEachIndexed { index, entry ->
                    PrismRow(
                        horizontalPadding = 0.dp,
                        title = entry.name,
                        modifier = Modifier.rowAnchor(entry.name),
                        subtitle = stringResource(
                            R.string.layout_editor_meta,
                            entry.rows,
                            entry.keys,
                        ) + if (entry.id == activeId) " · " + stringResource(R.string.layout_editor_in_use) else "",
                        onClick = { extraMenu = entry },
                    )
                    if (index < extraEntries.lastIndex) ScreenComponent.GroupDivider()
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.layout_editor_extra_hint))
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.layout_editor_active_hint),
            color = prismColors.secondaryLabel,
            style = MaterialTheme.typography.bodySmall,
        )
        // 布局导入（原合并页分流）：门控＋YAML/INI 解析与应用＋BDS／皮肤导入＋模糊音补丁。
        // 分段首卡不自带上间距，补齐本页 12dp 节奏，防与上一行贴死。
        Spacer(Modifier.height(12.dp))
        MergedLayoutImportSection()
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

    // G06：“添加键盘”对话框：列出该方案可配的全部档位（5 档全列，
    // 不隐藏）；已生成的档位置灰写“已添加”，不可配的档位照常列出并
    // 写原因；点选即生成（纯函数调用，无进度条），生成名自动取
    // “自动·方案名·档位”，重名自动加后缀；落盘走现成写盘口，
    // 生成后 reload() 刷新；生成失败（方案无画像）时按 EditorNotice
    // 同款失败提示（CreateFailed），不静默丢弃。
    generateScheme?.let { preset ->
        val options = generateOptions
        val myIdsNow = entries.filter { !it.isPreset }.map { it.id }.toSet()
        SettingsDialog(
            onDismissRequest = { generateScheme = null },
            title = stringResource(R.string.layout_generate_add_keyboard),
            description = preset.name,
            body = body@{
                if (options == null) {
                    Text(stringResource(R.string.layout_editor_loading))
                    return@body
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    options.forEach { option ->
                        val added = option.model != null && option.model.layoutId in myIdsNow
                        val available = option.model != null && !added
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (available) {
                                        Modifier.clickable {
                                            val model = option.model ?: return@clickable
                                            generateScheme = null
                                            scope.launch {
                                                val base = AutoLayoutTiers.generatedName(
                                                    preset.name,
                                                    option.tier,
                                                )
                                                val named = model.copy(
                                                    name = AutoLayoutTiers.uniqueName(
                                                        base,
                                                        entries.map { it.name },
                                                    ),
                                                )
                                                val ok = withContext(Dispatchers.IO) {
                                                    CustomLayoutStore.saveModel(context, named)
                                                }
                                                if (ok) {
                                                    notice = EditorNotice.Generated(named.name)
                                                    reload()
                                                } else {
                                                    notice = EditorNotice.CreateFailed
                                                }
                                                noticeSeq++
                                            }
                                        }
                                    } else {
                                        Modifier
                                    },
                                )
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when (option.tier) {
                                        AutoLayoutTiers.Tier.KEYS26 ->
                                            stringResource(R.string.layout_generate_tier_26)
                                        AutoLayoutTiers.Tier.STROKES ->
                                            stringResource(R.string.layout_generate_tier_strokes)
                                        AutoLayoutTiers.Tier.FOLDED9 ->
                                            stringResource(R.string.layout_generate_tier_folded_9)
                                        AutoLayoutTiers.Tier.FOLDED14 ->
                                            stringResource(R.string.layout_generate_tier_folded_14)
                                        AutoLayoutTiers.Tier.FOLDED18 ->
                                            stringResource(R.string.layout_generate_tier_folded_18)
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (available) {
                                        prismColors.label
                                    } else {
                                        prismColors.label.copy(alpha = 0.38f)
                                    },
                                )
                                val reason = when {
                                    added -> stringResource(R.string.layout_generate_added)
                                    option.model == null -> when (option.unavailableReason) {
                                        AutoLayoutTiers.UnavailableReason.NO_PROFILE ->
                                            stringResource(R.string.layout_generate_no_profile)
                                        AutoLayoutTiers.UnavailableReason.NOT_LATIN ->
                                            stringResource(R.string.layout_generate_not_latin)
                                        AutoLayoutTiers.UnavailableReason.NOT_STROKES ->
                                            stringResource(R.string.layout_generate_not_strokes)
                                        AutoLayoutTiers.UnavailableReason.NOT_FOLDABLE ->
                                            stringResource(R.string.layout_generate_not_foldable)
                                        null -> null
                                    }
                                    else -> null
                                }
                                if (reason != null) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (option.model == null) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            prismColors.secondaryLabel
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(android.R.string.cancel),
                    onClick = { generateScheme = null },
                ),
            ),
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
        GlassAlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.layout_editor_delete)) },
            text = { Text(stringResource(R.string.layout_editor_delete_confirm, target.name)) },
            confirmButton = {
                PrismTextButton(
                    text = stringResource(R.string.layout_editor_delete),
                    contentColor = MaterialTheme.colorScheme.error,
                    onClick = {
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
                })
            },
            dismissButton = {
                PrismTextButton(text = stringResource(android.R.string.cancel), onClick = { deleteTarget = null })
            },
        )
    }

    // G11：跨端布局导入确认（暂存语义）：展示解码出的布局名／行键数／
    // 校验问题；同名或同 id 已存在时按钮写“覆盖导入”，点保存才落盘；
    // wire id 撞内置预设 id 时改新 id（预设只读，不可遮蔽）。
    pendingCrossDevice?.let { pending ->
        val myEntriesNow = entries.filter { !it.isPreset }
        val overwrites = myEntriesNow.any { it.id == pending.id || it.name == pending.name }
        val conflictsPresetId = entries.any { it.isPreset && it.id == pending.id }
        // 第七遍 G3-P2-3：诊断统一走 SkinIssue.text()（模板＋参数按当前语言解析）。
        // FMT-m15：转换期 issue（侧栏保留、动作映射）也在确认前算出并展示——
        // 此前 toLayoutModel() 的局部 issue 表随模型一起丢弃，用户看不到。
        val modelIssues = remember(pending) { mutableListOf<com.jobeen.hime.skin.model.SkinIssue>() }
        val previewModel = remember(pending) { pending.toLayoutModel(modelIssues) }
        val pendingIssues = (pending.issues + modelIssues).map { it.text() }.filter { it.isNotBlank() }
        SettingsDialog(
            onDismissRequest = { pendingCrossDevice = null },
            title = stringResource(R.string.layout_editor_import_cross_device_title),
            description = pending.name,
            body = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(
                            R.string.layout_editor_meta,
                            pending.rows.size,
                            pending.keyCount,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = prismColors.secondaryLabel,
                    )
                    pendingIssues.take(5).forEach { issue ->
                        Text(
                            text = "· $issue",
                            style = MaterialTheme.typography.bodySmall,
                            color = prismColors.secondaryLabel,
                        )
                    }
                    if (overwrites) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(
                                R.string.layout_editor_import_cross_device_overwrite,
                                pending.name,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(android.R.string.cancel),
                    onClick = { pendingCrossDevice = null },
                ),
                SettingsDialogAction(
                    text = stringResource(
                        if (overwrites) R.string.layout_editor_import_overwrite
                        else R.string.layout_editor_import,
                    ),
                    onClick = {
                        val layout = pending
                        pendingCrossDevice = null
                        scope.launch {
                            // FMT-m15：复用确认框里已算好的模型（含转换期 issue）。
                            val model = previewModel
                            val problems = LayoutEditorValidator.validate(model)
                            if (problems.isNotEmpty()) {
                                notice = EditorNotice.ImportFailed(problems.map { it.format(context.resources) })
                                noticeSeq++
                                return@launch
                            }
                            val saved = withContext(Dispatchers.IO) {
                                val targetId = if (conflictsPresetId) {
                                    "layout-" + UUID.randomUUID().toString()
                                        .replace("-", "").take(8)
                                } else {
                                    layout.id
                                }
                                val target = model.copy(layoutId = targetId)
                                if (overwrites && targetId == layout.id) {
                                    myEntriesNow.filter {
                                        it.name == layout.name && it.id != layout.id
                                    }.forEach { CustomLayoutStore.delete(context, it.id) }
                                }
                                CustomLayoutStore.saveModel(
                                    context,
                                    target,
                                    layout.sourceTree,
                                )
                            }
                            if (saved) {
                                notice = EditorNotice.Imported(1, pendingIssues)
                                reload()
                            } else {
                                notice = EditorNotice.ImportFailed(
                                    listOf(msgCrossDeviceSaveFailed),
                                )
                            }
                            noticeSeq++
                        }
                    },
                ),
            ),
        )
    }

    entryMenu?.let { target ->
        val isActive = target.id == activeId
        SettingsDialog(
            onDismissRequest = { entryMenu = null },
            title = target.name,
            description = stringResource(R.string.layout_editor_meta, target.rows, target.keys),
            body = {
                Column {
                    if (target.issues.isNotEmpty()) {
                        Text(stringResource(R.string.layout_editor_file_issues_title))
                        target.issues.take(5).forEach {
                            Text("· " + stringResource(it.template, *it.args.toTypedArray()))
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (!target.isPreset) {
                        ScreenComponent.NavRow(
                            title = stringResource(R.string.layout_editor_edit),
                            onClick = { entryMenu = null; onEdit(target.id) },
                        )
                        ScreenComponent.GroupDivider()
                    }
                    ScreenComponent.NavRow(
                        title = stringResource(
                            if (isActive) R.string.layout_editor_deactivate
                            else R.string.layout_editor_activate,
                        ),
                        onClick = {
                            entryMenu = null
                            KeyboardManager.Keyboard.setActiveCustomLayoutId(
                                context,
                                if (isActive) null else target.id,
                            )
                            activeId = if (isActive) "" else target.id
                            notice = if (isActive) EditorNotice.Deactivated
                            else EditorNotice.Activated(target.name)
                            noticeSeq++
                        },
                    )
                    if (!target.isPreset) {
                        ScreenComponent.GroupDivider()
                        ScreenComponent.NavRow(
                            title = stringResource(R.string.layout_editor_export_yaml),
                            onClick = { exportLauncher.launch(target.name + ".yaml") },
                        )
                        ScreenComponent.GroupDivider()
                        ScreenComponent.NavRow(
                            title = stringResource(R.string.layout_editor_export_cross_device),
                            onClick = { crossDeviceExportLauncher.launch(target.name + ".json") },
                        )
                        ScreenComponent.GroupDivider()
                        ScreenComponent.NavRow(
                            title = stringResource(R.string.layout_editor_rename),
                            onClick = { renameTarget = target; entryMenu = null },
                        )
                        ScreenComponent.GroupDivider()
                        ScreenComponent.NavRow(
                            title = stringResource(R.string.layout_editor_delete),
                            titleColor = MaterialTheme.colorScheme.error,
                            onClick = { deleteTarget = target; entryMenu = null },
                        )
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
        GlassAlertDialog(
            onDismissRequest = { extraMenu = null },
            title = { Text(target.name) },
            text = {
                Column {
                    Text(stringResource(R.string.layout_editor_meta, target.rows, target.keys))
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.layout_editor_extra_hint))
                }
            },
            confirmButton = {
                PrismTextButton(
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
                })
            },
            dismissButton = {
                PrismTextButton(text = stringResource(android.R.string.cancel), onClick = { extraMenu = null })
            },
        )
    }
}

private data class LayoutEntry(
    val id: String,
    val name: String,
    val rows: Int,
    val keys: Int,
    val issues: List<LayoutModelJson.LayoutDecodeIssue>,
    /** 预置布局包（F05b）：只读，不可编辑／重命名／删除／导出。 */
    val isPreset: Boolean = false,
)

private data class ImportOutcome(val imported: Int, val issues: List<String>)

/** G11：布局导出写盘（YAML 与跨端 JSON 共用）：读模型 → 编码 → 写所选文件。返回 null = 成功，否则为失败原因（沿用既有硬编码文案口径）。 */
private suspend fun writeLayoutExport(
    context: android.content.Context,
    uri: Uri,
    targetId: String,
    encode: (LayoutModel) -> String,
): String? = withContext(Dispatchers.IO) {
    runCatching {
        val decoded = CustomLayoutStore.loadModel(context, targetId)
            ?: return@runCatching context.getString(R.string.layout_editor_load_failed, targetId)
        val text = encode(decoded.model)
        context.contentResolver.openOutputStream(uri, "wt")?.use {
            it.write(text.toByteArray(Charsets.UTF_8))
        } ?: return@runCatching context.getString(R.string.layout_editor_write_failed)
        null
    }.getOrElse {
        (it as? LayoutYamlCodec.YamlException)?.format(context.resources)
            ?: it.message ?: context.getString(R.string.layout_editor_export_failed)
    }
}

/** G11：顶部导入的分支结果（跨端布局只暂存，不直接落盘）。 */
private sealed interface LayoutImportResult {
    data class CrossDevice(val layout: CrossDeviceJson.CrossDeviceLayout) : LayoutImportResult
    data object AppearanceMismatch : LayoutImportResult
    data class Legacy(val outcome: ImportOutcome) : LayoutImportResult
}

private fun readImportText(context: android.content.Context, uri: Uri): String {
    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > 1024 * 1024) throw LayoutYamlCodec.YamlException(R.string.layout_issue_yaml_too_large)
            out.write(buf, 0, n)
        }
        out.toByteArray()
    } ?: throw IllegalArgumentException(context.getString(R.string.layout_editor_read_failed))
    return bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
}

private fun importLayoutText(context: android.content.Context, uri: Uri, text: String): ImportOutcome {
    val issues = mutableListOf<String>()
    var imported = 0
    if (text.trimStart().startsWith("{")) {
        val name = uri.lastPathSegment
            ?.substringAfterLast('/')
            ?.removeSuffix(".json")
            ?.takeIf { CustomLayoutStore.isValidId(it) }
            ?: ("layout-" + UUID.randomUUID().toString().replace("-", "").take(8))
        val decoded = LayoutModelJson.decode(text, name)
            ?: throw IllegalArgumentException(context.getString(R.string.layout_editor_invalid_json))
        issues += decoded.issues.map { it.format(context.resources) }
        val id = if (CustomLayoutStore.loadModel(context, name) == null) name
        else "layout-" + UUID.randomUUID().toString().replace("-", "").take(8)
        val model = decoded.model.copy(layoutId = id)
        if (!CustomLayoutStore.saveModel(context, model, decoded.sourceTree)) {
            throw IllegalArgumentException(context.getString(R.string.layout_editor_import_cross_device_save_failed))
        }
        imported = 1
    } else {
        val decoded = LayoutYamlCodec.decode(text)
        issues += decoded.issues.map { it.text(context.resources) }
        for ((id, model) in decoded.layouts) {
            val targetId = if (CustomLayoutStore.loadModel(context, id) == null) id
            else "layout-" + UUID.randomUUID().toString().replace("-", "").take(8)
            val target = model.copy(layoutId = targetId)
            val problems = com.jobeen.hime.skin.layout.LayoutEditorValidator.validate(target)
            if (problems.isNotEmpty()) {
                issues += context.getString(
                    R.string.layout_editor_import_blocked,
                    target.name, problems.size, problems.first().format(context.resources),
                )
                continue
            }
            if (!CustomLayoutStore.saveModel(context, target)) {
                issues += context.getString(R.string.layout_editor_import_save_failed, target.name)
                continue
            }
            imported++
        }
        if (imported == 0 && issues.isEmpty()) throw IllegalArgumentException(context.getString(R.string.layout_editor_import_no_layout))
    }
    return ImportOutcome(imported, issues)
}

@Composable
private fun CreateLayoutDialog(onDismiss: () -> Unit, onCreate: (String, Boolean) -> Unit) {
    var name by remember { mutableStateOf("") }
    var seed26 by remember { mutableStateOf(true) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.layout_editor_new)) },
        text = {
            Column {
                PrismTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.layout_editor_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    PrismSmallButton(
                        text = stringResource(R.string.layout_editor_seed_26),
                        selected = seed26,
                        onClick = { seed26 = true },
                    )
                    PrismSmallButton(
                        text = stringResource(R.string.layout_editor_seed_blank),
                        selected = !seed26,
                        onClick = { seed26 = false },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.layout_editor_seed_hint))
            }
        },
        confirmButton = {
            PrismTextButton(
                text = stringResource(android.R.string.ok),
                enabled = name.trim().isNotEmpty(),
                onClick = { onCreate(name.trim(), seed26) },
            )
        },
        dismissButton = {
            PrismTextButton(text = stringResource(android.R.string.cancel), onClick = onDismiss)
        },
    )
}

@Composable
private fun RenameLayoutDialog(oldName: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(oldName) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.layout_editor_rename)) },
        text = {
            PrismTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.layout_editor_name_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            PrismTextButton(
                text = stringResource(android.R.string.ok),
                enabled = name.trim().isNotEmpty(),
                onClick = { onConfirm(name.trim()) },
            )
        },
        dismissButton = {
            PrismTextButton(text = stringResource(android.R.string.cancel), onClick = onDismiss)
        },
    )
}
