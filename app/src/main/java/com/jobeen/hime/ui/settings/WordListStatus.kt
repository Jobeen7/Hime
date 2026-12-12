// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.jobeen.hime.R
import com.jobeen.hime.engine.rime.data.DataManager
import com.jobeen.hime.ui.theme.prism.prismColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 补全词表状态行（C11，参考实现同名文件的适配版）：
 * 只做“状态展示”，不做“下载/重试”。
 *
 * 参考实现原版依赖 ModelManager 下载模型——Hime 无此模块，不移植下载逻辑。
 * 本行只查本地 `.gram` 是否存在（共享目录下，[DataManager.sharedDataDir]）：
 * 有则报已安装，无则报未安装。下载属 `GramModelDownloader`，另有入口，不在此挂按钮。
 */
@Composable
fun WordListStatus(modifier: Modifier = Modifier) {
    var installed by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        installed = withContext(Dispatchers.IO) {
            runCatching {
                DataManager.sharedDataDir.walkTopDown()
                    .maxDepth(2)
                    .any { it.isFile && it.name.endsWith(".gram") }
            }.getOrDefault(false)
        }
    }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = when (installed) {
                null -> stringResource(R.string.dict_manage_wordlist_checking)
                true -> stringResource(R.string.dict_manage_wordlist_installed)
                false -> stringResource(R.string.dict_manage_wordlist_missing)
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (installed == false) MaterialTheme.colorScheme.error
            else prismColors.secondaryLabel,
            modifier = Modifier.weight(1f),
        )
    }
}
