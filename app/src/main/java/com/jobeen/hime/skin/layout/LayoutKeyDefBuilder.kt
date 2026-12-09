// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.layout

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.skin.runtime.KeyActionMapping

/**
 * 布局模型 → 运行时键定义（F10 快照的唯一键盘接线）：
 * `LayoutModel` → `List<List<KeyDef>>` → 通用布局键盘，与出厂布局同一条
 * `BaseKeyboard` 渲染/手势路径。纯函数，可 JVM 单测（KeyDef 本身无 Android 依赖，
 * 但 [KeyActionMapping.toRuntime] 内的动作映射亦为纯逻辑）。
 *
 * 口径：
 * - 宽度：行内按原始 widthWeight 归一（比例只在构建期算，永不回写）；
 * - 动作：tap/swipe/longPress/repeat/preedit/uppercased 经 [KeyActionMapping]；
 *   映射失败（白名单缺值等）的槽位跳过，tap 失败时回落 Text(label)；
 * - 副标：有 secondaryLabel 时走 AltText 外观，否则 Text；
 * - 变体：回车 Accent、其余命令键 Alternative、文本键 Normal；
 *   功能键一期显示文字标签（来源文件的友好名），不用图标键面；
 * - 单键样式引用/覆盖原样写到 KeyDef 的皮肤槽位（渲染侧覆写装配消费）。
 */
object LayoutKeyDefBuilder {

    fun toKeyDefs(model: LayoutModel): List<List<KeyDef>> {
        return model.rows.map { row ->
            val sum = row.sumOf { it.widthWeight.coerceAtLeast(0.1) }.takeIf { it > 0 } ?: 1.0
            row.map { key ->
                val width = (key.widthWeight.coerceAtLeast(0.1) / sum).toFloat()
                    .coerceIn(0.05f, 0.95f)
                buildKey(model.layoutId, key, width)
            }
        }.filter { it.isNotEmpty() }
    }

    private fun buildKey(layoutId: String, key: LayoutKeyModel, percentWidth: Float): KeyDef {
        val id = LayoutModel.logicalId(layoutId, key.stableId)
        val tapAction = key.tap?.let { toRuntimeOrNull(it) }
            ?: KeyboardAction.KeySequenceAction(key.label)
        val variant = when (val tap = key.tap) {
            is SkinAction.Command -> when (tap.action) {
                WhitelistAction.ENTER -> KeyDef.Appearance.Variant.Accent
                else -> KeyDef.Appearance.Variant.Alternative
            }
            else -> KeyDef.Appearance.Variant.Normal
        }
        val appearance: KeyDef.Appearance = if (key.secondaryLabel != null) {
            KeyDef.Appearance.AltText(
                displayText = key.label,
                altText = key.secondaryLabel,
                textSize = 20f,
                percentWidth = percentWidth,
                variant = variant,
                rowSpan = key.rowSpan,
                alignSpanEnd = key.alignSpanEnd,
                spanCol = key.spanCol,
                spanColEnd = key.spanColEnd,
            )
        } else {
            KeyDef.Appearance.Text(
                displayText = key.label,
                textSize = 20f,
                percentWidth = percentWidth,
                variant = variant,
                rowSpan = key.rowSpan,
                alignSpanEnd = key.alignSpanEnd,
                spanCol = key.spanCol,
                spanColEnd = key.spanColEnd,
            )
        }
        val behaviors = mutableSetOf<KeyDef.Behavior>()
        behaviors += KeyDef.Behavior.Press(
            action = tapAction,
            preeditAction = key.preeditTap?.let { toRuntimeOrNull(it) },
            uppercasedAction = key.uppercasedTap?.let { toRuntimeOrNull(it) },
        )
        val swipeUp = key.swipeUp?.let { toRuntimeOrNull(it) }
        val swipeDown = key.swipeDown?.let { toRuntimeOrNull(it) }
        val swipeLeft = key.swipeLeft?.let { toRuntimeOrNull(it) }
        val swipeRight = key.swipeRight?.let { toRuntimeOrNull(it) }
            // E01 上屏回退：点按为退格的键未显式配右滑时，默认右滑
            // 回退最近一笔上屏（与出厂退格键同款）；显式配置优先。
            ?: if (tapAction is KeyboardAction.BackspaceAction) {
                KeyboardAction.CommitRollbackAction
            } else {
                null
            }
        if (swipeUp != null || swipeDown != null || swipeLeft != null || swipeRight != null) {
            behaviors += KeyDef.Behavior.Swipe(
                upAction = swipeUp,
                downAction = swipeDown,
                leftAction = swipeLeft,
                rightAction = swipeRight,
                preeditUpAction = key.preeditSwipeUp?.let { toRuntimeOrNull(it) },
                preeditDownAction = key.preeditSwipeDown?.let { toRuntimeOrNull(it) },
                preeditLeftAction = key.preeditSwipeLeft?.let { toRuntimeOrNull(it) },
                preeditRightAction = key.preeditSwipeRight?.let { toRuntimeOrNull(it) },
            )
        }
        val longPress = key.longPress
            ?.mapNotNull { toRuntimeOrNull(it) }
            ?.takeIf { it.isNotEmpty() }
        if (longPress != null) {
            val action = if (longPress.size == 1) longPress[0]
                else KeyboardAction.CombineAction(longPress)
            behaviors += KeyDef.Behavior.LongPress(action)
        }
        // 退格长按重复删除缺省：点按为退格且未显式配 repeat 时补 Repeat，
        // 与出厂退格键同款；显式 repeat 优先（见下行）。与右滑回退
        // 缺省（E01）同模式：一处修，全部布局源同效。
        if (key.repeat == null && tapAction is KeyboardAction.BackspaceAction) {
            behaviors += KeyDef.Behavior.Repeat(tapAction)
        }
        key.repeat?.let { toRuntimeOrNull(it) }?.let { behaviors += KeyDef.Behavior.Repeat(it) }
        // C20 空格滑行移光标：点按为空格的键（与出厂空格同款）
        // 挂滑行移光标行为，走 BaseKeyboard 与出厂空格同一条手势路径。
        if (tapAction is KeyboardAction.SpaceAction) {
            behaviors += KeyDef.Behavior.SwipeMoveCursor
        }
        val def = KeyDef(appearance = appearance, behaviors = behaviors, id = id)
        def.skinStyleRef = key.styleRef
        def.skinStyleOverrides = key.styleOverrides?.entries
            ?.associate { (role, value) -> role.jsonName to value }
        return def
    }

    /** 动作映射失败返回 null（调用方跳过该槽位，tap 槽回落文本键）。 */
    private fun toRuntimeOrNull(action: SkinAction): KeyboardAction? =
        runCatching { KeyActionMapping.toRuntime(action) }.getOrNull()
}
