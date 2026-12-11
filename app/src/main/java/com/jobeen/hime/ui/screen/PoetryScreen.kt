package com.jobeen.hime.ui.screen

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.merge.PoetryLookup
import com.jobeen.hime.data.merge.PoetryPrefs
import com.jobeen.hime.data.merge.PoetryStore
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SliderRow
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 诗词提示（E03 文曲星）设置页（Hime 原生 Compose 屏）。
 *
 * - 开关：启用/停用诗词提示（默认关；未启用时不查词包、不注入候选，
 *   不干扰正常输入）。开关状态走合并门控（merge_prefs），见 [PoetryPrefs]。
 * - 显示：一次最多注入几条整首候选、诗名／分句两档字数门槛。
 * - 词包：9 个内置包（楚辞／对联／名句／明诗／清诗／
 *   宋词／俗语／唐诗／增广贤文）可单独启用；经文件选择器导入 `.bwx`
 *   包（打开校验 + 文件名 ASCII 清洗，不合格不落盘）。
 * - 试查框：输入诗名或一句即时出整首（用已加载词包；未载入时提示）。
 *   查询走 [PoetryLookup]，词包走 [PoetryStore] 进程缓存；导入成功后
 *   重载缓存。候选栏接线（打字时 Rime 候选文本查词包）在
 *   RimeEngine.restoreCandidates（poetryPrefixCandidates 前缀注入）。
 *
 * 注意：字符串资源见 strings.xml；目录行（MainSettingsCatalog）只登
 * 记本页真实渲染的行标题（启用行、导入行），其余行不进搜索索引。
 */
@Composable
fun PoetryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(PoetryPrefs.isEnabled(context)) }
    var maxDisplay by remember { mutableFloatStateOf(PoetryPrefs.getMaxDisplay(context).toFloat()) }
    var minTitleLen by remember { mutableFloatStateOf(PoetryPrefs.getMinTitleLen(context).toFloat()) }
    var minSegLen by remember { mutableFloatStateOf(PoetryPrefs.getMinSegLen(context).toFloat()) }
    var message by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var showPackDialog by remember { mutableStateOf(false) }
    var packs by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    // 首载在 IO 线程拷出内置包（约 8 MB，只跑一次）并打开内存映射；
    // 之后只读已加载的包，不在组合里做文件 IO。
    LaunchedEffect(refresh) {
        withContext(Dispatchers.IO) {
            PoetryStore.ensureLoaded(context)
            packs = PoetryStore.packIds().zip(PoetryStore.packTitles())
        }
    }
    val enabledCount = packs.count { (id, _) -> PoetryPrefs.isPackEnabled(context, id) }
    val statusText = if (packs.isEmpty()) {
        stringResource(R.string.poetry_status_empty)
    } else {
        stringResource(R.string.poetry_status_ready, packs.size)
    }
    val results = remember(query, refresh) {
        if (query.isBlank()) emptyList()
        else PoetryLookup.query(
            texts = listOf(query),
            lookup = { key -> PoetryStore.query(key) { id -> PoetryPrefs.isPackEnabled(context, id) } },
            maxResults = PoetryPrefs.getMaxDisplay(context),
            minTitleLen = PoetryPrefs.getMinTitleLen(context),
            minSegLen = PoetryPrefs.getMinSegLen(context),
        )
    }
    // Lint LocalContextGetResourceValueCall：回调里禁 context.getString，
    // 格式串与文案一律在组合顶层用 stringResource 预取，回调里只做 format/取用。
    val importOkFormat = stringResource(R.string.poetry_import_ok)
    val importInvalidText = stringResource(R.string.poetry_import_invalid)
    val importFailedText = stringResource(R.string.poetry_import_failed)

    val importPack = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val displayName = runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                }
            }.getOrNull()
            val result = PoetryStore.importPack(context, uri, displayName)
            withContext(Dispatchers.Main) {
                message = when (result) {
                    is PoetryStore.ImportResult.Imported -> importOkFormat.format(result.id)
                    PoetryStore.ImportResult.InvalidPack -> importInvalidText
                    PoetryStore.ImportResult.Failed -> importFailedText
                }
                refresh++
            }
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.poetry_title),
        onBack = onBack,
    ) {
        SettingsGroup(title = stringResource(R.string.poetry_title)) {
            val enabledTitle = stringResource(R.string.poetry_enable)
            val onEnabledChange: (Boolean) -> Unit = {
                enabled = it
                PoetryPrefs.setEnabled(context, it)
            }
            PrismRow(
                horizontalPadding = 0.dp,
                title = enabledTitle,
                modifier = Modifier.rowAnchor(enabledTitle),
                onClick = { onEnabledChange(!enabled) },
                showChevron = false,
                trailing = {
                    PrismSwitch(checked = enabled, onCheckedChange = onEnabledChange)
                },
            )
            SliderRow(
                title = stringResource(R.string.poetry_max_display),
                value = maxDisplay,
                defaultValue = PoetryPrefs.DEFAULT_MAX_DISPLAY.toFloat(),
                valueLabel = stringResource(R.string.poetry_max_display_value, maxDisplay.toInt()),
                range = 1f..6f,
                onValueChange = {
                    maxDisplay = it
                    PoetryPrefs.setMaxDisplay(context, it.toInt())
                },
                steps = 5,
            )
            SliderRow(
                title = stringResource(R.string.poetry_min_title_len),
                value = minTitleLen,
                defaultValue = PoetryPrefs.DEFAULT_MIN_TITLE_LEN.toFloat(),
                valueLabel = stringResource(R.string.poetry_min_title_len_value, minTitleLen.toInt()),
                range = 1f..8f,
                onValueChange = {
                    minTitleLen = it
                    PoetryPrefs.setMinTitleLen(context, it.toInt())
                },
                steps = 7,
            )
            SliderRow(
                title = stringResource(R.string.poetry_min_seg_len),
                value = minSegLen,
                defaultValue = PoetryPrefs.DEFAULT_MIN_SEG_LEN.toFloat(),
                valueLabel = stringResource(R.string.poetry_min_seg_len_value, minSegLen.toInt()),
                range = 1f..8f,
                onValueChange = {
                    minSegLen = it
                    PoetryPrefs.setMinSegLen(context, it.toInt())
                },
                steps = 7,
            )
        }

        SettingsGroup(title = stringResource(R.string.poetry_packs)) {
            Text(
                text = stringResource(R.string.poetry_status, statusText),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    enabled = packs.isNotEmpty(),
                    onClick = { showPackDialog = true },
                ) {
                    Text(
                        text = if (packs.isEmpty()) {
                            stringResource(R.string.poetry_packs_none)
                        } else {
                            stringResource(R.string.poetry_packs_summary, packs.size, enabledCount)
                        },
                    )
                }
                Button(
                    onClick = { runCatching { importPack.launch(arrayOf("*/*")) } },
                ) {
                    Text(text = stringResource(R.string.poetry_import))
                }
            }
            Text(
                text = stringResource(R.string.poetry_import_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            if (message.isNotEmpty()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }

        SettingsGroup(title = stringResource(R.string.poetry_test_query)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(text = stringResource(R.string.poetry_test_hint)) },
                    singleLine = true,
                )
                if (query.isNotBlank()) {
                    if (results.isEmpty()) {
                        Text(
                            text = stringResource(R.string.poetry_test_no_result),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        for (hit in results) {
                            Column {
                                Text(
                                    text = hit.packTitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = hit.text,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
    }

    if (showPackDialog) {
        val checked = remember(packs) {
            packs.map { (id, _) -> PoetryPrefs.isPackEnabled(context, id) }.toMutableStateList()
        }
        AlertDialog(
            onDismissRequest = { showPackDialog = false },
            title = { Text(text = stringResource(R.string.poetry_pack_choose)) },
            text = {
                Column {
                    for ((index, pair) in packs.withIndex()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Checkbox(
                                checked = checked[index],
                                onCheckedChange = { value ->
                                    checked[index] = value
                                    PoetryPrefs.setPackEnabled(context, pair.first, value)
                                },
                            )
                            Text(text = pair.second)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPackDialog = false; refresh++ }) {
                    Text(text = stringResource(R.string.close))
                }
            },
        )
    }
}
