// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.merge.AiHttp
import com.jobeen.hime.data.merge.Assistant
import com.jobeen.hime.data.merge.ClipboardSync
import com.jobeen.hime.data.merge.EngineLink
import com.jobeen.hime.data.merge.JyutpingGlossSeed
import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.data.clipboard.sync.ClipSyncCoordinator
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.data.merge.MultilangInstall
import com.jobeen.hime.data.merge.MultilangSchemes
import com.jobeen.hime.data.merge.NeighborCorrection
import com.jobeen.hime.data.merge.ScriptExtension
import com.jobeen.hime.data.merge.UnifiedBackup
import com.jobeen.hime.ui.settings.GlossDictionaryStatus
import com.jobeen.hime.skin.store.SkinImporter
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.launch

/**
 * 皮肤/BDS 选择器有界读：超 [SkinImporter.MAX_SKIN_IMPORT_BYTES] 即抛错，
 * 不把整流读进内存（SAF 误选超大文件即 OOM，见 P2-1）。
 */
@Throws(IOException::class)
internal fun readCappedSkinBytes(stream: InputStream, cap: Int = SkinImporter.MAX_SKIN_IMPORT_BYTES): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0
    while (true) {
        val n = stream.read(buf)
        if (n < 0) break
        total += n
        if (total > cap) throw IOException("skin file too large")
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

/**
 * “合并功能”页解散后的归属分段（原 MergedScreen.kt 各组原样抽出，
 * 只改宿主，不改行为）：门控行按归属分流到各功能页，演示区只保留
 * 有真实归属的（助手→命令面板、多语言→输入方案、外部引擎→输入
 * 方案、布局导入→布局）；方案点选／状态行／接线状态／备份操作／
 * 脚本演示／剪贴板快照／悬浮尺寸演示无独立归属——对应真功能页
 * 已覆盖，故随合并页一并删除（见汇报）。
 */

/** 单个功能门控行（原合并页功能开关组内的一行；开关状态本地镜像）。 */
@Composable
fun MergedGateRow(feature: MergeFeatureGate.Feature) {
    val context = LocalContext.current
    var checked by remember(feature) {
        mutableStateOf(MergeWiring.gateSnapshot(context)[feature] == true)
    }
    val (title, subtitle) = when (feature) {
        MergeFeatureGate.Feature.FLOATING ->
            stringResource(R.string.merged_floating_title) to stringResource(R.string.merged_floating_sub)
        MergeFeatureGate.Feature.CLIPBOARD_SYNC ->
            stringResource(R.string.merged_clipboard_title) to stringResource(R.string.merged_clipboard_sub)
        MergeFeatureGate.Feature.AI_ASSISTANT ->
            stringResource(R.string.merged_assistant_title) to stringResource(R.string.merged_assistant_sub)
        MergeFeatureGate.Feature.MULTILANG_ENGINE ->
            stringResource(R.string.merged_multilang_title) to stringResource(R.string.merged_multilang_sub)
        MergeFeatureGate.Feature.EXTERNAL_ENGINE ->
            stringResource(R.string.merged_external_title) to stringResource(R.string.merged_external_sub)
        MergeFeatureGate.Feature.SCRIPT_EXT ->
            stringResource(R.string.merged_script_title) to stringResource(R.string.merged_script_sub)
        MergeFeatureGate.Feature.BACKUP ->
            stringResource(R.string.merged_backup_title) to stringResource(R.string.merged_backup_sub)
        MergeFeatureGate.Feature.LAYOUT_CONVERT ->
            stringResource(R.string.merged_layoutconv_title) to stringResource(R.string.merged_layoutconv_sub)
        MergeFeatureGate.Feature.IDS_LOOKUP ->
            stringResource(R.string.ids_reverse_title) to stringResource(R.string.row_sub_ids_reverse)
        // 其余 4 个门控各有归属页（开关在页内），此处只给标题以备复用。
        MergeFeatureGate.Feature.LANGUAGE_LEARNING ->
            stringResource(R.string.language_learning_title) to stringResource(R.string.row_sub_language_learning)
        MergeFeatureGate.Feature.POETRY_PROMPTS ->
            stringResource(R.string.poetry_title) to stringResource(R.string.row_sub_poetry)
        MergeFeatureGate.Feature.KB_SCREENSHOT ->
            stringResource(R.string.kb_screenshot_title) to stringResource(R.string.row_sub_kb_screenshot)
        MergeFeatureGate.Feature.CONTACTS_SUGGEST ->
            stringResource(R.string.contacts_title) to stringResource(R.string.row_sub_contacts)
        MergeFeatureGate.Feature.CALCULATOR ->
            stringResource(R.string.calculator_title) to stringResource(R.string.row_sub_calculator)
    }
    ScreenComponent.SwitchRow(
        title = title,
        subtitle = subtitle,
        checked = checked,
        onCheckedChange = { on ->
            MergeWiring.setFeature(context, feature, on)
            // 剪贴板同步门控关：常驻监听立即停，不等下一次同步触发。
            if (feature == MergeFeatureGate.Feature.CLIPBOARD_SYNC && !on) {
                ClipSyncCoordinator.stopOneClipLiveSync()
            }
            checked = on
        },
    )
}

/**
 * 助手分段（命令面板页）：AI_ASSISTANT 门控＋助手演示＋AI 端点。
 * 端点只保存、不联网；空端点表示未配置。
 */
@Composable
fun MergedAssistantSection() {
    val context = LocalContext.current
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
    var aiEndpointInput by remember { mutableStateOf(MergeWiring.assistantEndpoint(context)) }
    var endpointNotice by remember { mutableStateOf<String?>(null) }
    val endpointSavedText = stringResource(R.string.merged_endpoint_saved)
    val endpointInvalidText = stringResource(R.string.merged_endpoint_invalid)

    MergedGateRow(MergeFeatureGate.Feature.AI_ASSISTANT)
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
    ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_group_endpoints)) {
        Text(
            text = stringResource(R.string.merged_endpoint_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = aiEndpointInput,
            onValueChange = { aiEndpointInput = it; endpointNotice = null },
            modifier = Modifier.fillMaxWidth()
                .rowAnchor(stringResource(R.string.merged_ai_endpoint)),
            label = { Text(stringResource(R.string.merged_ai_endpoint)) },
            placeholder = { Text(stringResource(R.string.merged_ai_endpoint_hint)) },
        )
        Spacer(modifier = Modifier.height(4.dp))
        Button(
            onClick = {
                val ai = aiEndpointInput.trim()
                val aiValid = ai.isEmpty() || AiHttp.isAllowedBaseUrl(ai)
                if (aiValid) {
                    MergeWiring.setAssistantEndpoint(context, ai)
                    aiEndpointInput = ai
                }
                endpointNotice = if (aiValid) endpointSavedText else endpointInvalidText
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
}

/**
 * 多语言分段（输入方案页内）：MULTILANG_ENGINE 门控＋路由测试＋
 * 方案目录（下载/安装/切换）＋释义查询。
 */
@Composable
fun MergedMultilangSection() {
    val context = LocalContext.current
    var schemeId by remember { mutableStateOf(MergeWiring.currentScheme(context)) }
    var multilangInput by remember { mutableStateOf("") }
    val multilangResult = remember(multilangInput) { MergeWiring.multilangRoute(multilangInput) }
    val schemePool = remember { MergeWiring.installedSchemePool(context) }
    var multilangInstalled by remember { mutableStateOf(schemePool?.toSet() ?: emptySet()) }
    var multilangNotice by remember { mutableStateOf<String?>(null) }
    var multilangUrl by remember { mutableStateOf("") }
    var multilangDownloading by remember { mutableStateOf(false) }
    var multilangProgress by remember { mutableStateOf("") }
    var glossInput by remember { mutableStateOf("") }
    var glossResult by remember { mutableStateOf<String?>(null) }
    val multilangScope = rememberCoroutineScope()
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

    MergedGateRow(MergeFeatureGate.Feature.MULTILANG_ENGINE)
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
}

/**
 * 外部引擎分段（输入方案页内）：EXTERNAL_ENGINE 门控＋外部端点＋
 * 编解码演示。端点分 host:port（明文）与 token（掩码）两字段保存；
 * token 经系统密钥加密落盘（G7-P1-1），保存后回显只剩 host:port，
 * token 位永不回显（G7-P3-1）。保存非空新端点时先弹明文风险确认，
 * 已配置时常驻明文警示（G7-P1-2，复用剪贴板同步明文开关口径）；
 * 清空配置直接生效，不弹确认。
 */
@Composable
fun MergedExternalSection() {
    val context = LocalContext.current
    var externalInput by remember { mutableStateOf("") }
    // 设置页进入时迁移一次旧明文 token 存量（G7-P1-1）；读侧已解密，
    // 迁移前后内存形态不变，故初值不受影响。
    LaunchedEffect(Unit) { MergeWiring.migrateLegacyExternalEndpointIfNeeded(context) }
    var storedEndpoint by remember { mutableStateOf(MergeWiring.externalEndpoint(context)) }
    val preservedToken = remember(storedEndpoint) {
        EngineLink.parseTarget(storedEndpoint)?.authToken
    }
    val storedHostPort = remember(storedEndpoint) {
        EngineLink.parseTarget(storedEndpoint)?.let { "${it.host}:${it.port}" }.orEmpty()
    }
    var hostPortInput by remember { mutableStateOf(storedHostPort) }
    var tokenInput by remember { mutableStateOf("") }
    var endpointNotice by remember { mutableStateOf<String?>(null) }
    var pendingLiteral by remember { mutableStateOf<String?>(null) }
    var showPlaintextConfirm by remember { mutableStateOf(false) }
    val externalBytes = remember(externalInput) { MergeWiring.externalEncode(externalInput) }
    val externalDecoded = remember(externalBytes) { MergeWiring.externalDecode(externalBytes) }
    val endpointSavedText = stringResource(R.string.merged_endpoint_saved)
    val endpointInvalidText = stringResource(R.string.merged_endpoint_invalid)
    val endpointKeystoreUnavailableText = stringResource(R.string.merged_endpoint_keystore_unavailable)

    MergedGateRow(MergeFeatureGate.Feature.EXTERNAL_ENGINE)
    ScreenComponent.SettingsGroup(title = stringResource(R.string.merged_group_endpoints)) {
        Text(
            text = stringResource(R.string.merged_endpoint_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = hostPortInput,
            onValueChange = { hostPortInput = it; endpointNotice = null },
            modifier = Modifier.fillMaxWidth()
                .rowAnchor(stringResource(R.string.merged_external_endpoint)),
            label = { Text(stringResource(R.string.merged_external_endpoint)) },
            placeholder = { Text(stringResource(R.string.merged_external_endpoint_hint)) },
        )
        OutlinedTextField(
            value = tokenInput,
            onValueChange = { tokenInput = it; endpointNotice = null },
            modifier = Modifier.fillMaxWidth()
                .rowAnchor(stringResource(R.string.merged_external_token)),
            label = { Text(stringResource(R.string.merged_external_token)) },
            placeholder = {
                Text(
                    stringResource(
                        if (preservedToken != null) R.string.merged_external_token_hint
                        else R.string.merged_external_token_hint_empty,
                    ),
                )
            },
            visualTransformation = PasswordVisualTransformation(),
        )
        if (storedEndpoint.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.merged_external_plaintext_warning),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Button(
            onClick = {
                val literal = MergeWiring.buildExternalEndpointLiteral(
                    hostPortInput,
                    tokenInput,
                    preservedToken,
                )
                if (literal == null) {
                    endpointNotice = endpointInvalidText
                    return@Button
                }
                if (literal.isEmpty() || literal == storedEndpoint) {
                    // 清配置或未改动：直接生效，不弹确认。
                    if (MergeWiring.setExternalEndpoint(context, literal)) {
                        storedEndpoint = literal
                        hostPortInput = EngineLink.parseTarget(literal)
                            ?.let { "${it.host}:${it.port}" }.orEmpty()
                        tokenInput = ""
                        endpointNotice = endpointSavedText
                    } else {
                        endpointNotice = endpointKeystoreUnavailableText
                    }
                    return@Button
                }
                // 保存非空新端点：先弹明文风险确认，确认后才写盘。
                pendingLiteral = literal
                showPlaintextConfirm = true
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
    if (showPlaintextConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { showPlaintextConfirm = false },
            title = stringResource(R.string.merged_external_plaintext_confirm_title),
            text = stringResource(R.string.merged_external_plaintext_confirm_msg),
            confirmText = stringResource(R.string.merged_external_plaintext_confirm_ok),
            onConfirm = {
                showPlaintextConfirm = false
                val literal = pendingLiteral ?: return@SettingsConfirmDialog
                pendingLiteral = null
                if (MergeWiring.setExternalEndpoint(context, literal)) {
                    storedEndpoint = literal
                    hostPortInput = EngineLink.parseTarget(literal)
                        ?.let { "${it.host}:${it.port}" }.orEmpty()
                    tokenInput = ""
                    endpointNotice = endpointSavedText
                } else {
                    endpointNotice = endpointKeystoreUnavailableText
                }
            },
            dismissText = stringResource(R.string.user_dict_cancel),
        )
    }
}

/**
 * 布局导入分段（布局页内）：LAYOUT_CONVERT 门控＋YAML/INI 解析与应用＋
 * BDS 皮肤包／皮肤文件导入＋模糊音补丁。
 */
@Composable
fun MergedLayoutImportSection() {
    val context = LocalContext.current
    var layoutText by remember { mutableStateOf("") }
    var layoutResult by remember { mutableStateOf("") }
    var layoutId by remember { mutableStateOf("") }
    var fuzzyResult by remember { mutableStateOf("") }
    var bdsResult by remember { mutableStateOf("") }
    var skinResult by remember { mutableStateOf("") }
    var customLayoutName by remember { mutableStateOf(MergeWiring.currentCustomLayout(context)) }
    val scope = rememberCoroutineScope()
    val emptyResultText = stringResource(R.string.merged_empty_result)
    val appliedOkText = stringResource(R.string.merged_applied_ok)
    val appliedFailText = stringResource(R.string.merged_applied_fail)
    val fuzzyOkText = stringResource(R.string.merged_fuzzy_ok)
    val fuzzyFailText = stringResource(R.string.merged_fuzzy_fail)
    val bdsOkText = stringResource(R.string.merged_bds_ok)
    val bdsFailText = stringResource(R.string.merged_bds_fail)
    val skinOkText = stringResource(R.string.merged_skin_ok)
    val skinFailText = stringResource(R.string.merged_skin_fail)
    val bdsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { readCappedSkinBytes(it) }
            }.getOrNull()
            val ok = if (bytes == null || bytes.isEmpty() || layoutId.trim().isEmpty()) false
                else MergeWiring.applyBdsSkin(context, bytes, layoutId.trim())
            if (ok) customLayoutName = layoutId.trim()
            bdsResult = if (ok) bdsOkText else bdsFailText
        }
    }
    val skinPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { readCappedSkinBytes(it) }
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
                    val reason = result.issues.firstOrNull()?.let { it.text(context.resources) }
                    if (reason != null) "$skinFailText（$reason）" else skinFailText
                }
            }
        }
    }

    MergedGateRow(MergeFeatureGate.Feature.LAYOUT_CONVERT)
    ScreenComponent.SettingsGroup(title = stringResource(R.string.layout_import_title)) {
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
                    scope.launch {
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

/**
 * 模块自检（原合并页自检组，原样移出）：经 MergeWiring 逐项调用全部
 * 18 个模块（样本输入），结果只影响设置页展示；单个模块异常不影响其余行。
 */
fun runMergedSelfCheck(context: Context): String {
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
        // 学习计数并落盘）；按方案学习分支已删（精简），演示改取静态
        // 邻键表的首个备选（不记数、不落盘、不进生产纠错）。
        NeighborCorrection.alternativesFor('g').firstOrNull() ?: '?'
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
