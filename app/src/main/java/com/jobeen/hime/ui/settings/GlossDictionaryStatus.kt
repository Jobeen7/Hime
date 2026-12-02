// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.merge.JyutpingGlossSeed

/**
 * 释义词典状态行（F04，参考实现同名文件的适配版）：
 * 释义查表走内置种子词表（[JyutpingGlossSeed]，常用粤语词 → 粤拼 · 英文），
 * 不虚构一个不存在的下载：完整词表以下载包形式接入前，本行只报种子表
 * 条数；查不到的词不退回拼音、不虚构释义。
 */
@Composable
fun GlossDictionaryStatus() {
    val count = remember { JyutpingGlossSeed.table.size }
    Text(
        text = stringResource(R.string.merged_multilang_gloss_seed, count),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp),
    )
}
