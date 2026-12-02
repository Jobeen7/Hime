// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.panel

/**
 * F08 候选手势执行（纯函数）：把 [FloatingCandidatePolicy.gestureOf] 的
 * 判定结果变成候选管线可执行的动作。判定与执行分离：判定只看位移与
 * 时长，执行只看判定结果与候选列表；具体上屏由候选管线执行，本
 * 对象不碰引擎、不碰视图。
 *
 * 口径见 docs/f08-candidate-gesture-spec.md §2。
 */
object CandidateGestureExecutor {

    /** 执行结果：上屏某一下标、降权某一候选、无动作。 */
    sealed class Outcome {
        data class Commit(val index: Int) : Outcome()
        data class Demote(val text: String) : Outcome()
        data object None : Outcome()
    }

    /**
     * 执行手势。focusedIndex 为当前焦点候选下标（-1 = 无焦点，走首候选）；
     * 越界焦点同样回落首候选。空候选一律 [Outcome.None]。
     */
    fun execute(
        gesture: FloatingCandidatePolicy.Gesture,
        candidates: List<String>,
        focusedIndex: Int = -1,
    ): Outcome {
        if (candidates.isEmpty()) return Outcome.None
        val focus = if (focusedIndex in candidates.indices) focusedIndex else 0
        return when (gesture) {
            FloatingCandidatePolicy.Gesture.PRESS_FIRST -> Outcome.Commit(0)
            FloatingCandidatePolicy.Gesture.PRESS_LAST -> Outcome.Commit(candidates.lastIndex)
            FloatingCandidatePolicy.Gesture.SELECT -> Outcome.Commit(focus)
            FloatingCandidatePolicy.Gesture.LOWER_WEIGHT -> Outcome.Demote(candidates[focus])
            FloatingCandidatePolicy.Gesture.NONE -> Outcome.None
        }
    }

    /**
     * F01 字卡冲突规则：浮动候选窗激活时，长按走 F08 上屏（字卡不弹）；
     * 窗口收起/停靠态长按仍走 F01 字卡。同一手势不能有两个结果，
     * 浮动窗是显式模式，模式内 F08 优先。
     */
    fun longPressCommits(floatingActive: Boolean): Boolean = floatingActive

    /**
     * 降权排序：降权计数 > 0 的候选后移，未降权的保持原相对顺序，
     * 同组内同样保持原相对顺序（稳定排序）。降权不是删除，
     * 候选仍在列表内。
     */
    fun applyDemotions(candidates: List<String>, demotions: Map<String, Int>): List<String> {
        if (demotions.isEmpty()) return candidates
        val indexed = candidates.withIndex()
        return indexed.sortedWith(
            compareBy({ (demotions[it.value] ?: 0) > 0 }, { it.index }),
        ).map { it.value }
    }
}
