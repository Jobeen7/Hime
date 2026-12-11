// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobeen.hime.R
import com.jobeen.hime.ui.SmartPredictionSettingsViewModel
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import androidx.compose.ui.unit.dp

/**
 * 智能预测设置页（C02）：
 * 功能开关沿用候选页已有的预测偏好（同一偏好键，两页实时同步）；
 * 预测模型管理（状态／重新训练）与用户学习数据管理
 * （统计／导出／导入／保存／刷新）按参照实现的设置形态实现，
 * 行为层（ngram 预测＋语法模型）保持 Hime 已有实现不动。
 * （DUP-2：本页“清除学习数据”入口已删，清除只留自学习页一处，
 * 一次清搭配＋自学习六文件；本页只保留导出／导入／保存／刷新。）
 * 参照实现的联想行为（空格上屏联想／连续联想）与无痕组在 Hime
 * 无对应行为层，不设无行为的开关（只存不生效＝未完成），不在本页。
 */
@Composable
fun SmartPredictionSettingsScreen(
    viewModel: SmartPredictionSettingsViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var pendingImport by remember { mutableStateOf<Uri?>(null) }
    val exportFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/tab-separated-values"),
    ) { uri -> uri?.let { viewModel.exportLearningData(context, it) } }
    val importFile = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> pendingImport = uri }

    LaunchedEffect(Unit) { viewModel.refresh(context) }

    pendingImport?.let { uri ->
        SettingsDialog(
            onDismissRequest = { pendingImport = null },
            title = stringResource(R.string.smart_prediction_import_title),
            description = stringResource(R.string.smart_prediction_import_text),
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.smart_prediction_cancel),
                    onClick = { pendingImport = null },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.smart_prediction_import_replace),
                    onClick = {
                        pendingImport = null
                        viewModel.importLearningData(context, uri, merge = false)
                    },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.smart_prediction_import_merge),
                    onClick = {
                        pendingImport = null
                        viewModel.importLearningData(context, uri, merge = true)
                    },
                ),
            ),
        )
    }
    SettingsPageScaffold(
        title = stringResource(R.string.smart_prediction_title),
        onBack = onBack,
    ) {
        SettingsGroup(title = stringResource(R.string.smart_prediction_group_switch)) {
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.smart_prediction_enable),
                subtitle = stringResource(R.string.smart_prediction_enable_desc),
                modifier = Modifier.rowAnchor(
                    stringResource(R.string.smart_prediction_enable),
                ),
                onClick = { viewModel.setEnabled(context, !uiState.isEnabled) },
                showChevron = false,
                trailing = {
                    PrismSwitch(
                        checked = uiState.isEnabled,
                        onCheckedChange = { viewModel.setEnabled(context, it) },
                    )
                },
            )
        }

        SettingsGroup(title = stringResource(R.string.smart_prediction_group_model)) {
            Text(
                text = if (uiState.predictModelInstalled) {
                    stringResource(
                        R.string.smart_prediction_model_predict_installed,
                        Formatter.formatFileSize(context, uiState.predictModelSizeBytes),
                    )
                } else {
                    stringResource(R.string.smart_prediction_model_predict_missing)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // gramLanguage 先取到局部变量：uiState 是委托属性，when 分支里
            // 不能对它做智能转型。
            val gramLanguage = uiState.gramLanguage
            Text(
                text = when {
                    gramLanguage == null ->
                        stringResource(R.string.smart_prediction_model_grammar_unknown)
                    uiState.gramInstalled -> stringResource(
                        R.string.smart_prediction_model_grammar_installed,
                        gramLanguage,
                        Formatter.formatFileSize(context, uiState.gramSizeBytes),
                    )
                    else -> stringResource(
                        R.string.smart_prediction_model_grammar_missing,
                        gramLanguage,
                    )
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.smart_prediction_gram_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.smart_prediction_retrain),
                modifier = Modifier.rowAnchor(
                    stringResource(R.string.smart_prediction_retrain),
                ),
                subtitle = if (uiState.modelLoaded) {
                    stringResource(R.string.smart_prediction_retrain_desc)
                } else {
                    stringResource(R.string.smart_prediction_retrain_unavailable)
                },
                onClick = { viewModel.rebuildModels(context) },
            )
        }

        SettingsGroup(title = stringResource(R.string.smart_prediction_group_learning)) {
            Text(
                text = if (uiState.learningPairs > 0) {
                    stringResource(
                        R.string.smart_prediction_learning_stats,
                        uiState.learningPairs,
                        uiState.learningObservations,
                    )
                } else {
                    stringResource(R.string.smart_prediction_learning_empty)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.smart_prediction_export),
                modifier = Modifier.rowAnchor(
                    stringResource(R.string.smart_prediction_export),
                ),
                subtitle = stringResource(R.string.smart_prediction_export_desc),
                onClick = {
                    exportFile.launch(SmartPredictionSettingsViewModel.EXPORT_FILE_NAME)
                },
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.smart_prediction_import),
                modifier = Modifier.rowAnchor(
                    stringResource(R.string.smart_prediction_import),
                ),
                subtitle = stringResource(R.string.smart_prediction_import_desc),
                // 不按类型筛：md、srt 等在很多手机上没有 text/plain 类型，
                // 选了再看内容是不是文字。
                onClick = { importFile.launch(arrayOf("*/*")) },
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.smart_prediction_save),
                modifier = Modifier.rowAnchor(
                    stringResource(R.string.smart_prediction_save),
                ),
                subtitle = stringResource(R.string.smart_prediction_save_desc),
                onClick = { viewModel.saveLearningData(context) },
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.smart_prediction_refresh),
                modifier = Modifier.rowAnchor(
                    stringResource(R.string.smart_prediction_refresh),
                ),
                onClick = { viewModel.refresh(context) },
            )
            if (uiState.statusMessage.isNotBlank()) {
                Text(
                    text = uiState.statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
