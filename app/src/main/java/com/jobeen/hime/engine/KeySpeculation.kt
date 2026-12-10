package com.jobeen.hime.engine

import java.util.concurrent.atomic.AtomicLong

/**
 * §3.1-12 按键推测计算：通用推测状态机（与引擎解耦，可 JVM 单测）。
 *
 * 语义（机制笔记 mechanism-3112-key-prediction-2026-12-08.md）：
 * 字母键按下时先把该键送进引擎算好候选，结果不给界面；抬手确认是点按时
 * 直接取先算好的结果；出字时机不变，还是抬手。先算的键挂着时，引擎对外
 * 始终像没按过——除了抬手来取它的那一次，任何别的引擎访问都先撤掉它、
 * 把编码恢复成按下前。先算（begin）不碰版本号；真取用（take）时才算
 * 一次修改——Hime 侧候选帧版本号由 restoreCandidates 随帧推进，先算键
 * 自己的帧已带新 revision，take 命中不再另推进。但帧是先算时就经正常
 * 管线发出去了（未实现“结果暂存、取用时才发”，见 RimeEngine 的已知
 * 偏差），所以本轮的“不改版本号”只做到：先算不引入额外的版本号推进。
 *
 * Hime 适配（与来源不同处）：
 * - 无来源的 ReentrantLock 式 locked()：状态转移只在 rime-main 串行
 *   job 内执行（begin/take/revert 均由 RimeEngine 经 sendJob/awaitJob
 *   投递）；reduce 侧只读 @Volatile 的 [hasPending] 做分流，不在锁内
 *   挂起调用。
 * - [KeySpeculationMeter] 不用 ThreadLocal：take 在 rime-main 上跑，
 *   探针在主线程读，跨线程用 @Volatile 单槽位传值。
 * - [SpeculationOps.revision]：Hime 候选帧版本号（candidateRequestId）
 *   会被先算键自己的帧推进，不能作 take 校验；生产侧传推测代次
 *   （RimeEngine.speculationEpoch：只由 settle 推进，begin/take 不碰）。
 * - tag：Hime 无原生邻键表，本轮恒传 ""（恒等），邻键纠错开关状态
 *   作 tag 是后续可选项。
 */

/** 按键推测总开关（默认关；收益实测 M1–M4 用的开/关对照由此翻）。 */
object KeySpeculationGate {
    @Volatile
    var enabled: Boolean = false
}

/** 最近一次取用的结果，供延迟探针读走：hit / miss / none。 */
object KeySpeculationMeter {
    @Volatile
    var lastOutcome: String = "none"
        private set

    fun record(outcome: String) {
        lastOutcome = outcome
    }

    /** 读走并复位（探针每键读一次）。 */
    fun take(): String {
        val outcome = lastOutcome
        lastOutcome = "none"
        return outcome
    }
}

/** 先算结果在 Hime 的承载形态：先算后的原始输入 + 取键时的方案。 */
data class SpeculatedInput(
    val after: String,
    val schemaId: String,
)

/**
 * 引擎操作面：状态机只经此面碰引擎，Fake 可替换。
 *
 * [process] 送键，返回引擎是否收下；[committed] 问这次送键是否顶出
 * 上屏文字（Hime 口径：送键后编码为空而按下前非空）；[result] 取上次
 * 送键产生的结果；[restore] 把编码恢复到指定值并自校验；[revision]
 * 取当前推测代次（begin 不推进，settle 推进）。
 */
interface SpeculationOps<R> {
    suspend fun input(): String
    suspend fun process(keycode: Int): Boolean
    suspend fun result(): R
    suspend fun committed(before: String): Boolean
    suspend fun restore(input: String): Boolean
    suspend fun revision(): Long
    fun report(reason: String)
}

class KeySpeculation<R> {

    data class Pending<R>(
        val keycode: Int,
        val before: String,
        val after: String,
        val result: R,
        val revision: Long,
        val tag: String,
        val schemaId: String,
    )

    data class Counters(
        val hits: Long,
        val reverts: Long,
        val declined: Long,
    )

    @Volatile
    private var pending: Pending<R>? = null

    /** reduce 侧分流用：只读，不做状态转移依据。 */
    val hasPending: Boolean get() = pending != null

    private val hits = AtomicLong(0)
    private val reverts = AtomicLong(0)
    private val declined = AtomicLong(0)

    val counters: Counters
        get() = Counters(hits.get(), reverts.get(), declined.get())

    /**
     * 先算：先撤旧挂起，记 before 与代次，送键，验收 after == before + 该键
     * 一个字符且无上屏，否则恢复并拒绝。引擎没收键（编码没动）时不恢复。
     * 只收小写字母键码；其余键码直接拒绝（不碰引擎）。
     *
     * 假设与适用边界（F17）：`after == before` 即认作“引擎没收键”，不调
     * restore——该假设只在拼音类方案下成立：字母键要么延编码（after =
     * before + 该键），要么上屏（已被 [SpeculationOps.committed] 拦下
     * 并恢复），不存在“收键却不改变 raw input”的拼音行为；若某方案下
     * 字母键被引擎消费却不改变编码（如触发无编码变化的副作用），该副作
     * 用会残留而无 revert。边界由调用方守住：RimeEngine 的 SpeculateKey
     * job 在投递前 gate `PinYinUtil.isValidType(schemaCached.candidateKind)`，
     * 非拼音类方案到不了 begin；begin 本身不重复 gate（只认 a..z）。
     */
    suspend fun begin(ops: SpeculationOps<R>, keycode: Int, tag: String, schemaId: String): Boolean {
        val keyChar = keycode.toChar()
        if (keyChar !in 'a'..'z') {
            declined.incrementAndGet()
            ops.report("declined:non-letter")
            return false
        }
        revert(ops, "superseded")
        val before = ops.input()
        val revision = ops.revision()
        if (!ops.process(keycode)) {
            declined.incrementAndGet()
            ops.report("declined:rejected")
            return false
        }
        if (ops.committed(before)) {
            ops.restore(before)
            declined.incrementAndGet()
            ops.report("declined:committed")
            return false
        }
        val after = ops.input()
        if (after != before + keyChar) {
            if (after != before) ops.restore(before)
            declined.incrementAndGet()
            ops.report("declined:unexpected-after")
            return false
        }
        pending = Pending(keycode, before, after, ops.result(), revision, tag, schemaId)
        return true
    }

    /**
     * 取用：同键、无修饰键、tag 一致、代次一致、方案一致、当前编码 ==
     * after 才交出结果；否则撤掉返回 null。无挂起时返回 null（Meter 记 none）。
     */
    suspend fun take(
        ops: SpeculationOps<R>,
        keycode: Int,
        modifiers: Int,
        tag: String,
        schemaId: String,
    ): R? {
        val current = pending
        if (current == null) {
            KeySpeculationMeter.record("none")
            return null
        }
        val input = ops.input()
        if (keycode != current.keycode || modifiers != 0 || tag != current.tag ||
            schemaId != current.schemaId || ops.revision() != current.revision ||
            input != current.after
        ) {
            // 背后被改编码：上报（异常）并仍恢复（来源 KeySpeculationTest 第 8 例）。
            if (input != current.after) {
                ops.report("take:input-changed")
            }
            revert(ops, "take-mismatch")
            KeySpeculationMeter.record("miss")
            return null
        }
        pending = null
        hits.incrementAndGet()
        KeySpeculationMeter.record("hit")
        return current.result
    }

    /** 撤回：编码回 before；恢复失败只记日志（report），不抛错。 */
    suspend fun revert(ops: SpeculationOps<R>, reason: String) {
        val current = pending ?: return
        pending = null
        reverts.incrementAndGet()
        if (!ops.restore(current.before)) {
            ops.report("revert-failed:$reason")
        }
    }

    /** 会话没了时直接丢弃，不碰引擎。 */
    fun drop() {
        pending = null
    }
}
