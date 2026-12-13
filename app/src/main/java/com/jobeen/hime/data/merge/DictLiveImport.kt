// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import android.content.Context
import com.jobeen.hime.engine.EngineFactory
import com.jobeen.hime.engine.rime.core.IRimeJob
import com.jobeen.hime.engine.rime.data.userdict.UserDictManager
import java.io.File
import java.text.Normalizer

/**
 * F01 词库导入进 Rime live（补 [MergeWiring.importUserDictToDisk] 缺失
 * 的 reload 链；写盘本身不动，仍走既有原子写盘）。
 * 输入两种行格式（逐行识别，可混排）：
 * - PLAIN「词 权重」／单列「词」（默认权重 1）；
 * - Rime「词\t编码[\t权重]」（编码自带时直接用，不派生）。
 * 无编码列的行按读音派生编码：整词先查词组读音表，单字回落单字
 * 读音表首读，带调读音去声调（ü→v）后拼成 librime 编码；任一字
 * 无读音则该词跳过 live 导入、仅留磁盘记录，并在结果里如实报数。
 * live 导入经引擎线程串行（[IRimeJob.awaitJob]）+ 分块
 * （[UserDictManager.importUserDictInChunks]），不与引擎查词／学词
 * 并发访问同一个 LevelDB。
 */
object DictLiveImport {

    data class ImportEntry(val word: String, val weight: Int, val code: String?)

    data class ParsedImport(val entries: List<ImportEntry>, val skipped: Int, val plainText: String)

    private val CODE_CHARS = Regex("^[a-z0-9]+( [a-z0-9]+)*$")

    /** 与 [MergeWiring.importUserDictToDisk] 同口径的文件名清洗。 */
    internal fun safeDictName(name: String): String =
        name.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "wanxiang" }

    /**
     * 解析导入文本：逐行识别两种格式；坏行跳过计数。plainText 为
     * 归一化后的 PLAIN「词 权重」文本，可直接喂给磁盘写盘。
     */
    /** 与磁盘导入同口径的输入上限（MergeWiring.MAX_DICT_INPUT_CHARS）。 */
    const val MAX_INPUT_CHARS = 500_000
    const val MAX_ENTRIES = 50_000

    fun parseImportText(text: String): ParsedImport {
        // 先限长再解析：超限整批拒绝（entries 空、skipped 记 1），
        // 不把超大粘贴文本全量物化后再由下游拒绝。
        if (text.length > MAX_INPUT_CHARS) return ParsedImport(emptyList(), 1, "")
        val entries = ArrayList<ImportEntry>()
        var skipped = 0
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val entry = parseLine(line)
            if (entry == null) {
                skipped++
            } else if (entries.size < MAX_ENTRIES) {
                entries.add(entry)
            } else {
                skipped++
            }
        }
        val plainText = entries.joinToString("\n") { "${it.word} ${it.weight}" }
        return ParsedImport(entries, skipped, plainText)
    }

    private fun parseLine(line: String): ImportEntry? {
        if ('\t' in line) {
            val cols = line.split('\t')
            if (cols.size < 2 || cols.size > 3) return null
            val word = cols[0].trim()
            val code = cols[1].trim().lowercase()
            if (word.isBlank() || word.length > 20) return null
            if (code.isEmpty() || !CODE_CHARS.matches(code)) return null
            val weight = if (cols.size == 3) {
                val w = cols[2].trim()
                if (w.isEmpty()) 1 else w.toIntOrNull() ?: return null
            } else {
                1
            }
            if (weight < 0 || weight > 1_000_000) return null
            return ImportEntry(word, weight, code)
        }
        val parts = line.split(Regex("\\s+"))
        val word = parts[0].trim()
        if (word.isBlank() || word.length > 20) return null
        val weight = when {
            parts.size == 1 -> 1
            parts.size == 2 -> parts[1].toIntOrNull() ?: return null
            else -> return null
        }
        if (weight < 0 || weight > 1_000_000) return null
        return ImportEntry(word, weight, null)
    }

    /** 带调读音去声调：yī→yi、lǘ→lv、nǚ→nv（Rime 拼音编码用 v 表 ü）。 */
    fun stripToneMarks(reading: String): String {
        val flat = reading.replace("u:", "ü")
        val decomposed = Normalizer.normalize(flat, Normalizer.Form.NFD)
        // 声调结合符：U+0304（¯）、U+0301（´）、U+030C（ˇ）、U+0300（`）。
        val stripped = decomposed.filterNot { it == '\u0304' || it == '\u0301' || it == '\u030c' || it == '\u0300' }
        val composed = Normalizer.normalize(stripped, Normalizer.Form.NFC)
        return composed.replace('ü', 'v').lowercase()
    }

    /**
     * 为一个词派生 librime 编码：整词读音优先（词组表），否则逐字
     * 首读拼合；任一字无读音／含非汉字时返回 null（该词跳过 live）。
     */
    fun codeForWord(
        word: String,
        phraseReadingOf: (String) -> String?,
        charReadingOf: (String) -> String?,
    ): String? {
        val phrase = phraseReadingOf(word)
        if (phrase != null) {
            val codes = phrase.split(' ').map { it.trim() }.filter { it.isNotEmpty() }
                .map(::stripToneMarks)
            if (codes.isNotEmpty() && codes.all { it.matches(Regex("^[a-z]+$")) }) {
                return codes.joinToString(" ")
            }
        }
        val chars = word.codePoints().toArray().map { String(Character.toChars(it)) }
        val codes = ArrayList<String>()
        for (ch in chars) {
            if (!CandidateCardLoader.isHan(ch.codePointAt(0))) return null
            val first = charReadingOf(ch)?.split(" / ")?.firstOrNull()?.trim() ?: return null
            val code = stripToneMarks(first)
            if (!code.matches(Regex("^[a-z]+$"))) return null
            codes.add(code)
        }
        return codes.joinToString(" ").ifBlank { null }
    }

    /**
     * 生成 librime 导入文本（`词\t编码\t权重`逐行）：有编码的进，
     * 无编码的跳过；返回文本与跳过数。
     */
    fun buildLiveImportText(
        entries: List<ImportEntry>,
        codeOf: (ImportEntry) -> String?,
    ): Pair<String, Int> {
        val lines = ArrayList<String>()
        var skipped = 0
        for (entry in entries) {
            val code = codeOf(entry)
            if (code.isNullOrBlank()) {
                skipped++
            } else {
                lines.add("${entry.word}\t$code\t${entry.weight}")
            }
        }
        return lines.joinToString("\n") to skipped
    }

    /**
     * 磁盘 + live 两步导入：先走既有 [MergeWiring.importUserDictToDisk]
     * 原子写盘，失败即返回、不碰引擎；成功后读回磁盘全量（新旧一批
     * 都进 live，顺带修复此前 live 失败的残留），派生编码后分块导
     * 入运行中引擎。live 失败不回滚磁盘写盘，如实报数。
     */
    suspend fun importDiskAndLive(
        context: Context,
        text: String,
        name: String = "wanxiang",
        readings: CandidateCardLoader.DataSource = CandidateCardLoader.AssetDataSource(context),
        importLive: suspend (dictName: String, file: File) -> Int = { dict, file ->
            defaultLiveImport(dict, file)
        },
    ): String {
        if (text.length > MAX_INPUT_CHARS) {
            return "导入失败：输入过大（>${MAX_INPUT_CHARS} 字符），请分批导入（磁盘词库未改动）"
        }
        val parsed = parseImportText(text)
        val diskMessage = MergeWiring.importUserDictToDisk(context, parsed.plainText, name)
        if (diskMessage.startsWith("导入失败")) return diskMessage
        val safeName = safeDictName(name)
        val diskEntries = readDiskEntries(context, safeName) ?: parsed.entries
        val codeOf: (ImportEntry) -> String? = { entry ->
            entry.code ?: codeForWord(entry.word, readings::phraseReading) { ch ->
                readings.charReading(ch)
            }
        }
        val (liveText, skippedNoCode) = buildLiveImportText(diskEntries, codeOf)
        if (liveText.isBlank()) {
            return "$diskMessage；未进 Rime live（${diskEntries.size} 条均无读音，无法派生编码）"
        }
        val tmp = File(context.cacheDir, "f01-live-import-$safeName-${System.nanoTime()}.txt")
        return try {
            tmp.writeText(liveText, Charsets.UTF_8)
            val imported = UserDictManager.importUserDictInChunks(tmp) { chunk ->
                importLive(safeName, chunk)
            }
            if (imported < 0) {
                "$diskMessage；未进 Rime live（引擎未就绪或词典未打开），磁盘词库已保存，请稍后在词库页重新导入"
            } else {
                val skippedNote = if (skippedNoCode > 0) "（跳过无读音 $skippedNoCode 条，仅留磁盘记录）" else ""
                "$diskMessage；已进 Rime live $imported 条$skippedNote，重启后可打出"
            }
        } catch (e: Exception) {
            "$diskMessage；进 Rime live 失败（${e.message}），磁盘词库已保存"
        } finally {
            runCatching { tmp.delete() }
        }
    }

    private fun readDiskEntries(context: Context, safeName: String): List<ImportEntry>? {
        val file = File(File(context.filesDir, "hime-userdict"), "$safeName.txt")
        if (!file.exists()) return null
        return runCatching {
            CandidateDict.parseWithSkipped(file.readText(Charsets.UTF_8), CandidateDict.Source.PLAIN)
                .entries.map { ImportEntry(it.word, it.weight, null) }
        }.getOrNull()
    }

    private suspend fun defaultLiveImport(dictName: String, file: File): Int {
        val job = EngineFactory.current() as? IRimeJob ?: return -1
        return job.awaitJob(-1) { importUserDictLive(dictName, file.absolutePath) }
    }
}
