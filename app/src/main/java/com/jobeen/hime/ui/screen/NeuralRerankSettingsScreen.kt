// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.jobeen.hime.R
import com.jobeen.hime.base.util.toast
import com.jobeen.hime.input.neural.NeuralRerankContext
import com.jobeen.hime.input.neural.NeuralRerankModelPack
import com.jobeen.hime.input.neural.NeuralRerankModelPack.ModelKind
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SingleChoiceDialog
import com.jobeen.hime.ui.screen.ScreenComponent.SliderRow
import com.jobeen.hime.ui.screen.ScreenComponent.WarningCard
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import com.jobeen.hime.ui.theme.prism.prismColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp

/**
 * 长句重排设置页（E07）。
 *
 * 模型只走用户自带导入（自训/外部两种格式按文件头分辨），不随包
 * 分发、不进仓库；无模型时本页明确显示“未导入模型”，不冒充可用。
 * 打分运行环境尚未接入时（[NeuralRerankModelPack.SCORER_AVAILABLE]
 * 为 false），已导入的模型只保管、不参与打分，状态行如实显示
 * “等待打分模块接入”。
 */
@Composable
fun NeuralRerankSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(NeuralRerankModelPack.loadSettings(context)) }
    var installed by remember {
        mutableStateOf(
            NeuralRerankModelPack.installedModels(NeuralRerankModelPack.modelDir(context)),
        )
    }
    var lastRun by remember { mutableStateOf(NeuralRerankContext.recentStatus()) }
    var showKindPicker by remember { mutableStateOf(false) }
    var showContextPicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    // 组合期取全长句重排文案：回调（含 IO 协程）与本地格式化函数里只用
    // 取好的字符串，不调 context.getString（LocalContextGetResourceValueCall）。
    // 带参的先取模板，回调里 .format(参数)。
    val modelNoneText = stringResource(R.string.neural_rerank_model_none)
    val modelWtnnSizeTemplate = stringResource(R.string.neural_rerank_model_wtnn_size)
    val modelExternalSizeTemplate =
        stringResource(R.string.neural_rerank_model_external_size)
    val modelInstalledTemplate = stringResource(R.string.neural_rerank_model_installed)
    val modelKindWtnnText = stringResource(R.string.neural_rerank_model_kind_wtnn)
    val modelKindExternalText = stringResource(R.string.neural_rerank_model_kind_external)
    val modelKindAutoText = stringResource(R.string.neural_rerank_model_kind_auto)
    val contextNoneText = stringResource(R.string.neural_rerank_context_none)
    val contextCharsTemplate = stringResource(R.string.neural_rerank_context_chars)
    val importOkTemplate = stringResource(R.string.neural_rerank_import_ok)

    fun refresh() {
        settings = NeuralRerankModelPack.loadSettings(context)
        installed = NeuralRerankModelPack.installedModels(NeuralRerankModelPack.modelDir(context))
        lastRun = NeuralRerankContext.recentStatus()
    }

    fun formatInstalled(): String {
        if (installed.isEmpty()) return modelNoneText
        val parts = installed.joinToString(" · ") { model ->
            val mb = (model.sizeBytes / (1024 * 1024)).toInt()
            when (model.kind) {
                ModelKind.WTNN -> modelWtnnSizeTemplate.format(mb)
                ModelKind.EXTERNAL ->
                    modelExternalSizeTemplate.format(mb)
            }
        }
        return modelInstalledTemplate.format(parts)
    }

    fun kindLabel(kind: String): String = when (kind) {
        "wtnn" -> modelKindWtnnText
        "external" -> modelKindExternalText
        else -> modelKindAutoText
    }

    fun contextLabel(chars: Int): String =
        if (chars <= 0) contextNoneText
        else contextCharsTemplate.format(chars)

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val result = runCatching {
                val stream = context.contentResolver.openInputStream(uri)
                    ?: error("cannot open selected file")
                NeuralRerankModelPack.installFromStream(
                    NeuralRerankModelPack.modelDir(context),
                    stream,
                )
            }
            withContext(Dispatchers.Main) {
                result
                    .onSuccess {
                        refresh()
                        context.toast(
                            importOkTemplate.format(formatInstalled()),
                        )
                    }
                    .onFailure { context.toast(R.string.neural_rerank_import_fail) }
            }
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.neural_rerank_title),
        onBack = onBack,
    ) {
        WarningCard {
            Text(
                text = stringResource(R.string.neural_rerank_energy_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = prismColors.secondaryLabel,
            )
        }
        SettingsGroup(title = stringResource(R.string.neural_rerank_group_model)) {
            val enableTitle = stringResource(R.string.neural_rerank_enable)
            val onEnableChange: (Boolean) -> Unit = {
                NeuralRerankModelPack.setEnabled(context, it)
                settings = settings.copy(enabled = it)
            }
            PrismRow(
                horizontalPadding = 0.dp,
                title = enableTitle,
                subtitle = stringResource(R.string.neural_rerank_enable_desc),
                modifier = Modifier.rowAnchor(enableTitle),
                onClick = { onEnableChange(!settings.enabled) },
                showChevron = false,
                trailing = {
                    PrismSwitch(checked = settings.enabled, onCheckedChange = onEnableChange)
                },
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.neural_rerank_model_title),
                subtitle = formatInstalled(),
                modifier = Modifier.rowAnchor(stringResource(R.string.neural_rerank_model_title)),
                showChevron = false,
                trailing = {},
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.neural_rerank_status_title),
                subtitle = when {
                    installed.isEmpty() ->
                        stringResource(R.string.neural_rerank_status_no_model)

                    !NeuralRerankModelPack.SCORER_AVAILABLE ->
                        stringResource(R.string.neural_rerank_status_waiting)

                    else -> lastRun ?: stringResource(R.string.neural_rerank_last_run_none)
                },
                modifier = Modifier.rowAnchor(stringResource(R.string.neural_rerank_status_title)),
                showChevron = false,
                trailing = {},
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.neural_rerank_last_run_title),
                subtitle = lastRun ?: stringResource(R.string.neural_rerank_last_run_none),
                modifier = Modifier.rowAnchor(stringResource(R.string.neural_rerank_last_run_title)),
                showChevron = false,
                trailing = {},
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.neural_rerank_import_title),
                subtitle = stringResource(R.string.neural_rerank_import_desc),
                modifier = Modifier.rowAnchor(stringResource(R.string.neural_rerank_import_title)),
                onClick = { importLauncher.launch(arrayOf("*/*")) },
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.neural_rerank_delete_title),
                subtitle = if (installed.isEmpty()) {
                    stringResource(R.string.neural_rerank_delete_none)
                } else {
                    stringResource(R.string.neural_rerank_delete_confirm_desc)
                },
                modifier = Modifier.rowAnchor(stringResource(R.string.neural_rerank_delete_title)),
                onClick = {
                    if (installed.isEmpty()) {
                        context.toast(R.string.neural_rerank_delete_none)
                    } else {
                        showDeleteConfirm = true
                    }
                },
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.neural_rerank_model_kind_title),
                subtitle = kindLabel(settings.modelKind),
                modifier = Modifier.rowAnchor(stringResource(R.string.neural_rerank_model_kind_title)),
                onClick = { showKindPicker = true },
            )
        }
        SettingsGroup(title = stringResource(R.string.neural_rerank_group_params)) {
            SliderRow(
                title = stringResource(R.string.neural_rerank_max_sentences),
                value = settings.maxSentences.toFloat(),
                defaultValue = NeuralRerankModelPack.DEFAULT_MAX_SENTENCES.toFloat(),
                valueLabel = stringResource(
                    R.string.neural_rerank_count_unit,
                    settings.maxSentences,
                ),
                range = 2f..15f,
                steps = 12,
                onValueChange = {
                    val v = it.roundToInt().coerceIn(2, 15)
                    NeuralRerankModelPack.setMaxSentences(context, v)
                    settings = settings.copy(maxSentences = v)
                },
            )
            SliderRow(
                title = stringResource(R.string.neural_rerank_min_chars),
                value = settings.minChars.toFloat(),
                defaultValue = NeuralRerankModelPack.DEFAULT_MIN_CHARS.toFloat(),
                valueLabel = stringResource(
                    R.string.neural_rerank_chars_unit,
                    settings.minChars,
                ),
                range = 2f..15f,
                steps = 12,
                onValueChange = {
                    val v = it.roundToInt().coerceIn(2, 15)
                    NeuralRerankModelPack.setMinChars(context, v)
                    settings = settings.copy(minChars = v)
                },
            )
            SliderRow(
                title = stringResource(R.string.neural_rerank_margin),
                value = settings.margin.toFloat(),
                defaultValue = NeuralRerankModelPack.DEFAULT_MARGIN.toFloat(),
                valueLabel = stringResource(
                    R.string.neural_rerank_nats_unit,
                    settings.margin,
                ),
                range = 0f..20f,
                steps = 19,
                onValueChange = {
                    val v = it.roundToInt().coerceIn(0, 20)
                    NeuralRerankModelPack.setMargin(context, v)
                    settings = settings.copy(margin = v)
                },
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.neural_rerank_context_title),
                subtitle = contextLabel(settings.contextChars),
                modifier = Modifier.rowAnchor(stringResource(R.string.neural_rerank_context_title)),
                onClick = { showContextPicker = true },
            )
        }
    }

    if (showKindPicker) {
        SingleChoiceDialog(
            title = stringResource(R.string.neural_rerank_model_kind_title),
            options = NeuralRerankModelPack.MODEL_KINDS.map { kindLabel(it) },
            selectedIndex = NeuralRerankModelPack.MODEL_KINDS
                .indexOf(settings.modelKind).coerceAtLeast(0),
            onSelect = { index ->
                NeuralRerankModelPack.setModelKind(
                    context,
                    NeuralRerankModelPack.MODEL_KINDS[index],
                )
                settings = settings.copy(
                    modelKind = NeuralRerankModelPack.MODEL_KINDS[index],
                )
                showKindPicker = false
            },
            onDismiss = { showKindPicker = false },
        )
    }
    if (showContextPicker) {
        SingleChoiceDialog(
            title = stringResource(R.string.neural_rerank_context_title),
            options = NeuralRerankModelPack.CONTEXT_CHARS.map { contextLabel(it) },
            selectedIndex = NeuralRerankModelPack.CONTEXT_CHARS
                .indexOf(settings.contextChars).coerceAtLeast(0),
            onSelect = { index ->
                val v = NeuralRerankModelPack.CONTEXT_CHARS[index]
                NeuralRerankModelPack.setContextChars(context, v)
                settings = settings.copy(contextChars = v)
                showContextPicker = false
            },
            onDismiss = { showContextPicker = false },
        )
    }
    if (showDeleteConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = stringResource(R.string.neural_rerank_delete_confirm_title),
            text = stringResource(R.string.neural_rerank_delete_confirm_desc),
            confirmText = stringResource(R.string.delete),
            onConfirm = {
                showDeleteConfirm = false
                scope.launch(Dispatchers.IO) {
                    NeuralRerankModelPack.delete(
                        NeuralRerankModelPack.modelDir(context),
                        ModelKind.WTNN,
                    )
                    NeuralRerankModelPack.delete(
                        NeuralRerankModelPack.modelDir(context),
                        ModelKind.EXTERNAL,
                    )
                    NeuralRerankModelPack.setEnabled(context, false)
                    withContext(Dispatchers.Main) {
                        refresh()
                        context.toast(R.string.neural_rerank_delete_done)
                    }
                }
            },
            dismissText = stringResource(R.string.cancel),
            confirmColor = MaterialTheme.colorScheme.error,
        )
    }
}
