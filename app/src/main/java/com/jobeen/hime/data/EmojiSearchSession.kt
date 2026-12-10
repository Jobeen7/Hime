// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data

/**
 * §3.1-2 表情搜索：搜索态 + 输入路由 + 最近使用（纯函数层）。
 *
 * 输入承载方式（按 Hime 窗口模型定，见施工报告）：复用当前文字键盘。
 * 表情板点搜索行 → 会话激活 → 回主键盘打字（拼音可用）；引擎提交
 * 经 `KeyboardWindow.interceptCommit` 截获进查询，退格经
 * `KeyActionHandler` 截获；回板后结果网格呈现查询命中。结果不在
 * 打字时同步显示——窗口层无结果条位置，加条子是另一项工作。
 * 不抄内嵌整把文字键盘 + 窗口增高，不抄 RecyclerView 网格。
 */

/** 搜索态：查询文本 + 是否正在捕获键盘输入（两个状态分开记）。 */
data class EmojiSearchState(val query: String = "", val active: Boolean = false)

/**
 * 输入路由纯函数（Hime 实际接线点只有提交与退格两处，见下）：
 * 字符键不经过搜索层——按键先交引擎组字，组字完成后的提交文本才
 * 到 [applyCommit]；组字中的退格归引擎（[applyBackspace] 看
 * `isComposing`）。修饰键组合、方向键、物理按键事件同样不经过
 * 搜索层，故此处不另设按键分发表——结构上即不接管。
 */
object EmojiSearchRouting {

    /**
     * 引擎提交截获：未激活 → 不消费（false，照常上屏）；
     * 激活时：纯换行文本 = 回车退出捕获（查询保留）；查询非空时返回
     * true 吞掉换行，查询为空时返回 false 放行（换行照常上屏，F5）；
     * 其余文本剥离换行后追加到查询尾，返回 true。
     */
    fun applyCommit(state: EmojiSearchState, text: String): Pair<EmojiSearchState, Boolean> {
        if (!state.active) return state to false
        val clean = text.replace("\n", "").replace("\r", "")
        if (clean.isEmpty()) {
            // F5：空查询回车退出捕获并放行，不丢换行（与退格同口径）；
            // 查询非空时仍吞掉换行（旧行为：回车只退出、不上屏）。
            return state.copy(active = false) to state.query.isNotEmpty()
        }
        return state.copy(query = state.query + clean) to true
    }

    /**
     * 退格截获：未激活或组字中 → 不消费（false，归引擎）；
     * 其余一律截获：查询非空时按码点删末尾一字（代理对一起删），
     * 查询已空时退出捕获并放行（F5：首下只退出、不删字，第二下
     * 恢复正常删字；旧行为是吞掉，主键盘上无退出路径）。
     */
    fun applyBackspace(state: EmojiSearchState, isComposing: Boolean): Pair<EmojiSearchState, Boolean> {
        if (!state.active || isComposing) return state to false
        if (state.query.isEmpty()) return state.copy(active = false) to false
        val q = state.query
        val drop = if (q.length >= 2 && q[q.length - 1].isLowSurrogate() &&
            q[q.length - 2].isHighSurrogate()
        ) 2 else 1
        return state.copy(query = q.dropLast(drop)) to true
    }
}

/** 最近使用：进程内搜索态（单例，供表情板与截获接线共享）。 */
object EmojiSearchSession {

    /** 最近容量：列数 5 × 10 行（与来源仓 RecentlyUsed 容量同口径）。 */
    const val RECENT_MAX = 50

    /** 一屏容量：5 列 × 5 行视口；最近不满一屏时笑脸段补满。 */
    const val VIEWPORT_CAPACITY = 25

    @Volatile
    var state: EmojiSearchState = EmojiSearchState()

    val query: String get() = state.query
    val active: Boolean get() = state.active

    /** 激活捕获（点搜索行后回主键盘打字）。 */
    fun activate() {
        state = state.copy(active = true)
    }

    /** 退出捕获，查询保留（回板仍显示结果；点选上屏后也走这里）。 */
    fun deactivateCapture() {
        state = state.copy(active = false)
    }

    /** 清空查询并退出捕获（切分类、点 × 时走这里，恢复分组浏览）。 */
    fun clear() {
        state = EmojiSearchState()
    }

    /** 提交截获接线（`KeyboardWindow.interceptCommit` 调）。 */
    fun consumeCommit(text: String): Boolean {
        val (next, consumed) = EmojiSearchRouting.applyCommit(state, text)
        state = next
        return consumed
    }

    /** 退格截获接线（`KeyActionHandler` 调）。 */
    fun handleBackspace(isComposing: Boolean): Boolean {
        val (next, consumed) = EmojiSearchRouting.applyBackspace(state, isComposing)
        state = next
        return consumed
    }
}

/**
 * 最近使用纯函数：新项置顶、去重、截断到 [EmojiSearchSession.RECENT_MAX]。
 * 存储层（`EmojiRecentStore`）只做读写，不另算。
 */
fun recordRecent(
    recent: List<String>,
    emoji: String,
    max: Int = EmojiSearchSession.RECENT_MAX,
): List<String> = (listOf(emoji) + recent.filter { it != emoji }).take(max)

/**
 * 最近使用分段（照来源仓 `buildEmojiRecentSections` 语义改写）：
 * 最近为空 → 只显示笑脸段前一屏；最近满一屏 → 不显示笑脸段；
 * 最近不满一屏 → 最近 + 笑脸补满一屏。最近超一屏时全留（板内
 * 连续滚动），仍不显示笑脸段。
 */
fun buildRecentSections(
    recent: List<String>,
    smiley: List<String>,
    capacity: Int = EmojiSearchSession.VIEWPORT_CAPACITY,
): List<String> {
    if (recent.isEmpty()) return smiley.take(capacity)
    if (recent.size >= capacity) return recent
    return recent + smiley.take(capacity - recent.size)
}
