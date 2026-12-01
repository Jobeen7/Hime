// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.settings

import com.jobeen.hime.ui.screen.SettingsMetrics

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 查词面板（C11）：一个词在内置词库、导入词库里有没有，各是什么编码。
 *
 * 诚实边界：只查内置与导入词库，运行时学到的词不在其中；导入词库是 PLAIN
 * 格式、无编码列，查中时只报“在导入词库中有该词”，不编造编码。
 * 查词在 IO 线程跑，查大表时显进度条。
 */
@Composable
fun DictionaryLookupPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var word by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<String, List<DictionaryHit>>?>(null) }

    fun search() {
        val target = word.trim()
        if (target.isEmpty() || searching) return
        searching = true
        scope.launch {
            val hits = withContext(Dispatchers.IO) {
                runCatching { DictionaryLookup.find(context, target) }.getOrDefault(emptyList())
            }
            result = target to hits
            searching = false
        }
    }

    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = SettingsMetrics.Spacing.cardHorizontalPadding, vertical = SettingsMetrics.Spacing.cardVerticalPadding),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(bottom = SettingsMetrics.Spacing.gapSmall), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = word,
                    onValueChange = { word = it },
                    placeholder = { Text(stringResource(R.string.dict_manage_lookup_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = ::search,
                    enabled = word.isNotBlank() && !searching,
                    modifier = Modifier.padding(start = SettingsMetrics.Spacing.touchSpacing),
                ) { Text(stringResource(R.string.dict_manage_lookup_action)) }
            }
        }
        item {
            Text(
                text = stringResource(R.string.dict_manage_lookup_scope),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(bottom = SettingsMetrics.Spacing.touchSpacing),
            )
        }
        if (searching) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = SettingsMetrics.Spacing.pageMargin)) }
        }
        result?.let { (target, hits) ->
            if (hits.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.dict_manage_lookup_empty, target),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(SettingsMetrics.Spacing.sectionPadding),
                    )
                }
            } else {
                itemsIndexed(hits) { _, hit ->
                    Column(Modifier.fillMaxWidth().padding(vertical = SettingsMetrics.Spacing.cardVerticalPadding)) {
                        Text(
                            text = hit.source,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (hit.codes.isEmpty()) {
                                stringResource(R.string.dict_manage_lookup_plain_hit)
                            } else {
                                hit.codes.joinToString("；")
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
