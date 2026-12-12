// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.merge.GlossaryFormatter
import com.jobeen.hime.data.merge.GlossaryStore
import com.jobeen.hime.data.merge.LanguageLearning
import com.jobeen.hime.data.merge.LanguageLearningPrefs
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import com.jobeen.hime.ui.theme.prism.prismColors

/**
 * 外语学习设置页（E04，Hime 原生 Compose 屏）。
 *
 * - 开关：启用/停用学习条（默认关，与源实现一致；无数据时学习条自然
 *   无内容，不干扰正常输入）。开关状态走合并门控（merge_prefs），
 *   见 [LanguageLearningPrefs]；打开时触发内置词库后台预加载。
 * - 只显示命中项：默认开；关后无释义的候选也占一行（只显示中文）。
 * - 词库状态：未安装 / 正在加载 / 就绪（词条数）/ 损坏（原因）。
 *   英语 CC-CEDICT 随包内置，不下载；日语词库来源待核对（Q35），
 *   本页不提供语言切换与下载入口。
 * - 试查框：输入中文词即时出英文释义（用已加载数据；未就绪时提示）。
 *
 * 注意：字符串资源见 strings.xml；候选栏上方的学习条接线见
 * KeyboardWindowView（updateGlossaryStrip）。
 */
@Composable
fun LanguageLearningScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(LanguageLearningPrefs.isEnabled(context)) }
    var hitsOnly by remember { mutableStateOf(LanguageLearningPrefs.isHitsOnly(context)) }
    var query by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }

    val status = remember(refresh) { GlossaryStore.status(context.filesDir) }
    val loading = enabled && !GlossaryStore.ready()
    val statusText = when {
        loading -> stringResource(R.string.language_learning_loading)
        status is GlossaryStore.Status.NotInstalled ->
            stringResource(R.string.language_learning_not_installed)
        status is GlossaryStore.Status.Ready ->
            stringResource(R.string.language_learning_ready, status.entries)
        status is GlossaryStore.Status.Corrupt ->
            stringResource(R.string.language_learning_corrupt, status.reason)
        else -> stringResource(R.string.language_learning_not_installed)
    }
    val results = remember(query, refresh) {
        if (query.isBlank()) null
        else GlossaryFormatter.format(
            GlossaryStore.lookupIfReady(query.trim()),
            LanguageLearning.SENSE_COUNT,
            LanguageLearning.FULL_CHARS,
        )
    }

    SettingsPageScaffold(
        title = stringResource(R.string.language_learning_title),
        onBack = onBack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.language_learning_enable),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.language_learning_enable_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = prismColors.secondaryLabel,
                    )
                }
                PrismSwitch(
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        LanguageLearningPrefs.setEnabled(context, it)
                        if (it) GlossaryStore.preloadAsync(context)
                        refresh++
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.language_learning_hits_only),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.language_learning_hits_only_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = prismColors.secondaryLabel,
                    )
                }
                PrismSwitch(
                    checked = hitsOnly,
                    onCheckedChange = {
                        hitsOnly = it
                        LanguageLearningPrefs.setHitsOnly(context, it)
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.language_learning_status, statusText),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { refresh++ }) {
                    Text(text = stringResource(R.string.dict_manage_refresh))
                }
            }

            Text(
                text = stringResource(R.string.language_learning_only_english),
                style = MaterialTheme.typography.bodySmall,
                color = prismColors.secondaryLabel,
            )

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.language_learning_test_query),
                style = MaterialTheme.typography.titleSmall,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(text = stringResource(R.string.language_learning_test_hint)) },
                singleLine = true,
            )
            if (query.isNotEmpty()) {
                val text = when {
                    !GlossaryStore.ready() ->
                        stringResource(R.string.language_learning_test_not_ready)
                    results.isNullOrEmpty() ->
                        stringResource(R.string.language_learning_test_no_result)
                    else -> results
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}
