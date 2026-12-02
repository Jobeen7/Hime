// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.jobeen.hime.R
import com.jobeen.hime.data.merge.AiHttp
import com.jobeen.hime.data.merge.Assistant
import com.jobeen.hime.data.merge.JyutpingGlossSeed
import com.jobeen.hime.data.merge.MultilangInstall
import com.jobeen.hime.data.merge.MultilangSchemes
import com.jobeen.hime.data.merge.ClipboardSync
import com.jobeen.hime.data.merge.EngineLink
import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.ui.settings.GlossDictionaryStatus
import com.jobeen.hime.data.merge.NeighborCorrection
import com.jobeen.hime.data.merge.ScriptExtension
import com.jobeen.hime.data.merge.UnifiedBackup

/**
 * 合并功能页：按现有设置页风格（SettingsPageScaffold + SettingsGroup）组织的
 * 可找到的设置入口：功能开关（中文标签+说明+Switch）、方案点选、助手演示、
 * 多语言路由、外部编解码、布局导入、悬浮尺寸与模块自检。纯设置层，
 * 不碰键盘服务与引擎热路径；重功能经 MergeFeatureGate 门控，未开启有默认值。
 */
@Composable
fun MergedScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var gates by remember { mutableStateOf(MergeWiring.gateSnapshot(context)) }
    var schemeId by remember { mutableStateOf(MergeWiring.currentScheme(context)) }
    var layoutText by remember { mutableStateOf("") }
    var layoutResult by remember { mutableStateOf("") }
    var layoutId by remember { mutableStateOf("") }
    var fuzzyResult by remember { mutableStateOf("") }
    var bdsResult by remember { mutableStateOf("") }
    var skinResult by remember { mutableStateOf("") }
    var customLayoutName by remember { mutableStateOf(MergeWiring.currentCustomLayout(context)) }
    var dictText by remember { mutableStateOf("") }
    var dictResult by remember { mutableStateOf("") }
    val dictScope = rememberCoroutineScope()
    var checkResult by remember { mutableStateOf("") }
    var backupResult by remember { mutableStateOf("") }
    var scriptArg by remember { mutableStateOf("Hime") }
    var scriptResult by remember { mutableStateOf("") }
    var syncResult by remember { mutableStateOf("") }
    // 接线状态：端点配置决定真实反应路径（未配置绝不联网）
    val assistantConfigured = remember(gates) { MergeWiring.assistantEndpoint(context).isNotEmpty() }
    val externalIpcOn = remember(gates) { MergeWiring.externalTarget(context) != null }
    var assistantIntent by remember { mutableStateOf(Assistant.Intent.SUMMARIZE) }
    var assistantContext by remember { mutableStateOf("") }
    var assistantCommand by remember { mutableStateOf("/summarize") }
    val assistantPromptText = remember(assistantIntent, assistantContext) {
        MergeWiring.assistantPrompt(assistantIntent, assistantContext)
    }
    val assistantParseText = remember(assistantCommand) {
        MergeWiring.assistantParseIntent(assistantCommand)
    }
    val assistantCleanText = remember(assistantContext) {
        MergeWiring.assistantCleanReply(assistantContext).take(120)
    }
    var multilangInput by remember { mutableStateOf("") }
    val multilangResult = remember(multilangInput) { MergeWiring.multilangRoute(multilangInput) }
    var externalInput by remember { mutableStateOf("") }
    var aiEndpointInput by remember { mutableStateOf(MergeWiring.assistantEndpoint(context)) }
    var externalEndpointInput by remember { mutableStateOf(MergeWiring.externalEndpoint(context)) }
    var endpointNotice by remember { mutableStateOf<String?>(null) }
    val externalBytes = remember(externalInput) { MergeWiring.externalEncode(externalInput) }
    val externalDecoded = remember(externalBytes) { MergeWiring.externalDecode(externalBytes) }
    val emptyResultText = stringResource(R.string.merged_empty_result)
    val endpointSavedText = stringResource(R.string.merged_endpoint_saved)
    val endpointInvalidText = stringResource(R.string.merged_endpoint_invalid)
    val appliedOkText = stringResource(R.string.merged_applied_ok)
    val appliedFailText = stringResource(R.string.merged_applied_fail)
    val fuzzyOkText = stringResource(R.string.merged_fuzzy_ok)
    val fuzzyFailText = stringResource(R.string.merged_fuzzy_fail)
    val bdsOkText = stringResource(R.string.merged_bds_ok)
    val bdsFailText = stringResource(R.string.merged_bds_fail)
    // 多语言目录回调内用的文案须在组合阶段预解析（回调内不可用 stringResource）
    val multilangNotConnectedText = stringResource(R.string.merged_multilang_not_connected)
    val multilangNotInstalledText = stringResource(R.string.merged_multilang_not_installed)
    val multilangInstalledText = stringResource(R.string.merged_multilang_installed)
    val multilangCurrentText = stringResource(R.string.merged_multilang_current)
    val multilangSwitchedText = stringResource(R.string.merged_multilang_switched)
    val multilangDownloadOkText = stringResource(R.string.merged_multilang_download_ok)
    val multilangDownloadFailedText = stringResource(R.string.merged_multilang_download_failed)
    val multilangInvalidUrlText = stringResource(R.string.merged_multilang_invalid_url)
    val multilangVerifyFailedText = stringResource(R.string.merged_multilang_verify_failed)
    val multilangBusyText = stringResource(R.string.merged_multilang_busy)
    val multilangDownloadingText = stringResource(R.string.merged_multilang_downloading)
    val multilangGlossNotFoundText = stringResource(R.string.merged_multilang_gloss_not_found)
    // A1磁盘池：设置页预览与输入启动共用磁盘已装池（enabled 顺序 ∩ 磁盘），
    // 不再用内置池参考，避免“预览命中、启动失配”的观测差；池读取失败
    // 返回 null 时 previewScheme 保持当前方案，UI 另行明示失败、不盲切。
    val schemePool = remember { MergeWiring.installedSchemePool(context) }
    val poolFailed = schemePool == null
    val resolvedScheme = remember(schemeId) { MergeWiring.previewScheme(context, schemeId) ?: schemeId }
    // 多语言目录：已装集合现算（下载/切换成功后刷新，不缓存旧值）
    var multilangInstalled by remember { mutableStateOf(schemePool?.toSet() ?: emptySet()) }
    var multilangNotice by remember { mutableStateOf<String?>(null) }
    var multilangUrl by remember { mutableStateOf("") }
    var multilangDownloading by remember { mutableStateOf(false) }
    var multilangProgress by remember { mutableStateOf("") }
    var glossInput by remember { mutableStateOf("") }
    var glossResult by remember { mutableStateOf<String?>(null) }
    val multilangScope = rememberCoroutineScope()
    // 预览几何用真实屏幕宽高（displayMetrics），不得硬编码 1080/1920 演示尺寸
    val displayW = remember { context.resources.displayMetrics.widthPixels }
    val displayH = remember { context.resources.displayMetrics.heightPixels }
    val floatingSize = remember(gates, displayW) { MergeWiring.floatingSize(context, displayW, 400) }
    val bdsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            val ok = if (bytes == null || bytes.isEmpty() || layoutId.trim().isEmpty()) false
                else MergeWiring.applyBdsSkin(context, bytes, layoutId.trim())
            if (ok) customLayoutName = layoutId.trim()
            bdsResult = if (ok) bdsOkText else bdsFailText
        }
    }
    val skinOkText = stringResource(R.string.merged_skin_ok)
    val skinFailText = stringResource(R.string.merged_skin_fail)
    val skinPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            val fileName = runCatching {
                uri.lastPathSegment?.substringAfterLast('/') ?: "skin"
            }.getOrDefault("skin")
            if (bytes == null || bytes.isEmpty()) {
                skinResult = skinFailText
            } else {
                val result = MergeWiring.importSkin(context, bytes, fileName)
                val skinId = result.skinId
                val ok = skinId != null && result.snapshot != null &&
                    MergeWiring.activateSkin(context, skinId)
                if (ok) customLayoutName = skinId
                skinResult = if (ok) {
                    skinOkText
                } else {
                    val reason = result.issues.firstOrNull()?.let { "${it.code}：${it.detail}" }
                    if (reason != null) "$skinFailText（$reason）" else skinFailText
                }
            }
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.merged_title),
        onBack = onBack,
    ) {
        // 功能开关
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_group_features)) {
            val labels = listOf(
                MergeFeatureGate.Feature.FLOATING to (stringResource(R.string.merged_floating_title) to stringResource(R.string.merged_floating_sub)),
                MergeFeatureGate.Feature.CLIPBOARD_SYNC to (stringResource(R.string.merged_clipboard_title) to stringResource(R.string.merged_clipboard_sub)),
                MergeFeatureGate.Feature.AI_ASSISTANT to (stringResource(R.string.merged_assistant_title) to stringResource(R.string.merged_assistant_sub)),
                MergeFeatureGate.Feature.MULTILANG_ENGINE to (stringResource(R.string.merged_multilang_title) to stringResource(R.string.merged_multilang_sub)),
                MergeFeatureGate.Feature.EXTERNAL_ENGINE to (stringResource(R.string.merged_external_title) to stringResource(R.string.merged_external_sub)),
                MergeFeatureGate.Feature.SCRIPT_EXT to (stringResource(R.string.merged_script_title) to stringResource(R.string.merged_script_sub)),
                MergeFeatureGate.Feature.BACKUP to (stringResource(R.string.merged_backup_title) to stringResource(R.string.merged_backup_sub)),
                MergeFeatureGate.Feature.LAYOUT_CONVERT to (stringResource(R.string.merged_layoutconv_title) to stringResource(R.string.merged_layoutconv_sub)),
                MergeFeatureGate.Feature.IDS_LOOKUP to (stringResource(R.string.ids_reverse_title) to stringResource(R.string.row_sub_ids_reverse)),
            )
            for ((feature, pair) in labels) {
                ScreenComponent.SwitchRow(
                    title = pair.first,
                    subtitle = pair.second,
                    checked = gates[feature] == true,
                    onCheckedChange = { on ->
                        MergeWiring.setFeature(context, feature, on)
                        gates = gates + (feature to on)
                    },
                )
            }
            Text(
                text = stringResource(R.string.merged_script_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 服务端点（仅保存，不联网）
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_group_endpoints)) {
            Text(
                text = stringResource(R.string.merged_endpoint_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = aiEndpointInput,
                onValueChange = { aiEndpointInput = it; endpointNotice = null },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.merged_ai_endpoint)) },
                placeholder = { Text(stringResource(R.string.merged_ai_endpoint_hint)) },
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = externalEndpointInput,
                onValueChange = { externalEndpointInput = it; endpointNotice = null },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.merged_external_endpoint)) },
                placeholder = { Text(stringResource(R.string.merged_external_endpoint_hint)) },
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = {
                    val ai = aiEndpointInput.trim()
                    val ext = externalEndpointInput.trim()
                    val aiValid = ai.isEmpty() || AiHttp.isAllowedBaseUrl(ai)
                    val extValid = ext.isEmpty() || EngineLink.parseTarget(ext) != null
                    if (!aiValid || !extValid) {
                        endpointNotice = null
                    } else {
                        MergeWiring.setAssistantEndpoint(context, ai)
                        MergeWiring.setExternalEndpoint(context, ext)
                        aiEndpointInput = ai
                        externalEndpointInput = ext
                    }
                    endpointNotice = if (aiValid && extValid) {
                        endpointSavedText
                    } else {
                        endpointInvalidText
                    }
                },
            ) { Text(stringResource(R.string.merged_endpoint_save)) }
            if (endpointNotice != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = endpointNotice!!,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 方案
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_group_scheme)) {
            Text(
                text = stringResource(R.string.merged_scheme_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.merged_scheme_current) + ": " + schemeId,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(R.string.merged_scheme_resolved) + ": " + resolvedScheme,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (poolFailed) {
                Text(
                    text = stringResource(R.string.merged_scheme_pool_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            for (preset in MergeWiring.schemePresets()) {
                MergedSchemeRow(
                    name = preset.name,
                    info = preset.id + " · " + preset.packageName,
                    selected = preset.id == schemeId,
                    selectedLabel = stringResource(R.string.merged_scheme_selected),
                    onClick = {
                        MergeWiring.setScheme(context, preset.id)
                        schemeId = preset.id
                    },
                )
            }
        }

        // 助手演示
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_group_assistant)) {
            val intents = listOf(
                Assistant.Intent.SUMMARIZE to stringResource(R.string.merged_intent_summarize),
                Assistant.Intent.TRANSLATE to stringResource(R.string.merged_intent_translate),
                Assistant.Intent.REWRITE to stringResource(R.string.merged_intent_rewrite),
                Assistant.Intent.UNKNOWN to stringResource(R.string.merged_intent_unknown),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((intent, label) in intents) {
                    if (intent == assistantIntent) {
                        Button(onClick = { assistantIntent = intent }) { Text(label) }
                    } else {
                        OutlinedButton(onClick = { assistantIntent = intent }) { Text(label) }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = assistantContext,
                onValueChange = { assistantContext = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.merged_assistant_context)) },
                placeholder = { Text(stringResource(R.string.merged_assistant_context_hint)) },
            )
            Text(
                text = stringResource(R.string.merged_assistant_prompt) + ": " + (assistantPromptText.ifBlank { "" }),
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = assistantCommand,
                onValueChange = { assistantCommand = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.merged_assistant_command)) },
                placeholder = { Text(stringResource(R.string.merged_assistant_command_hint)) },
            )
            Text(
                text = stringResource(R.string.merged_assistant_parse) + ": " + assistantParseText,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(R.string.merged_assistant_clean) + ": " + (assistantCleanText.ifBlank { "" }),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 多语言路由：路由测试 + 方案目录（下载/安装/切换）+ 释义查询
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_group_multilang)) {
            OutlinedTextField(
                value = multilangInput,
                onValueChange = { multilangInput = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.merged_multilang_input)) },
                placeholder = { Text(stringResource(R.string.merged_multilang_input_hint)) },
            )
            Text(
                text = stringResource(R.string.merged_multilang_result) + ": " + multilangResult,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.merged_multilang_directory),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for (scheme in MultilangSchemes.CATALOG) {
                val status = MultilangInstall.statusOf(scheme.id, multilangInstalled)
                val isCurrent = scheme.id == schemeId
                val statusText = when {
                    status == MultilangInstall.SchemeStatus.NOT_CONNECTED -> multilangNotConnectedText
                    isCurrent -> multilangCurrentText
                    status == MultilangInstall.SchemeStatus.INSTALLED -> multilangInstalledText
                    else -> multilangNotInstalledText
                }
                MergedSchemeRow(
                    name = scheme.display,
                    info = scheme.id + " · " + statusText,
                    selected = isCurrent,
                    selectedLabel = multilangCurrentText,
                    onClick = {
                        when {
                            status == MultilangInstall.SchemeStatus.NOT_CONNECTED -> {
                                multilangNotice = scheme.display + "：" + multilangNotConnectedText
                            }
                            isCurrent -> multilangNotice = null
                            status == MultilangInstall.SchemeStatus.INSTALLED -> {
                                val target = MultilangInstall.switchTarget(multilangInstalled, scheme.id)
                                if (target != null) {
                                    MergeWiring.setScheme(context, target)
                                    schemeId = target
                                    multilangNotice = multilangSwitchedText
                                }
                            }
                            else -> multilangNotice = scheme.display + "：" + multilangNotInstalledText
                        }
                    },
                )
            }
            // 粤语下载安装：只有已接引擎的方案有此入口；其余目录项无下载入口。
            if (MultilangInstall.statusOf(MultilangSchemes.JYUTPING_ID, multilangInstalled) ==
                MultilangInstall.SchemeStatus.NOT_INSTALLED
            ) {
                OutlinedTextField(
                    value = multilangUrl,
                    onValueChange = { multilangUrl = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.merged_multilang_download_url)) },
                    placeholder = { Text(stringResource(R.string.merged_multilang_download_url_hint)) },
                )
                Button(
                    onClick = {
                        if (multilangDownloading) return@Button
                        multilangDownloading = true
                        multilangNotice = null
                        multilangScope.launch {
                            val outcome = MultilangDownloadRunner.downloadAndInstall(context, multilangUrl) { bytes, total ->
                                multilangProgress = if (total > 0) "$bytes / $total" else "$bytes"
                            }
                            multilangDownloading = false
                            when (outcome) {
                                is MultilangDownloadOutcome.Success -> {
                                    multilangInstalled = MergeWiring.installedSchemePool(context)?.toSet()
                                        ?: multilangInstalled
                                    if (MultilangSchemes.JYUTPING_ID in outcome.schemaIds) {
                                        MergeWiring.setScheme(context, MultilangSchemes.JYUTPING_ID)
                                        schemeId = MultilangSchemes.JYUTPING_ID
                                    }
                                    multilangNotice = multilangDownloadOkText
                                }
                                is MultilangDownloadOutcome.Failed -> {
                                    multilangNotice = when (outcome.code) {
                                        "invalid_url" -> multilangInvalidUrlText
                                        "verify_failed" -> multilangVerifyFailedText
                                        "busy" -> multilangBusyText
                                        else -> multilangDownloadFailedText + "（" + outcome.code + "）"
                                    }
                                }
                            }
                        }
                    },
                    enabled = !multilangDownloading,
                ) {
                    Text(if (multilangDownloading) multilangDownloadingText else stringResource(R.string.merged_multilang_download_install))
                }
                if (multilangDownloading && multilangProgress.isNotEmpty()) {
                    Text(
                        text = multilangProgress,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (multilangNotice != null) {
                Text(
                    text = multilangNotice!!,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.merged_multilang_gloss_title),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            GlossDictionaryStatus()
            OutlinedTextField(
                value = glossInput,
                onValueChange = { glossInput = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.merged_multilang_gloss_input)) },
                placeholder = { Text(stringResource(R.string.merged_multilang_gloss_hint)) },
            )
            Button(onClick = {
                val gloss = JyutpingGlossSeed.lookup(glossInput)
                glossResult = gloss?.text ?: multilangGlossNotFoundText
            }) { Text(stringResource(R.string.merged_multilang_gloss_lookup)) }
            if (glossResult != null) {
                Text(
                    text = glossResult!!,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        // 外部引擎
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_group_external)) {
            OutlinedTextField(
                value = externalInput,
                onValueChange = { externalInput = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.merged_external_input)) },
                placeholder = { Text(stringResource(R.string.merged_external_input_hint)) },
            )
            Text(
                text = stringResource(R.string.merged_external_encoded) + ": " + externalBytes.size.toString(),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(R.string.merged_external_decoded) + ": " + externalDecoded,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(R.string.merged_external_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 状态
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_status)) {
            for (line in MergeWiring.statusLines()) {
                Text(line, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // 布局导入
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_layout)) {
            OutlinedTextField(
                value = layoutText,
                onValueChange = { layoutText = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.merged_layout_hint)) },
            )
            Text(
                text = stringResource(R.string.merged_layout_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val keys: List<LayoutImport.KeyDef> = MergeWiring.parseLayoutYaml(layoutText)
                        layoutResult = if (keys.isEmpty()) {
                            emptyResultText
                        } else {
                            appendLayoutConvert(keys)
                        }
                    },
                ) { Text(stringResource(R.string.merged_parse_yaml)) }
                Button(
                    onClick = {
                        val keys: List<LayoutImport.KeyDef> = MergeWiring.parseLayoutIni(layoutText)
                        layoutResult = if (keys.isEmpty()) {
                            emptyResultText
                        } else {
                            appendLayoutConvert(keys)
                        }
                    },
                ) { Text(stringResource(R.string.merged_parse_ini)) }
            }
            if (layoutResult.isNotEmpty()) {
                Text(layoutResult, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = layoutId,
                onValueChange = { layoutId = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.merged_layout_id_hint)) },
            )
            Text(
                text = stringResource(R.string.merged_current_layout) + ": " + customLayoutName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val ok = MergeWiring.applyLayoutFromYaml(context, layoutText, layoutId)
                        if (ok) customLayoutName = layoutId.trim()
                        layoutResult = if (ok) appliedOkText else appliedFailText
                    },
                ) { Text(stringResource(R.string.merged_apply_yaml)) }
                Button(
                    onClick = {
                        val ok = MergeWiring.applyLayoutFromIni(context, layoutText, layoutId)
                        if (ok) customLayoutName = layoutId.trim()
                        layoutResult = if (ok) appliedOkText else appliedFailText
                    },
                ) { Text(stringResource(R.string.merged_apply_ini)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { bdsPicker.launch(arrayOf("*/*")) },
                ) { Text(stringResource(R.string.merged_apply_bds)) }
                OutlinedButton(
                    onClick = { skinPicker.launch(arrayOf("*/*")) },
                ) { Text(stringResource(R.string.merged_skin_import)) }
            }
            if (bdsResult.isNotEmpty()) {
                Text(bdsResult, style = MaterialTheme.typography.bodySmall)
            }
            if (skinResult.isNotEmpty()) {
                Text(skinResult, style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        dictScope.launch {
                            val ok = MergeWiring.applyFuzzyPatch(context)
                            fuzzyResult = if (ok) fuzzyOkText else fuzzyFailText
                        }
                    },
                ) { Text(stringResource(R.string.merged_apply_fuzzy)) }
            }
            if (fuzzyResult.isNotEmpty()) {
                Text(fuzzyResult, style = MaterialTheme.typography.bodySmall)
            }
        }

        // 词库导入（F01）
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_dict)) {
            OutlinedTextField(
                value = dictText,
                onValueChange = { dictText = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.merged_dict_hint)) },
            )
            Text(
                text = stringResource(R.string.merged_dict_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        // 词库导入含磁盘 IO，须在 IO 线程执行，结果回主线程写状态；
                        // 在主线程直调可被大词库卡住或触发 ANR。
                        dictScope.launch {
                            dictResult = withContext(Dispatchers.IO) {
                                MergeWiring.importUserDictToDiskAndLive(context, dictText)
                            }
                        }
                    },
                ) { Text(stringResource(R.string.merged_dict_import)) }
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            android.content.Intent(
                                context,
                                com.jobeen.hime.ui.DictionarySettingsActivity::class.java,
                            ),
                        )
                    },
                ) { Text(stringResource(R.string.merged_dict_open)) }
            }
            if (dictResult.isNotEmpty()) {
                Text(dictResult, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // 悬浮尺寸
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_floating)) {
            Text(
                "${floatingSize.first} x ${floatingSize.second}",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = stringResource(R.string.merged_floating_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 接线状态（真反应路径说明）
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_status_wiring)) {
            Text(
                text = stringResource(R.string.merged_status_assistant) + ": " + (if (assistantConfigured) stringResource(R.string.merged_status_configured) else stringResource(R.string.merged_status_not_configured)),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(R.string.merged_status_external) + ": " + (if (externalIpcOn) stringResource(R.string.merged_status_ipc) else stringResource(R.string.merged_status_echo)),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(R.string.merged_status_multilang_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.merged_status_floating_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 备份操作（门控 BACKUP：真落盘与还原）
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_backup_io)) {
            Text(
                text = stringResource(R.string.merged_backup_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        dictScope.launch {
                            backupResult = withContext(Dispatchers.IO) {
                                MergeWiring.backupNow(context)
                            }
                        }
                    },
                ) { Text(stringResource(R.string.merged_backup_now)) }
                Button(
                    onClick = {
                        dictScope.launch {
                            backupResult = withContext(Dispatchers.IO) {
                                MergeWiring.backupRestore(context)
                            }
                        }
                    },
                ) { Text(stringResource(R.string.merged_backup_restore)) }
            }
            if (backupResult.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.merged_backup_result) + ": " + backupResult,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        // 脚本白名单演示（门控 SCRIPT_EXT：首个真实执行入口）
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_script_demo)) {
            Text(
                text = stringResource(R.string.merged_script_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = scriptArg,
                onValueChange = { scriptArg = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.merged_script_arg)) },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        dictScope.launch {
                            scriptResult = withContext(Dispatchers.IO) {
                                MergeWiring.scriptRun(context, scriptArg)
                            }
                        }
                    },
                ) { Text(stringResource(R.string.merged_script_run)) }
            }
            if (scriptResult.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.merged_script_result) + ": " + scriptResult,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        // 剪贴板同步快照（门控 CLIPBOARD_SYNC：本地真源快照）
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_clip_sync)) {
            Text(
                text = stringResource(R.string.merged_clip_sync_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        dictScope.launch {
                            syncResult = withContext(Dispatchers.IO) {
                                MergeWiring.clipboardSyncSnapshot(context)
                            }
                        }
                    },
                ) { Text(stringResource(R.string.merged_clip_sync_run)) }
            }
            if (syncResult.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.merged_clip_sync_result) + ": " + syncResult,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        // 自检
        ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_selfcheck)) {
            Button(
                onClick = { checkResult = runSelfCheck(context) },
            ) { Text(stringResource(R.string.merged_selfcheck_run)) }
            if (checkResult.isNotEmpty()) {
                Text(checkResult, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun MergedSchemeRow(
    name: String,
    info: String,
    selected: Boolean,
    selectedLabel: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = name, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = info,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (selected) {
            Text(
                text = selectedLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** 模块自检：经 MergeWiring 逐项调用全部 18 个模块（样本输入），结果只影响设置页展示；单个模块异常不影响其余行。 */
private fun runSelfCheck(context: Context): String {
    val sb = StringBuilder()
    fun line(label: String, block: () -> Any?) {
        sb.append(label).append(": ")
        sb.append(runCatching(block).getOrElse { "ERR:${it.javaClass.simpleName}" }).append("\n")
    }
    line("neighbor") { MergeWiring.neighborCorrect(context, 'g') }
    line("fuzzy-candidates") { com.jobeen.hime.data.merge.FuzzySound.candidatesFor("zhuang").joinToString(",") }
    line("chunk") { MergeWiring.chunkClipboard(context, "Hime ".repeat(300)).size }
    line("scheme") { MergeWiring.currentScheme(context) }
    line("presets") { MergeWiring.schemePresets().joinToString(",") { it.name } }
    line("assistant") { MergeWiring.assistantPrompt(Assistant.Intent.SUMMARIZE, "demo context").take(40) }
    line("assistantAll") {
        listOf(
            Assistant.Intent.TRANSLATE,
            Assistant.Intent.REWRITE,
            Assistant.Intent.UNKNOWN,
        ).joinToString("|") { MergeWiring.assistantPrompt(it, "demo context").take(24) }
    }
    line("assistantParse") {
        listOf("/summarize", "/translate", "/rewrite", "总结", "翻译", "改写", "xyz")
            .joinToString(",") { MergeWiring.assistantParseIntent(it) }
    }
    line("assistantClean") { MergeWiring.assistantCleanReply("  hello \nworld  ").length }
    line("multilang") { MergeWiring.multilangRoute("hello") }
    line("external") { MergeWiring.externalDecode(MergeWiring.externalEncode("Hime")) }
    line("script") { (MergeWiring.scriptValidate("demo", "1.0", listOf(ScriptExtension.Command("say", 1))) ?: "ok") }
    line("scriptBadName") {
        MergeWiring.scriptValidate("demo", "1.0", listOf(ScriptExtension.Command("x".repeat(40), 1)))
    }
    line("scriptBadCount") {
        MergeWiring.scriptValidate("demo", "1.0", listOf(ScriptExtension.Command("say", 99)))
    }
    line("backup") {
        val m = MergeWiring.backupBuild(listOf(UnifiedBackup.Entry("rime.lua", 42, "deadbeef")))
        if (m == null) "gated-off" else "verify=${MergeWiring.backupVerify(m)}"
    }
    line("clipsync") {
        val d = MergeWiring.clipboardSyncDiff(
            listOf(ClipboardSync.Entry("1", "a", 1)),
            listOf(ClipboardSync.Entry("1", "a", 1), ClipboardSync.Entry("2", "b", 1)),
        )
        "add=${d.add.size}"
    }
    line("keylayout") {
        val defs = MergeWiring.keyLayoutKeyDefs(9, "abcdefghijklmnopqrstuvwxyz", listOf(Pair(0, 2)))
        "n=${defs.size},valid=${MergeWiring.keyLayoutIsValid(defs.map { it.value }, "abcdefghijklmnopqrstuvwxyz")}"
    }
    line("keylayoutBad") { MergeWiring.keyLayoutGenerate(10, "abcdefghijklmnopqrstuvwxyz").size }
    line("keylayoutReorder") {
        val ok = MergeWiring.layoutEditorValidateIds(listOf("k1", "k2"))
        MergeWiring.layoutEditorReorder(listOf("k1", "k2"), listOf(Pair(0, 1)))?.joinToString(",") + "|ok=$ok"
    }
    line("layout") { MergeWiring.layoutToYaml(listOf(LayoutImport.KeyDef("a", "b"))) }
    line("dvorak") {
        MergeWiring.layoutToDvorak(
            listOf(LayoutImport.KeyDef("a", "b"), LayoutImport.KeyDef("c", "d")),
        ).size
    }
    line("features") { MergeWiring.featureEntries().size }
    line("neighborRec") {
        // F02：自检演示不得调 MergeWiring.neighborRecord（会污染真实
        // 学习计数并落盘），改走按方案隔离的直调演示（selfcheck 方案
        // 的计数只在内存、不持久化、不进生产纠错）。
        NeighborCorrection.recordMistake("selfcheck", 'g', 'f')
        NeighborCorrection.learnedForScheme("selfcheck")['g'] ?: '?'
    }
    line("presetOne") { MergeWiring.schemePreset("wusong")?.name ?: "none" }
    line("gates") {
        listOf(
            MergeWiring.isNeighborCorrectEnabled(context),
            MergeWiring.isFuzzyEnabled(context),
            MergeWiring.isClipboardChunkEnabled(context),
        ).toString()
    }
    val displayW = context.resources.displayMetrics.widthPixels
    val displayH = context.resources.displayMetrics.heightPixels
    line("floating") { MergeWiring.floatingFrame(context, 10, 10, 200, 100, displayW, displayH).toString() }
    return sb.toString().trimEnd()
}

/** 布局导入后的转换链（设置页真实入口）：解析结果追加 YAML 导出与 Dvorak 转换计数；
 *  门控关闭时两者返回空，此处不追加，保持原解析展示。 */
private fun appendLayoutConvert(keys: List<LayoutImport.KeyDef>): String {
    val base = keys.joinToString("\n") { "${it.label}: ${it.value}" }
    val yaml = MergeWiring.layoutToYaml(keys)
    val dvorak = MergeWiring.layoutToDvorak(keys)
    return buildString {
        append(base)
        if (yaml.isNotBlank()) {
            append("\n--- yaml ---\n")
            append(yaml)
        }
        if (dvorak.isNotEmpty()) {
            append("\n--- dvorak: ${dvorak.size} keys ---")
        }
    }
}
