// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 剪贴板同步（纯函数）：本地与远端条目做集合差（新增/删除/冲突）。
 * 条目上限 256，文本单条上限 100_000 字符（与 ClipboardManager MAX_TEXT_LENGTH 同口径）；
 * 超长条目不再静默截断：该条被拒绝（见 [Diff.rejectedIds]），原始文本保持不动，
 * 由调用方决定保留或提示；同版本异文按本地胜处理，冲突记入 [Diff.conflicts]，
 * 不再用远端覆盖本地；远端版本更高时按新版加回。不访问系统剪贴板，
 * 不注册监听器，同步由调用方显式触发，避免后台常驻耗电与内存。
 */
object ClipboardSync {

    const val MAX_ENTRIES = 256
    const val MAX_TEXT_LEN = 100_000
    private const val MAX_EXAMINED = MAX_ENTRIES * 4

    data class Entry(val id: String, val text: String, val version: Int)

    data class Diff(
        val add: List<Entry>,
        val removeIds: List<String>,
        val keep: List<Entry>,
        val conflicts: List<Entry> = emptyList(),
        val rejectedIds: List<String> = emptyList(),
    )

    private fun prepare(entries: List<Entry>, rejected: MutableList<String>): List<Entry> {
        val out = mutableListOf<Entry>()
        // 输入有界：只检视前 MAX_EXAMINED 条，远端给再多也不全量 distinctBy 扫描；
        // 超出部分直接丢弃（上限本就是 256，留 4 倍余量给去重/拒绝）。
        for (e in entries.take(MAX_EXAMINED).distinctBy { it.id }) {
            if (e.id.isBlank()) continue
            if (e.text.length > MAX_TEXT_LEN) {
                rejected.add(e.id)
                continue
            }
            out.add(e)
        }
        return out.take(MAX_ENTRIES)
    }

    fun diff(local: List<Entry>, remote: List<Entry>): Diff {
        val rejected = mutableListOf<String>()
        val l = prepare(local, rejected)
        val r = prepare(remote, rejected)
        val lMap = l.associateBy { it.id }
        val rMap = r.associateBy { it.id }
        // 本地 id（c<rowId>）与远端 id（服务端 hash）口径不同：同文本
        // 异 id 是同一条内容，不得每轮判新增重插（顺序/时间 churn、
        // pulled 虚高）。文本是剪贴板逻辑唯一键（库内 text 唯一索引）。
        val localTexts = l.mapTo(HashSet()) { it.text }
        val add = mutableListOf<Entry>()
        val remove = mutableListOf<String>()
        val keep = mutableListOf<Entry>()
        val conflicts = mutableListOf<Entry>()
        val addedTexts = HashSet<String>()
        for ((id, e) in rMap) {
            val old = lMap[id]
            when {
                old == null && e.text in localTexts -> {
                    val local = l.first { it.text == e.text }
                    if (keep.none { it.id == local.id }) keep.add(local)
                }
                // 远端同文本多条（异 id）只加一条，不挤占 256 上限。
                old == null && !addedTexts.add(e.text) -> Unit
                old == null -> add.add(e)
                e.version > old.version -> add.add(e)
                // 同版本但文本不同视为冲突，本地胜并标记，不用远端覆盖本地。
                e.version == old.version && e.text != old.text -> {
                    keep.add(old)
                    conflicts.add(old)
                }
                else -> keep.add(old)
            }
        }
        for (id in lMap.keys) if (!rMap.containsKey(id)) remove.add(id)
        return Diff(
            add.take(MAX_ENTRIES),
            remove.take(MAX_ENTRIES),
            keep.take(MAX_ENTRIES),
            conflicts.take(MAX_ENTRIES),
            rejected.distinct().take(MAX_ENTRIES),
        )
    }
}
