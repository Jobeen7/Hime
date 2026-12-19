// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.learning

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * §3.2-1 词库自学习：打字上屏采集日志。
 *
 * 链路：引擎 Commit 尾部记待定样本 → 下一候选帧到达时按剩余组字码
 * 对齐出本次消耗的编码段 → 合格才追加 JSONL 日志
 *（`filesDir/learning/learning_log.jsonl`，每行 `{t,w,c,s}`，2MB 滚动）。
 *
 * U1 口径（实测落点，见引擎钩子注释）：
 * - 编码源 = 最近一批候选帧的组字码（`lastComposingCode`）。`predict(commit)`
 *   在本树内无调用方，钩子挂 Commit 尾部而非 `predict`。
 * - 中间 commit（逐词上屏）也采（R1：以代码为准，不抄来源文档的
 *   “全部消耗”说法）：待定样本 + 下一帧剩余码作后缀对齐。
 * - 对不齐（剩余码不是消耗前码的后缀）直接丢弃样本，不猜错码；
 *   待定样本被新 Commit 覆盖或键盘收起时同样丢弃——宁可漏采，
 *   也不把错码写进用户词典。
 *
 * 线程：追加走内部单线程执行器，不阻塞打字消息管线；[awaitWrites]
 * 仅供单测同步。隐私门（密码框 / 禁止个性化学习 / 联系人）由调用方
 * 在 [recordPending] 的 `allowLearn` 里判定，本类只认该标志——
 * 但 `lastCommitAtMs` 无条件刷新，供后台空闲判断用。
 */
class CommitLearningLog(
    val learningDir: File,
    private val maxLogBytes: Long = MAX_LOG_BYTES,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private data class Pending(
        val text: String,
        val fullCode: String,
        val schemaId: String,
        val atMs: Long,
    )

    private val lock = Any()
    private var pending: Pending? = null

    /** 清除代次：clear() 递增，清除前取走的待定样本/排队追加失效。 */
    @Volatile
    private var clearGeneration = 0L

    @Volatile
    private var lastCommitAtMs: Long = 0L

    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "commit-learning-log").apply { isDaemon = true }
    }

    val logFile: File get() = File(learningDir, LOG_NAME)
    val rolledFile: File get() = File(learningDir, "$LOG_NAME.1")

    /**
     * 记一条待定样本：无条件刷新最近上屏时刻；`allowLearn` 为假时
     * 不记待定样本（密码框等不采集）。新样本覆盖未对齐的旧样本。
     */
    fun recordPending(text: String, fullCode: String, schemaId: String, allowLearn: Boolean) {
        val now = nowMs()
        lastCommitAtMs = now
        synchronized(lock) {
            pending = if (allowLearn) Pending(text, fullCode, schemaId, now) else null
        }
    }

    /**
     * 用 Commit 之后到达的候选帧组字（= 剩余编码）对齐待定样本：
     * 剩余为空 → 整词上屏，消耗段 = 全部组字码；剩余是组字码的真后缀 →
     * 消耗段 = 去掉后缀的前缀；否则对不齐，丢弃样本。
     */
    fun resolvePending(remainingCode: String) {
        val generationAtTake: Long
        val sample = synchronized(lock) {
            val current = pending
            pending = null
            generationAtTake = clearGeneration
            current
        } ?: return
        val consumed = when {
            remainingCode.isEmpty() -> sample.fullCode
            sample.fullCode.endsWith(remainingCode) &&
                remainingCode.length < sample.fullCode.length ->
                sample.fullCode.dropLast(remainingCode.length)
            else -> null
        } ?: return
        if (!eligible(sample.text, consumed, sample.schemaId)) return
        val line = buildString {
            append("{\"t\":")
            append(sample.atMs)
            append(",\"w\":\"")
            append(escapeJson(sample.text))
            append("\",\"c\":\"")
            append(escapeJson(consumed))
            append("\",\"s\":\"")
            append(escapeJson(sample.schemaId))
            append("\"}")
        }
        ioExecutor.execute {
            // 清除后排队的追加不得把已清样本写回新日志。
            if (clearGeneration == generationAtTake) appendLine(line)
        }
    }

    /** 键盘收起等场景：待定样本直接丢弃，不猜消耗段。 */
    fun dropPending() {
        synchronized(lock) { pending = null }
    }

    /** 近 [windowMs] 内有上屏（默认 60s，供后台 deploy 空闲门）。 */
    fun isRecentlyCommitted(windowMs: Long = RECENT_COMMIT_WINDOW_MS): Boolean =
        nowMs() - lastCommitAtMs < windowMs

    /**
     * 日志最后一条的时间戳（跨实例可用，供后台任务判断空闲）：
     * 读当前日志尾行，无日志时读滚动历史尾行，都没有返回 0。
     */
    fun lastEntryTimeMs(): Long {
        val line = lastLine(logFile) ?: lastLine(rolledFile) ?: return 0L
        return LOG_TIME_REGEX.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
    }

    /** 清日志与滚动历史（在同一执行器上排队执行，避免追加后删的竞态）。 */
    fun clear() {
        // 先丢待定样本并递增代次：清除前打的词不得在清除后写回。
        synchronized(lock) {
            pending = null
            clearGeneration++
        }
        ioExecutor.submit {
            logFile.delete()
            rolledFile.delete()
        }.get(10, TimeUnit.SECONDS)
    }

    /** 等待已提交的追加全部落盘；仅供单测同步，生产代码不调。 */
    internal fun awaitWrites() {
        ioExecutor.submit {}.get(10, TimeUnit.SECONDS)
    }

    private fun appendLine(line: String) {
        try {
            learningDir.mkdirs()
            val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
            if (logFile.isFile && logFile.length() + bytes.size > maxLogBytes) {
                rolledFile.delete()
                if (!logFile.renameTo(rolledFile)) {
                    // 滚动失败：宁可超限续写，也不丢数据
                }
            }
            logFile.appendBytes(bytes)
        } catch (_: Exception) {
            // 采集失败不影响打字：本条样本丢弃，下轮聚合读不到它而已
        }
    }

    private fun lastLine(file: File): String? {
        if (!file.isFile) return null
        return runCatching { file.useLines(Charsets.UTF_8) { it.lastOrNull() } }.getOrNull()
    }

    companion object {
        const val LOG_NAME = "learning_log.jsonl"
        const val MIN_CHARS = 2
        const val MAX_CHARS = 4
        const val MAX_LOG_BYTES = 2L * 1024 * 1024
        const val RECENT_COMMIT_WINDOW_MS = 60_000L

        private val LOG_TIME_REGEX = Regex("\"t\":(\\d+)")

        /** 采集合格口径（照搬来源代码，见 R1）：2~4 字纯中文、编码全小写字母、每字 2~6 码、不以 `/` 开头、方案非空。 */
        fun eligible(text: String, code: String, schemaId: String): Boolean {
            if (schemaId.isEmpty()) return false
            if (code.isEmpty() || code.startsWith("/")) return false
            if (text.length < MIN_CHARS || text.length > MAX_CHARS) return false
            if (!isAllChinese(text)) return false
            if (!code.all { it in 'a'..'z' }) return false
            if (code.length < MIN_CHARS * text.length || code.length > 6 * text.length) return false
            return true
        }

        /** 纯中文：CJK 区段（含扩展区与兼容汉字），按码点判定。 */
        fun isAllChinese(text: String): Boolean {
            if (text.isEmpty()) return false
            return text.codePoints().allMatch { cp ->
                cp in 0x4E00..0x9FFF || cp in 0x3400..0x4DBF ||
                    cp in 0x20000..0x2A6DF || cp in 0x2A700..0x2CEAF ||
                    cp in 0x2CEB0..0x2EBEF || cp in 0x30000..0x323AF ||
                    cp in 0xF900..0xFADF
            }
        }

        private fun escapeJson(value: String): String = buildString {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
                }
            }
        }
    }
}
