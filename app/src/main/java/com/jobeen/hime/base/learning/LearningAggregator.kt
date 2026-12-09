// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.learning

import java.io.File

/**
 * §3.2-1 词库自学习：后台批处理聚合器。
 *
 * 链路：读 JSONL 日志（含滚动历史）→ 会话切分（间隔 >5s 或换方案）→
 * 合并词频表 → 更新 bigram 表 → 达阈值词写 TSV 导入用户词典 →
 * 写回各表 → 清日志。采集与聚合完全解耦，日志文件是唯一交接面。
 *
 * 与来源实现的三处有意不同（均有测试覆盖）：
 * - R3：每轮只导入本轮新增达阈值的词。已导入（词，编码）记在
 *   `learning_imported.tsv` 里，不再重复导入、不再重复计数。
 * - R4：词频/bigram/语料/已导入表写盘一律 tmp+rename 原子替换；
 *   词频表损坏时本轮跳过、不以空表覆写（日志保留，下轮重试）。
 * - 表文件用 TSV（与 Hime 搭配存储同口径），不用 JSON：解析只依赖
 *   标准库，损坏行可整体判定；文件名因此是 `.tsv` 而非来源的 `.json`。
 *
 * 导入合并语义（U5）未核实：来源文档称 librime 取 max（幂等），
 * 本笔记未读 librime 源码；已导入表把重复导入窗口缩到“导入成功
 * 后、写已导入表前崩溃”一种情况，仍需实测确认。
 *
 * 无词典方案无兜底：本树内没有“应用内造词”API（来源的
 * `CandidatePreferences.createWord` 在 Hime 不存在），无匹配词典的
 * 词只记入 `skippedNoDict`、留在频表里下轮重试，不静默丢弃。
 * 下词联想用本聚合器的 bigram 表（U4：不复用 `UserCollocationStore`——
 * 那张表由输入路径持有内存表并节流落盘，后台任务另建实例写同一文件
 * 会互相覆盖；两表口径也不同：本表只统计学习日志会话内的词对）。
 */
class LearningAggregator(
    private val learningDir: File,
    private val threshold: Int = SmartLearningSettings.DEFAULT_THRESHOLD,
    private val corpusEnabled: Boolean = false,
) {
    data class Entry(val t: Long, val word: String, val code: String, val schemaId: String)

    data class LearnedWord(val word: String, val code: String, val count: Int)

    data class RunResult(
        val entriesRead: Int,
        val sessions: Int,
        val newlyImported: Map<String, Int>,
        val skippedNoDict: List<String>,
        /** 非空 = 本轮跳过，什么都没写、日志保留（词频表损坏 / 导入失败）。 */
        val skippedReason: String?,
        val detail: String,
    )

    data class RemoveResult(
        val removed: Boolean,
        val dictRemoved: Boolean,
        val detail: String,
    )

    /** 导入器：把 TSV 文件（`词\t编码\t频次`）写进指定用户词典，返回导入条数，失败为负数。 */
    typealias Importer = suspend (dictName: String, tsvFile: File) -> Int

    private val logFile: File get() = File(learningDir, CommitLearningLog.LOG_NAME)
    private val rolledFile: File get() = File(learningDir, "${CommitLearningLog.LOG_NAME}.1")
    private val freqFile: File get() = File(learningDir, "learning_freq.tsv")
    private val bigramFile: File get() = File(learningDir, "learning_bigram.tsv")
    private val corpusFile: File get() = File(learningDir, "learning_corpus.txt")
    private val importedFile: File get() = File(learningDir, "learning_imported.tsv")

    /**
     * 跑一轮聚合。空日志返回 entriesRead=0（不写表、不清日志）。
     * 顺序保证：导入成功 → 先写已导入表 → 再写频/bigram/语料表 →
     * 最后清日志；任一步失败则日志保留，下轮重跑同一内容。
     */
    suspend fun runOnce(dictNames: List<String>, importer: Importer): RunResult {
        val entries = readLogEntries()
        if (entries.isEmpty()) {
            return RunResult(0, 0, emptyMap(), emptyList(), null, "无待学习日志")
        }
        val existingFreq = readFreqTable()
            ?: return RunResult(
                entries.size, 0, emptyMap(), emptyList(),
                "词频表损坏，本轮跳过（未覆写、日志保留）",
                "词频表损坏，本轮跳过；请清除学习数据后重试",
            )
        val sessions = splitSessions(entries)
        val mergedFreq = mergeIntoFreq(existingFreq, entries)
        val updatedBigram = updateBigram(readBigramTable(), sessions)
        val candidates = newlyThresholdCandidates(mergedFreq)
        val importedPairs = readImportedPairs()
        val newly = candidates.filter { (it.word to it.code) !in importedPairs }
        val newlyImported = mutableMapOf<String, Int>()
        val skippedNoDict = mutableListOf<String>()
        if (newly.isNotEmpty()) {
            val bySchema = newly.groupBy { it.schemaId }
            for ((schemaId, words) in bySchema) {
                val dictName = resolveDictName(schemaId, dictNames)
                if (dictName.isEmpty()) {
                    skippedNoDict += words.map { it.word }
                    continue
                }
                val tsv = File(learningDir, "import-${System.nanoTime()}.tsv")
                try {
                    tsv.writeText(
                        words.joinToString("\n") { "${it.word}\t${it.code}\t${it.count}" } + "\n",
                        Charsets.UTF_8,
                    )
                    val imported = runCatching { importer(dictName, tsv) }.getOrNull() ?: -1
                    if (imported < 0) {
                        return RunResult(
                            entries.size, sessions.size, emptyMap(), skippedNoDict,
                            "导入用户词典失败（$dictName），本轮跳过、日志保留",
                            "导入用户词典失败，本轮跳过；日志保留，下轮重试",
                        )
                    }
                    words.forEach { newlyImported[it.word] = it.count }
                } finally {
                    tsv.delete()
                }
            }
        }
        // 先写已导入表（缩短“已导入但未记账”的崩溃窗口），再写其余表，最后清日志。
        return try {
            if (newlyImported.isNotEmpty()) {
                val updated = importedPairs + newly.map { (word, code, _) -> word to code }
                writeAtomically(importedFile, updated.sortedBy { it.first }.joinToString("\n") { "${it.first}\t${it.second}" } + "\n")
            }
            writeFreqTable(mergedFreq)
            writeBigramTable(updatedBigram)
            if (corpusEnabled) appendCorpus(sessions)
            logFile.delete()
            rolledFile.delete()
            val detail = buildString {
                append("聚合 ${entries.size} 条，${sessions.size} 会话")
                append("；新导入 ${newlyImported.size} 条")
                if (skippedNoDict.isNotEmpty()) append("；无词典跳过 ${skippedNoDict.size} 条")
            }
            RunResult(entries.size, sessions.size, newlyImported, skippedNoDict, null, detail)
        } catch (e: Exception) {
            RunResult(
                entries.size, sessions.size, emptyMap(), skippedNoDict,
                "写学习表失败：${e.message}，日志保留",
                "写学习表失败，本轮跳过；日志保留，下轮重试",
            )
        }
    }

    /** 达阈值词：词频表里累计次数 >= 阈值的词，编码取众数，次数降序。 */
    fun learnedWords(): List<LearnedWord> {
        val freq = readFreqTable() ?: return emptyList()
        return candidates(freq, threshold)
    }

    /**
     * 删除已学词：移出频表 + 向用户词典导入 `词\t编码\t-1`（负频次标记删除）+ deploy 由调用方做。
     * 先导入、后写频表：导入失败时频表不动，可重试（R8：失败须让用户可感知，不静默成功）。
     * 无匹配词典时只删频表，`dictRemoved=false` 并在 detail 里写明。
     */
    suspend fun removeLearnedWord(word: String, dictNames: List<String>, importer: Importer): RemoveResult {
        val freq = readFreqTable() ?: return RemoveResult(false, false, "词频表损坏，无法删除")
        val rows = freq.filter { it.word == word }
        if (rows.isEmpty()) return RemoveResult(false, false, "未找到该词")
        val mode = rows.maxByOrNull { it.count }!!
        val dictName = resolveDictName(mode.schemaId, dictNames)
        if (dictName.isNotEmpty()) {
            val tsv = File(learningDir, "remove-${System.nanoTime()}.tsv")
            try {
                tsv.writeText("${mode.word}\t${mode.code}\t-1\n", Charsets.UTF_8)
                val imported = runCatching { importer(dictName, tsv) }.getOrNull() ?: -1
                if (imported < 0) {
                    return RemoveResult(false, false, "用户词典删除失败，未改动")
                }
            } finally {
                tsv.delete()
            }
        }
        writeFreqTable(freq.filterNot { it.word == word })
        val detail = if (dictName.isEmpty()) {
            "已移出频表；该方案无用户词典，词典内词条未删"
        } else {
            "已删除"
        }
        return RemoveResult(true, dictName.isNotEmpty(), detail)
    }

    /** 下词联想：bigram 表里该词的后继，按计数降序取前 [limit] 个。 */
    fun predictNext(word: String, limit: Int = 3): List<String> {
        val table = readBigramTable()
        val next = table[word] ?: return emptyList()
        return next.entries.sortedByDescending { it.value }.take(limit).map { it.key }
    }

    /** 一键清除：清日志/词频/bigram/语料/已导入记录；已写入用户词典的词条不动（须去已学词管理里删）。 */
    fun clearAll() {
        logFile.delete()
        rolledFile.delete()
        freqFile.delete()
        bigramFile.delete()
        corpusFile.delete()
        importedFile.delete()
    }

    // ---- 内部结构 ----

    private data class FreqRow(val word: String, val code: String, var count: Int, val schemaId: String)
    private data class Candidate(val word: String, val code: String, val count: Int, val schemaId: String)

    private fun readLogEntries(): List<Entry> {
        val entries = ArrayList<Entry>()
        for (file in listOf(logFile, rolledFile)) {
            if (!file.isFile) continue
            runCatching {
                file.useLines(Charsets.UTF_8) { lines ->
                    for (line in lines) {
                        parseEntry(line)?.let { entries += it }
                    }
                }
            }
        }
        return entries.sortedBy { it.t }
    }

    private fun splitSessions(entries: List<Entry>): List<List<Entry>> {
        val sessions = ArrayList<List<Entry>>()
        var current = ArrayList<Entry>()
        var prev: Entry? = null
        for (entry in entries) {
            val p = prev
            if (p != null && (entry.t - p.t > SESSION_GAP_MS || entry.schemaId != p.schemaId)) {
                sessions += current
                current = ArrayList()
            }
            current += entry
            prev = entry
        }
        if (current.isNotEmpty()) sessions += current
        return sessions
    }

    private fun mergeIntoFreq(existing: List<FreqRow>, entries: List<Entry>): List<FreqRow> {
        val map = existing.associateBy { Triple(it.word, it.code, it.schemaId) }
            .mapValues { it.value.copy() }.toMutableMap()
        for (entry in entries) {
            val key = Triple(entry.word, entry.code, entry.schemaId)
            val row = map[key]
            if (row == null) map[key] = FreqRow(entry.word, entry.code, 1, entry.schemaId)
            else row.count++
        }
        val rows = map.values.toMutableList()
        if (rows.size > FREQ_LIMIT) {
            rows.sortWith(compareBy<FreqRow> { it.count }.thenBy { it.word }.thenBy { it.code })
            return rows.drop(rows.size - FREQ_LIMIT)
        }
        return rows
    }

    private fun updateBigram(
        existing: Map<String, Map<String, Int>>,
        sessions: List<List<Entry>>,
    ): Map<String, Map<String, Int>> {
        val table = existing.mapValues { it.value.toMutableMap() }.toMutableMap()
        for (session in sessions) {
            for ((first, second) in session.zipWithNext()) {
                if (first.word == second.word) continue // 自环不计入
                val inner = table.getOrPut(first.word) { mutableMapOf() }
                inner[second.word] = (inner[second.word] ?: 0) + 1
            }
        }
        if (table.size > BIGRAM_LIMIT) {
            val totals = table.mapValues { it.value.values.sum() }
            val keep = totals.entries.sortedByDescending { it.value }.take(BIGRAM_LIMIT).map { it.key }.toSet()
            table.keys.retainAll(keep)
        }
        for ((_, inner) in table) {
            if (inner.size > BIGRAM_SUFFIX_LIMIT) {
                val keep = inner.entries.sortedByDescending { it.value }.take(BIGRAM_SUFFIX_LIMIT).map { it.key }.toSet()
                inner.keys.retainAll(keep)
            }
        }
        return table
    }

    private fun newlyThresholdCandidates(freq: List<FreqRow>): List<Candidate> {
        val byWord = freq.groupBy { it.word }
        val result = ArrayList<Candidate>()
        for ((word, rows) in byWord) {
            val total = rows.sumOf { it.count }
            if (total < threshold) continue
            val mode = rows.maxByOrNull { it.count }!!
            result += Candidate(word, mode.code, total, mode.schemaId)
        }
        return result
    }

    private fun candidates(freq: List<FreqRow>, minCount: Int): List<LearnedWord> {
        val byWord = freq.groupBy { it.word }
        return byWord.mapNotNull { (word, rows) ->
            val total = rows.sumOf { it.count }
            if (total < minCount) return@mapNotNull null
            val mode = rows.maxByOrNull { it.count }!!
            LearnedWord(word, mode.code, total)
        }.sortedWith(compareByDescending<LearnedWord> { it.count }.thenBy { it.word })
    }

    private fun appendCorpus(sessions: List<List<Entry>>) {
        val existing = if (corpusFile.isFile) {
            runCatching { corpusFile.readLines(Charsets.UTF_8) }.getOrNull() ?: emptyList()
        } else {
            emptyList()
        }
        val lines = existing + sessions.map { session -> session.joinToString(" ") { it.word } }
        var bytes = 0
        val kept = ArrayList<String>()
        for (line in lines.asReversed()) {
            val size = line.toByteArray(Charsets.UTF_8).size + 1
            if (kept.isNotEmpty() && bytes + size > MAX_CORPUS_BYTES) break
            kept += line
            bytes += size
        }
        writeAtomically(corpusFile, kept.asReversed().joinToString("\n", postfix = "\n"))
    }

    private fun readFreqTable(): List<FreqRow>? {
        if (!freqFile.isFile) return emptyList()
        return runCatching {
            freqFile.readLines(Charsets.UTF_8).map { line ->
                val parts = line.split('\t')
                if (parts.size != 4) throw IllegalArgumentException("bad freq line")
                val count = parts[2].toIntOrNull() ?: throw IllegalArgumentException("bad freq count")
                FreqRow(parts[0], parts[1], count, parts[3])
            }
        }.getOrNull()
    }

    private fun writeFreqTable(rows: List<FreqRow>) {
        val text = rows.sortedWith(compareBy<FreqRow> { it.word }.thenBy { it.code }.thenBy { it.schemaId })
            .joinToString("\n") { "${it.word}\t${it.code}\t${it.count}\t${it.schemaId}" }
        writeAtomically(freqFile, if (text.isEmpty()) "" else "$text\n")
    }

    private fun readBigramTable(): Map<String, Map<String, Int>> {
        if (!bigramFile.isFile) return emptyMap()
        return runCatching {
            val table = mutableMapOf<String, MutableMap<String, Int>>()
            bigramFile.readLines(Charsets.UTF_8).forEach { line ->
                val parts = line.split('\t')
                if (parts.size != 3) throw IllegalArgumentException("bad bigram line")
                val count = parts[2].toIntOrNull() ?: throw IllegalArgumentException("bad bigram count")
                table.getOrPut(parts[0]) { mutableMapOf() }[parts[1]] = count
            }
            table
        }.getOrDefault(emptyMap())
    }

    private fun writeBigramTable(table: Map<String, Map<String, Int>>) {
        val lines = ArrayList<String>()
        for ((prev, next) in table) {
            for ((word, count) in next) lines += "$prev\t$word\t$count"
        }
        writeAtomically(bigramFile, if (lines.isEmpty()) "" else lines.sorted().joinToString("\n", postfix = "\n"))
    }

    private fun readImportedPairs(): Set<Pair<String, String>> {
        if (!importedFile.isFile) return emptySet()
        return runCatching {
            importedFile.readLines(Charsets.UTF_8)
                .filter { it.isNotBlank() }
                .map { line ->
                    val parts = line.split('\t')
                    if (parts.size != 2) throw IllegalArgumentException("bad imported line")
                    parts[0] to parts[1]
                }.toSet()
        }.getOrDefault(emptySet())
    }

    private fun writeAtomically(file: File, text: String) {
        learningDir.mkdirs()
        val tmp = File(learningDir, "${file.name}.tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) {
            tmp.delete()
            throw IllegalStateException("写学习表失败：${file.name}")
        }
    }

    companion object {
        const val SESSION_GAP_MS = 5_000L
        const val FREQ_LIMIT = 10_000
        const val MAX_CORPUS_BYTES = 1_572_864L // 1.5MB
        const val BIGRAM_LIMIT = 5_000
        const val BIGRAM_SUFFIX_LIMIT = 20

        private val ENTRY_TIME = Regex("\"t\":(-?\\d+)")
        private val ENTRY_STRING = { key: String -> Regex("\"$key\":\"((?:[^\"\\\\]|\\\\.)*)\"") }

        internal fun parseEntry(line: String): Entry? {
            val t = ENTRY_TIME.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: return null
            val word = ENTRY_STRING("w").find(line)?.groupValues?.getOrNull(1)?.let(::unescapeJson) ?: return null
            val code = ENTRY_STRING("c").find(line)?.groupValues?.getOrNull(1)?.let(::unescapeJson) ?: return null
            val schema = ENTRY_STRING("s").find(line)?.groupValues?.getOrNull(1)?.let(::unescapeJson) ?: return null
            return Entry(t, word, code, schema)
        }

        private fun unescapeJson(raw: String): String {
            if ('\\' !in raw) return raw
            val out = StringBuilder()
            var i = 0
            while (i < raw.length) {
                val ch = raw[i]
                if (ch == '\\' && i + 1 < raw.length) {
                    when (raw[i + 1]) {
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        'u' -> {
                            val hex = raw.substring(i + 2, minOf(i + 6, raw.length))
                            out.append(hex.toIntOrNull(16)?.toChar() ?: '?')
                            i += 4
                        }
                        else -> out.append(raw[i + 1])
                    }
                    i += 2
                } else {
                    out.append(ch)
                    i++
                }
            }
            return out.toString()
        }

        /**
         * 词典名匹配三档：等于 / 去 `.userdb`/`.tabledb` 后缀后等于 /
         * 以 `schemaId.` 开头；无匹配返回空串（走跳过口径，不造词兜底）。
         */
        fun resolveDictName(schemaId: String, dictNames: List<String>): String {
            if (schemaId.isEmpty()) return ""
            for (name in dictNames) if (name == schemaId) return name
            for (name in dictNames) {
                val stripped = name.removeSuffix(".userdb").removeSuffix(".tabledb")
                if (stripped == schemaId) return name
            }
            for (name in dictNames) if (name.startsWith("$schemaId.")) return name
            return ""
        }
    }
}
