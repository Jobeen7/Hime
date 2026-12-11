// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.merge.CandidateDict
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.prismColors
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * F01 词库导入页：结构按上游词库设置页的导入标签实现
 * （文件导入＋列表＋搜索），只做导入一件事；词库分类／
 * 查询／管理是 C11 的页，共用同一套磁盘登记（`hime-userdict/`），
 * 不另建登记。
 * 导入必经 [MergeWiring.importUserDictToDiskAndLive]：磁盘原子写盘
 * ＋ 按读音派生编码进 Rime live；live 失败不回滚写盘，结果如实报数。
 */
@Composable
fun DictImportScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    // 组合期预取：文件不可读／超限文案在 withContext 回调里不能再调
    // context.getString（LocalContextGetResourceValueCall），先取好再用。
    val fileUnreadable = stringResource(R.string.dict_import_file_unreadable)
    val fileTooBig = stringResource(R.string.dict_import_file_too_big, MAX_IMPORT_TEXT_CHARS)
    val scope = rememberCoroutineScope()
    var pasteText by remember { mutableStateOf("") }
    var fileName by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<CandidateDict.Entry>>(emptyList()) }

    fun reloadEntries() {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { readDiskEntries(context) }
            entries = loaded
        }
    }
    LaunchedEffect(Unit) { reloadEntries() }

    fun runImport(text: String) {
        if (busy) return
        busy = true
        result = ""
        scope.launch {
            val message = withContext(Dispatchers.IO) {
                MergeWiring.importUserDictToDiskAndLive(context, text)
            }
            result = message
            busy = false
            reloadEntries()
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        fileName = uri.lastPathSegment?.substringAfterLast('/') ?: uri.toString()
        if (busy) return@rememberLauncherForActivityResult
        busy = true
        result = ""
        scope.launch {
            val message = withContext(Dispatchers.IO) {
                val text = readCappedText(context, uri)
                    ?: return@withContext fileUnreadable
                if (text.length > MAX_IMPORT_TEXT_CHARS) {
                    return@withContext fileTooBig
                }
                MergeWiring.importUserDictToDiskAndLive(context, text)
            }
            result = message
            busy = false
            reloadEntries()
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.dict_import_title),
        onBack = onBack,
    ) {
        SettingsGroup(title = stringResource(R.string.dict_import_file)) {
            // 说明与已选文件名都进卡（原来裸在极光上）；动作做成行尾小胶囊，
            // 整宽按钮塞进卡片会把说明顶成两截。
            Text(
                text = stringResource(R.string.dict_import_file_hint),
                style = MaterialTheme.typography.bodySmall,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(top = 12.dp),
            )
            if (fileName.isNotEmpty()) {
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = prismColors.label,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                PrismSmallButton(
                    text = stringResource(R.string.dict_import_file_pick),
                    onClick = { filePicker.launch(arrayOf("text/*")) },
                    enabled = !busy,
                )
            }
        }

        SettingsGroup(title = stringResource(R.string.dict_import_paste)) {
            // 输入框行尾挂「导入并写盘」（与九宫格快捷符号页同一写法），
            // 不再在框下面另起一枚整宽按钮。
            PrismTextField(
                value = pasteText,
                onValueChange = { pasteText = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                placeholder = { Text(stringResource(R.string.merged_dict_hint)) },
                trailingIcon = {
                    PrismTextButton(
                        text = stringResource(R.string.merged_dict_import),
                        onClick = { runImport(pasteText) },
                        enabled = !busy && pasteText.isNotBlank(),
                    )
                },
            )
        }

        if (result.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            GroupCard {
                Text(
                    text = result,
                    style = MaterialTheme.typography.bodyMedium,
                    color = prismColors.label,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
        }

        SettingsGroup(title = stringResource(R.string.dict_import_entries)) {
            PrismTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                placeholder = { Text(stringResource(R.string.dict_import_search)) },
                singleLine = true,
            )
            val filtered = remember(query, entries) {
                if (query.isBlank()) entries
                else entries.filter { it.word.contains(query) }
            }
            Text(
                text = stringResource(R.string.dict_import_count, filtered.size),
                style = MaterialTheme.typography.bodySmall,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(vertical = 10.dp),
            )
            if (filtered.isEmpty()) {
                Text(
                    text = stringResource(R.string.dict_import_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = prismColors.secondaryLabel,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            } else {
                Column(modifier = Modifier.padding(bottom = 12.dp)) {
                    for (entry in filtered.take(MAX_SHOWN_ENTRIES)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = entry.word,
                                style = MaterialTheme.typography.bodyMedium,
                                color = prismColors.label,
                            )
                            Text(
                                text = entry.weight.toString(),
                                style = MaterialTheme.typography.bodySmall,
                                color = prismColors.secondaryLabel,
                            )
                        }
                    }
                    if (filtered.size > MAX_SHOWN_ENTRIES) {
                        Text(
                            text = "…",
                            style = MaterialTheme.typography.bodySmall,
                            color = prismColors.secondaryLabel,
                        )
                    }
                }
            }
        }
    }
}

/** 与磁盘写盘入口同口径的单次输入上限（见 MergeWiring）。 */
private const val MAX_IMPORT_TEXT_CHARS = 500_000

/** 列表单页最多展示行数（磁盘词库上限 5000 条，整列渲染太重）。 */
private const val MAX_SHOWN_ENTRIES = 100

private fun readDiskEntries(context: android.content.Context): List<CandidateDict.Entry> {
    val file = File(File(context.filesDir, "hime-userdict"), "wanxiang.txt")
    if (!file.exists()) return emptyList()
    return runCatching {
        CandidateDict.parseWithSkipped(file.readText(Charsets.UTF_8), CandidateDict.Source.PLAIN).entries
    }.getOrDefault(emptyList())
}

/** 带上限读文件文本：超限返回已读到的超限前缀（调用方按长度拒绝）。 */
private fun readCappedText(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = CharArray(8192)
            val out = StringBuilder()
            input.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    out.append(buffer, 0, read)
                    if (out.length > MAX_IMPORT_TEXT_CHARS) break
                }
            }
            out.toString()
        }
    }.getOrNull()
}
