// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.settings

import androidx.compose.runtime.Composable

/**
 * 释义词典状态行（C11，CyIME `GlossDictionaryStatus` 的适配版）：
 * Hime 无释义词典模块（`gloss`/`Glossary` 零命中，无候选释义数据与下载器），
 * 故本行只留空状态——不渲染任何内容，且不在词库页挂载。
 *
 * 不虚构一个不存在的下载：释义词典若日后立项，再按本文件的位子接本地安装状态。
 */
@Composable
fun GlossDictionaryStatus() {
    // Hime 无释义词典模块：无状态可展示。
}
