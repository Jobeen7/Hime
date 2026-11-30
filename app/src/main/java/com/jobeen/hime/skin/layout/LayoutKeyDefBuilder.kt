// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.layout

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.skin.runtime.KeyActionMapping

/**
 * [LayoutModel] → 运行时 [KeyDef] 行（纯函数，JVM 可单测）。
 *
 * 这就是 F10 计划 §2.1 点名的 `LayoutKeyDefBuilder`：快照的布局
 * 半边经此喂给唯一渲染大脑（[com.jobeen.hime.input.keyboard.impl.GenericLayoutKeyboard]
 * 与出厂同一条 [com.jobeen.hime.input.keyboard.impl.BaseKeyboard] 路径），
 * 不另建渲染引擎。F10 分支并行施工、本分支基线里尚无此类型，
 * 故在此实现；F10 落地自己的同名构建器时以其为准合并（本文件
 * 即合入时的适配点，行为口径以本文件为准：占比不重归一、动作
 * 全量映射、问题记入 issues 不静默丢）。
 *
 * 口径：
 * - 宽度：`widthWeight`（行宽占比）原样进 `percentWidth`，不重
 *   归一——编辑器预览与键盘用同一组占比，所见即所得；行和
 *   < 1.0 的行按键居中（`CHAIN_PACKED` 的既有行为），不拉伸。
 * - 动作：点按／上滑／下滑／左滑／右滑／长按／组合态／大写态／
 *   重复经 [KeyActionMapping.toRuntime] 全量映射；`longPress`
 *   列表只取第 1 个（[KeyDef.Behavior.LongPress] 只容一个动作），
 *   多于 1 个时记 issue（编辑器保存校验会直接拒绝，不静默丢）。
 * - 键 id：[LayoutModel.logicalId]（`layoutId:K-stableId`），与
 *   集合键（左竖栏）的既有探测口径一致。
 * - 单键样式引用／覆盖（`styleRef`／`styleOverrides`）不进本
 *   构建器：键面样式由快照的外观半边（E11 的覆盖层机制）负责，
 *   本构建器只建几何与行为。
 */
object LayoutKeyDefBuilder {

    data class BuildResult(val keyDefs: List<List<KeyDef>>, val issues: List<String>)

    fun build(model: LayoutModel): BuildResult {
        val issues = mutableListOf<String>()
        val rows = model.rows.mapIndexed { rowIdx, row ->
            row.mapIndexed { colIdx, key ->
                buildKey(model.layoutId, key, rowIdx, colIdx, issues)
            }
        }
        return BuildResult(rows, issues)
    }

    private fun buildKey(
        layoutId: String,
        key: LayoutKeyModel,
        rowIdx: Int,
        colIdx: Int,
        issues: MutableList<String>,
    ): KeyDef {
        val where = "第 ${rowIdx + 1} 行第 ${colIdx + 1} 键“${key.label}”"
        val width = key.widthWeight.toFloat()
        val clamped = width.coerceIn(0.01f, 1.0f)
        if (clamped != width) {
            issues += "$where 宽度 $width 不在 (0, 1] 内，已钳制为 $clamped"
        }
        val behaviors = mutableSetOf<KeyDef.Behavior>()
        val tap = key.tap
        if (tap == null) {
            issues += "$where 未设置点按动作，该键只显示不响应"
        } else {
            behaviors += KeyDef.Behavior.Press(
                action = KeyActionMapping.toRuntime(tap),
                preeditAction = key.preeditTap?.let { KeyActionMapping.toRuntime(it) },
                uppercasedAction = key.uppercasedTap?.let { KeyActionMapping.toRuntime(it) },
            )
        }
        val swipe = KeyDef.Behavior.Swipe(
            upAction = key.swipeUp?.let { KeyActionMapping.toRuntime(it) },
            downAction = key.swipeDown?.let { KeyActionMapping.toRuntime(it) },
            leftAction = key.swipeLeft?.let { KeyActionMapping.toRuntime(it) },
            rightAction = key.swipeRight?.let { KeyActionMapping.toRuntime(it) },
            preeditUpAction = key.preeditSwipeUp?.let { KeyActionMapping.toRuntime(it) },
            preeditDownAction = key.preeditSwipeDown?.let { KeyActionMapping.toRuntime(it) },
            preeditLeftAction = key.preeditSwipeLeft?.let { KeyActionMapping.toRuntime(it) },
            preeditRightAction = key.preeditSwipeRight?.let { KeyActionMapping.toRuntime(it) },
        )
        if (swipe.upAction != null || swipe.downAction != null || swipe.leftAction != null ||
            swipe.rightAction != null || swipe.preeditUpAction != null ||
            swipe.preeditDownAction != null || swipe.preeditLeftAction != null ||
            swipe.preeditRightAction != null
        ) {
            behaviors += swipe
        }
        val longPress = key.longPress
        if (!longPress.isNullOrEmpty()) {
            if (longPress.size > 1) {
                issues += "$where 长按动作有 ${longPress.size} 个，只取第 1 个"
            }
            behaviors += KeyDef.Behavior.LongPress(KeyActionMapping.toRuntime(longPress.first()))
        }
        key.repeat?.let { behaviors += KeyDef.Behavior.Repeat(KeyActionMapping.toRuntime(it)) }
        return KeyDef(
            appearance = KeyDef.Appearance.Text(
                displayText = key.label,
                textSize = 20f,
                percentWidth = clamped,
                variant = Variant.Normal,
                rowSpan = key.rowSpan.coerceAtLeast(1),
                alignSpanEnd = key.alignSpanEnd,
                spanCol = key.spanCol,
                spanColEnd = key.spanColEnd,
            ),
            behaviors = behaviors,
            id = LayoutModel.logicalId(layoutId, key.stableId),
        )
    }
}
