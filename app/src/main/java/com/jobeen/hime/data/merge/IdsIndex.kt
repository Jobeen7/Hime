// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import java.io.File

/**
 * IDS 反查索引缓存（进程内单例）。
 *
 * 首次反查时懒加载 `filesDir/hime-ids/ids.txt`，之后按文件戳（最后修改
 * 时间 + 长度）判断是否重载；下载/回滚后由设置页调 [invalidate] 立即失效。
 * 加载失败（无数据/损坏）返回 null，调用方按“无反查候选”处理，绝不抛到
 * 输入热路径。文件 IO 只在加载时发生，热路径仅一次 volatile 读 + 两次
 * 文件 stat；不建目录（无数据时直接返回 null）。
 */
object IdsIndex {

    data class Loaded(
        /** 叶部件序列（按序、全展开）→ 字表。 */
        val index: Map<List<String>, List<String>>,
        /** 字 → IDS 拆分式（候选 comment 展示用）。 */
        val formulas: Map<String, String>,
    )

    @Volatile
    private var cached: Loaded? = null

    @Volatile
    private var cachedStamp: Long = -1L

    @Volatile
    private var cachedSize: Long = -1L

    /**
     * 取已缓存索引；文件戳变了（下载/回滚/删除）则重载。无数据或加载失败
     * 返回 null。同步方法：首 load 的解析（约 10 万条）只跑一次。
     */
    @Synchronized
    fun getOrLoad(filesDir: File): Loaded? {
        val live = File(File(filesDir, IdsDataManager.DIR_NAME), IdsDataManager.LIVE_NAME)
        if (!live.isFile) {
            cached = null
            cachedStamp = -1L
            cachedSize = -1L
            return null
        }
        val stamp = live.lastModified()
        val size = live.length()
        val hit = cached
        if (hit != null && stamp == cachedStamp && size == cachedSize) return hit
        val loaded = try {
            val entries = IdsDataManager.loadEntries(File(filesDir, IdsDataManager.DIR_NAME))
            if (entries.isEmpty()) null
            else Loaded(IdsLookup.buildIndex(entries), entries.associate { it.char to it.ids })
        } catch (_: Exception) {
            null
        }
        cached = loaded
        cachedStamp = stamp
        cachedSize = size
        return loaded
    }

    /** 失效缓存（下载/回滚成功后由设置页调用；单测复位也用它）。 */
    @Synchronized
    fun invalidate() {
        cached = null
        cachedStamp = -1L
        cachedSize = -1L
    }
}
