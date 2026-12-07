// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.jobeen.hime.R

/**
 * 耗性能的开关各自的估算代价，以及当前开着的这些加起来的总代价
 * （C15，按来源“每个开关独立标一个代价，最后写总代价”的结构移植）。
 *
 * 诚实口径：Hime 没有本机实测基线，这里的数全部是估算
 * （[Cost.estimated] 恒为 true），页面上一律标“估算”，并写明
 * “未经本机实测，仅供参考”；不写“慢百分之几”（没有全关基线，
 * 百分比算不出来，写了就是编数）。等以后有了实测再把估算换成实测。
 *
 * 文案口径（第七遍 G3-P2-1）：模型层不直存中文——标题／备注只存
 * strings.xml 串 id，[describe]／[describeLoad] 只返回结构化
 * [CostText]（模板 id＋结构化片段），由展示方按当前语言解析。
 */
object PerformanceCosts {

    /** 登记了代价的开关：id 是 [PerformanceSettings] 对应项的键，改了要同步改表。 */
    enum class Item(val id: String, @StringRes val titleRes: Int) {
        DECORATION("decoration", R.string.perf_cost_decoration),
        RIPPLE("ripple", R.string.perf_cost_ripple),
        SOUND("sound", R.string.perf_cost_sound),
        VIBRATION("vibration", R.string.perf_cost_vibration),
        PREDICTION("prediction", R.string.perf_cost_prediction),
        RERANK("rerank", R.string.perf_cost_rerank),
        TYPING_STATS("typing_stats", R.string.perf_cost_typing_stats),
        /** 语音模型常驻：只在空闲释放＝“永不”时计入，不按每键算。 */
        SPEECH_RESIDENT("speech_resident", R.string.perf_cost_speech_resident),
    }

    /** 一项的估算代价（相对全关）。 */
    data class Cost(
        /** 每键多花几毫秒（触摸到候选画完的粗估）。 */
        val keyMs: Double? = null,
        /** 输入法进程多占几 MB（粗估）。 */
        val memoryMb: Double? = null,
        /** 不按每键算的开销：strings.xml 串 id，原样写在数字后面（如常驻内存）。 */
        @StringRes val noteRes: Int? = null,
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
        Item.SPEECH_RESIDENT to Cost(noteRes = R.string.perf_cost_speech_resident_note),
    )

    /** 当前开着的 [on] 合起来的总开销（估算相加；常驻项不进每键／内存数字，只进 note）。 */
    data class Load(
        val keyMs: Double,
        val memoryMb: Double,
        /** 不按每键算的开销：strings.xml 串 id 列表。 */
        val notes: List<Int>,
        val estimated: Boolean = true,
    )

    fun load(on: Set<Item>): Load {
        var keyMs = 0.0
        var memoryMb = 0.0
        val notes = mutableListOf<Int>()
        for (item in on) {
            val cost = costs[item] ?: continue
            keyMs += cost.keyMs ?: 0.0
            memoryMb += cost.memoryMb ?: 0.0
            cost.noteRes?.let { notes += it }
        }
        return Load(keyMs, memoryMb, notes)
    }

    private fun oneDecimal(value: Double): String = "%.1f".format(value)

    /** 代价行的一个片段（纯数据；文案在 [CostText.format] 里按当前语言解析）。 */
    sealed interface CostPart {
        /** 每键多花毫秒数。 */
        data class PerKey(val ms: Double) : CostPart
        /** 多占内存 MB 数。 */
        data class Memory(val mb: Double) : CostPart
        /** 不按每键算的备注：strings.xml 串 id。 */
        data class Note(@StringRes val res: Int) : CostPart
    }

    /**
     * 结构化代价行：外层模板 id＋片段列表。
     * [format] 按当前语言解析：片段先拼成“ · ”分隔的串，再代入外层模板。
     */
    data class CostText(
        @StringRes val template: Int,
        val parts: List<CostPart>,
    ) {
        fun format(resources: Resources): String {
            val joined = parts.joinToString(" · ") { part ->
                when (part) {
                    is CostPart.PerKey -> resources.getString(R.string.perf_cost_per_key, oneDecimal(part.ms))
                    is CostPart.Memory -> resources.getString(R.string.perf_cost_memory, part.mb.toInt())
                    is CostPart.Note -> resources.getString(part.res)
                }
            }
            return resources.getString(template, joined)
        }

        /** 组合期解析（与 [format] 同值；组合内用此函数，不经 Context 读资源）。 */
        @Composable
        fun text(): String {
            val rendered = mutableListOf<String>()
            for (part in parts) {
                rendered += when (part) {
                    is CostPart.PerKey -> stringResource(R.string.perf_cost_per_key, oneDecimal(part.ms))
                    is CostPart.Memory -> stringResource(R.string.perf_cost_memory, part.mb.toInt())
                    is CostPart.Note -> stringResource(part.res)
                }
            }
            return stringResource(template, rendered.joinToString(" · "))
        }
    }

    /**
     * 一项的代价行：“性能开销（估算）：每键约 +0.3 ms · 内存约 +1 MB”。
     * 每键低于 0.05 ms 且内存低于 1 MB 且无 note 的返回 null（不值得写）。
     */
    fun describe(cost: Cost?, @StringRes label: Int = R.string.perf_cost_line): CostText? {
        cost ?: return null
        val parts = mutableListOf<CostPart>()
        cost.keyMs?.let { ms -> if (ms >= 0.05) parts += CostPart.PerKey(ms) }
        cost.memoryMb?.let { mb -> if (mb >= 1) parts += CostPart.Memory(mb) }
        cost.noteRes?.let { parts += CostPart.Note(it) }
        return parts.takeIf { it.isNotEmpty() }?.let { CostText(label, it) }
    }

    /** 总开销一行；什么都没开返回 null（页面写“没有额外开销”）。 */
    fun describeLoad(load: Load): CostText? {
        if (load.keyMs < 0.05 && load.memoryMb < 1 && load.notes.isEmpty()) return null
        val parts = mutableListOf<CostPart>()
        if (load.keyMs >= 0.05) parts += CostPart.PerKey(load.keyMs)
        if (load.memoryMb >= 1) parts += CostPart.Memory(load.memoryMb)
        parts += load.notes.map { CostPart.Note(it) }
        return CostText(R.string.perf_cost_total_line, parts)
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
