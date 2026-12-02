// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 耗性能的开关各自的估算代价，以及当前开着的这些加起来的总代价
 * （C15，按来源“每个开关独立标一个代价，最后写总代价”的结构移植）。
 *
 * 诚实口径：Hime 没有本机实测基线，这里的数全部是估算
 * （[Cost.estimated] 恒为 true），页面上一律标“估算”，并写明
 * “未经本机实测，仅供参考”；不写“慢百分之几”（没有全关基线，
 * 百分比算不出来，写了就是编数）。等以后有了实测再把估算换成实测。
 */
object PerformanceCosts {

    /** 登记了代价的开关：id 是 [PerformanceSettings] 对应项的键，改了要同步改表。 */
    enum class Item(val id: String, val title: String) {
        DECORATION("decoration", "键盘装饰特效"),
        RIPPLE("ripple", "按键涟漪"),
        SOUND("sound", "按键音效"),
        VIBRATION("vibration", "按键振动"),
        PREDICTION("prediction", "智能联想"),
        RERANK("rerank", "候选重排"),
        TYPING_STATS("typing_stats", "记录打字统计"),
        /** 语音模型常驻：只在空闲释放＝“永不”时计入，不按每键算。 */
        SPEECH_RESIDENT("speech_resident", "语音模型常驻"),
    }

    /** 一项的估算代价（相对全关）。 */
    data class Cost(
        /** 每键多花几毫秒（触摸到候选画完的粗估）。 */
        val keyMs: Double? = null,
        /** 输入法进程多占几 MB（粗估）。 */
        val memoryMb: Double? = null,
        /** 不按每键算的开销，原样写在数字后面（如常驻内存）。 */
        val note: String? = null,
        /** true = 还没实测，是估算；本表目前全是估算。 */
        val estimated: Boolean = true,
    )

    /**
     * 估算表：按做的事粗估的数量级，不是实测。
     * 联想／重排走引擎查词排序，每键多 1 ms 量级；装饰／涟漪只多
     * 一次绘制，零点几毫秒；音效／振动／统计是单次系统调用，
     * 每键 0.1 ms 量级；语音模型常驻是数百 MB 级内存（语音进程
     * 模型加载后不释放），不按每键算，只写 note。
     */
    val costs: Map<Item, Cost> = mapOf(
        Item.DECORATION to Cost(keyMs = 0.3, memoryMb = 1.0),
        Item.RIPPLE to Cost(keyMs = 0.2),
        Item.SOUND to Cost(keyMs = 0.1),
        Item.VIBRATION to Cost(keyMs = 0.1),
        Item.PREDICTION to Cost(keyMs = 1.5, memoryMb = 8.0),
        Item.RERANK to Cost(keyMs = 0.8),
        Item.TYPING_STATS to Cost(keyMs = 0.1),
        Item.SPEECH_RESIDENT to Cost(note = "语音模型常驻，多占数百 MB 内存"),
    )

    /** 当前开着的 [on] 合起来的总开销（估算相加；常驻项不进每键／内存数字，只进 note）。 */
    data class Load(
        val keyMs: Double,
        val memoryMb: Double,
        val notes: List<String>,
        val estimated: Boolean = true,
    )

    fun load(on: Set<Item>): Load {
        var keyMs = 0.0
        var memoryMb = 0.0
        val notes = mutableListOf<String>()
        for (item in on) {
            val cost = costs[item] ?: continue
            keyMs += cost.keyMs ?: 0.0
            memoryMb += cost.memoryMb ?: 0.0
            cost.note?.let { notes += it }
        }
        return Load(keyMs, memoryMb, notes)
    }

    private fun oneDecimal(value: Double): String = "%.1f".format(value)

    /**
     * 一项的代价行：“性能开销（估算）：每键约 +0.3 ms · 内存约 +1 MB”。
     * 每键低于 0.05 ms 且内存低于 1 MB 且无 note 的返回 null（不值得写）。
     */
    fun describe(cost: Cost?, label: String = "性能开销（估算）"): String? {
        cost ?: return null
        val parts = mutableListOf<String>()
        cost.keyMs?.let { ms -> if (ms >= 0.05) parts += "每键约 +${oneDecimal(ms)} ms" }
        cost.memoryMb?.let { mb -> if (mb >= 1) parts += "内存约 +${mb.toInt()} MB" }
        cost.note?.takeIf { it.isNotBlank() }?.let { parts += it }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")?.let { "$label：$it" }
    }

    /** 总开销一行；什么都没开返回 null（页面写“没有额外开销”）。 */
    fun describeLoad(load: Load): String? {
        if (load.keyMs < 0.05 && load.memoryMb < 1 && load.notes.isEmpty()) return null
        val parts = mutableListOf<String>()
        if (load.keyMs >= 0.05) parts += "每键约 +${oneDecimal(load.keyMs)} ms"
        if (load.memoryMb >= 1) parts += "内存约 +${load.memoryMb.toInt()} MB"
        parts += load.notes
        return "当前总开销（估算）：" + parts.joinToString(" · ")
    }

    /** [settings] 里开着的项（常驻项只在空闲释放＝“永不”时算开）。 */
    fun enabledItems(settings: PerformanceSettings): Set<Item> = buildSet {
        if (settings.decoration) add(Item.DECORATION)
        if (settings.ripple) add(Item.RIPPLE)
        if (settings.sound) add(Item.SOUND)
        if (settings.vibration) add(Item.VIBRATION)
        if (settings.prediction) add(Item.PREDICTION)
        if (settings.rerank) add(Item.RERANK)
        if (settings.typingStats) add(Item.TYPING_STATS)
        if (settings.speechIdleMinutes == 0) add(Item.SPEECH_RESIDENT)
    }
}
