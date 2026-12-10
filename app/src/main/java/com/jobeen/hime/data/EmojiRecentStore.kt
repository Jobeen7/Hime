// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data

import android.content.Context
import androidx.core.content.edit

/**
 * §3.1-2 表情搜索：最近使用持久化（轻量 SharedPreferences）。
 *
 * 键名一经定稿即固定：`PREFS_NAME` / `KEY_RECENT` 改名会丢存量记录。
 * 排序由 [recordRecent] 定（新项置顶），此处只按分隔符存取列表；
 * 分隔符取 U+0001（表情内不可能出现），不用 StringSet（不保序）。
 */
object EmojiRecentStore {

    const val PREFS_NAME = "emoji_recent"
    private const val KEY_RECENT = "recent_emojis"
    private const val SEPARATOR = "\u0001"

    fun load(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_RECENT, "").orEmpty()
        if (raw.isEmpty()) return emptyList()
        return raw.split(SEPARATOR).filter { it.isNotEmpty() }
    }

    fun record(context: Context, emoji: String) {
        val next = recordRecent(load(context), emoji)
        save(context, next)
    }

    fun clear(context: Context) {
        save(context, emptyList())
    }

    private fun save(context: Context, recent: List<String>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_RECENT, recent.joinToString(SEPARATOR))
        }
    }
}
