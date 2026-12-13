// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.ngram

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * 九键词组自训模型（C01）：打字上屏后学习词组，下次打同一串数字时
 * 把学过的词组提到候选前面。
 *
 * 模型分两层，都只存本机文件、不上传：
 * - 词组层：九键数字串 → 词组（计数、最近使用时间）。数字串是组字时
 *   按下的 2–9 键；同一串数字可有多个词，排序按（最近使用、计数）。
 * - 搭配层：连续上屏的三个词组计数（`a<TAB>b<TAB>w<TAB>count`，
 *   与自训文件通用的三元计数行格式一致），供有前文时提一句
 *   常跟在前文后的词组。
 * - 按键线偏好：同一串数字去掉连续重复键后是同一条“线”（如
 *   “行/中”“高兴/高中”在九键上划法相同），后点的词覆盖先点的，
 *   由词组层的最近使用时间自然表达，不另存表。
 *
 * 线程安全与落盘：状态全在锁内访问；学习只记脏数、攒批落盘
 * （tmp 文件 + rename 原子替换），写盘由内部单线程执行器串行
 * 做，不阻塞输入路径；读文件整体失败时本进程内禁用写入，绝不
 * 让空内存覆写磁盘上的全部历史（与用户搭配存储同口径）。
 * 设置页的导出/导入/清除直接读写同一组文件（静态方法，不建
 * 实例）；引擎侧实例每次调用前按文件指纹（mtime + 大小）复核，
 * 文件被设置页改过即重载，不用重启键盘。
 */

/** 导入文本超 [T9SelfTrainModel.MAX_IMPORT_BYTES]（分段流式读，超限即抛，不整读进内存）。 */
internal class T9ImportTooLargeException(maxBytes: Long) :
    IOException("T9 self-train import exceeds limit: $maxBytes")

class T9SelfTrainModel(
    /** 模型文件所在目录（生产为 filesDir）。 */
    private val dir: File,
    /** 写盘最小间隔（单测可注短；生产 30 秒）。 */
    private val flushDelayMs: Long = FLUSH_DELAY_MS,
) {

    /** 已学词组：数字串 → 词组 → 计数。 */
    data class WordEntry(var count: Int, var lastUsedMs: Long)

    /** 三元搭配计数：a、b 为前两个词组，w 为后一个。 */
    data class TrigramEntry(var count: Int)

    data class Stats(val words: Int, val trigrams: Int)

    sealed interface ImportResult {
        data class Success(val words: Int, val trigrams: Int) : ImportResult
        data class Failure(val reason: String) : ImportResult
    }

    private val lock = Any()
    private val words = HashMap<String, HashMap<String, WordEntry>>()
    private val trigrams = HashMap<String, HashMap<String, HashMap<String, TrigramEntry>>>()
    private var loaded = false
    private var loadedFingerprint: String? = null
    private var loadFailed = false
    private var dirtyCount = 0
    private var lastFlushMs = 0L
    private var flushGeneration = 0L
    private var pendingFlush: java.util.concurrent.ScheduledFuture<*>? = null

    /** 最近两次学到的词组（供三元计数接链；链断时清空）。 */
    private val history = ArrayDeque<String>(2)

    /**
     * 学习时间戳水位：同一毫秒内两次学习也须分出先后（“后点的
     * 覆盖先点的”），时钟不动时人工 +1；重启后磁盘值恒早于
     * 当前时钟，不影响跨进程顺序。
     */
    private var lastLearnMs = 0L

    @Volatile
    var flushCount = 0
        private set

    private val flushScheduler =
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "t9-self-train-flush").apply { isDaemon = true }
        }


    private fun wordsFile(): File = File(dir, WORDS_FILE_NAME)
    private fun trigramsFile(): File = File(dir, TRIGRAMS_FILE_NAME)

    private fun fingerprint(): String {
        val w = wordsFile()
        val t = trigramsFile()
        return "${w.lastModified()}:${w.length()}|${t.lastModified()}:${t.length()}"
    }

    private fun ensureLoadedLocked() {
        val fp = fingerprint()
        if (loaded && fp == loadedFingerprint) return
        runCatching {
            parseWordsFile(wordsFile(), words)
            parseTrigramsFile(trigramsFile(), trigrams)
        }.onSuccess {
            loaded = true
            loadedFingerprint = fp
            loadFailed = false
        }.onFailure {
            loadFailed = true
        }
    }

    /**
     * 学一个上屏词组：记数字串 → 词组计数，并以前两次学到的词组
     * 接一条三元计数。数字串须全为 2–9；词组须合规（见
     * [UserCollocationStore.isLearnableSegment]）；链断（上一次
     * 学到的不是 [prev]）时不清已存计数，只不断三元链。
     * 调用方只应从打字上屏路径调用（密码框/禁学习框不调，由调用方把关）。
     */
    fun learn(phrase: String, digits: String, prev: String? = null) {
        if (!isValidDigits(digits)) return
        if (!UserCollocationStore.isLearnableSegment(phrase)) return
        synchronized(lock) {
            ensureLoadedLocked()
            val nowMs = maxOf(System.currentTimeMillis(), lastLearnMs + 1)
            lastLearnMs = nowMs
            // 存去重后的线：同一条线（如 926 / 9226）只记一种，
            // 后点的词覆盖先点的偏好（最近使用时间表达）。
            val line = dedupLine(digits)
            val inner = words.getOrPut(line) { HashMap() }
            val e = inner[phrase]
            if (e == null) {
                inner[phrase] = WordEntry(1, nowMs)
            } else {
                e.count++
                e.lastUsedMs = nowMs
            }
            if (prev != null && history.lastOrNull() == prev && history.size == 2) {
                val a = history.first()
                val b = prev
                val mid = trigrams.getOrPut(a) { HashMap() }
                    .getOrPut(b) { HashMap() }
                val te = mid[phrase]
                if (te == null) mid[phrase] = TrigramEntry(1) else te.count++
            }
            if (history.lastOrNull() != prev && prev != null) history.clear()
            if (prev == null) history.clear()
            history.addLast(phrase)
            while (history.size > 2) history.removeFirst()
            dirtyCount++
            val now = System.currentTimeMillis()
            if (dirtyCount >= FLUSH_EVERY && isFlushDueLocked(now)) {
                scheduleFlushLocked(now)
            } else {
                ensureDelayedFlushLocked(now)
            }
        }
    }

    /**
     * 忘掉一个词：删掉它的全部词组行，以及含它的全部三元计数
     * （长按“忘记”用）。返回删掉的三元类型数（词组行另计，不含在内）。
     */
    fun forget(text: String): Int {
        if (text.isEmpty()) return 0
        synchronized(lock) {
            ensureLoadedLocked()
            var removedWords = 0
            for ((_, inner) in words) {
                if (inner.remove(text) != null) removedWords++
            }
            var removedTrigrams = 0
            val aIt = trigrams.entries.iterator()
            while (aIt.hasNext()) {
                val (a, mid) = aIt.next()
                if (a == text) {
                    removedTrigrams += mid.values.sumOf { it.size }
                    aIt.remove()
                    continue
                }
                val bIt = mid.entries.iterator()
                while (bIt.hasNext()) {
                    val (b, leaf) = bIt.next()
                    if (b == text) {
                        removedTrigrams += leaf.size
                        bIt.remove()
                        continue
                    }
                    val wIt = leaf.entries.iterator()
                    while (wIt.hasNext()) {
                        if (wIt.next().key == text) {
                            removedTrigrams++
                            wIt.remove()
                        }
                    }
                    if (leaf.isEmpty()) bIt.remove()
                }
                if (mid.isEmpty()) aIt.remove()
            }
            if (removedWords > 0 || removedTrigrams > 0) {
                dirtyCount++
                scheduleFlushLocked(System.currentTimeMillis())
            }
            history.remove(text)
            return removedTrigrams
        }
    }

    /**
     * 用户加词（“我的词”）：按拼音读音派生数字串后记入词组层，
     * 新词计数 1（与常见词同起跑线）。读音须含字母，非法返回 false。
     */
    fun addWord(word: String, pinyin: String): Boolean {
        val digits = digitsOfPinyin(pinyin) ?: return false
        if (!UserCollocationStore.isLearnableSegment(word)) return false
        synchronized(lock) {
            ensureLoadedLocked()
            val line = dedupLine(digits)
            val inner = words.getOrPut(line) { HashMap() }
            if (inner[word] == null) {
                inner[word] = WordEntry(1, System.currentTimeMillis())
                dirtyCount++
                scheduleFlushLocked(System.currentTimeMillis())
            }
        }
        return true
    }

    /** 这条数字线最近点的词；没有时为空。 */
    fun preferredWord(digits: String): String? {
        if (!isValidDigits(digits)) return null
        synchronized(lock) {
            ensureLoadedLocked()
            return bestWordLocked(dedupLine(digits))?.first
        }
    }

    private fun bestWordLocked(line: String): Pair<String, WordEntry>? {
        // 词组层即按线存取：直接命中，（最近使用、计数）最优者即偏好。
        // 注意：maxWithOrNull 取比较器意义下的最大值，比较器须升序写
        // （降序比较器的 max 是最小值，切勿用 compareByDescending）。
        return words[line]?.entries?.maxWithOrNull(
            compareBy<Map.Entry<String, WordEntry>> { it.value.lastUsedMs }
                .thenBy { it.value.count },
        )?.let { it.key to it.value }
    }

    /**
     * 候选重排（纯函数式提升，不改候选对象、不改其 Rime 下标）：
     * 数字线偏好命中时把它提到首位；否则前文接得上的三元搭配
     * 提到首位；否则同数字串计数最高的学过词提到首位。无命中
     * 时原样返回。
     */
    fun promote(
        candidates: List<com.jobeen.hime.engine.data.EngineMessage.Candidate>,
        digits: String,
        context: String = "",
    ): List<com.jobeen.hime.engine.data.EngineMessage.Candidate> {
        if (candidates.size < 2 || !isValidDigits(digits)) return candidates
        synchronized(lock) {
            ensureLoadedLocked()
            val texts = candidates.map { it.text }.toSet()
            val line = dedupLine(digits)
            val preferred = bestWordLocked(line)?.first
            if (preferred != null && preferred in texts) {
                return moveToFront(candidates, preferred)
            }
            if (context.isNotEmpty()) {
                val continuation = bestContinuationLocked(context, texts)
                if (continuation != null) return moveToFront(candidates, continuation)
            }
            val bestForDigits = words[line]?.entries
                ?.filter { it.key in texts }
                ?.maxWithOrNull(
                    compareBy<Map.Entry<String, WordEntry>> { it.value.count }
                        .thenBy { it.value.lastUsedMs },
                )?.key
            if (bestForDigits != null) return moveToFront(candidates, bestForDigits)
            return candidates
        }
    }

    private fun bestContinuationLocked(
        context: String,
        texts: Set<String>,
    ): String? {
        var best: String? = null
        var bestCount = 0
        for ((a, mid) in trigrams) {
            for ((b, leaf) in mid) {
                if (!context.endsWith(a + b)) continue
                for ((w, e) in leaf) {
                    if (w in texts && e.count > bestCount) {
                        best = w
                        bestCount = e.count
                    }
                }
            }
        }
        return best
    }

    private fun moveToFront(
        candidates: List<com.jobeen.hime.engine.data.EngineMessage.Candidate>,
        text: String,
    ): List<com.jobeen.hime.engine.data.EngineMessage.Candidate> {
        val target = candidates.firstOrNull { it.text == text } ?: return candidates
        if (candidates.firstOrNull() === target) return candidates
        return listOf(target) + candidates.filter { it !== target }
    }

    /** 已学词组数与三元搭配数（设置页展示用）。 */
    fun stats(): Stats {
        synchronized(lock) {
            ensureLoadedLocked()
            var trigramsCount = 0
            for ((_, mid) in trigrams) for ((_, leaf) in mid) trigramsCount += leaf.size
            var wordsCount = 0
            for ((_, inner) in words) wordsCount += inner.size
            return Stats(wordsCount, trigramsCount)
        }
    }

    /** 立即落盘（无脏数据时零开销）。 */
    fun flush() {
        synchronized(lock) {
            if (dirtyCount == 0) return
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
        // 总量超上限时淘汰（最近使用、计数低者优先淘汰），与用户
        // 搭配存储同口径；淘汰只在落盘快照前发生，内存表即全量。
        pruneLocked()
        val textWords = runCatching { serializeWords(words) }.getOrNull()
        val textTrigrams = runCatching { serializeTrigrams(trigrams) }.getOrNull()
        if (textWords == null || textTrigrams == null) {
            ensureDelayedFlushLocked(now)
            return
        }
        val pendingDirty = dirtyCount
        val generationAtSchedule = flushGeneration
        val epochAtSchedule = fileEpoch
        dirtyCount = 0
        lastFlushMs = now
        flushScheduler.execute {
            // 写盘前复核指纹与文件代次：设置页导入/清除改过文件时，
            // 本次快照已过期——丢弃本次写盘并按磁盘重载，不复活
            // 已清除的内容；快照里的学习发生在外部改动之前，丢弃
            // 与“清除/导入覆盖”语义一致。代次复核与写盘在同一把
            // 静态锁内完成，清除/导入无法插进复核与写盘之间。
            val stale = synchronized(lock) {
                fileEpoch != epochAtSchedule ||
                    (loadedFingerprint != null && fingerprint() != loadedFingerprint)
            }
            if (stale) {
                synchronized(lock) {
                    val reloaded = runCatching {
                        parseWordsFile(wordsFile(), words)
                        parseTrigramsFile(trigramsFile(), trigrams)
                    }.isSuccess
                    if (reloaded) {
                        loadedFingerprint = fingerprint()
                    } else {
                        // 重载失败：禁用后续写盘，不让空内存覆写磁盘历史
                        loadFailed = true
                    }
                }
                return@execute
            }
            var epochStale = false
            val ok = runCatching {
                synchronized(fileEpochLock) {
                    if (fileEpoch != epochAtSchedule) {
                        epochStale = true
                    } else {
                        dir.mkdirs()
                        writeAtomically(wordsFile(), textWords)
                        writeAtomically(trigramsFile(), textTrigrams)
                    }
                }
            }.isSuccess && !epochStale
            if (epochStale) {
                synchronized(lock) {
                    val reloaded = runCatching {
                        parseWordsFile(wordsFile(), words)
                        parseTrigramsFile(trigramsFile(), trigrams)
                    }.isSuccess
                    if (reloaded) {
                        loadedFingerprint = fingerprint()
                    } else {
                        loadFailed = true
                    }
                }
                return@execute
            }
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

    /** 总量超上限时淘汰（调用方须持 lock；只在落盘快照前执行）。 */
    private fun pruneLocked() {
        var totalWords = 0
        for ((_, inner) in words) totalWords += inner.size
        if (totalWords > MAX_WORDS) {
            val all = ArrayList<Triple<String, String, WordEntry>>()
            for ((digits, inner) in words) {
                for ((word, e) in inner) all.add(Triple(digits, word, e))
            }
            all.sortWith(
                compareByDescending<Triple<String, String, WordEntry>> { it.third.lastUsedMs }
                    .thenByDescending { it.third.count },
            )
            words.clear()
            for ((digits, word, e) in all.take(MAX_WORDS)) {
                words.getOrPut(digits) { HashMap() }[word] = e
            }
        }
        var totalTrigrams = 0
        for ((_, mid) in trigrams) for ((_, leaf) in mid) totalTrigrams += leaf.size
        if (totalTrigrams > MAX_TRIGRAMS) {
            val all = ArrayList<Triple<Pair<String, String>, String, TrigramEntry>>()
            for ((a, mid) in trigrams) {
                for ((b, leaf) in mid) {
                    for ((w, e) in leaf) all.add(Triple(a to b, w, e))
                }
            }
            all.sortWith(
                compareByDescending<Triple<Pair<String, String>, String, TrigramEntry>> { it.third.count },
            )
            trigrams.clear()
            for ((ab, w, e) in all.take(MAX_TRIGRAMS)) {
                trigrams.getOrPut(ab.first) { HashMap() }
                    .getOrPut(ab.second) { HashMap() }[w] = e
            }
        }
    }

    private fun writeAtomically(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(text, Charsets.UTF_8)
            tmp.delete()
        }
    }

    /**
     * 导出模型到流：两段文本（词组段 + 三元段），带版本头。
     * 导入时按头校验，失败不碰现有文件。
     */
    fun exportTo(out: OutputStream) {
        synchronized(lock) {
            ensureLoadedLocked()
            val sb = StringBuilder()
            sb.append(EXPORT_HEADER).append('\n')
            sb.append("[words]\n")
            sb.append(serializeWords(words))
            sb.append("[trigrams]\n")
            sb.append(serializeTrigrams(trigrams))
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
            out.flush()
        }
    }

    /**
     * 从流导入模型：先整段解析进临时表，全部合法才替换现有
     * 模型并落盘；任一行非法即整体失败，现有模型不动。
     */
    fun importFrom(input: InputStream): ImportResult {
        val text = runCatching { readCappedImportText(input) }.getOrElse { e ->
            return if (e is T9ImportTooLargeException) {
                ImportResult.Failure("too_large")
            } else {
                ImportResult.Failure("read_failed")
            }
        }
        val parsed = parseExport(text) ?: return ImportResult.Failure("bad_format")
        synchronized(lock) {
            ensureLoadedLocked()
            bumpFileEpoch()
            words.clear()
            words.putAll(parsed.first)
            trigrams.clear()
            trigrams.putAll(parsed.second)
            history.clear()
            dirtyCount++
            scheduleFlushLocked(System.currentTimeMillis())
            var wordsCount = 0
            for ((_, inner) in words) wordsCount += inner.size
            var trigramsCount = 0
            for ((_, mid) in trigrams) for ((_, leaf) in mid) trigramsCount += leaf.size
            return ImportResult.Success(wordsCount, trigramsCount)
        }
    }

    /** 清除全部已学内容（设置页“清除”用），文件随即落盘。 */
    fun clear() {
        synchronized(lock) {
            ensureLoadedLocked()
            bumpFileEpoch()
            words.clear()
            trigrams.clear()
            history.clear()
            dirtyCount++
            scheduleFlushLocked(System.currentTimeMillis())
        }
    }

    companion object {
        const val WORDS_FILE_NAME = "t9_self_train_words.tsv"
        const val TRIGRAMS_FILE_NAME = "t9_self_train.tsv"
        const val EXPORT_HEADER = "# HIME-T9-SELF-TRAIN/1"
        const val MAX_WORDS = 20_000
        const val MAX_TRIGRAMS = 100_000
        const val FLUSH_EVERY = 40
        const val FLUSH_DELAY_MS = 30_000L

        /**
         * 导入文本上限 32 MiB：合法导出至多 [MAX_WORDS] 词＋
         * [MAX_TRIGRAMS] 三元组（约 7 MiB），32 MiB 留有余量，
         * 仍防无界读撑爆内存。两导入入口共用。
         */
        const val MAX_IMPORT_BYTES = 32 * 1024 * 1024

        /**
         * 文件代次与静态锁：设置页静态清除/导入与引擎实例异步
         * 写盘共用。清除/导入在锁内递增代次并改文件，实例写盘
         * 在锁内复核代次后才写——复核与写盘之间无窗口。
         */
        private val fileEpochLock = Any()

        @Volatile
        private var fileEpoch = 0L

        private fun bumpFileEpoch() {
            synchronized(fileEpochLock) { fileEpoch++ }
        }

        /**
         * 有界读导入文本：8 KiB 分段流式读，累计超 [maxBytes] 即抛
         * [T9ImportTooLargeException]；流异常直接上抛，调用方按
         * `read_failed` 计。两导入入口共用此接缝。
         */
        internal fun readCappedImportText(
            input: InputStream,
            maxBytes: Long = MAX_IMPORT_BYTES.toLong(),
        ): String {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw T9ImportTooLargeException(maxBytes)
                out.write(buf, 0, n)
            }
            return String(out.toByteArray(), Charsets.UTF_8)
        }
    
        /** 九键数字串：只含 2–9。 */
        fun isValidDigits(digits: String): Boolean =
            digits.isNotEmpty() && digits.all { it in '2'..'9' }

        /** 去掉连续重复键：同一条线（如 926 / 9226）只记一种。 */
        fun dedupLine(digits: String): String {
            if (digits.isEmpty()) return digits
            val sb = StringBuilder(digits.length)
            var prev = '\u0000'
            for (c in digits) {
                if (c != prev) sb.append(c)
                prev = c
            }
            return sb.toString()
        }

        private const val T9_DIGITS = "22233344455566677778889999"

        /** 拼音读音 → 九键数字串（字母按标准九键分组，声调/分隔符忽略）。 */
        fun digitsOfPinyin(pinyin: String): String? {
            val sb = StringBuilder()
            for (raw in pinyin) {
                val c = raw.lowercaseChar()
                if (c in 'a'..'z') {
                    sb.append(T9_DIGITS[c - 'a'])
                }
            }
            val digits = sb.toString()
            return if (isValidDigits(digits)) digits else null
        }

        fun serializeWords(table: Map<String, Map<String, WordEntry>>): String {
            val sb = StringBuilder()
            for (digits in table.keys.sorted()) {
                val inner = table[digits] ?: continue
                for (word in inner.keys.sorted()) {
                    val e = inner[word] ?: continue
                    sb.append(digits).append('\t').append(word).append('\t')
                        .append(e.count).append('\t').append(e.lastUsedMs).append('\n')
                }
            }
            return sb.toString()
        }

        fun parseWordsFile(
            file: File,
            table: MutableMap<String, HashMap<String, WordEntry>>,
        ) {
            table.clear()
            if (!file.isFile) return
            // 落盘文件同样有界：超限抛错走 loadFailed，不整读撑内存。
            if (file.length() > MAX_IMPORT_BYTES) {
                throw IOException("T9 words file exceeds limit")
            }
            parseWordsText(file.readText(Charsets.UTF_8), table)
        }

        fun parseWordsText(
            text: String,
            table: MutableMap<String, HashMap<String, WordEntry>>,
        ) {
            var entries = 0
            for (line in text.split('\n')) {
                if (line.isEmpty()) continue
                val parts = line.split('\t')
                if (parts.size != 4) continue
                val count = parts[2].toIntOrNull() ?: continue
                val lastUsed = parts[3].toLongOrNull() ?: continue
                if (!isValidDigits(parts[0]) || parts[1].isEmpty() || count <= 0) continue
                val inner = table.getOrPut(parts[0]) { HashMap() }
                if (parts[1] !in inner) {
                    if (entries >= MAX_WORDS) continue
                    entries++
                }
                inner[parts[1]] = WordEntry(count, lastUsed)
            }
        }

        fun serializeTrigrams(
            table: Map<String, Map<String, Map<String, TrigramEntry>>>,
        ): String {
            val sb = StringBuilder()
            for (a in table.keys.sorted()) {
                val mid = table[a] ?: continue
                for (b in mid.keys.sorted()) {
                    val leaf = mid[b] ?: continue
                    for (w in leaf.keys.sorted()) {
                        val e = leaf[w] ?: continue
                        sb.append(a).append('\t').append(b).append('\t')
                            .append(w).append('\t').append(e.count).append('\n')
                    }
                }
            }
            return sb.toString()
        }

        fun parseTrigramsFile(
            file: File,
            table: MutableMap<String, HashMap<String, HashMap<String, TrigramEntry>>>,
        ) {
            table.clear()
            if (!file.isFile) return
            if (file.length() > MAX_IMPORT_BYTES) {
                throw IOException("T9 trigrams file exceeds limit")
            }
            parseTrigramsText(file.readText(Charsets.UTF_8), table)
        }

        fun parseTrigramsText(
            text: String,
            table: MutableMap<String, HashMap<String, HashMap<String, TrigramEntry>>>,
        ) {
            var entries = 0
            for (line in text.split('\n')) {
                if (line.isEmpty()) continue
                val parts = line.split('\t')
                if (parts.size != 4) continue
                val count = parts[3].toIntOrNull() ?: continue
                if (parts[0].isEmpty() || parts[1].isEmpty() || parts[2].isEmpty() || count <= 0) continue
                val leaf = table.getOrPut(parts[0]) { HashMap() }
                    .getOrPut(parts[1]) { HashMap() }
                if (parts[2] !in leaf) {
                    if (entries >= MAX_TRIGRAMS) continue
                    entries++
                }
                leaf[parts[2]] = TrigramEntry(count)
            }
        }

        /**
         * 解析导出文本：头不对、段缺失、任一行非法都返回 null
         * （整段失败，调用方不碰现有模型）。
         */
        fun parseExport(
            text: String,
        ): Pair<HashMap<String, HashMap<String, WordEntry>>, HashMap<String, HashMap<String, HashMap<String, TrigramEntry>>>>? {
            val lines = text.split('\n')
            if (lines.isEmpty() || lines[0] != EXPORT_HEADER) return null
            var section: String? = null
            var wordEntries = 0
            var trigramEntries = 0
            val words = HashMap<String, HashMap<String, WordEntry>>()
            val trigrams = HashMap<String, HashMap<String, HashMap<String, TrigramEntry>>>()
            for (raw in lines.drop(1)) {
                val line = raw.trimEnd('\r')
                if (line.isEmpty()) continue
                if (line == "[words]" || line == "[trigrams]") {
                    section = line
                    continue
                }
                when (section) {
                    "[words]" -> {
                        val parts = line.split('\t')
                        if (parts.size != 4) return null
                        val count = parts[2].toIntOrNull() ?: return null
                        val lastUsed = parts[3].toLongOrNull() ?: return null
                        if (!isValidDigits(parts[0]) || parts[1].isEmpty() || count <= 0) return null
                        val inner = words.getOrPut(parts[0]) { HashMap() }
                        if (parts[1] !in inner && ++wordEntries > MAX_WORDS) return null
                        inner[parts[1]] = WordEntry(count, lastUsed)
                    }
                    "[trigrams]" -> {
                        val parts = line.split('\t')
                        if (parts.size != 4) return null
                        val count = parts[3].toIntOrNull() ?: return null
                        if (parts[0].isEmpty() || parts[1].isEmpty() || parts[2].isEmpty() || count <= 0) return null
                        val leaf = trigrams.getOrPut(parts[0]) { HashMap() }
                            .getOrPut(parts[1]) { HashMap() }
                        if (parts[2] !in leaf && ++trigramEntries > MAX_TRIGRAMS) return null
                        leaf[parts[2]] = TrigramEntry(count)
                    }
                    else -> return null
                }
            }
            if (section == null) return null
            return words to trigrams
        }

        // ---- 设置页直接文件操作（不建实例，供导出/导入/清除/统计用） ----

        /** 不建实例读统计：文件不存在即 0。 */
        fun readStats(dir: File): Stats {
            val words = HashMap<String, HashMap<String, WordEntry>>()
            val trigrams = HashMap<String, HashMap<String, HashMap<String, TrigramEntry>>>()
            runCatching {
                parseWordsFile(File(dir, WORDS_FILE_NAME), words)
                parseTrigramsFile(File(dir, TRIGRAMS_FILE_NAME), trigrams)
            }
            var wordsCount = 0
            for ((_, inner) in words) wordsCount += inner.size
            var trigramsCount = 0
            for ((_, mid) in trigrams) for ((_, leaf) in mid) trigramsCount += leaf.size
            return Stats(wordsCount, trigramsCount)
        }

        /** 不建实例导出当前磁盘文件内容（无文件即只写头与空段）。 */
        fun exportFilesTo(dir: File, out: OutputStream) {
            val words = HashMap<String, HashMap<String, WordEntry>>()
            val trigrams = HashMap<String, HashMap<String, HashMap<String, TrigramEntry>>>()
            runCatching {
                parseWordsFile(File(dir, WORDS_FILE_NAME), words)
                parseTrigramsFile(File(dir, TRIGRAMS_FILE_NAME), trigrams)
            }
            val sb = StringBuilder()
            sb.append(EXPORT_HEADER).append('\n')
            sb.append("[words]\n").append(serializeWords(words))
            sb.append("[trigrams]\n").append(serializeTrigrams(trigrams))
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
            out.flush()
        }

        /** 不建实例导入：整段合法才原子写盘，否则原文件不动。 */
        fun importFilesFrom(dir: File, input: InputStream): ImportResult {
            val text = runCatching { readCappedImportText(input) }.getOrElse { e ->
                return if (e is T9ImportTooLargeException) {
                    ImportResult.Failure("too_large")
                } else {
                    ImportResult.Failure("read_failed")
                }
            }
            val parsed = parseExport(text) ?: return ImportResult.Failure("bad_format")
            val wordsText = serializeWords(parsed.first)
            val trigramsText = serializeTrigrams(parsed.second)
            return runCatching {
                synchronized(fileEpochLock) {
                    fileEpoch++
                    dir.mkdirs()
                    val wordsFile = File(dir, WORDS_FILE_NAME)
                    val trigramsFile = File(dir, TRIGRAMS_FILE_NAME)
                    writeAtomicallyStatic(wordsFile, wordsText)
                    writeAtomicallyStatic(trigramsFile, trigramsText)
                }
                var wordsCount = 0
                for ((_, inner) in parsed.first) wordsCount += inner.size
                var trigramsCount = 0
                for ((_, mid) in parsed.second) for ((_, leaf) in mid) trigramsCount += leaf.size
                ImportResult.Success(wordsCount, trigramsCount)
            }.getOrElse { ImportResult.Failure("write_failed") }
        }

        /** 不建实例清除：删两文件（残留 tmp 一并清）。 */
        fun clearFiles(dir: File) {
            runCatching {
                synchronized(fileEpochLock) {
                    fileEpoch++
                    File(dir, WORDS_FILE_NAME).delete()
                    File(dir, TRIGRAMS_FILE_NAME).delete()
                    File(dir, WORDS_FILE_NAME + ".tmp").delete()
                    File(dir, TRIGRAMS_FILE_NAME + ".tmp").delete()
                }
            }
        }

        private fun writeAtomicallyStatic(file: File, text: String) {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(text, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(text, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
