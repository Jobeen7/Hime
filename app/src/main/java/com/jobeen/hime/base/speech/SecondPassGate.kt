// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

import java.io.File
import java.text.Normalizer

/**
 * F11 二次校正把关：第二遍（定稿模型）只在它改动的汉字通过词组模型检查时才替换第一遍（流式预览）。
 *
 * 两遍文字按字对齐，逐处看第二遍改了哪些字。同样字数、只改汉字的地方，在左右各 [CONTEXT] 个字的上下文里，
 * 用词组模型（词三元，按最好的分词）给两种写法打分：第二遍多出模型没见过的词，或分数比第一遍低（低过
 * [MARGIN]），这一处就换回第一遍的字。数字、英文、增字漏字照旧采用第二遍。第二遍的标点和断句保持不变。
 *
 * 词组模型没装时不把关（[model] 为 null 时 [merge] 原样返回第二遍，与以前相同）：
 * 词模型文件见 [forFiles]：模型目录下有 `word-lm.txt` 且可解析时启用
 * 把关，否则返回 null（无把关），不虚构“已把关”。
 */
interface WordLanguageModel {
    /** 词的 id；未登录词返回负数。 */
    fun id(word: String): Int

    fun unigram(wordId: Int): Double
    fun bigram(prevId: Int, wordId: Int): Double
    fun trigram(prev2Id: Int, prevId: Int, wordId: Int): Double
}

class SecondPassGate(private val model: WordLanguageModel?) {
    /** 第二遍文字，被否决的改动换回第一遍的字；无词组模型时原样返回第二遍。 */
    fun merge(first: String, second: String): String {
        if (model == null) return second
        if (first.isBlank() || second.isBlank()) return second
        val f = units(first)
        val s = units(second)
        // 对齐矩阵是 O(n*m)：超长文本直接采用第二遍，不把关，
        // 防异常长定稿在主线程冻住或 OOM（正常听写远低于此界）。
        if (f.keys.size.toLong() * s.keys.size.toLong() > MAX_DIFF_CELLS) return second
        val changes = diffRegions(f.keys, s.keys)
        if (changes.isEmpty()) return second
        val keepFirst = changes.filter { r -> !acceptSecond(f.keys, s.keys, r) }
        if (keepFirst.isEmpty()) return second
        val out = StringBuilder()
        var pos = 0
        for (r in keepFirst) {
            val (a0, a1) = if (r.s1 > r.s0) s.at[r.s0] to s.at[r.s1 - 1] + 1
                else (if (r.s0 < s.at.size) s.at[r.s0] else trailingMarks(second)).let { it to it }
            out.append(second, pos, a0)
            if (r.f1 > r.f0) out.append(first, f.at[r.f0], f.at[r.f1 - 1] + 1)
            pos = a1
        }
        out.append(second, pos, second.length)
        return out.toString()
    }

    private fun acceptSecond(f: List<String>, s: List<String>, r: Region): Boolean {
        val firstSpan = f.subList(r.f0, r.f1)
        val secondSpan = s.subList(r.s0, r.s1)
        // 数字（定稿模型的数字转写）、英文：没有可比的词，信第二遍。
        if ((firstSpan + secondSpan).any { !isHan(it) }) return true
        // 增字、漏字：字数听第二遍的（离线模型数字数比流式准；只比同样字数的写法）。
        if (firstSpan.size != secondSpan.size) return true
        val left = s.subList(maxOf(0, r.s0 - CONTEXT), r.s0).filter(::isHan).joinToString("")
        val right = s.subList(r.s1, minOf(s.size, r.s1 + CONTEXT)).filter(::isHan).joinToString("")
        val a = score(left + secondSpan.joinToString("") + right)
        val b = score(left + firstSpan.joinToString("") + right)
        return a.unseen <= b.unseen && a.logp >= b.logp - MARGIN
    }

    internal class Score(val logp: Double, val unseen: Int)

    /** 最好分词下的对数概率（词三元，按前两个词为状态的束搜索）和其中没见过的字数。 */
    internal fun score(text: String): Score {
        val model = this.model ?: return Score(0.0, 0)
        val n = text.length
        if (n == 0) return Score(0.0, 0)
        val ids = HashMap<String, Int>()
        fun id(w: String) = ids.getOrPut(w) { model.id(w) }
        // state = (word before last, last word); START marks the beginning of the window.
        val states = Array(n + 1) { HashMap<Long, DoubleArray>() }
        states[0][pack(START, START)] = doubleArrayOf(0.0, 0.0)
        for (i in 0 until n) {
            val here = states[i]
            if (here.isEmpty()) continue
            val best = here.entries.sortedByDescending { it.value[0] }.take(BEAM)
            for (len in 1..minOf(MAX_WORD, n - i)) {
                val w = id(text.substring(i, i + len))
                if (w < 0 && len > 1) continue
                for ((key, v) in best) {
                    val h2 = (key ushr 32).toInt()
                    val h1 = key.toInt()
                    val lp = when {
                        h1 == START -> model.unigram(w)
                        h2 == START -> model.bigram(h1, w)
                        else -> model.trigram(h2, h1, w)
                    } + if (w < 0) UNSEEN_PENALTY else 0.0
                    val next = pack(h1, w)
                    val total = v[0] + lp
                    val old = states[i + len][next]
                    if (old == null || total > old[0]) states[i + len][next] = doubleArrayOf(total, v[1] + if (w < 0) 1 else 0)
                }
            }
        }
        val end = states[n].values.maxByOrNull { it[0] } ?: return Score(-1e9, n)
        return Score(end[0], end[1].toInt())
    }

    private fun pack(h2: Int, h1: Int) = (h2.toLong() shl 32) or (h1.toLong() and 0xffffffffL)

    companion object {
        /** 上下文字数和分数余量：参考实现以评论句带噪合成语音测评选定。 */
        const val CONTEXT = 4
        const val MARGIN = 0.0
        private const val BEAM = 4
        private const val MAX_WORD = 6
        private const val UNSEEN_PENALTY = -4.0
        private const val START = -2

        /** 对齐矩阵格数上限（约 1400×1400，矩阵约 8MiB）。 */
        private const val MAX_DIFF_CELLS = 2_000_000L

        /** 词模型文件名（位于活动模型目录下）。 */
        const val WORD_LM_FILE_NAME = "word-lm.txt"

        /** 词模型文件上限：超限视为未装（不把大文件读进会话启动路径）。 */
        const val WORD_LM_MAX_BYTES = 16L * 1024L * 1024L

        /**
         * 按模型目录建把关：目录下有词模型文件且可解析时启用把关，
         * 否则返回 null（调用方传 null＝无把关的第二遍，不拦路）。
         *
         * 词模型文件格式（Hime 自有纯文本格式，一行一条）：
         * - `1<TAB>词<TAB>对数概率` 一元
         * - `2<TAB>词1 词2<TAB>对数概率` 二元
         * - `3<TAB>词1 词2 词3<TAB>对数概率` 三元
         * 空行与 `#` 开头行为注释；词内不得含空白。任一行格式不对、
         * 文件为空或只有注释时整个模型视为未装（返回 null），不半载。
         */
        fun forFiles(dir: File): SecondPassGate? {
            val model = FileWordLanguageModel.load(File(dir, WORD_LM_FILE_NAME)) ?: return null
            return SecondPassGate(model)
        }
    }
}

/**
 * 文件词模型（格式见 [SecondPassGate.forFiles]）：缺失的 n 元回退到
 * 低一阶（缺二元取一元减罚分，缺三元取二元减罚分，缺一元取下限），
 * 未登录词 id 为负。解析任一处失败即整个模型视为未装（[load] 返回 null）。
 */
internal class FileWordLanguageModel private constructor(
    private val vocab: Map<String, Int>,
    private val uni: Map<Int, Double>,
    private val bi: Map<Pair<Int, Int>, Double>,
    private val tri: Map<Triple<Int, Int, Int>, Double>,
) : WordLanguageModel {

    override fun id(word: String): Int = vocab[word] ?: -1

    override fun unigram(wordId: Int): Double = uni[wordId] ?: FLOOR

    override fun bigram(prevId: Int, wordId: Int): Double =
        bi[prevId to wordId] ?: (unigram(wordId) + BACKOFF)

    override fun trigram(prev2Id: Int, prevId: Int, wordId: Int): Double =
        tri[Triple(prev2Id, prevId, wordId)] ?: (bigram(prevId, wordId) + BACKOFF)

    companion object {
        /** 缺失一元的下限与每阶回退罚分（对数概率，与把关的比较同量纲）。 */
        const val FLOOR = -12.0
        const val BACKOFF = -2.0

        fun load(file: File): FileWordLanguageModel? {
            if (!file.isFile || file.length() > SecondPassGate.WORD_LM_MAX_BYTES) return null
            return runCatching { parse(file) }.getOrNull()
        }

        private fun parse(file: File): FileWordLanguageModel? {
            val vocab = LinkedHashMap<String, Int>()
            fun idOf(word: String): Int = vocab.getOrPut(word) { vocab.size }
            val uni = HashMap<Int, Double>()
            val bi = HashMap<Pair<Int, Int>, Double>()
            val tri = HashMap<Triple<Int, Int, Int>, Double>()
            file.bufferedReader().useLines { lines ->
                for (raw in lines) {
                    val line = raw.trim()
                    if (line.isEmpty() || line.startsWith("#")) continue
                    val parts = line.split('\t')
                    if (parts.size != 3) return null
                    val n = parts[0].toIntOrNull() ?: return null
                    val prob = parts[2].toDoubleOrNull() ?: return null
                    val words = parts[1].split(' ').filter { it.isNotEmpty() }
                    when (n) {
                        1 -> {
                            if (words.size != 1) return null
                            uni[idOf(words[0])] = prob
                        }
                        2 -> {
                            if (words.size != 2) return null
                            bi[idOf(words[0]) to idOf(words[1])] = prob
                        }
                        3 -> {
                            if (words.size != 3) return null
                            tri[Triple(idOf(words[0]), idOf(words[1]), idOf(words[2]))] = prob
                        }
                        else -> return null
                    }
                }
            }
            if (vocab.isEmpty() || uni.isEmpty()) return null
            return FileWordLanguageModel(vocab, uni, bi, tri)
        }
    }
}

/** Letters and digits of [text] (NFKC, lower case) with their index in [text]. */
private class Units(val keys: List<String>, val at: IntArray)

private fun units(text: String): Units {
    val keys = ArrayList<String>(text.length)
    val at = ArrayList<Int>(text.length)
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        val width = Character.charCount(cp)
        val k = Normalizer.normalize(String(Character.toChars(cp)), Normalizer.Form.NFKC).lowercase()
        if (k.isNotEmpty() && Character.isLetterOrDigit(k.codePointAt(0))) {
            keys.add(k)
            at.add(i)
        }
        i += width
    }
    return Units(keys, at.toIntArray())
}

private fun isHan(unit: String): Boolean = unit.length == 1 && unit[0] in '㐀'..'鿿'

/** Index of the first trailing sentence mark, so an insertion at the very end goes before 「。」. */
private fun trailingMarks(text: String): Int {
    var end = text.length
    while (end > 0 && (text[end - 1] in "，。？！、；：,.?!;: ")) end--
    return end
}

internal data class Region(val f0: Int, val f1: Int, val s0: Int, val s1: Int)

/** Maximal differing spans between [a] (first pass) and [b] (second pass), from one Levenshtein alignment. */
internal fun diffRegions(a: List<String>, b: List<String>): List<Region> {
    val n = a.size
    val m = b.size
    val d = Array(n + 1) { IntArray(m + 1) }
    for (i in 0..n) d[i][0] = i
    for (j in 0..m) d[0][j] = j
    for (i in 1..n) for (j in 1..m) {
        d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
    }
    val ops = CharArray(n + m)
    var k = 0
    var i = n
    var j = m
    while (i > 0 || j > 0) {
        if (i > 0 && j > 0 && d[i][j] == d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1) {
            ops[k++] = if (a[i - 1] == b[j - 1]) '=' else 'S'
            i--
            j--
        } else if (i > 0 && d[i][j] == d[i - 1][j] + 1) {
            ops[k++] = 'D'
            i--
        } else {
            ops[k++] = 'I'
            j--
        }
    }
    val out = mutableListOf<Region>()
    var ai = 0
    var bi = 0
    var startA = -1
    var startB = -1
    for (x in k - 1 downTo 0) {
        val op = ops[x]
        if (op == '=') {
            if (startA >= 0) {
                out += Region(startA, ai, startB, bi)
                startA = -1
            }
            ai++
            bi++
            continue
        }
        if (startA < 0) {
            startA = ai
            startB = bi
        }
        if (op == 'S' || op == 'D') ai++
        if (op == 'S' || op == 'I') bi++
    }
    if (startA >= 0) out += Region(startA, ai, startB, bi)
    return out
}
