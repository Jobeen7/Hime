// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.input.panel.CandidateGestureExecutor
import com.jobeen.hime.input.panel.FloatingCandidatePolicy
import com.jobeen.hime.input.panel.FloatingCandidateWindow

/**
 * D8：F08 浮动候选接线（自 MergeWiring 抽出，行为不变）——
 * 浮动候选帧／手势判定／手势执行／拖动／降权重排的纯函数组，
 * 全部经 FLOATING 门控（关时返回空帧／NONE／无动作／原序）。
 * 真浮动候选视图尚未接线，保持 PREVIEW，不得宣称已上屏。
 */

/**
 * F08 浮动候选帧（门控默认关）：经 FloatingCandidatePolicy 计算跟随光标的
 * 浮动框（参数化几何，无硬编码演示尺寸）；关时返回 0 帧。真浮动候选
 * 视图尚未接线，保持 PREVIEW，不得宣称已上屏。
 */
fun floatingCandidateFrame(
    x: Int, y: Int, w: Int, h: Int, screenW: Int, screenH: Int, above: Boolean = true,
): FloatingCandidatePolicy.Frame = MergeFeatureGate.runIfEnabled(
    MergeFeatureGate.Feature.FLOATING,
    FloatingCandidatePolicy.Frame(0, 0, 0, 0),
) {
    FloatingCandidatePolicy.floatingFrame(x, y, w, h, screenW, screenH, above)
}

/** F08 候选手势意图（纯判定，门控默认关）：关时恒 NONE，不产生手势。 */
fun floatingCandidateGesture(
    dx: Int, dy: Int, durationMs: Long, isLongPress: Boolean, candidateCount: Int,
): FloatingCandidatePolicy.Gesture = MergeFeatureGate.runIfEnabled(
    MergeFeatureGate.Feature.FLOATING,
    FloatingCandidatePolicy.Gesture.NONE,
) {
    FloatingCandidatePolicy.gestureOf(dx, dy, durationMs, isLongPress, candidateCount)
}

/** F08 手势执行结果（纯数据）：commitIndex = -1 为无上屏，demoteText 为待降权候选。 */
data class GestureAction(val commitIndex: Int, val demoteText: String?)

/**
 * F08 候选手势执行（门控默认关）：把判定结果变成候选管线可执行的
 * 动作；关时恒无动作。降权只返回待降权文本，落盘由
 * [demoteCandidatePersisted] 负责；上屏由调用方按 commitIndex 执行。
 */
fun floatingCandidateGestureAction(
    gesture: FloatingCandidatePolicy.Gesture,
    candidates: List<String>,
    focusedIndex: Int = -1,
): GestureAction = MergeFeatureGate.runIfEnabled(
    MergeFeatureGate.Feature.FLOATING,
    GestureAction(-1, null),
) {
    when (val out = CandidateGestureExecutor.execute(gesture, candidates, focusedIndex)) {
        is CandidateGestureExecutor.Outcome.Commit -> GestureAction(out.index, null)
        is CandidateGestureExecutor.Outcome.Demote -> GestureAction(-1, out.text)
        CandidateGestureExecutor.Outcome.None -> GestureAction(-1, null)
    }
}

/**
 * F08 浮动候选窗拖动（门控默认关）：当前帧 + 手指位移 → 钳制进屏的新帧；
 * 关时返回 null。起拖阈值（8px）在 [FloatingCandidateWindow] 内，
 * 小位移返回原帧（本次点击仍可成立）。
 */
fun floatingCandidateDrag(
    frame: FloatingCandidatePolicy.Frame,
    dx: Int, dy: Int, screenW: Int, screenH: Int,
): FloatingCandidatePolicy.Frame? = MergeFeatureGate.runIfEnabled(
    MergeFeatureGate.Feature.FLOATING,
    null,
) {
    val window = FloatingCandidateWindow()
    window.apply(FloatingCandidateWindow.Action.Show(frame))
    window.dragBy(dx, dy, screenW, screenH)
}

/**
 * F08 降权后候选排序（门控默认关）：关时返回原序。降权计数由调用方
 * 以 [CandidateWeightStore] 编码传入，不在本函数内读写偏好。
 */
fun floatingCandidateReordered(
    candidates: List<String>,
    demotedEncoded: String,
): List<String> = MergeFeatureGate.runIfEnabled(
    MergeFeatureGate.Feature.FLOATING,
    candidates,
) {
    CandidateGestureExecutor.applyDemotions(candidates, CandidateWeightStore.decode(demotedEncoded))
}

/** F08 常用句学习开关（偏好，默认关）。 */
