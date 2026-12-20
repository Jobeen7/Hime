// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.content.ClipData
import android.content.ClipDescription
import android.os.Build
import android.os.PersistableBundle
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.ai.AiInstructionContext
import com.jobeen.hime.data.ai.AiInstructionRunner
import com.jobeen.hime.data.ai.AiPrefs
import com.jobeen.hime.data.ai.AiRepository
import com.jobeen.hime.data.ai.AiStreamEvent
import com.jobeen.hime.data.ai.edit.AiEditPrefs
import com.jobeen.hime.data.ai.isAllowedBaseUrl
import com.jobeen.hime.data.database.AIProvider
import com.jobeen.hime.data.database.AIProviderModel
import com.jobeen.hime.data.database.AISystemPrompt
import com.jobeen.hime.data.database.AIUserPrompt
import com.jobeen.hime.data.database.AiSeeds
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.prismColors
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 命令面板管理页（WO52 9.1，设置一级入口 `ai`，标题“命令面板”）：
 * 服务商（自填 API Token）＋指令（直达剪贴板文本＋重置模板）。
 * 系统／用户提示词只列不改的展示与命令面板前缀组已删，默认绑定不动。
 *
 * 411dp 排布：沿用 PhraseSettingsScreen 的家规——标题＋副标题行
 * （16sp／14sp，省略），开关行“标题＋一行说明＋右侧 Switch”，
 * 文本框全宽，无横向溢出。
 *
 * 已知范围：对话历史只存不聊（无完整对话 UI，数据层＋指令直达已接好）。
 */
@Composable
fun AiSettingsScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { AiRepository.get(context) }
    val runner = remember { AiInstructionRunner(repository) }

    var providers by remember { mutableStateOf<List<AIProvider>>(emptyList()) }
    var models by remember { mutableStateOf<Map<String, AIProviderModel?>>(emptyMap()) }
    var instructions by remember { mutableStateOf(AiSeeds.instructions) }
    var systemPrompts by remember { mutableStateOf<List<AISystemPrompt>>(emptyList()) }
    var userPrompts by remember { mutableStateOf<List<AIUserPrompt>>(emptyList()) }
    var refreshTick by remember { mutableStateOf(0) }
    // UI-2：自定义类型只存 saveable id，再由列表派生（旋转不丢正在编的条目）。
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = providers.firstOrNull { it.id == editingId }
    var editingInstructionId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingInstruction = instructions.firstOrNull { it.id == editingInstructionId }
    var instructionName by rememberSaveable { mutableStateOf("") }
    var instructionDetail by rememberSaveable { mutableStateOf("") }
    var instructionProviderId by rememberSaveable { mutableStateOf("") }
    var instructionSystemPromptId by rememberSaveable { mutableStateOf("") }
    var instructionUserPromptId by rememberSaveable { mutableStateOf("") }
    var instructionNameError by rememberSaveable { mutableStateOf(false) }
    var instructionSaveError by rememberSaveable { mutableStateOf(false) }
    var selectingInstructionField by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val confirmDelete = providers.firstOrNull { it.id == confirmDeleteId }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    // EXT-P2-2：AI 首次使用一次性确认（做法同 P1-3 翻译提示）：首次进页
    // 弹确认框，确认／关闭都记旗标，此后不再弹；rememberSaveable 保住
    // 旋转中正开着的框（旗标已持久化，框本身只是本次进页的可见态）。
    var showFirstUseConfirm by rememberSaveable {
        mutableStateOf(!AiPrefs.isAiFirstUseConfirmShown(context))
    }
    fun dismissFirstUseConfirm() {
        AiPrefs.setAiFirstUseConfirmShown(context)
        showFirstUseConfirm = false
    }
    // C-L-17：运行前确认——待确认的指令＋点击时快照的剪贴板文本。
    var confirmRunId by rememberSaveable { mutableStateOf<String?>(null) }
    val confirmRun = instructions.firstOrNull { it.id == confirmRunId }
    // 安全：剪贴板快照不进 saved instance state（系统持有 Bundle）。
    var confirmRunInput by remember { mutableStateOf("") }
    var runName by remember { mutableStateOf("") }
    var runResult by remember { mutableStateOf("") }
    var runError by remember { mutableStateOf("") }
    var runErrorEvent by remember { mutableStateOf<AiStreamEvent.Error?>(null) }
    var running by remember { mutableStateOf(false) }
    val aiRunFailedText = stringResource(R.string.ai_run_failed)
    val aiMissingTokenText = stringResource(R.string.ai_missing_token)
    // AI 编辑面板两开关（AiEditPrefs）：面板总开关/自动选提示词。
    // default_to_last_asr 键保留 PREVIEW（语音指令入口未接线，无开关行）。
    var aiEditPanelEnabled by remember { mutableStateOf(AiEditPrefs.isPanelEnabled(context)) }
    var aiEditAutoSelect by remember { mutableStateOf(AiEditPrefs.isAutoSelectPreset(context)) }

    // UI-1／L-37：Room 事务（ensureSeeded 内的 withTransaction）与 DAO
    // 读移出主线程——reload 改 suspend，直挂 LaunchedEffect，不再包 scope.launch。
    suspend fun reload() {
        withContext(Dispatchers.IO) {
            repository.ensureSeeded()
            val loadedProviders = repository.getProviders()
            val allModels = loadedProviders.flatMap { p ->
                repository.getModelsByProviderId(p.id)
            }
            // 每家服务商只展示默认模型（无默认时取第一个）。
            models = loadedProviders.associate { p ->
                p.id to (allModels.firstOrNull { it.id == p.defaultModelId }
                    ?: allModels.firstOrNull { it.providerId == p.id })
            }
            providers = loadedProviders
            instructions = repository.getInstructions()
            systemPrompts = repository.getSystemPrompts()
            userPrompts = repository.getUserPrompts()
        }
    }

    LaunchedEffect(refreshTick) { reload() }

    fun clipboardText(): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        return cm?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
    }

    BackHandler(enabled = editingId != null) { editingId = null }
    BackHandler(enabled = editingInstructionId != null) { editingInstructionId = null }

    SettingsPageScaffold(
        title = stringResource(
            when {
                editingId != null -> R.string.ai_provider_edit
                editingInstructionId != null -> R.string.ai_instruction_edit
                else -> R.string.ai_title
            },
        ),
        onBack = {
            when {
                editingInstructionId != null -> editingInstructionId = null
                editingId != null -> editingId = null
                else -> onBack()
            }
        },
    ) {
        if (editingId != null && editing == null) {
            ScreenComponent.GroupCard {
                Text(stringResource(R.string.layout_editor_loading), modifier = Modifier.padding(vertical = 16.dp))
            }
            return@SettingsPageScaffold
        }
        if (editingInstructionId != null) {
            val current = editingInstruction
            if (current == null) {
                ScreenComponent.GroupCard {
                    Text(stringResource(R.string.layout_editor_loading), modifier = Modifier.padding(vertical = 16.dp))
                }
                return@SettingsPageScaffold
            }
            ScreenComponent.SettingsGroup(title = stringResource(R.string.ai_instruction_content)) {
                PrismTextField(
                    value = instructionName,
                    onValueChange = {
                        instructionName = it
                        instructionNameError = false
                        instructionSaveError = false
                    },
                    label = { Text(stringResource(R.string.ai_instruction_name)) },
                    isError = instructionNameError,
                    supportingText = if (instructionNameError) {
                        { Text(stringResource(R.string.ai_instruction_name_error), color = MaterialTheme.colorScheme.error) }
                    } else if (instructionSaveError) {
                        { Text(stringResource(R.string.ai_instruction_save_failed), color = MaterialTheme.colorScheme.error) }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                )
                PrismTextField(
                    value = instructionDetail,
                    onValueChange = { instructionDetail = it },
                    label = { Text(stringResource(R.string.ai_instruction_description)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                )
            }
            ScreenComponent.SettingsGroup(title = stringResource(R.string.ai_instruction_binding)) {
                ScreenComponent.NavRow(
                    title = stringResource(R.string.ai_instruction_provider),
                    subtitle = providers.firstOrNull { it.id == instructionProviderId }?.name
                        ?: stringResource(R.string.ai_instruction_no_provider),
                    onClick = { selectingInstructionField = "provider" },
                )
                ScreenComponent.NavRow(
                    title = stringResource(R.string.ai_instruction_system_prompt),
                    subtitle = systemPrompts.firstOrNull { it.id == instructionSystemPromptId }?.name
                        ?: stringResource(R.string.ai_instruction_no_system_prompt),
                    onClick = { selectingInstructionField = "system" },
                )
                ScreenComponent.NavRow(
                    title = stringResource(R.string.ai_instruction_user_prompt),
                    subtitle = userPrompts.firstOrNull { it.id == instructionUserPromptId }?.name
                        ?: stringResource(R.string.ai_instruction_no_user_prompt),
                    onClick = { selectingInstructionField = "user" },
                )
                Spacer(Modifier.height(8.dp))
                com.jobeen.hime.ui.theme.prism.PrismWideButton(
                    text = stringResource(R.string.save),
                    onClick = {
                        val trimmedName = instructionName.trim()
                        if (trimmedName.isEmpty() || instructions.any { it.id != current.id && it.name == trimmedName }) {
                            instructionNameError = true
                            return@PrismWideButton
                        }
                        instructionNameError = false
                        instructionSaveError = false
                        scope.launch {
                            val saved = current.copy(
                                name = trimmedName,
                                detail = instructionDetail.trim(),
                                providerID = instructionProviderId.ifBlank { null },
                                systemPromptID = instructionSystemPromptId.ifBlank { null },
                                userPromptID = instructionUserPromptId.ifBlank { null },
                            )
                            val updated = runCatching {
                                withContext(Dispatchers.IO) { repository.updateInstruction(saved) }
                            }.getOrDefault(0)
                            if (updated == 1) {
                                    editingInstructionId = null
                                    refreshTick++
                            } else {
                                instructionSaveError = true
                            }
                        }
                    },
                    enabled = !running,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                )
            }
            val selectorField = selectingInstructionField
            if (selectorField != null) {
                val options = when (selectorField) {
                    "provider" -> listOf(stringResource(R.string.ai_instruction_no_provider)) + providers.map { it.name }
                    "system" -> listOf(stringResource(R.string.ai_instruction_no_system_prompt)) + systemPrompts.map { it.name }
                    else -> listOf(stringResource(R.string.ai_instruction_no_user_prompt)) + userPrompts.map { it.name }
                }
                val selectedId = when (selectorField) {
                    "provider" -> instructionProviderId
                    "system" -> instructionSystemPromptId
                    else -> instructionUserPromptId
                }
                val selectedIndex = when (selectorField) {
                    "provider" -> providers.indexOfFirst { it.id == selectedId } + 1
                    "system" -> systemPrompts.indexOfFirst { it.id == selectedId } + 1
                    else -> userPrompts.indexOfFirst { it.id == selectedId } + 1
                }.coerceAtLeast(0)
                ScreenComponent.SingleChoiceDialog(
                    title = stringResource(
                        when (selectorField) {
                            "provider" -> R.string.ai_instruction_provider
                            "system" -> R.string.ai_instruction_system_prompt
                            else -> R.string.ai_instruction_user_prompt
                        },
                    ),
                    options = options,
                    selectedIndex = selectedIndex,
                    onSelect = { index ->
                        val selected = index - 1
                        when (selectorField) {
                            "provider" -> instructionProviderId = providers.getOrNull(selected)?.id.orEmpty()
                            "system" -> instructionSystemPromptId = systemPrompts.getOrNull(selected)?.id.orEmpty()
                            else -> instructionUserPromptId = userPrompts.getOrNull(selected)?.id.orEmpty()
                        }
                        selectingInstructionField = null
                    },
                    onDismiss = { selectingInstructionField = null },
                )
            }
            return@SettingsPageScaffold
        }
        if (editingId == null && editingInstructionId == null) {
        // 智能助手门控与服务商配置同一页（原智能助手分段已合并至此，
        // 连接只认下方服务商一份，不再有单独的端点填写处）。
        ScreenComponent.GroupCard {
            MergedGateRow(MergeFeatureGate.Feature.AI_ASSISTANT)
        }
        Spacer(modifier = Modifier.height(12.dp))
        ScreenComponent.GroupCard {
            Text(
                text = stringResource(R.string.ai_providers),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            for (provider in providers) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = provider.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = models[provider.id]?.modelID ?: provider.baseURL,
                            style = MaterialTheme.typography.bodyMedium,
                            color = prismColors.secondaryLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clickable { editingId = provider.id },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.edit),
                            tint = prismColors.secondaryLabel,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    if (provider.builtInCanBeDelete) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clickable { confirmDeleteId = provider.id },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.delete),
                                tint = prismColors.secondaryLabel,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
            val newProviderName = stringResource(R.string.ai_new_provider)
            // 与卡内其它行同一条左边缘（GroupCard 已提供横向 24dp，不再叠加）。
            PrismTextButton(
                text = stringResource(R.string.ai_provider_add),
                leadingIcon = Icons.Filled.Add,
                contentColor = MaterialTheme.colorScheme.primary,
                onClick = {
                    val fresh = AIProvider(
                        id = UUID.randomUUID().toString(),
                        name = newProviderName,
                        baseURL = "https://api.openai.com",
                        apiPath = "v1",
                    )
                    scope.launch {
                        repository.insertProvider(fresh)
                        refreshTick++
                        editingId = fresh.id
                    }
                },
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        }
        editing?.let { provider ->
            ScreenComponent.GroupCard {
                Text(
                    text = stringResource(R.string.ai_provider_edit),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                var name by rememberSaveable(provider.id) { mutableStateOf(provider.name) }
                var baseUrl by rememberSaveable(provider.id) { mutableStateOf(provider.baseURL) }
                var apiPath by rememberSaveable(provider.id) { mutableStateOf(provider.apiPath) }
                // 安全：API token 不进 saved instance state，旋转后从记录重读。
                var token by remember(provider.id) { mutableStateOf(provider.apiToken) }
                var timeout by rememberSaveable(provider.id) { mutableStateOf(provider.requestTimeout.toString()) }
                var temperature by rememberSaveable(provider.id) { mutableStateOf(provider.temperature?.toString().orEmpty()) }
                var enabled by rememberSaveable(provider.id) { mutableStateOf(provider.isEnabled) }
                var modelId by rememberSaveable(provider.id) { mutableStateOf(models[provider.id]?.modelID.orEmpty()) }
                var baseUrlError by rememberSaveable(provider.id) { mutableStateOf(false) }
                PrismTextField(
                    shape = MaterialTheme.shapes.medium,
                    value = name, onValueChange = { name = it },
                    label = { Text(stringResource(R.string.ai_provider_name)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                PrismTextField(
                    shape = MaterialTheme.shapes.medium,
                    value = baseUrl, onValueChange = { baseUrl = it; baseUrlError = false },
                    label = { Text(stringResource(R.string.ai_provider_base_url)) },
                    isError = baseUrlError,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (baseUrlError) {
                    Text(
                        text = stringResource(R.string.ai_base_url_scheme_error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                PrismTextField(
                    shape = MaterialTheme.shapes.medium,
                    value = apiPath, onValueChange = { apiPath = it },
                    label = { Text(stringResource(R.string.ai_provider_api_path)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                PrismTextField(
                    shape = MaterialTheme.shapes.medium,
                    value = token, onValueChange = { token = it },
                    label = { Text(stringResource(R.string.ai_provider_token)) },
                    placeholder = { Text(stringResource(R.string.ai_provider_token_hint)) },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(R.string.ai_provider_token_info),
                    style = MaterialTheme.typography.bodyMedium,
                    color = prismColors.secondaryLabel,
                )
                PrismTextField(
                    shape = MaterialTheme.shapes.medium,
                    value = modelId, onValueChange = { modelId = it },
                    label = { Text(stringResource(R.string.ai_provider_model)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                PrismTextField(
                    shape = MaterialTheme.shapes.medium,
                    value = timeout, onValueChange = { timeout = it },
                    label = { Text(stringResource(R.string.ai_provider_timeout)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                PrismTextField(
                    shape = MaterialTheme.shapes.medium,
                    value = temperature, onValueChange = { temperature = it },
                    label = { Text(stringResource(R.string.ai_provider_temperature)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                ScreenComponent.SwitchRow(
                    title = stringResource(R.string.ai_provider_enabled),
                    checked = enabled,
                    onCheckedChange = { enabled = it },
                )
                com.jobeen.hime.ui.theme.prism.PrismWideButton(
                        modifier = Modifier.fillMaxWidth(),
                        text = stringResource(R.string.save),
                        onClick = {
                        // C-L-15：保存时校验 scheme——https 放行，http
                        // 只放行局域网；不合规则拒存并在地址框下标红提示。
                        // 保存只查形态；局域网 http 发送时走明文总开关。
                        if (!isAllowedBaseUrl(baseUrl.trim(), cleartextAllowed = true)) {
                            baseUrlError = true
                            return@PrismWideButton
                        }
                        scope.launch {
                            val saved = provider.copy(
                                name = name.trim().ifBlank { provider.name },
                                baseURL = baseUrl.trim(),
                                apiPath = apiPath.trim(),
                                apiToken = token,
                                requestTimeout = timeout.toDoubleOrNull() ?: 60.0,
                                temperature = temperature.toDoubleOrNull(),
                                isEnabled = enabled,
                            )
                            repository.updateProvider(saved)
                            val trimmedModel = modelId.trim()
                            if (trimmedModel.isNotEmpty()) {
                                val existing = models[provider.id]
                                if (existing != null) {
                                    repository.updateModel(existing.copy(modelID = trimmedModel, displayName = trimmedModel))
                                } else {
                                    val row = AIProviderModel(
                                        id = UUID.randomUUID().toString(),
                                        providerId = provider.id,
                                        displayName = trimmedModel,
                                        modelID = trimmedModel,
                                    )
                                    repository.insertModel(row)
                                    repository.updateProvider(saved.copy(defaultModelId = row.id))
                                }
                            }
                            editingId = null
                            refreshTick++
                        }
                    },
                    )
            }
            Spacer(modifier = Modifier.height(12.dp))
            return@SettingsPageScaffold
        }
        ScreenComponent.GroupCard {
            Text(
                text = stringResource(R.string.ai_instructions),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            for (instruction in instructions) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = instruction.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = instruction.detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = prismColors.secondaryLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PrismTextButton(
                        text = stringResource(R.string.edit),
                        onClick = {
                            instructionName = instruction.name
                            instructionDetail = instruction.detail
                            instructionProviderId = instruction.providerID.orEmpty()
                            instructionSystemPromptId = instruction.systemPromptID.orEmpty()
                            instructionUserPromptId = instruction.userPromptID.orEmpty()
                            instructionNameError = false
                            instructionSaveError = false
                            editingInstructionId = instruction.id
                        },
                    )
                    PrismTextButton(
                        text = stringResource(R.string.ai_run),
                        onClick = {
                            if (running) return@PrismTextButton
                            // C-L-17：运行先弹确认框（目标服务商名＋将发送
                            // 内容前 200 字），确认后才发；剪贴板文本在
                            // 点击时快照，确认期间变了也不改已确认的内容。
                            confirmRunInput = clipboardText()
                            confirmRunId = instruction.id
                        },
                        enabled = !running,
                    )
                }
            }
            if (runName.isNotEmpty()) {
                Text(
                    text = runName,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                // 错误文案在组合作用域派生（collect 体内调不了 stringResource）。
                val runErrorText = runErrorEvent?.let { ev ->
                    ev.messageRes?.let { stringResource(it) }
                        ?: if (ev.code == "missing_token") aiMissingTokenText else ev.message
                } ?: runError
                if (runErrorText.isNotEmpty()) {
                    Text(
                        text = runErrorText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (runResult.isNotEmpty()) {
                    Text(
                        text = runResult,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    PrismTextButton(
                        text = stringResource(R.string.ai_copy_result),
                        onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        // 安全：结果源自剪贴板输入，按敏感内容标记，
                        // 不进剪贴板历史/同步/预览。
                        val description = ClipDescription(
                            "ai", arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN),
                        )
                        description.extras = PersistableBundle().apply {
                            putBoolean(
                                if (Build.VERSION.SDK_INT >= 33) {
                                    ClipDescription.EXTRA_IS_SENSITIVE
                                } else {
                                    "android.content.extra.IS_SENSITIVE"
                                },
                                true,
                            )
                        }
                        cm?.setPrimaryClip(ClipData(description, ClipData.Item(runResult)))
                    },
                    )
                } else if (running) {
                    Text(
                        text = stringResource(R.string.ai_running),
                        style = MaterialTheme.typography.bodyMedium,
                        color = prismColors.secondaryLabel,
                    )
                }
            }
            PrismTextButton(
                text = stringResource(R.string.ai_reset_instructions),
                onClick = { confirmReset = true },
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        ScreenComponent.GroupCard {
            Text(
                text = stringResource(R.string.ai_edit_panel_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            ScreenComponent.SwitchRow(
                title = stringResource(R.string.ai_edit_panel_enabled_title),
                checked = aiEditPanelEnabled,
                onCheckedChange = {
                    aiEditPanelEnabled = it
                    AiEditPrefs.setPanelEnabled(context, it)
                },
            )
            ScreenComponent.SwitchRow(
                title = stringResource(R.string.ai_edit_auto_select_title),
                checked = aiEditAutoSelect,
                onCheckedChange = {
                    aiEditAutoSelect = it
                    AiEditPrefs.setAutoSelectPreset(context, it)
                },
            )
        }
    }

    confirmDelete?.let { provider ->
        SettingsConfirmDialog(
            onDismissRequest = { confirmDeleteId = null },
            title = stringResource(R.string.ai_provider_delete),
            text = stringResource(R.string.ai_provider_delete_confirm, provider.name),
            confirmText = stringResource(R.string.delete),
            onConfirm = {
                scope.launch {
                    repository.deleteProvider(provider.id)
                    confirmDeleteId = null
                    refreshTick++
                }
            },
            dismissText = stringResource(R.string.cancel),
        )
    }
    if (confirmReset) {
        SettingsConfirmDialog(
            onDismissRequest = { confirmReset = false },
            title = stringResource(R.string.ai_reset_instructions),
            text = stringResource(R.string.ai_reset_instructions_confirm),
            confirmText = stringResource(R.string.clipboard_confirm),
            onConfirm = {
                scope.launch {
                    repository.resetInstructionsToSeed()
                    confirmReset = false
                    refreshTick++
                }
            },
            dismissText = stringResource(R.string.cancel),
        )
    }
    confirmRun?.let { instruction ->
        val targetProvider = providers.firstOrNull { it.id == instruction.providerID }
        SettingsConfirmDialog(
            onDismissRequest = { confirmRunId = null },
            title = stringResource(R.string.ai_run),
            text = stringResource(
                R.string.ai_run_confirm,
                targetProvider?.name.orEmpty(),
                // 安全：明示全文长度，200 字预览之外的部分不静默发送。
                confirmRunInput.take(200) +
                    if (confirmRunInput.length > 200) {
                        "\n…（共 ${confirmRunInput.length} 字，将全部发送）"
                    } else {
                        ""
                    },
            ),
            confirmText = stringResource(R.string.ai_run),
            onConfirm = {
                val text = confirmRunInput
                confirmRunId = null
                runName = instruction.name
                runResult = ""
                runError = ""
                runErrorEvent = null
                running = true
                scope.launch {
                    val run = runner.run(
                        instructionId = instruction.id,
                        input = text,
                        context = AiInstructionContext(
                            pasteboardContent = text,
                        ),
                    )
                    if (run == null) {
                        runError = aiRunFailedText
                        running = false
                        return@launch
                    }
                    val acc = StringBuilder()
                    run.events.collect { event ->
                        when (event) {
                            is AiStreamEvent.Delta -> {
                                acc.append(event.text)
                                runResult = acc.toString()
                            }
                            is AiStreamEvent.Error -> {
                                runErrorEvent = event
                            }
                            else -> Unit
                        }
                    }
                    running = false
                }
            },
            dismissText = stringResource(R.string.cancel),
        )
    }
    // EXT-P2-2：首次使用 AI 功能的一次性确认——确认与关闭都走
    // dismissFirstUseConfirm（记旗标＋关框），只弹一次。
    if (showFirstUseConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { dismissFirstUseConfirm() },
            title = stringResource(R.string.ai_first_use_confirm_title),
            text = stringResource(R.string.ai_first_use_confirm_text),
            confirmText = stringResource(R.string.ai_first_use_confirm_ok),
            onConfirm = { dismissFirstUseConfirm() },
            dismissText = stringResource(R.string.cancel),
        )
    }
}
