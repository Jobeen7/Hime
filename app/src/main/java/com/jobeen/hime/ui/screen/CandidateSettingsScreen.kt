package com.jobeen.hime.ui.screen

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.ngram.T9SelfTrainModel
import com.jobeen.hime.base.util.FileStamp
import com.jobeen.hime.base.util.ToastUtil
import com.jobeen.hime.data.manager.CandidateManager
import com.jobeen.hime.data.merge.FuzzySound
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SliderRow
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CandidateSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var predictionEnabled by remember {
        mutableStateOf(CandidateManager.isPredictionEnabled(context))
    }
    var rerankEnabled by remember {
        mutableStateOf(CandidateManager.isRerankEnabled(context))
    }
    var emailSuffixEnabled by remember {
        mutableStateOf(CandidateManager.isEmailSuffixEnabled(context))
    }
    var rareCharactersEnabled by remember {
        mutableStateOf(CandidateManager.isRareCharactersEnabled(context))
    }
    var showIndex by remember {
        mutableStateOf(CandidateManager.isShowIndex(context))
    }
    var showComment by remember {
        mutableStateOf(CandidateManager.isShowComment(context))
    }
    var inlineInputModeEnabled by remember {
        mutableStateOf(CandidateManager.isInlineInputModeEnabled(context))
    }
    var borderEnabled by remember {
        mutableStateOf(CandidateManager.isBorderEnabled(context))
    }
    var lineLimitEnabled by remember {
        mutableStateOf(CandidateManager.isLineLimitEnabled(context))
    }
    var maxLines by remember {
        mutableFloatStateOf(CandidateManager.getMaxLines(context).toFloat())
    }
    var spacing by remember {
        mutableFloatStateOf(
            CandidateManager.getCandidateSpacingDp(context)
                ?: CandidateManager.CANDIDATE_SPACING_DEFAULT_DP,
        )
    }
    var candidateScale by remember {
        mutableFloatStateOf(CandidateManager.getCandidateScale(context))
    }
    var autoShrinkEnabled by remember {
        mutableStateOf(CandidateManager.isAutoShrinkEnabled(context))
    }
    var fullDisplayEnabled by remember {
        mutableStateOf(CandidateManager.isFullDisplayEnabled(context))
    }
    var inlineSuggestionEnabled by remember {
        mutableStateOf(CandidateManager.isInlineSuggestionEnabled(context))
    }
    var swipePagingEnabled by remember {
        mutableStateOf(CandidateManager.isSwipePagingEnabled(context))
    }
    var manualPagingButtonEnabled by remember {
        mutableStateOf(CandidateManager.isManualPagingButtonEnabled(context))
    }

    // G04 双拼纠错与模糊音：两开关点下立即生效；分组点选即写偏好。
    var neighborCorrectEnabled by remember {
        mutableStateOf(MergeWiring.isNeighborCorrectEnabled(context))
    }
    var fuzzyEnabled by remember {
        mutableStateOf(MergeWiring.isFuzzyEnabled(context))
    }
    var fuzzyGroups by remember {
        mutableStateOf(MergeWiring.fuzzyGroups(context))
    }
    // F08 常用句学习总开关（默认关）。
    var sentenceLearningEnabled by remember {
        mutableStateOf(MergeWiring.isSentenceLearningEnabled(context))
    }
    var showFuzzyGroupsDialog by remember { mutableStateOf(false) }
    val fuzzyGroupsAllText = stringResource(
        R.string.candidate_fuzzy_groups_all,
        FuzzySound.GROUP_IDS.size,
    )

    // C01 九键词组自训：开关 + 已学统计 + 模型导出/导入/清除。
    // 导出/导入/清除直接读写模型文件（静态方法，不建实例）；
    // 引擎侧实例按文件指纹复核，改盘后下次调用即重载。
    var t9SelfTrainEnabled by remember {
        mutableStateOf(CandidateManager.isT9SelfTrainEnabled(context))
    }
    var t9Stats by remember {
        mutableStateOf(T9SelfTrainModel.readStats(context.filesDir))
    }
    val t9Scope = rememberCoroutineScope()
    // 组合期取全自训文案：回调（含 IO 协程）里只用取好的字符串，不调 context.getString
    //（LocalContextGetResourceValueCall）。带参的先取模板，回调里 .format(参数)。
    val t9ExportedText = stringResource(R.string.t9_self_train_exported)
    val t9ExportFailedText = stringResource(R.string.t9_self_train_export_failed)
    val t9ImportedTemplate = stringResource(R.string.t9_self_train_imported)
    val t9ImportFailedText = stringResource(R.string.t9_self_train_import_failed)
    val t9ClearedText = stringResource(R.string.t9_self_train_cleared)
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        t9Scope.launch(Dispatchers.IO) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    T9SelfTrainModel.exportFilesTo(context.filesDir, out)
                } ?: throw IllegalStateException("open failed")
            }.isSuccess
            ToastUtil.showToast(
                context,
                if (ok) t9ExportedText else t9ExportFailedText,
            )
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        t9Scope.launch(Dispatchers.IO) {
            // G5-P2-1：SAF 声明的大小先拦一道（超 32 MiB 直接拒，不开流）；
            // 声明缺失／不可信时由 importFilesFrom 的有界流式读兜底。
            val declaredTooLarge = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                    ?.use { cursor ->
                        cursor.moveToFirst() &&
                            cursor.getLong(cursor.getColumnIndexOrThrow(OpenableColumns.SIZE)) >
                            T9SelfTrainModel.MAX_IMPORT_BYTES
                    } ?: false
            }.getOrDefault(false)
            val result = if (declaredTooLarge) {
                null
            } else {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        T9SelfTrainModel.importFilesFrom(context.filesDir, input)
                    }
                }.getOrNull()
            }
            withContext(Dispatchers.Main) {
                when (val r = result) {
                    is T9SelfTrainModel.ImportResult.Success -> {
                        t9Stats = T9SelfTrainModel.Stats(r.words, r.trigrams)
                        ToastUtil.showToast(
                            context,
                            t9ImportedTemplate.format(r.words, r.trigrams),
                        )
                    }
                    else -> ToastUtil.showToast(
                        context,
                        t9ImportFailedText,
                    )
                }
            }
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.prediction_candidates),
        onBack = onBack,
    ) {
        // 候选页分组（2026-10-29 批量第 3 项，按参考分类重组）：
            // 候选内容（预测与增强）＋窗口显示（序号、注释、边框）。
            SettingsGroup(title = stringResource(R.string.candidate_content)) {
                val predictionEnabledTitle = stringResource(R.string.model_prediction_enable)
                val onPredictionEnabledChange: (Boolean) -> Unit = {
                    predictionEnabled = it
                    CandidateManager.setPredictionEnabled(context, it)
                }
                PrismRow(
                    title = predictionEnabledTitle,
                    modifier = Modifier.rowAnchor(predictionEnabledTitle),
                    onClick = { onPredictionEnabledChange(!predictionEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = predictionEnabled,
                            onCheckedChange = onPredictionEnabledChange,
                        )
                    },
                )
                val rerankEnabledTitle = stringResource(R.string.model_rerank_enable)
                val onRerankEnabledChange: (Boolean) -> Unit = {
                    rerankEnabled = it
                    CandidateManager.setRerankEnabled(context, it)
                }
                PrismRow(
                    title = rerankEnabledTitle,
                    modifier = Modifier.rowAnchor(rerankEnabledTitle),
                    onClick = { onRerankEnabledChange(!rerankEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = rerankEnabled,
                            onCheckedChange = onRerankEnabledChange,
                        )
                    },
                )
                val emailSuffixEnabledTitle = stringResource(R.string.email_suffix_enable)
                val onEmailSuffixEnabledChange: (Boolean) -> Unit = {
                    emailSuffixEnabled = it
                    CandidateManager.setEmailSuffixEnabled(context, it)
                }
                PrismRow(
                    title = emailSuffixEnabledTitle,
                    modifier = Modifier.rowAnchor(emailSuffixEnabledTitle),
                    onClick = { onEmailSuffixEnabledChange(!emailSuffixEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = emailSuffixEnabled,
                            onCheckedChange = onEmailSuffixEnabledChange,
                        )
                    },
                )
                val rareCharactersEnabledTitle = stringResource(R.string.rare_characters_enable)
                val onRareCharactersEnabledChange: (Boolean) -> Unit = {
                    rareCharactersEnabled = it
                    CandidateManager.setRareCharactersEnabled(context, it)
                }
                PrismRow(
                    title = rareCharactersEnabledTitle,
                    subtitle = stringResource(R.string.rare_characters_enable_desc),
                    modifier = Modifier.rowAnchor(rareCharactersEnabledTitle),
                    onClick = { onRareCharactersEnabledChange(!rareCharactersEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = rareCharactersEnabled,
                            onCheckedChange = onRareCharactersEnabledChange,
                        )
                    },
                )
                // F15 计算器候选门控（默认开）：关时算式不再注入候选栏首位。
                MergedGateRow(MergeFeatureGate.Feature.CALCULATOR)
                val sentenceLearningEnabledTitle = stringResource(R.string.sentence_learning_title)
                val onSentenceLearningEnabledChange: (Boolean) -> Unit = {
                    sentenceLearningEnabled = it
                    MergeWiring.setSentenceLearningEnabled(context, it)
                }
                PrismRow(
                    title = sentenceLearningEnabledTitle,
                    subtitle = stringResource(R.string.sentence_learning_desc),
                    modifier = Modifier.rowAnchor(sentenceLearningEnabledTitle),
                    onClick = { onSentenceLearningEnabledChange(!sentenceLearningEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = sentenceLearningEnabled,
                            onCheckedChange = onSentenceLearningEnabledChange,
                        )
                    },
                )
            }

            SettingsGroup(title = stringResource(R.string.candidate_window)) {
                val showIndexTitle = stringResource(R.string.candidate_show_index)
                val onShowIndexChange: (Boolean) -> Unit = {
                    showIndex = it
                    CandidateManager.setShowIndex(context, it)
                }
                PrismRow(
                    title = showIndexTitle,
                    modifier = Modifier.rowAnchor(showIndexTitle),
                    onClick = { onShowIndexChange(!showIndex) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = showIndex,
                            onCheckedChange = onShowIndexChange,
                        )
                    },
                )
                val showCommentTitle = stringResource(R.string.candidate_show_comment)
                val onShowCommentChange: (Boolean) -> Unit = {
                    showComment = it
                    CandidateManager.setShowComment(context, it)
                }
                PrismRow(
                    title = showCommentTitle,
                    modifier = Modifier.rowAnchor(showCommentTitle),
                    onClick = { onShowCommentChange(!showComment) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = showComment,
                            onCheckedChange = onShowCommentChange,
                        )
                    },
                )
                val inlineInputModeEnabledTitle = stringResource(R.string.candidate_inline_input_mode)
                val onInlineInputModeEnabledChange: (Boolean) -> Unit = {
                    inlineInputModeEnabled = it
                    CandidateManager.setInlineInputModeEnabled(context, it)
                }
                PrismRow(
                    title = inlineInputModeEnabledTitle,
                    modifier = Modifier.rowAnchor(inlineInputModeEnabledTitle),
                    onClick = { onInlineInputModeEnabledChange(!inlineInputModeEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = inlineInputModeEnabled,
                            onCheckedChange = onInlineInputModeEnabledChange,
                        )
                    },
                )
                val borderEnabledTitle = stringResource(R.string.candidate_border)
                val onBorderEnabledChange: (Boolean) -> Unit = {
                    borderEnabled = it
                    CandidateManager.setBorderEnabled(context, it)
                }
                PrismRow(
                    title = borderEnabledTitle,
                    modifier = Modifier.rowAnchor(borderEnabledTitle),
                    onClick = { onBorderEnabledChange(!borderEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = borderEnabled,
                            onCheckedChange = onBorderEnabledChange,
                        )
                    },
                )
                val lineLimitEnabledTitle = stringResource(R.string.candidate_line_limit)
                val onLineLimitEnabledChange: (Boolean) -> Unit = {
                    lineLimitEnabled = it
                    CandidateManager.setLineLimitEnabled(context, it)
                }
                PrismRow(
                    title = lineLimitEnabledTitle,
                    modifier = Modifier.rowAnchor(lineLimitEnabledTitle),
                    onClick = { onLineLimitEnabledChange(!lineLimitEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = lineLimitEnabled,
                            onCheckedChange = onLineLimitEnabledChange,
                        )
                    },
                )
                SliderRow(
                    title = stringResource(R.string.candidate_max_lines),
                    value = maxLines,
                    defaultValue = 5f,
                    valueLabel = stringResource(R.string.candidate_max_lines_value, maxLines.toInt()),
                    range = 1f..10f,
                    enabled = lineLimitEnabled,
                    onValueChange = {
                        maxLines = it
                        CandidateManager.setMaxLines(context, it.toInt())
                    },
                )
                SliderRow(
                    title = stringResource(R.string.candidate_spacing),
                    value = spacing,
                    defaultValue = 8f,
                    valueLabel = "${spacing.toInt()} dp",
                    range = CandidateManager.CANDIDATE_SPACING_MIN_DP..
                        CandidateManager.CANDIDATE_SPACING_MAX_DP,
                    onValueChange = {
                        spacing = it
                        CandidateManager.setCandidateSpacingDp(context, it)
                    },
                    steps = 23,
                )
                SliderRow(
                    title = stringResource(R.string.candidate_scale),
                    value = candidateScale,
                    defaultValue = 1.0f,
                    valueLabel = "${(candidateScale * 100).toInt()}%",
                    range = CandidateManager.CANDIDATE_SCALE_MIN..
                        CandidateManager.CANDIDATE_SCALE_MAX,
                    onValueChange = {
                        candidateScale = it
                        CandidateManager.setCandidateScale(context, it)
                    },
                    steps = 13,
                )
                val autoShrinkEnabledTitle = stringResource(R.string.candidate_auto_shrink)
                val onAutoShrinkEnabledChange: (Boolean) -> Unit = {
                    autoShrinkEnabled = it
                    CandidateManager.setAutoShrinkEnabled(context, it)
                }
                PrismRow(
                    title = autoShrinkEnabledTitle,
                    modifier = Modifier.rowAnchor(autoShrinkEnabledTitle),
                    onClick = { onAutoShrinkEnabledChange(!autoShrinkEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = autoShrinkEnabled,
                            onCheckedChange = onAutoShrinkEnabledChange,
                        )
                    },
                )
                val fullDisplayEnabledTitle = stringResource(R.string.candidate_full_display)
                val onFullDisplayEnabledChange: (Boolean) -> Unit = {
                    fullDisplayEnabled = it
                    CandidateManager.setFullDisplayEnabled(context, it)
                }
                PrismRow(
                    title = fullDisplayEnabledTitle,
                    modifier = Modifier.rowAnchor(fullDisplayEnabledTitle),
                    onClick = { onFullDisplayEnabledChange(!fullDisplayEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = fullDisplayEnabled,
                            onCheckedChange = onFullDisplayEnabledChange,
                        )
                    },
                )
                val inlineSuggestionEnabledTitle = stringResource(R.string.candidate_inline_suggestion)
                val onInlineSuggestionEnabledChange: (Boolean) -> Unit = {
                    inlineSuggestionEnabled = it
                    CandidateManager.setInlineSuggestionEnabled(context, it)
                }
                PrismRow(
                    title = inlineSuggestionEnabledTitle,
                    modifier = Modifier.rowAnchor(inlineSuggestionEnabledTitle),
                    onClick = { onInlineSuggestionEnabledChange(!inlineSuggestionEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = inlineSuggestionEnabled,
                            onCheckedChange = onInlineSuggestionEnabledChange,
                        )
                    },
                )
                val swipePagingEnabledTitle = stringResource(R.string.candidate_swipe_paging)
                val onSwipePagingEnabledChange: (Boolean) -> Unit = {
                    swipePagingEnabled = it
                    CandidateManager.setSwipePagingEnabled(context, it)
                }
                PrismRow(
                    title = swipePagingEnabledTitle,
                    subtitle = stringResource(R.string.candidate_swipe_paging_desc),
                    modifier = Modifier.rowAnchor(swipePagingEnabledTitle),
                    onClick = { onSwipePagingEnabledChange(!swipePagingEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = swipePagingEnabled,
                            onCheckedChange = onSwipePagingEnabledChange,
                        )
                    },
                )
                val manualPagingButtonEnabledTitle = stringResource(R.string.candidate_manual_paging_button)
                val onManualPagingButtonEnabledChange: (Boolean) -> Unit = {
                    manualPagingButtonEnabled = it
                    CandidateManager.setManualPagingButtonEnabled(context, it)
                }
                PrismRow(
                    title = manualPagingButtonEnabledTitle,
                    modifier = Modifier.rowAnchor(manualPagingButtonEnabledTitle),
                    onClick = { onManualPagingButtonEnabledChange(!manualPagingButtonEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = manualPagingButtonEnabled,
                            onCheckedChange = onManualPagingButtonEnabledChange,
                        )
                    },
                )
                Text(
                    text = stringResource(R.string.candidate_inline_suggestion_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // C01 九键词组自训：开关 + 已学统计 + 模型文件导出/导入/清除。
            SettingsGroup(title = stringResource(R.string.t9_self_train_title)) {
                val t9SelfTrainEnabledTitle = stringResource(R.string.t9_self_train_enable)
                val onT9SelfTrainEnabledChange: (Boolean) -> Unit = {
                    t9SelfTrainEnabled = it
                    CandidateManager.setT9SelfTrainEnabled(context, it)
                }
                PrismRow(
                    title = t9SelfTrainEnabledTitle,
                    subtitle = stringResource(R.string.t9_self_train_enable_desc),
                    modifier = Modifier.rowAnchor(t9SelfTrainEnabledTitle),
                    onClick = { onT9SelfTrainEnabledChange(!t9SelfTrainEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = t9SelfTrainEnabled,
                            onCheckedChange = onT9SelfTrainEnabledChange,
                        )
                    },
                )
                PrismRow(
                    title = stringResource(R.string.t9_self_train_learned),
                    subtitle = stringResource(
                        R.string.t9_self_train_stats,
                        t9Stats.words,
                        t9Stats.trigrams,
                    ),
                    modifier = Modifier.rowAnchor(stringResource(R.string.t9_self_train_learned)),
                    showChevron = false,
                    trailing = {},
                )
                PrismRow(
                    title = stringResource(R.string.t9_self_train_export),
                    modifier = Modifier.rowAnchor(stringResource(R.string.t9_self_train_export)),
                    onClick = {
                        val stamp = FileStamp.exportStamp(System.currentTimeMillis())
                        exportLauncher.launch("hime-t9-self-train-$stamp.txt")
                    },
                )
                PrismRow(
                    title = stringResource(R.string.t9_self_train_import),
                    modifier = Modifier.rowAnchor(stringResource(R.string.t9_self_train_import)),
                    onClick = { importLauncher.launch(arrayOf("text/plain", "*/*")) },
                )
                PrismRow(
                    title = stringResource(R.string.t9_self_train_clear),
                    modifier = Modifier.rowAnchor(stringResource(R.string.t9_self_train_clear)),
                    onClick = {
                        t9Scope.launch(Dispatchers.IO) {
                            T9SelfTrainModel.clearFiles(context.filesDir)
                            withContext(Dispatchers.Main) {
                                t9Stats = T9SelfTrainModel.Stats(0, 0)
                                ToastUtil.showToast(
                                    context,
                                    t9ClearedText,
                                )
                            }
                        }
                    },
                )
            }

            // G04 双拼纠错与模糊音：两开关点下立即生效；分组行仅模糊音
            // 开时可点（关时置灰 + 锁定原因行），分组点选即写偏好。
            SettingsGroup(title = stringResource(R.string.candidate_fuzzy_group)) {
                val neighborCorrectEnabledTitle = stringResource(R.string.candidate_neighbor_correct)
                val onNeighborCorrectEnabledChange: (Boolean) -> Unit = {
                    neighborCorrectEnabled = it
                    MergeWiring.setNeighborCorrectEnabled(context, it)
                }
                PrismRow(
                    title = neighborCorrectEnabledTitle,
                    subtitle = stringResource(R.string.candidate_neighbor_correct_desc),
                    modifier = Modifier.rowAnchor(neighborCorrectEnabledTitle),
                    onClick = { onNeighborCorrectEnabledChange(!neighborCorrectEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = neighborCorrectEnabled,
                            onCheckedChange = onNeighborCorrectEnabledChange,
                        )
                    },
                )
                val fuzzyEnabledTitle = stringResource(R.string.candidate_fuzzy_sound)
                val onFuzzyEnabledChange: (Boolean) -> Unit = {
                    fuzzyEnabled = it
                    MergeWiring.setFuzzyEnabled(context, it)
                }
                PrismRow(
                    title = fuzzyEnabledTitle,
                    subtitle = stringResource(R.string.candidate_fuzzy_sound_desc),
                    modifier = Modifier.rowAnchor(fuzzyEnabledTitle),
                    onClick = { onFuzzyEnabledChange(!fuzzyEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = fuzzyEnabled,
                            onCheckedChange = onFuzzyEnabledChange,
                        )
                    },
                )
                PrismRow(
                    title = stringResource(R.string.candidate_fuzzy_groups),
                    subtitle = if (fuzzyGroups.size == FuzzySound.GROUP_IDS.size ||
                        fuzzyGroups.isEmpty()
                    ) {
                        // 全选或全不选：空偏好读回即全组（见 fuzzyGroups），都显示“全部”。
                        fuzzyGroupsAllText
                    } else {
                        fuzzyGroups.mapNotNull { id ->
                            FUZZY_GROUP_LABELS.firstOrNull { it.first == id }
                                ?.let { stringResource(it.second) }
                        }.joinToString("、")
                    },
                    modifier = Modifier.rowAnchor(stringResource(R.string.candidate_fuzzy_groups)),
                    onClick = { showFuzzyGroupsDialog = true },
                    enabled = fuzzyEnabled,
                )
                if (!fuzzyEnabled) {
                    Text(
                        text = stringResource(R.string.candidate_fuzzy_groups_locked),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
    }

    if (showFuzzyGroupsDialog) {
        SettingsDialog(
            onDismissRequest = { showFuzzyGroupsDialog = false },
            title = stringResource(R.string.candidate_fuzzy_groups),
            body = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    FUZZY_GROUP_LABELS.forEach { (id, nameRes, exampleRes) ->
                        FuzzyGroupCheckRow(
                            title = stringResource(nameRes),
                            subtitle = stringResource(exampleRes),
                            checked = id in fuzzyGroups,
                            onCheckedChange = { checked ->
                                val next = fuzzyGroups.toMutableSet().apply {
                                    if (checked) add(id) else remove(id)
                                }
                                fuzzyGroups = next
                                MergeWiring.setFuzzyGroups(context, next)
                            },
                        )
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { showFuzzyGroupsDialog = false },
                ),
            ),
        )
    }
}

/** G04：模糊音分组 id →（组名文案，例字文案）；顺序与 [FuzzySound.GROUP_IDS] 一致。 */
private val FUZZY_GROUP_LABELS: List<Triple<String, Int, Int>> = listOf(
    Triple("z_zh", R.string.fuzzy_group_z_zh, R.string.fuzzy_group_example_z_zh),
    Triple("c_ch", R.string.fuzzy_group_c_ch, R.string.fuzzy_group_example_c_ch),
    Triple("s_sh", R.string.fuzzy_group_s_sh, R.string.fuzzy_group_example_s_sh),
    Triple("n_l", R.string.fuzzy_group_n_l, R.string.fuzzy_group_example_n_l),
    Triple("f_h", R.string.fuzzy_group_f_h, R.string.fuzzy_group_example_f_h),
    Triple("r_l", R.string.fuzzy_group_r_l, R.string.fuzzy_group_example_r_l),
    Triple("an_ang", R.string.fuzzy_group_an_ang, R.string.fuzzy_group_example_an_ang),
    Triple("en_eng", R.string.fuzzy_group_en_eng, R.string.fuzzy_group_example_en_eng),
    Triple("in_ing", R.string.fuzzy_group_in_ing, R.string.fuzzy_group_example_in_ing),
    Triple("ian_iang", R.string.fuzzy_group_ian_iang, R.string.fuzzy_group_example_ian_iang),
    Triple("uan_uang", R.string.fuzzy_group_uan_uang, R.string.fuzzy_group_example_uan_uang),
)

/**
 * G04：模糊音分组复选行（组名 + 例字 + 右侧复选框，整行可点）；
 * 形态复用 HardwareKeyboardSettingsScreen.CheckRow（纵向 12dp）。
 */
@Composable
private fun FuzzyGroupCheckRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Checkbox) { onCheckedChange(!checked) }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Checkbox(checked = checked, onCheckedChange = null)
    }
}
