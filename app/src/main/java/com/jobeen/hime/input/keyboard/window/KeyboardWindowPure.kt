// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import com.jobeen.hime.engine.data.EngineMessage

/**
 * D8：键盘窗口纯函数（自 KeyboardWindowView 抽出，行为不变）——
 * 与视图／状态无关的纯决议：内嵌组字拼接、追加页版本放行、
 * 键盘高度百分比决议。调用方只负责取值，方向与回退口径全在此。
 */

/**
 * 内嵌输入模式：组字串直送应用输入框的纯函数（供 JVM 测试）。
 * 把多段组字拼成一串（与药丸显示的拼接口径一致）；直送时恒调
 * setComposingText（空串即清组字区，绝不用 finishComposingText——
 * 后者在部分编辑器里是把组字提交为正文，删空组字时会误上屏）。
 * 只传纯文本，不带任何视觉 span，编辑器按自身默认渲染；
 * IC 调用与药丸显隐本身走真机验证。
 */
internal fun inlinePreeditJoined(
    items: List<EngineMessage.DynamicPreedit.DynamicPreeditItem>,
): String = items.joinToString("") { it.text }

/**
 * 追加页版本号放行判定（纯函数，可单测；I-S2）：追加页 revision
 * 与已应用首屏同源（引擎侧批次号＝首屏 requestId）。
 * - revision 0（未版本化合成帧）恒放行；
 * - 尚未应用任何版本化首屏（lastApplied < 0）时版本化追加页无处可合，丢弃；
 * - 版本号与已应用首屏不等（迟到旧页）丢弃；相等才合入。
 */
internal fun shouldApplyCandidateAppend(revision: Long, lastAppliedRevision: Long): Boolean =
    revision <= 0L || (lastAppliedRevision >= 0L && revision == lastAppliedRevision)

/**
 * 键盘高度百分比决议（纯函数，可单测）：
 * 布局专用 > 皮肤横屏专属（仅横屏） > 皮肤通用 > App 竖/横屏设置。
 * 调用方只负责取值，方向与回退口径全在此。
 * M-R5：出口按方向钳制（竖屏 20–50、横屏 20–70，与 App 滑杆域
 * 上限同口径）：条区/内边距在键盘面之外叠加，竖屏值放行到 97
 * 会让整卡超屏、底行被截（已落盘旧转换包真机实证）；解析侧
 * 自愈见 KeyboardHeightTiers.healTier，本出口是最后一道钳制。
 */
internal fun resolveHeightPercent(
    layoutPercent: Int?,
    skinPercent: Int?,
    skinLandscapePercent: Int?,
    isLandscape: Boolean,
    appPortraitPercent: Int,
    appLandscapePercent: Int,
): Int = (
    layoutPercent
        ?: (if (isLandscape) skinLandscapePercent ?: skinPercent else skinPercent)
        ?: (if (isLandscape) appLandscapePercent else appPortraitPercent)
    ).coerceIn(20, if (isLandscape) 70 else 50)
