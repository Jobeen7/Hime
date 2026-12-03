// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.key

import kotlin.math.abs

/**
 * 空格滑行移光标的起步判定（C20，纯函数，可 JVM 单测）。
 *
 * 空格键上的横向滑行超过 [START_DP] 且横向占优时进入移光标模式；
 * 未起步的抖动仍是点按/长按，不动光标。起步后抬手不再打出空格，
 * 光标停在滑行终点对应的位置。
 *
 * 门控口径：
 * - [settingOn]：空格滑行开关（设置页“空格滑行移光标”，默认开），
 *   调用方在创建 SpaceCursorDrag 前读一次偏好后传入；关时不起步；
 * - [isIdle]：弹窗等覆盖层出现时不起步；
 * - [ownsSidewaysGesture]：已有手势接管本按压时不起步（空格语音
 *   长按已触发后，拖动归语音，不移光标）；
 * - 组字中不禁滑：滑行走引擎移光标，组字时移的是组字内光标、
 *   非组字时移编辑器光标，两者本来就是同一条移光标通道，
 *   只动光标、不动候选。
 */
object SpaceCursorDragPolicy {

    /** 起步位移：横向滑行超过 14dp 才算有意滑行（严格大于，见下）。 */
    const val START_DP = 14f

    fun starts(
        settingOn: Boolean,
        isIdle: Boolean,
        ownsSidewaysGesture: Boolean,
        dxDp: Float,
        dyDp: Float,
    ): Boolean {
        if (!settingOn || !isIdle || ownsSidewaysGesture) return false
        // 严格大于 14dp：空格本键的起步用严格大于（与“离开空格键
        // 才取消点按”的旧口径一致）；恰好 14dp 仍算抖动。
        return abs(dxDp) > START_DP && abs(dxDp) > abs(dyDp)
    }
}
