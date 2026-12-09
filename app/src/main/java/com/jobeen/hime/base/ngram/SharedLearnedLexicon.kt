// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.ngram

import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * 共用学习词库（§3.2-18）：打字与导入共用的一份学词表。
 *
 * 背景：Hime 此前有两份互不相通的学习数据——九键词组自训
 * （[T9SelfTrainModel]，按数字串记词）与用户搭配
 * （[UserCollocationStore]，按相邻词对记数），九键学到的词
 * 全键盘用不上，反之亦然。本词库只记“词本身”（词 → 计数、
 * 最近使用时间），不记数字串、不记词对，两种输入路径共用
 * 同一份词表、同一词判定。
 *
 * 词判定：打字学习与导入学习共用 [UserCollocationStore.isLearnableSegment]
 * 这一处判定，不各写一套。
 *
 * 跨版本保留：文件名稳定（不带版本号）、文件带版本头
 * （[EXPORT_HEADER]），升级只读旧文件、不删不改名；读文件
 * 整体失败时本进程内禁用写入，绝不让空内存覆写磁盘上的全部
 * 历史（与 [T9SelfTrainModel]、[UserCollocationStore] 同口径）。
 * 注意：学习数据不进备份包（[com.jobeen.hime.data.backup.BackupManager]
 * 全仓无学习文件引用，代码级核实），换机还原不带学词——
 * 跨版本保留指同一设备升级保留，不指跨设备迁移。
 *
 * 忘记：[forget] 只删本词库的词条；删后候选顺序回落引擎
 * 默认顺序由调用方已有的提升逻辑自然表达（与
 * [T9SelfTrainModel.forget] 同口径），本文件不另做排序。
 *
 * 线程安全与落盘：状态全在锁内访问；学习只记脏数、攒批落盘
 * （tmp 文件 + rename 原子替换），写盘由内部单线程执行器串行
 * 做，不阻塞输入路径；引擎侧实例每次调用前按文件指纹
 * （mtime + 大小）复核，文件被外部改过即重载，不用重启键盘。
 */
class SharedLearnedLexicon(
    /** 词库文件所在目录（生产为 filesDir）。 */
    private val dir: File,
    /** 写盘最小间隔（单测可注短；生产 30 秒）。 */
    private val flushDelayMs: Long = FLUSH_DELAY_MS,
) {

    /** 已学词：词 → 计数、最近使用时间。 */
    data class Entry(var count: Int, var lastUsedMs: Long)

    data class Stats(val words: Int, val observations: Long)

    sealed interface ImportResult {
        data class Success(val words: Int, val observations: Long) : ImportResult
        data class Failure(val reason: String) : ImportResult
    }

    private val lock = Any()
    private val words = HashMap<String, Entry>()
    private var loaded = false
    private var loadedFingerprint: String? = null
    private var loadFailed = false
    private var dirtyCount = 0
    private var lastFlushMs = 0L
    private var flushGeneration = 0L
    private var pendingFlush: java.util.concurrent.ScheduledFuture<*>? = null

    /**
     * 学习时间戳水位：同一毫秒内两次学习也须分出先后，时钟不动
     * 时人工 +1；重启后磁盘值恒早于当前时钟，不影响跨进程顺序
     * （与 [T9SelfTrainModel] 同口径）。
     */
    private var lastLearnMs = 0L

    @Volatile
    var flushCount = 0
        private set

    private val flushScheduler =
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "shared-lexicon-flush").apply { isDaemon = true }
        }

    private fun lexiconFile(): File = File(dir, FILE_NAME)

    private fun fingerprint(): String {
        val f = lexiconFile()
        return "${f.lastModified()}:${f.length()}"
    }

    private fun ensureLoadedLocked() {
        val fp = fingerprint()
        if (loaded && fp == loadedFingerprint) return
        runCatching {
            parseFile(lexiconFile(), words)
        }.onSuccess {
            loaded = true
            loadedFingerprint = fp
            loadFailed = false
        }.onFailure {
            loadFailed = true
        }
    }

    /**
     * 学一个词：词须合规（见 [UserCollocationStore.isLearnableSegment]，
     * 打字与导入共用此判定）。不合规返回 false，不记脏数据。
     */
    fun learn(word: String): Boolean {
        if (!UserCollocationStore.isLearnableSegment(word)) return false
        synchronized(lock) {
            ensureLoadedLocked()
            val nowMs = maxOf(System.currentTimeMillis(), lastLearnMs + 1)
            lastLearnMs = nowMs
            val e = words[word]
            if (e == null) {
                words[word] = Entry(1, nowMs)
            } else {
                e.count++
                e.lastUsedMs = nowMs
            }
            dirtyCount++
            val now = System.currentTimeMillis()
            if (dirtyCount >= FLUSH_EVERY && isFlushDueLocked(now)) {
                scheduleFlushLocked(now)
            } else {
                ensureDelayedFlushLocked(now)
            }
        }
        return true
    }

    /**
     * 忘掉一个词：删掉它的词条。返回是否真删掉了东西；
     * 删后候选顺序回落引擎默认顺序（由调用方提升逻辑表达）。
     */
    fun forget(word: String): Boolean {
        if (word.isEmpty()) return false
        synchronized(lock) {
            ensureLoadedLocked()
            if (words.remove(word) == null) return false
            dirtyCount++
            scheduleFlushLocked(System.currentTimeMillis())
            return true
        }
    }

    /** 是否学过这个词。 */
    fun contains(word: String): Boolean {
        synchronized(lock) {
            ensureLoadedLocked()
            return words.containsKey(word)
        }
    }

    /** 按（计数、最近使用）降序返回已学词，最多 [limit] 个。 */
    fun topWords(limit: Int = 8): List<String> {
        synchronized(lock) {
            ensureLoadedLocked()
            return words.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, Entry>> { it.value.count }
                        .thenByDescending { it.value.lastUsedMs },
                )
                .take(limit.coerceAtLeast(0))
                .map { it.key }
        }
    }

    /** 已学词数与累计学习次数（内存态，含未落盘部分）。 */
    fun stats(): Stats {
        synchronized(lock) {
            ensureLoadedLocked()
            var observations = 0L
            for ((_, e) in words) observations += e.count
            return Stats(words.size, observations)
        }
    }

    /** 立即落盘（无脏数据时零开销）。 */
    fun flush() {
        synchronized(lock) {
            if (dirtyCount == 0) return
            scheduleFlushLocked(System.currentTimeMillis())
        }
    }

    /**
     * 同步落盘（显式操作专用，调用方须在 IO 线程调用，永不在
     * 输入热路径上调用）：把当前脏数据立即写盘并返回是否成功；
     * 无脏数据时直接返回 true。失败时脏计数保留、不丢数据
     * （与 [UserCollocationStore.flushSync] 同口径）。
     */
    fun flushSync(): Boolean {
        val text: String
        val pendingDirty: Int
        val generationAtSchedule: Long
        synchronized(lock) {
            if (loadFailed) return false
            if (dirtyCount == 0) return true
            pendingFlush?.cancel(false)
            pendingFlush = null
            text = runCatching {
                pruneLocked()
                serializeFile(words)
            }.getOrNull() ?: return false
            pendingDirty = dirtyCount
            generationAtSchedule = flushGeneration
            dirtyCount = 0
            lastFlushMs = System.currentTimeMillis()
        }
        // 写盘前复核指纹：与异步路径（scheduleFlushLocked）同款逻辑——
        // 外部导入/清除改过文件时，本次快照已过期，丢弃本次写盘并
        // 按磁盘重载、恢复脏计数，返回 false 由调用方重试。
        val stale = synchronized(lock) {
            loadedFingerprint != null && fingerprint() != loadedFingerprint
        }
        if (stale) {
            synchronized(lock) {
                val reloaded = runCatching { parseFile(lexiconFile(), words) }.isSuccess
                if (reloaded) {
                    loadedFingerprint = fingerprint()
                } else {
                    loadFailed = true
                }
                dirtyCount += pendingDirty
            }
            return false
        }
        val ok = writeSnapshotToDisk(text)
        synchronized(lock) {
            if (ok) {
                flushCount++
                lastFlushMs = System.currentTimeMillis()
                flushGeneration++
                loadedFingerprint = fingerprint()
            } else if (flushGeneration == generationAtSchedule) {
                dirtyCount += pendingDirty
                ensureDelayedFlushLocked(System.currentTimeMillis())
            }
        }
        return ok
    }

    /** 清除全部已学内容，文件随即落盘。 */
    fun clear() {
        synchronized(lock) {
            ensureLoadedLocked()
            words.clear()
            dirtyCount++
            scheduleFlushLocked(System.currentTimeMillis())
        }
    }

    private fun isFlushDueLocked(now: Long): Boolean =
        lastFlushMs == 0L || now - lastFlushMs >= flushDelayMs

    private fun ensureDelayedFlushLocked(now: Long) {
        if (loadFailed || dirtyCount == 0 || pendingFlush != null) return
        val delay = if (lastFlushMs == 0L) {
            flushDelayMs
        } else {
            maxOf(0L, lastFlushMs + flushDelayMs - now)
        }
        pendingFlush = flushScheduler.schedule(
            { onDelayedFlush() },
            delay,
            java.util.concurrent.TimeUnit.MILLISECONDS,
        )
    }

    private fun onDelayedFlush() {
        synchronized(lock) {
            pendingFlush = null
            if (dirtyCount == 0 || loadFailed) return
            scheduleFlushLocked(System.currentTimeMillis())
        }
    }

    private fun scheduleFlushLocked(now: Long) {
        if (loadFailed) return
        pendingFlush?.cancel(false)
        pendingFlush = null
        pruneLocked()
        val text = runCatching { serializeFile(words) }.getOrNull()
        if (text == null) {
            ensureDelayedFlushLocked(now)
            return
        }
        val pendingDirty = dirtyCount
        val generationAtSchedule = flushGeneration
        dirtyCount = 0
        lastFlushMs = now
        flushScheduler.execute {
            // 写盘前复核指纹：外部导入/清除改过文件时，本次快照
            // 已过期——丢弃本次写盘并按磁盘重载，不复活已清除的
            // 内容（与 [T9SelfTrainModel] 同口径）。
            val stale = synchronized(lock) {
                loadedFingerprint != null && fingerprint() != loadedFingerprint
            }
            if (stale) {
                synchronized(lock) {
                    val reloaded = runCatching { parseFile(lexiconFile(), words) }.isSuccess
                    if (reloaded) {
                        loadedFingerprint = fingerprint()
                    } else {
                        loadFailed = true
                    }
                }
                return@execute
            }
            val ok = writeSnapshotToDisk(text)
            synchronized(lock) {
                if (ok) {
                    flushCount++
                    lastFlushMs = System.currentTimeMillis()
                    flushGeneration++
                    loadedFingerprint = fingerprint()
                } else if (flushGeneration == generationAtSchedule) {
                    dirtyCount += pendingDirty
                    ensureDelayedFlushLocked(System.currentTimeMillis())
                }
            }
        }
    }

    private fun writeSnapshotToDisk(text: String): Boolean {
        return runCatching {
            dir.mkdirs()
            val file = lexiconFile()
            val tmp = File(dir, file.name + ".tmp")
            tmp.writeText(text, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(text, Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure {
            runCatching { File(dir, FILE_NAME + ".tmp").delete() }
        }.isSuccess
    }

    /** 总量超上限时淘汰（计数低、久未用优先淘汰）。 */
    private fun pruneLocked() {
        if (words.size <= MAX_WORDS) return
        val sorted = words.entries.sortedWith(
            compareByDescending<Map.Entry<String, Entry>> { it.value.lastUsedMs }
                .thenByDescending { it.value.count },
        )
        words.clear()
        for ((word, e) in sorted.take(MAX_WORDS)) words[word] = e
    }

    /**
     * 导出词库到流：带版本头的词段文本。导入时按头校验，
     * 失败不碰现有词库。
     */
    fun exportTo(out: OutputStream) {
        synchronized(lock) {
            ensureLoadedLocked()
            out.write(serializeFile(words).toByteArray(Charsets.UTF_8))
            out.flush()
        }
    }

    /**
     * 从流导入词库：先整段解析进临时表，全部合法才替换现有
     * 词库并落盘；任一行非法即整体失败，现有词库不动。
     * 打字与导入共用同一词判定：非法词段即整段失败。
     */
    fun importFrom(input: InputStream): ImportResult {
        val text = runCatching { T9SelfTrainModel.readCappedImportText(input) }.getOrElse { e ->
            return if (e is T9ImportTooLargeException) {
                ImportResult.Failure("too_large")
            } else {
                ImportResult.Failure("read_failed")
            }
        }
        val parsed = parseExport(text) ?: return ImportResult.Failure("bad_format")
        synchronized(lock) {
            ensureLoadedLocked()
            words.clear()
            words.putAll(parsed)
            dirtyCount++
            scheduleFlushLocked(System.currentTimeMillis())
            var observations = 0L
            for ((_, e) in words) observations += e.count
            return ImportResult.Success(words.size, observations)
        }
    }

    companion object {
        const val FILE_NAME = "shared_learned_lexicon.tsv"
        const val EXPORT_HEADER = "# HIME-SHARED-LEARNED-LEXICON/1"
        const val MAX_WORDS = 20_000
        const val FLUSH_EVERY = 40
        const val FLUSH_DELAY_MS = 30_000L

        /** 盘上文件与导出流共用同一格式：版本头 + 词段。 */
        fun serializeFile(table: Map<String, Entry>): String =
            EXPORT_HEADER + "\n[words]\n" + serialize(table)

        /** 词 → 计数、最近使用时间（行格式：词 TAB 计数 TAB 最近使用毫秒）。 */
        fun serialize(table: Map<String, Entry>): String {
            val sb = StringBuilder()
            for (word in table.keys.sorted()) {
                val e = table[word] ?: continue
                sb.append(word).append('\t')
                    .append(e.count).append('\t').append(e.lastUsedMs).append('\n')
            }
            return sb.toString()
        }

        /** 读盘：宽容解析，坏行跳过（损坏文件不丢整表）。 */
        fun parseFile(file: File, table: MutableMap<String, Entry>) {
            table.clear()
            if (!file.isFile) return
            parseText(file.readText(Charsets.UTF_8), table, strict = false)
        }

        /**
         * 解析导出文本：头不对、段缺失、任一行非法都返回 null
         * （整段失败，调用方不碰现有词库）。
         */
        fun parseExport(text: String): HashMap<String, Entry>? {
            val table = HashMap<String, Entry>()
            if (!parseText(text, table, strict = true)) return null
            return table
        }

        /**
         * 严格模式：头/段/任一行非法即返回 false（调用方整段丢弃）；
         * 宽容模式：坏行跳过。词段一律按共用词判定校验。
         */
        private fun parseText(
            text: String,
            table: MutableMap<String, Entry>,
            strict: Boolean,
        ): Boolean {
            val lines = text.split('\n')
            if (lines.isEmpty() || lines[0].trimEnd('\r') != EXPORT_HEADER) {
                return !strict
            }
            var section: String? = null
            for (raw in lines.drop(1)) {
                val line = raw.trimEnd('\r')
                if (line.isEmpty()) continue
                if (line == "[words]") {
                    section = line
                    continue
                }
                if (section != "[words]") return false
                val parts = line.split('\t')
                val okRow = parts.size == 3 &&
                    UserCollocationStore.isLearnableSegment(parts[0]) &&
                    (parts[1].toIntOrNull() ?: 0) > 0 &&
                    parts[2].toLongOrNull() != null
                if (!okRow) {
                    if (strict) return false
                    continue
                }
                table[parts[0]] = Entry(parts[1].toInt(), parts[2].toLong())
            }
            if (section == null) return false
            return true
        }

        // ---- 直接文件操作（不建实例，供管理/备份侧用） ----

        /** 不建实例读统计：文件不存在即 0。 */
        fun readStats(dir: File): Stats {
            val table = HashMap<String, Entry>()
            runCatching { parseFile(File(dir, FILE_NAME), table) }
            var observations = 0L
            for ((_, e) in table) observations += e.count
            return Stats(table.size, observations)
        }

        /** 不建实例导出当前磁盘文件内容（无文件即只写头与空段）。 */
        fun exportFilesTo(dir: File, out: OutputStream) {
            val table = HashMap<String, Entry>()
            runCatching { parseFile(File(dir, FILE_NAME), table) }
            out.write(serializeFile(table).toByteArray(Charsets.UTF_8))
            out.flush()
        }

        /** 不建实例导入：整段合法才原子写盘，否则原文件不动。 */
        fun importFilesFrom(dir: File, input: InputStream): ImportResult {
            val text = runCatching { T9SelfTrainModel.readCappedImportText(input) }.getOrElse { e ->
                return if (e is T9ImportTooLargeException) {
                    ImportResult.Failure("too_large")
                } else {
                    ImportResult.Failure("read_failed")
                }
            }
            val parsed = parseExport(text) ?: return ImportResult.Failure("bad_format")
            return runCatching {
                dir.mkdirs()
                val file = File(dir, FILE_NAME)
                val tmp = File(dir, FILE_NAME + ".import.tmp")
                tmp.writeText(serializeFile(parsed), Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    file.writeText(serializeFile(parsed), Charsets.UTF_8)
                    tmp.delete()
                }
                var observations = 0L
                for ((_, e) in parsed) observations += e.count
                ImportResult.Success(parsed.size, observations)
            }.getOrElse { ImportResult.Failure("write_failed") }
        }

        /** 不建实例清除：删文件（残留 tmp 一并清）。 */
        fun clearFiles(dir: File) {
            runCatching {
                File(dir, FILE_NAME).delete()
                File(dir, FILE_NAME + ".tmp").delete()
                File(dir, FILE_NAME + ".import.tmp").delete()
            }
        }
    }
}
