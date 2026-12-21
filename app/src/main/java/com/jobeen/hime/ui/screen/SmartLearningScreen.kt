// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.learning.LearningAggregator
import com.jobeen.hime.base.learning.LearningRunner
import com.jobeen.hime.base.learning.LearningScheduler
import com.jobeen.hime.base.learning.SmartLearningSettings
import com.jobeen.hime.base.ngram.UserCollocationStore
import com.jobeen.hime.base.util.ToastUtil
import com.jobeen.hime.data.UserFiles
import com.jobeen.hime.engine.EngineFactory
import com.jobeen.hime.engine.RimeEngine
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismRowDivider
import com.jobeen.hime.ui.theme.prism.PrismChip
import com.jobeen.hime.ui.theme.prism.PrismIconButton
import com.jobeen.hime.ui.theme.prism.PrismCard
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import com.jobeen.hime.ui.theme.prism.PrismWideButton
import com.jobeen.hime.ui.theme.prism.prismColors
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * §3.2-1 词库自学习设置页（新页面，不动现有设置页）。
 *
 * E3 已挂接：PredictionSettingsActivity 分段 "smart_learning"
 *（目录行 + rowClicks + 深链键，见 MainSettingsCatalog）；
 * 本屏与 [LearnedWordsScreen] 的接线点 onManageLearnedWords 已接
 * 同 Activity 内分段 "smart_learning_words"。
 * 总开关与后台任务排定联动（开 → schedule，关 → cancel）。
 */
@Composable
fun SmartLearningScreen(
    onBack: () -> Unit,
    onManageLearnedWords: () -> Unit = {},
) {
    val context = LocalContext.current
    val settings = remember { SmartLearningSettings.fromContext(context) }
    val scope = rememberCoroutineScope()
    var learningEnabled by remember { mutableStateOf(settings.learningEnabled) }
    var corpusEnabled by remember { mutableStateOf(settings.corpusEnabled) }
    var newWordEnabled by remember { mutableStateOf(settings.newWordEnabled) }
    var threshold by remember { mutableIntStateOf(settings.newWordThreshold) }
    var running by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var showClearConfirm by remember { mutableStateOf(false) }

    // Lint LocalContextGetResourceValueCall：不可在组合函数内用 LocalContext 调资源取值；
    // 字符串一律用 stringResource 在组合体层取好，再进 remember / 回调里用。
    val neverText = stringResource(R.string.smart_learning_never)
    val enableFirstText = stringResource(R.string.smart_learning_enable_first)
    val failedText = stringResource(R.string.smart_learning_failed)
    val clearText = stringResource(R.string.smart_learning_clear)

    // 摘要随 refresh 重算：refresh 是 State，组合体读它即订阅，refresh++ 即重组；
    // lastText 与摘要直接在组合体层用 stringResource 算，不进 remember。
    val last = settings.lastLearningTime
    val lastText = if (last == 0L) {
        neverText
    } else {
        DateFormat.format("MM-dd HH:mm", last).toString()
    }
    val summary = stringResource(
        R.string.smart_learning_summary,
        settings.learnedWordCount, lastText, settings.lastImportedCount,
    )
    val lastDetail = remember(refresh) { settings.lastLearningDetail }

    SettingsPageScaffold(
        title = stringResource(R.string.smart_learning_title),
        onBack = onBack,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GroupCard {
                Text(
                    text = stringResource(R.string.smart_learning_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = prismColors.secondaryLabel,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            GroupCard {
                val enabledTitle = stringResource(R.string.smart_learning_enabled)
                val onEnabledChange: (Boolean) -> Unit = {
                    learningEnabled = it
                    settings.learningEnabled = it
                    if (it) LearningScheduler.schedule(context) else LearningScheduler.cancel(context)
                }
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = enabledTitle,
                    modifier = Modifier.rowAnchor(enabledTitle),
                    onClick = { onEnabledChange(!learningEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(checked = learningEnabled, onCheckedChange = onEnabledChange)
                    },
                )
                val newWordTitle = stringResource(R.string.smart_learning_new_word)
                val onNewWordChange: (Boolean) -> Unit = {
                    newWordEnabled = it
                    settings.newWordEnabled = it
                }
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = newWordTitle,
                    modifier = Modifier.rowAnchor(newWordTitle),
                    onClick = { onNewWordChange(!newWordEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(checked = newWordEnabled, onCheckedChange = onNewWordChange)
                    },
                )
                val corpusTitle = stringResource(R.string.smart_learning_corpus)
                val onCorpusChange: (Boolean) -> Unit = {
                    corpusEnabled = it
                    settings.corpusEnabled = it
                }
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = corpusTitle,
                    modifier = Modifier.rowAnchor(corpusTitle),
                    onClick = { onCorpusChange(!corpusEnabled) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(checked = corpusEnabled, onCheckedChange = onCorpusChange)
                    },
                )
            }
            GroupCard {
                Text(
                    text = stringResource(R.string.smart_learning_threshold),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (option in SmartLearningSettings.THRESHOLD_OPTIONS) {
                        val label = "$option" + stringResource(R.string.smart_learning_threshold_times)
                        PrismChip(
                            selected = option == threshold,
                            onClick = {
                                threshold = option
                                settings.newWordThreshold = option
                            },
                            label = { Text(label) },
                        )
                    }
                }
            }
            GroupCard {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrismWideButton(
                        text = if (running) stringResource(R.string.smart_learning_learning)
                            else stringResource(R.string.smart_learning_learn_now),
                        modifier = Modifier.weight(1f),
                        enabled = !running,
                        onClick = {
                            if (!settings.learningEnabled) {
                                ToastUtil.showToast(context, enableFirstText)
                                return@PrismWideButton
                            }
                            running = true
                            scope.launch {
                                val result = runCatching {
                                    withContext(Dispatchers.IO) { LearningRunner.runRound(context) }
                                }.getOrNull()
                                running = false
                                refresh++
                                ToastUtil.showToast(
                                    context,
                                    result?.detail ?: failedText,
                                )
                            }
                        },
                    )
                    // 安全：聚合轮运行中不开放清除，避免清后被轮次写回。
                    PrismSmallButton(
                        text = stringResource(R.string.smart_learning_clear),
                        onClick = { showClearConfirm = true },
                        enabled = !running,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = prismColors.secondaryLabel,
                )
                if (lastDetail.isNotEmpty()) {
                    Text(
                        text = lastDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = prismColors.secondaryLabel,
                    )
                }
            }
            GroupCard {
                val learnedWordsTitle = stringResource(R.string.smart_learning_learned_words)
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = learnedWordsTitle,
                    modifier = Modifier.rowAnchor(learnedWordsTitle),
                    onClick = onManageLearnedWords,
                )
            }
        }
    }

    if (showClearConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { showClearConfirm = false },
            title = stringResource(R.string.smart_learning_clear),
            text = stringResource(R.string.smart_learning_clear_confirm),
            confirmText = stringResource(R.string.smart_learning_confirm),
            confirmColor = MaterialTheme.colorScheme.error,
            onConfirm = {
                showClearConfirm = false
                scope.launch {
                    val cleared = withContext(Dispatchers.IO) {
                        // DUP-2 合并清除：一次清两库（搭配＋自学习六文件）。
                        clearAllLearningData(context.filesDir) { clearUserCollocations(context) }
                    }
                    // 安全：搭配清除失败不得谎报已清除。
                    if (cleared) settings.learnedWordCount = 0
                    refresh++
                    ToastUtil.showToast(context, if (cleared) clearText else failedText)
                }
            },
            dismissText = stringResource(R.string.smart_learning_cancel),
        )
    }
}

/**
 * §3.2-1 已学词管理（新页面，LazyColumn 列表 + 删除确认）。
 * 删除 = 移出频表 + 向用户词典导入负频次 `-1` + deploy（见
 * [LearningAggregator.removeLearnedWord]）；无词典方案只删频表，
 * 并在结果里写明（不静默成功）。
 */
@Composable
fun LearnedWordsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }

    val words = remember(refresh) {
        LearningAggregator(File(context.filesDir, "learning")).learnedWords()
    }

    SettingsPageLazyScaffold(
        title = stringResource(R.string.smart_learning_learned_words),
        onBack = onBack,
    ) {
        Column(Modifier.fillMaxSize()) {
            GroupCard {
                Text(
                    text = stringResource(R.string.smart_learning_learned_count, words.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = prismColors.secondaryLabel,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            PrismCard(modifier = Modifier.weight(1f)) {
                if (words.isEmpty()) {
                    Text(
                        text = stringResource(R.string.smart_learning_learned_words_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(words, key = { it.word }) { learned ->
                            PrismRow(
                                title = learned.word,
                                subtitle = "${learned.code} · ${learned.count}",
                                showChevron = false,
                                trailing = {
                                    PrismIconButton(
                                        icon = Icons.Filled.Delete,
                                        contentDescription = stringResource(R.string.smart_learning_delete_word),
                                        onClick = { pendingDelete = learned.word },
                                    )
                                },
                            )
                            PrismRowDivider()
                        }
                    }
                }
            }
        }
    }

    val toDelete = pendingDelete
    if (toDelete != null) {
        SettingsConfirmDialog(
            onDismissRequest = { pendingDelete = null },
            title = stringResource(R.string.smart_learning_delete_word),
            text = stringResource(R.string.smart_learning_delete_confirm, toDelete),
            confirmText = stringResource(R.string.smart_learning_delete),
            confirmColor = MaterialTheme.colorScheme.error,
            onConfirm = {
                pendingDelete = null
                scope.launch {
                    val result = runCatching {
                        withContext(Dispatchers.IO) { LearningRunner.removeWord(context, toDelete) }
                    }.getOrNull()
                    refresh++
                    ToastUtil.showToast(context, result?.detail ?: toDelete)
                }
            },
            dismissText = stringResource(R.string.smart_learning_cancel),
        )
    }
}

/**
 * DUP-2 合并清除：自学习页保留的唯一“清除学习数据”入口一次清两库——
 * 搭配（[UserCollocationStore]，经 [clearCollocations]）＋自学习六文件
 * （[LearningAggregator.clearAll]：log/rolled/freq/bigram/corpus/imported）。
 * 已写入用户词典的词条不动；共享自学习词库 / T9SelfTrainModel 不碰
 * （两处清除从未碰过它们，另立项）。
 * 搭配清除失败时仍清自学习文件并返回 false；当前调用方沿用保留入口
 * 原口径（toast 固定文案），失败不另行提示——见工人报告已知差距。
 * 纯函数（File＋lambda），JVM 单测覆盖，见 SmartLearningClearTest。
 */
internal fun clearAllLearningData(
    filesDir: File,
    clearCollocations: () -> Boolean,
): Boolean {
    val collocationsCleared = clearCollocations()
    LearningAggregator(File(filesDir, "learning")).clearAll()
    return collocationsCleared
}

/**
 * 搭配清除：引擎在时走引擎（内存表＋磁盘一起清，见
 * [RimeEngine.clearPredictionLearning]）；引擎未运行时直清搭配文件
 * （与被删的智能预测页清除同一退路）。需 Context，只到代码级核实，
 * 不在 JVM 单测覆盖内（本模块单测无 Robolectric）。
 */
internal fun clearUserCollocations(context: Context): Boolean {
    val engine = EngineFactory.current() as? RimeEngine
    return if (engine != null) engine.clearPredictionLearning()
    else UserCollocationStore(File(context.filesDir, UserFiles.USER_COLLOCATIONS_FILE_NAME)).clear()
}
