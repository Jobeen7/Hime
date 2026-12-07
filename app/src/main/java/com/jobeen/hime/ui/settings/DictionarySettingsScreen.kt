// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.settings

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.util.FileStamp
import com.jobeen.hime.data.merge.DictRegistry
import com.jobeen.hime.ui.screen.SettingsPageLazyScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 词库管理/查询页（C11，参考实现四页签 → Hime 三页签）。
 *
 * - 页签「词库」：[DictRegistry] 列表（名、来源、条数、修改时间、启用开关）；
 *   点行进只读文本浏览看文件；导入词库可删（仅 IMPORTED）。
 * - 页签「查词」：[DictionaryLookupPanel]。
 * - 页签「文件」：[RimeFileBrowserContent]（Rime 用户数据目录浏览）。
 * - [WordListStatus] 作为状态行挂在「词库」页签顶部；[GlossDictionaryStatus]
 *   因 Hime 无释义词典模块而不挂载（见该文件说明）。
 * - 不做：我的短语编辑（已有 `PhraseSettingsScreen`）、删掉的候选（T9 屏蔽，
 *   属 F02/C18 范畴）、贡献入口。
 *
 * 启用/停用是登记层开关：Rime 侧停用需经方案部署链才真生效，界面写明
 * “重新部署后生效”，不谎称即时生效。
 */
@Composable
fun DictionarySettingsScreen(
    onBack: () -> Unit,
    userDictNames: List<String> = emptyList(),
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf<List<DictRegistry.DictEntry>?>(null) }
    var viewingFile by remember { mutableStateOf<File?>(null) }
    var deleteTarget by remember { mutableStateOf<DictRegistry.DictEntry?>(null) }
    val scope = rememberCoroutineScope()

    fun reload() {
        scope.launch {
            entries = withContext(Dispatchers.IO) {
                runCatching { DictRegistry.list(context, userDictNames) }.getOrDefault(emptyList())
            }
        }
    }

    LaunchedEffect(userDictNames) { reload() }

    val viewing = viewingFile
    if (viewing != null) {
        RimeTextViewer(file = viewing, onBack = { viewingFile = null })
        return
    }

    SettingsPageLazyScaffold(
        title = stringResource(R.string.dict_manage),
        onBack = onBack,
    ) {
        Column(Modifier.fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                listOf(
                    stringResource(R.string.dict_manage_tab_dicts),
                    stringResource(R.string.dict_manage_tab_lookup),
                    stringResource(R.string.dict_manage_tab_files),
                ).forEachIndexed { index, title ->
                    Tab(selected = selectedTab == index, onClick = { selectedTab = index }) {
                        Box(Modifier.height(48.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                            Text(title, maxLines = 1, softWrap = false, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
            when (selectedTab) {
                0 -> DictListTab(
                    entries = entries,
                    onReload = ::reload,
                    onViewFile = { viewingFile = it },
                    onDelete = { deleteTarget = it },
                    onToggle = { entry, enabled ->
                        scope.launch(Dispatchers.IO) {
                            DictRegistry.setEnabled(context, entry.source, entry.id, enabled)
                            withContext(Dispatchers.Main) {
                                entries = entries?.map {
                                    if (it.id == entry.id && it.source == entry.source) it.copy(enabled = enabled) else it
                                }
                            }
                        }
                    },
                )
                1 -> DictionaryLookupPanel()
                2 -> RimeFileBrowserContent(onBack = onBack)
            }
        }
    }

    deleteTarget?.let { entry ->
        // 组合期预取的文案（lint 禁 LocalContext 读资源；协程里只用这些 val）。
        val msgDeleted = stringResource(R.string.dict_manage_file_deleted, entry.name)
        val msgDeleteFailed = stringResource(R.string.dict_manage_delete_failed)
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.dict_manage_delete_file)) },
            text = { Text(stringResource(R.string.dict_manage_delete_confirm, entry.name)) },
            confirmButton = {
                TextButton(onClick = {
                    val target = entry
                    deleteTarget = null
                    scope.launch(Dispatchers.IO) {
                        val ok = DictRegistry.remove(context, target.id)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                context,
                                if (ok) msgDeleted else msgDeleteFailed,
                                Toast.LENGTH_SHORT,
                            ).show()
                            reload()
                        }
                    }
                }) {
                    Text(stringResource(R.string.dict_manage_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun DictListTab(
    entries: List<DictRegistry.DictEntry>?,
    onReload: () -> Unit,
    onViewFile: (File) -> Unit,
    onDelete: (DictRegistry.DictEntry) -> Unit,
    onToggle: (DictRegistry.DictEntry, Boolean) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        WordListStatus(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
        Text(
            text = stringResource(R.string.dict_manage_enabled_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        when {
            entries == null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.dict_manage_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            entries.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.dict_manage_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            else -> {
                val listState = rememberLazyListState()
                // D2：同一 id 出现在多个来源时是不同词典，标题只在碰撞时加来源后缀区分；不碰撞的行显示不变。
                val collidingIds = remember(entries) {
                    entries.groupBy { it.id }
                        .filter { (_, group) -> group.map { it.source }.distinct().size > 1 }
                        .keys
                }
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(entries, key = { it.source.name + "/" + it.id }) { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickable(enabled = entry.path != null) {
                                    entry.path?.let { onViewFile(File(it)) }
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = entry.name +
                                        if (entry.id in collidingIds) "（${sourceLabel(entry)}）" else "",
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = sourceLabel(entry) + " · " +
                                        (entry.entryCount?.let { stringResource(R.string.dict_manage_entries, it) }
                                            ?: stringResource(R.string.dict_manage_unknown)) +
                                        (entry.lastModifiedMs?.let {
                                            " · " + dictDateFormat.format(Date(it))
                                        } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (entry.source == DictRegistry.Source.IMPORTED) {
                                IconButton(onClick = { onDelete(entry) }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.dict_manage_delete),
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            Switch(
                                checked = entry.enabled,
                                onCheckedChange = { onToggle(entry, it) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun sourceLabel(entry: DictRegistry.DictEntry): String =
    stringResource(
        when (entry.source) {
            DictRegistry.Source.BUILTIN -> R.string.dict_manage_source_builtin
            DictRegistry.Source.IMPORTED -> R.string.dict_manage_source_imported
            DictRegistry.Source.USER -> R.string.dict_manage_source_user
        },
    )

private val dictDateFormat = SimpleDateFormat(FileStamp.DISPLAY_PATTERN, Locale.getDefault())
