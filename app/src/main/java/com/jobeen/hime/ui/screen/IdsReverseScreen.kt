package com.jobeen.hime.ui.screen

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.jobeen.hime.R
import com.jobeen.hime.data.merge.IdsDataManager
import com.jobeen.hime.data.merge.IdsIndex
import com.jobeen.hime.data.merge.IdsLookup
import com.jobeen.hime.data.merge.IdsPrefs
import com.jobeen.hime.data.merge.IdsSync
import com.jobeen.hime.ui.screen.ScreenComponent.ActionRow
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.RestoreDefaultsRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import com.jobeen.hime.ui.screen.ScreenComponent.TextInputRow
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
        // 每页首行：恢复本页默认（反查默认关；只复位本页开关与试查草稿，
        // 已下载的反查数据不动——数据不是设置项）。
        GroupCard {
            RestoreDefaultsRow(
                onRestore = {
                    enabled = false
                    IdsPrefs.setEnabled(context, false)
                    query = ""
                    message = ""
                },
            )
        }
        Spacer(Modifier.height(SettingsMetrics.Spacing.rowIconSize))
        SettingsGroup(title = stringResource(R.string.ids_group_lookup)) {
            SwitchRow(
                title = stringResource(R.string.ids_lookup_enable),
                subtitle = stringResource(R.string.ids_lookup_enable_desc),
                checked = enabled,
                onCheckedChange = {
                    enabled = it
                    IdsPrefs.setEnabled(context, it)
                },
            )
        }
        SettingsGroup(title = stringResource(R.string.ids_group_data)) {
            ActionRow(
                title = stringResource(R.string.ids_data_download),
                subtitle = stringResource(R.string.ids_data_status, statusText),
                trailing = {
                    Button(
                        enabled = !busy,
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
                                            IdsPrefs.setLastSyncMs(
                                                context, System.currentTimeMillis()
                                            )
                                            IdsPrefs.setLastResult(context, "ok")
                                            IdsIndex.invalidate()
                                            message = downloadOkFormat.format(result.entries)
                                        }
                                        is IdsSync.Result.Failed -> {
                                            IdsPrefs.setLastResult(context, result.reason)
                                            message = downloadFailedFormat.format(result.reason)
                                        }
                                    }
                                    busy = false
                                    refresh++
                                }
                            }
                        },
                    ) {
                        Text(text = stringResource(R.string.ids_data_download))
                    }
                },
            )
            ActionRow(
                title = stringResource(R.string.ids_data_rollback),
                trailing = {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            val ok = IdsDataManager.rollback(dir)
                            if (ok) IdsIndex.invalidate()
                            message = if (ok) rollbackOkText else rollbackNoneText
                            refresh++
                        },
                    ) {
                        Text(text = stringResource(R.string.ids_data_rollback))
                    }
                },
            )
            if (message.isNotEmpty()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        SettingsGroup(title = stringResource(R.string.ids_group_test)) {
            TextInputRow(
                title = stringResource(R.string.ids_test_query),
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.ids_test_hint),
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
                )
            }
        }
    }
}
