package com.jobeen.hime.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.jobeen.hime.data.merge.IdsDataManager
import com.jobeen.hime.data.merge.IdsIndex
import com.jobeen.hime.data.merge.IdsLookup
import com.jobeen.hime.data.merge.IdsPrefs
import com.jobeen.hime.data.merge.IdsSync
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.GroupDivider
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.PrismWideButton
import com.jobeen.hime.ui.theme.prism.prismColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 部件反查 IDS 设置页（Hime 原生 Compose 屏，对应源实现的反查设置页角色）。
 *
 * - 开关：启用/停用反查（默认关，与源实现一致；无数据时反查自然无结果，
 *   不干扰正常输入）。开关状态走合并门控（merge_prefs），见 [IdsPrefs]。
 * - 数据状态：未下载 / 就绪（条目数）/ 损坏（原因），数据不打进 APK。
 * - 下载/更新：走 [IdsSync]（读回校验 + 回滚），失败如实提示原因，不静默用坏数据。
 * - 回滚：恢复上一份可用数据。
 * - 试查框：输入 `I木木` 之类即时出候选（用已加载数据；未下载时提示先下载）。
 *   索引走 [IdsIndex] 进程缓存，不在每次组合时重建；下载/回滚成功后失效缓存。
 *
 * 注意：字符串资源见 strings.xml；候选栏接线（输入时 `I...` 拦截）在
 * RimeEngine.restoreCandidates（idsLookupPrefixCandidates 前缀注入）。
 */
@Composable
fun IdsReverseScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(IdsPrefs.isEnabled(context)) }
    var message by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }

    val dir = remember(refresh) { IdsDataManager.dataDir(context.filesDir) }
    val status = remember(refresh) { IdsDataManager.status(dir) }
    val loaded = remember(refresh) { IdsIndex.getOrLoad(context.filesDir) }
    val index = loaded?.index ?: emptyMap()
    val results = remember(query, index) {
        if (IdsLookup.isIdsQuery(query)) IdsLookup.lookup(query, index) else emptyList()
    }
    val statusText = when (status) {
        is IdsDataManager.DataStatus.NotDownloaded ->
            stringResource(R.string.ids_data_not_downloaded)
        is IdsDataManager.DataStatus.Ready ->
            stringResource(R.string.ids_data_ready, status.entries)
        is IdsDataManager.DataStatus.Corrupt ->
            stringResource(R.string.ids_data_corrupt, status.reason)
    }
    // Lint LocalContextGetResourceValueCall：回调里禁 context.getString，
    // 格式串与文案一律在组合顶层用 stringResource 预取，回调里只做 format/取用。
    val downloadOkFormat = stringResource(R.string.ids_download_ok)
    val downloadFailedFormat = stringResource(R.string.ids_download_failed)
    val rollbackOkText = stringResource(R.string.ids_rollback_ok)
    val rollbackNoneText = stringResource(R.string.ids_rollback_none)

    SettingsPageScaffold(
        title = stringResource(R.string.ids_reverse_title),
        onBack = onBack,
    ) {
        // 页边距由脚手架提供（横向 16dp），不再叠加外层 16dp。
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Jime 行式：开关进 GroupCard，数据状态行同卡内小字。
            // 原来是手写 Row + PrismSwitch，裸在极光背景上。
            GroupCard {
                SwitchRow(
                    title = stringResource(R.string.ids_lookup_enable),
                    subtitle = stringResource(R.string.ids_lookup_enable_desc),
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        IdsPrefs.setEnabled(context, it)
                    },
                )
                GroupDivider()
                Text(
                    text = stringResource(R.string.ids_data_status, statusText),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }

            // 两个整宽按钮竖排：原来并排放在 Row 里各占一半，主按钮文字
            // （「下载 / 更新数据」）比半个屏宽，直接溢出按钮边界。
            // Jime 备份页的两个主按钮也是竖排整宽（创建加密备份／从备份文件还原）。
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PrismWideButton(
                    text = stringResource(R.string.ids_data_download),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        busy = true
                        message = ""
                        scope.launch(Dispatchers.IO) {
                            val url = IdsPrefs.getDataUrl(context)
                            val sha = IdsPrefs.getDataSha256(context).ifBlank { null }
                            val result = IdsSync.sync(
                                url = url,
                                dir = dir,
                                expectedSha256 = sha,
                                fetcher = IdsSync::httpFetch,
                            )
                            withContext(Dispatchers.Main) {
                                when (result) {
                                    is IdsSync.Result.Success -> {
                                        IdsIndex.invalidate()
                                        message = downloadOkFormat.format(result.entries)
                                    }
                                    is IdsSync.Result.Failed -> {
                                        message = downloadFailedFormat.format(result.reason)
                                    }
                                }
                                busy = false
                                refresh++
                            }
                        }
                    },
                    enabled = !busy,
                )
                PrismWideButton(
                    text = stringResource(R.string.ids_data_rollback),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val ok = IdsDataManager.rollback(dir)
                        if (ok) IdsIndex.invalidate()
                        message = if (ok) rollbackOkText else rollbackNoneText
                        refresh++
                    },
                    enabled = !busy,
                    primary = false,
                )
            }

            if (message.isNotEmpty()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            // 试查框收进卡片：与页内其它分组一致，不再裸在极光背景上。
            GroupCard {
                Text(
                    text = stringResource(R.string.ids_test_query),
                    style = MaterialTheme.typography.titleSmall,
                    color = prismColors.secondaryLabel,
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
                )
                PrismTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(text = stringResource(R.string.ids_test_hint)) },
                    singleLine = true,
                )
                if (query.isNotEmpty()) {
                    val text = when {
                        !IdsLookup.isIdsQuery(query) ->
                            stringResource(R.string.ids_test_need_trigger)
                        status is IdsDataManager.DataStatus.NotDownloaded ->
                            stringResource(R.string.ids_data_not_downloaded)
                        results.isEmpty() ->
                            stringResource(R.string.ids_test_no_result)
                        else -> results.joinToString(" ")
                    }
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}
