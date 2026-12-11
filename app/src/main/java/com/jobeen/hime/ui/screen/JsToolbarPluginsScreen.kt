// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.speech.cloud.SharedPrefsStore
import com.jobeen.hime.data.merge.BundledJsApps
import com.jobeen.hime.data.merge.JsPluginField
import com.jobeen.hime.data.merge.JsPluginFields
import com.jobeen.hime.data.merge.JsPluginImportPolicy
import com.jobeen.hime.data.merge.JsPluginMeta
import com.jobeen.hime.data.merge.JsPluginRecord
import com.jobeen.hime.data.merge.JsPluginSecrets
import com.jobeen.hime.data.merge.JsPluginStore
import com.jobeen.hime.data.merge.JsPluginValues
import com.jobeen.hime.data.merge.JsToolbarRuntime
import com.jobeen.hime.data.merge.JsToolbarSecretStore
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 列表一行：已装记录 + 是否内置预设（内置预设不可删除）。 */
private data class PluginListEntry(val record: JsPluginRecord, val isBundled: Boolean) {
    val providerId: String get() = record.meta.providerId
}

/** 待确认导入（识别成功、尚未落盘；确认后才调 jsToolbarImport 落盘）。 */
private data class PendingImport(
    val meta: JsPluginMeta,
    val fieldCount: Int,
    val replacesExisting: Boolean,
    val script: String,
    val sourceName: String,
)

/**
 * JS 工具栏插件管理页（F16，Job C G08）。
 *
 * 顶部导入行（顶栏“导入”）+ 平铺字母序列表（内置预设与导入平级，
 * 副标题写版本 + 来源）；点行进详情对话框（分节显示声明；有密钥
 * 声明的每密钥一行文本输入，密码态 + 可见切换，摘要“已设置／未
 * 设置”，密钥走 [JsPluginSecrets] 现成掩码口）；删除收进详情对话
 * 框底部（二次确认，按钮写“删除插件”）。
 *
 * 门控：脚本扩展默认关（[MergeFeatureGate.Feature.SCRIPT_EXT]），
 * 关时列表与导入都不可用——本页顶部即放同一总开关（与合并功能页
 * 的开关同一偏好键），不用先跳去别的页开。内置预设 3 个随工具栏
 * 提供（[BundledJsApps]），损坏／缺失的不进目录、如实报失败数。
 */
@Composable
fun JsToolbarPluginsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { JsPluginStore(context.filesDir) }
    val prefs = remember { SharedPrefsStore(context, JsPluginStore.DIR_NAME) }
    val secretStore = remember { JsToolbarSecretStore(prefs) }

    var gateOn by remember { mutableStateOf(MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.SCRIPT_EXT)) }
    var entries by remember { mutableStateOf<List<PluginListEntry>>(emptyList()) }
    var bundledFailures by remember { mutableStateOf<List<BundledJsApps.PresetFailure>>(emptyList()) }
    var notice by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<PluginListEntry?>(null) }
    var detailFields by remember { mutableStateOf<List<JsPluginField>?>(null) }
    var detailValues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var detailSecretStates by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<PluginListEntry?>(null) }
    var pendingImport by remember { mutableStateOf<PendingImport?>(null) }
    var selectField by remember { mutableStateOf<JsPluginField?>(null) }

    // 组合期预取的文案（lint 禁回调里调 stringResource；协程里只用此 val）。
    val gateOffText = stringResource(R.string.js_plugins_gate_off)
    val loadFailedText = stringResource(R.string.js_plugins_load_failed)
    val importedFormat = stringResource(R.string.js_plugins_imported)
    val deletedText = stringResource(R.string.js_plugins_deleted)
    val deleteFailedText = stringResource(R.string.js_plugins_delete_failed)
    val tooLargeText = stringResource(R.string.js_plugins_reason_too_large)
    val reasonNoPlugin = stringResource(R.string.js_plugins_reason_no_plugin)
    val reasonNoCapability = stringResource(R.string.js_plugins_reason_no_capability)
    val reasonInvalidId = stringResource(R.string.js_plugins_reason_invalid_id)
    val reasonReservedId = stringResource(R.string.js_plugins_reason_reserved_id)
    val reasonNoHosts = stringResource(R.string.js_plugins_reason_no_hosts)
    val reasonLoadFailed = stringResource(R.string.js_plugins_reason_load_failed)
    val importFailedFormat = stringResource(R.string.js_plugins_import_failed)
    val secretSaveFailedText = stringResource(R.string.js_plugins_secret_save_failed)

    fun importFailureText(reason: JsPluginImportPolicy.Reason, detail: String): String {
        val reasonText = when (reason) {
            JsPluginImportPolicy.Reason.TOO_LARGE -> tooLargeText
            JsPluginImportPolicy.Reason.LOAD_FAILED -> reasonLoadFailed
            JsPluginImportPolicy.Reason.NO_PLUGIN -> reasonNoPlugin
            JsPluginImportPolicy.Reason.NO_CAPABILITY -> reasonNoCapability
            JsPluginImportPolicy.Reason.INVALID_ID -> reasonInvalidId
            JsPluginImportPolicy.Reason.RESERVED_ID -> reasonReservedId
            JsPluginImportPolicy.Reason.NO_HOSTS -> reasonNoHosts
        }
        val withDetail = if (detail.isNotBlank()) "$reasonText（$detail）" else reasonText
        return String.format(importFailedFormat, withDetail)
    }

    fun refresh() {
        scope.launch {
            val (imported, bundled, failures) = withContext(Dispatchers.IO) {
                val importedRecords = MergeWiring.jsToolbarList(context)
                val report = BundledJsApps.ensureLoaded(context)
                Triple(importedRecords, report.records, report.failures)
            }
            val importedIds = imported.map { it.meta.id }.toSet()
            val merged = (
                imported.map { PluginListEntry(it, isBundled = false) } +
                    bundled.filter { it.meta.id !in importedIds }
                        .map { PluginListEntry(it, isBundled = true) }
                ).sortedBy { it.record.meta.displayName }
            entries = merged
            bundledFailures = failures
        }
    }

    fun openDetail(entry: PluginListEntry) {
        detail = entry
        detailFields = null
        detailError = null
        detailValues = JsPluginValues.values(prefs, entry.providerId)
        detailSecretStates = emptyMap()
        scope.launch {
            val script = withContext(Dispatchers.IO) {
                if (entry.isBundled) {
                    BundledJsApps.readScript(context, entry.record.meta.id)
                } else {
                    store.readScript(entry.record.meta.id)
                }
            }
            val fields = withContext(Dispatchers.IO) {
                if (script == null) emptyList() else JsToolbarRuntime().describeFields(script)
            }
            // 详情已切走时不把旧插件的字段写回来。
            if (detail?.record?.meta?.id != entry.record.meta.id) return@launch
            detailFields = fields
            detailSecretStates = fields.filter { it.isSecret }.associate { field ->
                field.key to JsPluginSecrets.hasSecret(secretStore, entry.providerId, field.key)
            }
        }
    }

    fun savePlainValue(field: JsPluginField, value: String) {
        val entry = detail ?: return
        JsPluginValues.setValue(prefs, entry.providerId, field.key, value.ifEmpty { null })
        detailValues = JsPluginValues.values(prefs, entry.providerId)
    }

    fun saveSecret(field: JsPluginField, value: String) {
        val entry = detail ?: return
        // 掩码 = 未改动，不写；空 = 清除；其余 = 新密钥。
        if (value == JsPluginSecrets.MASK) return
        val ok = JsPluginSecrets.setSecret(
            secretStore, entry.providerId, field.key, value.ifEmpty { null },
        )
        if (ok) {
            detailSecretStates = detailSecretStates + (
                field.key to JsPluginSecrets.hasSecret(secretStore, entry.providerId, field.key)
                )
            detailError = null
        } else {
            detailError = secretSaveFailedText
        }
    }

    LaunchedEffect(Unit) {
        MergeWiring.syncFromPrefs(context)
        gateOn = MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.SCRIPT_EXT)
        refresh()
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            notice = null
            if (!MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.SCRIPT_EXT)) {
                notice = gateOffText
                return@launch
            }
            val bytes = withContext(Dispatchers.IO) { readBoundedBytes(context, uri) }
            if (bytes == null) {
                notice = loadFailedText
                return@launch
            }
            if (bytes.size > JsPluginMeta.MAX_SCRIPT_BYTES) {
                notice = String.format(
                    importFailedFormat,
                    "$tooLargeText（${bytes.size}）",
                )
                return@launch
            }
            val script = bytes.toString(Charsets.UTF_8)
            val inspected = withContext(Dispatchers.IO) {
                JsToolbarRuntime().inspect(script, importedIds = store.importedIds())
            }
            when (inspected) {
                is JsToolbarRuntime.ImportResult.Success -> {
                    pendingImport = PendingImport(
                        meta = inspected.meta,
                        fieldCount = inspected.fieldCount,
                        replacesExisting = inspected.replacesExisting,
                        script = script,
                        sourceName = displayNameOf(context, uri),
                    )
                }
                is JsToolbarRuntime.ImportResult.Failure -> {
                    notice = importFailureText(inspected.reason, inspected.detail)
                }
            }
        }
    }

    // 详情页返回：先回列表，不直接退出。
    BackHandler(enabled = detail != null) {
        detail = null
    }

    SettingsPageScaffold(
        title = stringResource(R.string.js_plugins_title),
        onBack = onBack,
        actions = {
            TextButton(onClick = { importLauncher.launch(arrayOf("text/javascript", "application/javascript", "text/plain", "*/*")) }) {
                Text(stringResource(R.string.layout_editor_import))
            }
        },
    ) {
        val noticeText = notice
        if (noticeText != null) {
            ScreenComponent.WarningCard {
                Text(noticeText)
            }
            Spacer(Modifier.height(12.dp))
        }
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_script_title)) {
            // 脚本扩展开关：有意与合并设置页复用同一偏好键
            // （merge_script_allow；去重检查 D4 已核、保留，勿拆，
            // 2026-12-03，PR #161）。两处开关改的是同一个值。
            val gateSwitchChange: (Boolean) -> Unit = { on ->
                MergeWiring.setFeature(context, MergeFeatureGate.Feature.SCRIPT_EXT, on)
                gateOn = on
                refresh()
            }
            PrismRow(
                title = stringResource(R.string.merged_script_title),
                subtitle = stringResource(R.string.js_plugins_gate_sub),
                modifier = Modifier.rowAnchor(stringResource(R.string.merged_script_title)),
                onClick = { gateSwitchChange(!gateOn) },
                showChevron = false,
                trailing = {
                    PrismSwitch(
                        checked = gateOn,
                        onCheckedChange = gateSwitchChange,
                    )
                },
            )
        }
        ScreenComponent.SettingsGroup(title = stringResource(R.string.js_plugins_installed)) {
            if (bundledFailures.isNotEmpty()) {
                Text(
                    text = String.format(
                        stringResource(R.string.js_plugins_bundled_failed),
                        bundledFailures.size,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (entries.isEmpty()) {
                Text(
                    text = stringResource(R.string.js_plugins_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                entries.forEach { entry ->
                    val version = entry.record.meta.version
                    val source = if (entry.isBundled) {
                        stringResource(R.string.js_plugins_builtin_source)
                    } else {
                        entry.record.sourceName
                    }
                    PrismRow(
                        title = entry.record.meta.displayName,
                        subtitle = if (version.isBlank()) source else "$version · $source",
                        modifier = Modifier.rowAnchor(entry.record.meta.displayName),
                        onClick = { openDetail(entry) },
                    )
                }
            }
        }
    }

    // 详情对话框：分节显示声明；有密钥声明的每密钥一行文本输入
    // （密码态 + 可见切换，摘要“已设置／未设置”）；删除收进底部。
    detail?.let { entry ->
        val fields = detailFields
        val visibleFields = fields?.let { list ->
            val current = JsPluginFields.currentValues(list, detailValues)
            list.filter { JsPluginFields.isVisible(it, current) }
        }.orEmpty()
        val declContent: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DeclRow(
                    label = stringResource(R.string.js_plugins_name),
                    value = entry.record.meta.displayName,
                )
                DeclRow(
                    label = stringResource(R.string.js_plugins_version),
                    value = entry.record.meta.version.ifBlank { "—" },
                )
                DeclRow(
                    label = "id",
                    value = entry.record.meta.id,
                )
                DeclRow(
                    label = stringResource(R.string.js_plugins_source),
                    value = if (entry.isBundled) {
                        stringResource(R.string.js_plugins_builtin_source)
                    } else {
                        entry.record.sourceName
                    },
                )
                DeclRow(
                    label = stringResource(R.string.js_plugins_hosts),
                    value = entry.record.meta.hosts.joinToString(", ").ifBlank {
                        stringResource(R.string.js_plugins_no_hosts)
                    },
                )
                DeclRow(
                    label = stringResource(R.string.js_plugins_commands),
                    value = if (entry.record.meta.apps.isEmpty()) {
                        stringResource(R.string.js_plugins_no_hosts)
                    } else {
                        entry.record.meta.apps.joinToString("\n") { app ->
                            "${app.label}（${app.command}）：${app.permissions.sorted().joinToString(", ")}"
                        }
                    },
                )
                if (entry.isBundled) {
                    Text(
                        text = stringResource(R.string.js_plugins_bundled_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        val fieldsContent: @Composable () -> Unit = {
            Column {
                val error = detailError
                if (error != null) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                when {
                    fields == null -> {
                        Text(
                            text = stringResource(R.string.js_plugins_detail_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    fields.isEmpty() -> {
                        Text(
                            text = stringResource(R.string.js_plugins_detail_no_fields),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    else -> {
                        visibleFields.forEach { field ->
                            key(field.key) {
                                when (field.kind) {
                                    JsPluginField.KIND_SECRET -> {
                                        FieldTextRow(
                                            field = field,
                                            initialValue = JsPluginSecrets.displayValue(
                                                secretStore, entry.providerId, field.key,
                                            ),
                                            isSecret = true,
                                            summary = if (detailSecretStates[field.key] == true) {
                                                stringResource(R.string.js_plugins_secret_set)
                                            } else {
                                                stringResource(R.string.js_plugins_secret_unset)
                                            },
                                            onSave = { saveSecret(field, it) },
                                        )
                                    }
                                    JsPluginField.KIND_SELECT -> {
                                        val current = detailValues[field.key]
                                            ?: field.defaultValue
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { selectField = field }
                                                .padding(vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = field.label,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                )
                                                Text(
                                                    text = JsPluginFields.displayValue(field, current),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                    JsPluginField.KIND_SWITCH -> {
                                        val fieldChecked = (detailValues[field.key]
                                            ?: field.defaultValue) == "true"
                                        val fieldSwitchChange: (Boolean) -> Unit = { checked ->
                                            savePlainValue(
                                                field,
                                                if (checked) "true" else "false",
                                            )
                                        }
                                        PrismRow(
                                            title = field.label,
                                            subtitle = field.description.ifBlank { null },
                                            modifier = Modifier.rowAnchor(field.label),
                                            onClick = { fieldSwitchChange(!fieldChecked) },
                                            showChevron = false,
                                            trailing = {
                                                PrismSwitch(
                                                    checked = fieldChecked,
                                                    onCheckedChange = fieldSwitchChange,
                                                )
                                            },
                                        )
                                    }
                                    else -> {
                                        FieldTextRow(
                                            field = field,
                                            initialValue = detailValues[field.key]
                                                ?: field.defaultValue,
                                            isSecret = false,
                                            summary = null,
                                            onSave = { savePlainValue(field, it) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        SettingsDialog(
            onDismissRequest = { detail = null },
            title = entry.record.meta.displayName,
            sections = listOf(
                stringResource(R.string.js_plugins_detail_decl) to declContent,
                stringResource(R.string.js_plugins_detail_fields) to fieldsContent,
            ),
            actions = buildList {
                if (!entry.isBundled) {
                    add(
                        SettingsDialogAction(
                            text = stringResource(R.string.js_plugins_delete),
                            onClick = { deleteTarget = entry },
                            color = MaterialTheme.colorScheme.error,
                        ),
                    )
                }
                add(
                    SettingsDialogAction(
                        text = stringResource(R.string.cancel),
                        onClick = { detail = null },
                    ),
                )
            },
        )
    }

    // 单选字段对话框（select kind：选项即声明，不另造输入框）。
    selectField?.let { field ->
        val current = detailValues[field.key] ?: field.defaultValue
        val labels = field.options.map { it.label }
        val selected = field.options.indexOfFirst { it.value == current }
        ScreenComponent.SingleChoiceDialog(
            title = field.label,
            options = labels,
            selectedIndex = selected,
            onSelect = { index ->
                val option = field.options.getOrNull(index) ?: return@SingleChoiceDialog
                savePlainValue(field, option.value)
                selectField = null
            },
            onDismiss = { selectField = null },
        )
    }

    // 删除二次确认（按钮写动词“删除插件”）。
    deleteTarget?.let { target ->
        SettingsConfirmDialog(
            onDismissRequest = { deleteTarget = null },
            title = stringResource(R.string.js_plugins_delete),
            text = stringResource(R.string.js_plugins_delete_confirm, target.record.meta.displayName),
            confirmText = stringResource(R.string.js_plugins_delete),
            onConfirm = {
                deleteTarget = null
                val closingDetail = detail?.record?.meta?.id == target.record.meta.id
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        MergeWiring.jsToolbarDelete(context, target.record.meta.id)
                    }
                    if (ok) {
                        if (closingDetail) detail = null
                        notice = deletedText
                        refresh()
                    } else {
                        notice = deleteFailedText
                    }
                }
            },
            dismissText = stringResource(R.string.cancel),
            confirmColor = MaterialTheme.colorScheme.error,
        )
    }

    // 导入确认对话框：识别成功后逐项列声明（名称／版本／命令／权限／
    // 是否覆盖），确认后才调 jsToolbarImport 落盘（导入即启用）。
    pendingImport?.let { pending ->
        val importDeclContent: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DeclRow(
                    label = stringResource(R.string.js_plugins_name),
                    value = pending.meta.displayName,
                )
                DeclRow(
                    label = stringResource(R.string.js_plugins_version),
                    value = pending.meta.version.ifBlank { "—" },
                )
                DeclRow(
                    label = "id",
                    value = pending.meta.id,
                )
                DeclRow(
                    label = stringResource(R.string.js_plugins_hosts),
                    value = pending.meta.hosts.joinToString(", ").ifBlank {
                        stringResource(R.string.js_plugins_no_hosts)
                    },
                )
                DeclRow(
                    label = stringResource(R.string.js_plugins_commands),
                    value = if (pending.meta.apps.isEmpty()) {
                        stringResource(R.string.js_plugins_no_hosts)
                    } else {
                        pending.meta.apps.joinToString("\n") { app ->
                            "${app.label}（${app.command}）：${app.permissions.sorted().joinToString(", ")}"
                        }
                    },
                )
                DeclRow(
                    label = stringResource(R.string.js_plugins_fields),
                    value = String.format(
                        stringResource(R.string.js_plugins_field_count),
                        pending.fieldCount,
                    ),
                )
                if (pending.replacesExisting) {
                    Text(
                        text = stringResource(R.string.js_plugins_overwrite_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        SettingsDialog(
            onDismissRequest = { pendingImport = null },
            title = stringResource(R.string.js_plugins_import_confirm_title),
            sections = listOf(
                stringResource(R.string.js_plugins_detail_decl) to importDeclContent,
            ),
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { pendingImport = null },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.layout_editor_import),
                    onClick = {
                        val confirmed = pending
                        pendingImport = null
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                MergeWiring.jsToolbarImport(
                                    context, confirmed.script, confirmed.sourceName,
                                )
                            }
                            when (result) {
                                is JsToolbarRuntime.ImportResult.Success -> {
                                    notice = String.format(
                                        importedFormat, result.meta.displayName,
                                    )
                                    refresh()
                                }
                                is JsToolbarRuntime.ImportResult.Failure -> {
                                    notice = importFailureText(result.reason, result.detail)
                                }
                            }
                        }
                    },
                ),
            ),
        )
    }
}

/** 声明行：标签小字 + 值正文（与本页各对话框共用）。 */
@Composable
private fun DeclRow(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** 文本／密钥输入行：失焦保存；密钥默认掩码显示，不回显明文。 */
@Composable
private fun FieldTextRow(
    field: JsPluginField,
    initialValue: String,
    isSecret: Boolean,
    summary: String?,
    onSave: (String) -> Unit,
) {
    var text by remember(field.key) { mutableStateOf(initialValue) }
    var visible by remember(field.key) { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(field.label) },
            singleLine = true,
            visualTransformation = if (isSecret && !visible) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
            trailingIcon = if (isSecret) {
                {
                    IconButton(onClick = { visible = !visible }) {
                        Icon(
                            imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = null,
                        )
                    }
                }
            } else {
                null
            },
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { state ->
                    if (!state.isFocused) onSave(text)
                },
        )
        if (field.description.isNotEmpty()) {
            Text(
                text = field.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (summary != null) {
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** 有界读文件（上限 256 KiB + 1，超限返回原字节由调用方判；读失败返回 null）。 */
private fun readBoundedBytes(context: Context, uri: Uri): ByteArray? {
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > JsPluginMeta.MAX_SCRIPT_BYTES + 1) {
                    out.write(buf, 0, n)
                    break
                }
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }.getOrNull()
}

/** 文件选择器的显示名（OpenableColumns 优先，回落到 uri 末段）。 */
private fun displayNameOf(context: Context, uri: Uri): String {
    val fromColumns = runCatching {
        context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
    return fromColumns?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: "plugin.js"
}
