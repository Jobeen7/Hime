// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.learning

import android.content.Context
import com.jobeen.hime.engine.rime.daemon.RimeDaemon
import com.jobeen.hime.engine.rime.data.userdict.UserDictManager
import java.io.File
import kotlinx.coroutines.withTimeoutOrNull

/**
 * §3.2-1 词库自学习：聚合轮次的共用执行器。
 *
 * 后台 JobService 与设置页“立即学习一次”走同一入口，避免两处
 * 各写一份“取词典列表 → 聚合 → 导入 → 空闲时 deploy”流程。
 *
 * 写词典走 Hime 文件通道（来源的流式 `importUserDict` 在 Hime
 * 不存在）：聚合器产 TSV → [UserDictManager.stageImportFile] 落盘 →
 * [UserDictManager.importUserDictInChunks] 分块 → 每块走
 * `RimeApi.importUserDictLive`（引擎线程串行执行）。
 *
 * deploy 门：导入后只在用户空闲（近 60s 无上屏，读日志尾行时间戳、
 * 跨实例可用）时才 deploy；打字中只推迟 deploy，不丢数据（导入
 * 产物已在 userdb 中）。deploy 走独立 RimeDaemon 会话，不扰动
 * 输入法与词典页会话（与 PeriodicSyncJobService 同口径）。
 */
object LearningRunner {
    private const val SESSION_NAME = "smart-learning"
    private const val SESSION_TIMEOUT_MS = 120_000L

    /** 跑一轮聚合 + 导入 +（空闲时）deploy，并回写设置页状态。调用方须先查总开关。 */
    suspend fun runRound(context: Context): LearningAggregator.RunResult {
        val settings = SmartLearningSettings.fromContext(context)
        val dir = File(context.filesDir, "learning")
        val log = CommitLearningLog(dir)
        // 新词自动入库关时以不可达阈值跑聚合：词频/bigram/语料照常
        // 更新，只是不产生达阈值候选、不往用户词典导入。
        val aggregator = LearningAggregator(
            dir,
            threshold = if (settings.newWordEnabled) {
                settings.newWordThreshold
            } else {
                Int.MAX_VALUE
            },
            corpusEnabled = settings.corpusEnabled,
        )
        val session = RimeDaemon.createSession(SESSION_NAME)
        try {
            val dictNames = withTimeoutOrNull(SESSION_TIMEOUT_MS) {
                session.runOnReady { getUserDictList() }
            } ?: emptyList()
            val result = aggregator.runOnce(dictNames) { dictName, tsv ->
                importTsv(context, session, dictName, tsv)
            }
            settings.lastLearningTime = System.currentTimeMillis()
            settings.lastImportedCount = result.newlyImported.size
            settings.lastLearningDetail = result.detail
            // 已学词数按真实阈值统计，不受上面的入库门控阈值影响。
            settings.learnedWordCount = LearningAggregator(
                dir,
                threshold = settings.newWordThreshold,
            ).learnedWords().size
            if (result.skippedReason == null && result.newlyImported.isNotEmpty()) {
                val lastEntry = log.lastEntryTimeMs()
                if (LearningScheduler.shouldDeploy(lastEntry, System.currentTimeMillis())) {
                    runCatching {
                        withTimeoutOrNull(SESSION_TIMEOUT_MS) {
                            session.runOnReady { deploy() }
                        }
                    }
                }
            }
            return result
        } finally {
            runCatching { RimeDaemon.destroySession(SESSION_NAME) }
        }
    }

    /** 删除已学词（频表 + 词典负频次），成功删词典后立即 deploy 一次。 */
    suspend fun removeWord(context: Context, word: String): LearningAggregator.RemoveResult {
        val dir = File(context.filesDir, "learning")
        val aggregator = LearningAggregator(dir)
        val session = RimeDaemon.createSession(SESSION_NAME)
        try {
            val dictNames = withTimeoutOrNull(SESSION_TIMEOUT_MS) {
                session.runOnReady { getUserDictList() }
            } ?: emptyList()
            val result = aggregator.removeLearnedWord(word, dictNames) { dictName, tsv ->
                importTsv(context, session, dictName, tsv)
            }
            if (result.dictRemoved) {
                runCatching {
                    withTimeoutOrNull(SESSION_TIMEOUT_MS) {
                        session.runOnReady { deploy() }
                    }
                }
            }
            return result
        } finally {
            runCatching { RimeDaemon.destroySession(SESSION_NAME) }
        }
    }

    private suspend fun importTsv(
        context: Context,
        session: com.jobeen.hime.engine.rime.daemon.RimeSession,
        dictName: String,
        tsv: File,
    ): Int {
        val staged = tsv.inputStream().use { stream ->
            UserDictManager.stageImportFile(stream, "learning-import-${System.nanoTime()}.tsv")
        }.getOrElse { return -1 }
        try {
            return UserDictManager.importUserDictInChunks(staged) { chunk ->
                session.runOnReady { importUserDictLive(dictName, chunk.absolutePath) }
            }
        } finally {
            staged.delete()
        }
    }
}
