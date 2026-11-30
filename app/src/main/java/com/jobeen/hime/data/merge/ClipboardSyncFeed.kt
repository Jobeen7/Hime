package com.jobeen.hime.data.merge

import com.jobeen.hime.data.manager.ClipboardManager

/** 剪贴板同步映射（纯函数）：Room 条目 → 同步条目；跨设备传输仍无后端，保持 OFFLINE。 */
object ClipboardSyncFeed {
    /** id 用行 id，version 取秒级时间戳；id=0（未知）回退为内容哈希稳定 id。 */
    fun mapRoom(entries: List<ClipboardManager.Entry>): List<ClipboardSync.Entry> =
        entries.map { entry ->
            val id = if (entry.id > 0) "c" + entry.id
                     else "cH" + BackupIo.fnv1a(entry.text.toByteArray(Charsets.UTF_8))
            ClipboardSync.Entry(id, entry.text, (entry.timestamp / 1000).toInt().coerceAtLeast(0))
        }

    /** 本地快照与远端快照的集合差（供显式触发的同步用）。 */
    fun syncDiff(localRoom: List<ClipboardManager.Entry>, remote: List<ClipboardSync.Entry>): ClipboardSync.Diff =
        ClipboardSync.diff(mapRoom(localRoom), remote)
}
