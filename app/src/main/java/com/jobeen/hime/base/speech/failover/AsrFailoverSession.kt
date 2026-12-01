// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech.failover

/**
 * 兜底音频缓冲（纯逻辑，可单测）：主引擎在录期间喂入的 PCM 块全量保留，
 * 切换时原样回放给下一跳引擎，切换过程不丢已录音频。
 *
 * 上限与离线端保留队列同限：40ms/块 × 3000 ≈ 120s；到顶后不再收新块
 * （置 [overflowed]，调用方按既有溢出口径结算已录部分），已保留的块
 * 永不截断、不重排。块为 16kHz 单声道 PCM，与云端／离线两路录音器
 * 同格式，可直接喂给任一引擎。
 */
class AsrFailoverAudioBuffer {
    private val lock = Any()
    private val blocks = ArrayDeque<ByteArray>()

    /** 到顶标记：置位后新块不再收，只保留已收的部分。 */
    @Volatile
    var overflowed: Boolean = false
        private set

    /** 收一块（调用方须在录音回调线程调；内部加锁，线程安全）。 */
    fun record(chunk: ByteArray) {
        synchronized(lock) {
            if (overflowed) return
            if (blocks.size >= MAX_BLOCKS) {
                overflowed = true
                return
            }
            blocks.addLast(chunk.copyOf())
        }
    }

    /** 已保留块数。 */
    val size: Int get() = synchronized(lock) { blocks.size }

    /**
     * 回放快照：全部已保留块按录制顺序原样返回（每块都是副本，调用方
     * 改写不影响缓冲）。切换可多次取快照，结果一致。
     */
    fun snapshot(): List<ByteArray> = synchronized(lock) { blocks.map { it.copyOf() } }

    /** 清空（新一按语音会话开始时调用）。 */
    fun clear() {
        synchronized(lock) {
            blocks.clear()
            overflowed = false
        }
    }

    companion object {
        const val MAX_BLOCKS = 3000
    }
}

/**
 * 一次按住语音的主备会话（纯逻辑，可单测）：持有链、已试引擎与
 * 兜底音频缓冲；失败时按策略给下一跳，重放音频随下一跳带走。
 *
 * 参照实现的并行主备（双引擎同时推流、终结仲裁）不移植：Hime 云端
 * 插件是单会话脚本宿主、离线是独立进程，两路无法同推一流；改用
 * 串行切换＋全量重放，达到同一验收（主失败自动切备、断网本地兜底、
 * 切换不丢音频），代价是切换后备用引擎需重放已录音频（2 倍速追赶）。
 */
class AsrFailoverSession(val chain: AsrFailoverChain) {
    private val attempted = mutableSetOf<String>()
    private val audioBuffer = AsrFailoverAudioBuffer()

    /** 当前引擎（未开始时为 null）。 */
    var currentEngine: AsrEngineRef? = null
        private set

    /** 本会话已试过的引擎 id（只增不减，一引擎只试一次）。 */
    val attemptedEngines: Set<String> get() = attempted.toSet()

    /** 已保留的音频块数。 */
    val recordedChunks: Int get() = audioBuffer.size

    /** 保留音频是否到顶（到顶后新块不再收，只保已收部分）。 */
    val audioOverflowed: Boolean get() = audioBuffer.overflowed

    /** 是否已离开主引擎（正在用备用或本地兜底）。 */
    val switched: Boolean get() = currentEngine?.id != null && currentEngine?.id != chain.primary.id

    /** 会话开始：记主引擎为已试。 */
    fun begin(engine: AsrEngineRef) {
        require(chain.all().any { it.id == engine.id }) { "engine ${engine.id} not in chain" }
        attempted += engine.id
        currentEngine = engine
    }

    /** 录一块音频进兜底缓冲（主备两路的录音回调都调这里）。 */
    fun recordAudio(chunk: ByteArray) = audioBuffer.record(chunk)

    /** 回放快照：全部已保留音频按序返回，供下一跳引擎重放。 */
    fun replayAudio(): List<ByteArray> = audioBuffer.snapshot()

    /**
     * [failed] 引擎失败后的下一跳：无下一跳时返回 null（终结）。
     * 返回非空时该引擎已记为已试、并成为当前引擎。
     */
    fun nextAfterFailure(
        failed: AsrEngineRef,
        kind: AsrFailureKind,
        networkAvailable: Boolean,
    ): AsrEngineRef? {
        attempted += failed.id
        val next = AsrFailoverPolicy.nextAfterFailure(
            chain = chain,
            failedId = failed.id,
            kind = kind,
            networkAvailable = networkAvailable,
            attempted = attempted,
        )
        if (next != null) {
            attempted += next.id
            currentEngine = next
        }
        return next
    }
}
