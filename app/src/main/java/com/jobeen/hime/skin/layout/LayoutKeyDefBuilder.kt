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
 * - 宽度：分数宽度原样传递，旧的相对权重（行和 > 1）才归一；
 *   BaseKeyboard 为跨行键预留绝对宽度，再缩放其余行内键。
 *   不能把每行剩余的分数再次归一，也不能把窄于 10% 的键抬到
 *   10%，否则后续行的跨行键和窄占位格会改变来源布局的比例。
 * - 侧栏项：FMT-m23②核实：toSidePanelDefs 的 percentWidth 0.5f 在侧栏
 *   渲染路径不被消费（SidePanelRender.toItem 只读 label/textSize/
 *   textStyle/textColor/action，竖向列表无单项宽度概念），模型
 *   widthWeight 在此无映射目标；textSize 15f 是侧栏字号，走同一
 *   toItem 通道，故两处硬编码保留不改。
 * - 动作：tap/swipe/longPress/repeat/preedit/uppercased 经 [KeyActionMapping]；
 *   映射失败（白名单缺值等）的槽位跳过，tap 失败时回落 Text(label)；
 * - 副标：有 secondaryLabel 时走 AltText 外观，否则 Text；
 * - 变体：回车 Accent、其余命令键 Alternative、文本键 Normal；
 *   功能键一期显示文字标签（来源文件的友好名），不用图标键面；
 * - 单键样式引用/覆盖原样写到 KeyDef 的皮肤槽位（渲染侧覆写装配消费）。
 */
object LayoutKeyDefBuilder {

    /** aux_bar 占位键的 stableId（行内无此键，BaseKeyboard 按 SidePannel 外观建侧栏视图）。 */
    const val AUX_BAR_STABLE_ID = "auxBar"

    const val MAX_ROWS = 64
    const val MAX_KEYS_TOTAL = 1024
    const val MAX_KEYS_PER_ROW = 128
    const val MAX_AUX_KEYS = 64
    const val MAX_LONG_PRESS = 16

    fun toKeyDefs(
        model: LayoutModel,
        state: com.jobeen.hime.skin.runtime.InputStateSnapshot =
            com.jobeen.hime.skin.runtime.InputStateSnapshot(),
    ): List<List<KeyDef>> {
        var remaining = MAX_KEYS_TOTAL
        val rows = model.rows.take(MAX_ROWS).mapNotNull { rawRow ->
            if (remaining <= 0) return@mapNotNull null
            val row = rawRow.take(minOf(MAX_KEYS_PER_ROW, remaining))
            remaining -= row.size
            val weights = row.map { key ->
                val raw = if (state.splitActive) key.splitWidthWeight ?: key.widthWeight else key.widthWeight
                raw.takeIf { it.isFinite() && it > 0.0 } ?: 0.1
            }
            val divisor = weights.sum().coerceAtLeast(1.0)
            row.mapIndexed { index, key ->
                val width = (weights[index] / divisor).toFloat().coerceIn(0.001f, 1f)
                buildKey(model.layoutId, key, width, state)
            }
        }.filter { it.isNotEmpty() }
        // aux_bar 左侧栏（14 键）：首行首位补一个 SidePannel 占位键——
        // 宽 = sizePercent、跨全部行、列首（spanCol 缺省＋alignSpanEnd=false
        // 即左列，见 BaseKeyboard.spacerCol）；BaseKeyboard 按行链口径
        // 每行预留该列宽、主行键等比缩进，项由 toSidePanelDefs 另行喂栏。
        // 无栏的布局原样返回（占位键不进 rows、不占 keyCount）。
        val bar = model.auxBar ?: return rows
        if (rows.isEmpty()) return rows
        val placeholder = KeyDef(
            appearance = KeyDef.Appearance.SidePannel(
                rowSpan = rows.size,
                visableRow = 4,
                percentWidth = (bar.sizePercent / 100.0).toFloat().coerceIn(0.05f, 0.3f),
                variant = KeyDef.Appearance.Variant.Alternative,
                margin = false,
            ),
            behaviors = emptySet(),
            id = LayoutModel.logicalId(model.layoutId, AUX_BAR_STABLE_ID),
        )
        return rows.mapIndexed { index, row ->
            if (index == 0) listOf(placeholder) + row else row
        }
    }

    /**
     * aux_bar → 侧栏项定义（与 SymbolKeyboard.buildSidePanelItemDefs 同口径：
     * Text 外观＋点按上屏；SidePanelKeyView 只认 Text 外观）。
     * 文本键直提（CommitAction，与出厂侧栏符号同款）；命令键走同一动作
     * 映射（NONE 等映为空操作，与包内空操作键同口径）；映射失败的键跳过，
     * 不冒充上屏。无栏返回空表。
     */
    fun toSidePanelDefs(model: LayoutModel): List<KeyDef> {
        val bar = model.auxBar ?: return emptyList()
        return bar.keys.take(MAX_AUX_KEYS).mapNotNull { key ->
            val pressAction = when (val tap = key.tap) {
                is SkinAction.Text -> KeyboardAction.CommitAction(tap.value)
                null -> KeyboardAction.CommitAction(key.label)
                else -> toRuntimeOrNull(tap) ?: return@mapNotNull null
            }
            KeyDef(
                appearance = KeyDef.Appearance.Text(
                    displayText = key.label,
                    textSize = 15f,
                    percentWidth = 0.5f,
                    margin = false,
                    variant = KeyDef.Appearance.Variant.Alternative,
                ),
                behaviors = setOf(KeyDef.Behavior.Press(pressAction)),
                id = LayoutModel.logicalId(model.layoutId, key.stableId),
            )
        }
    }

    private fun buildKey(
        layoutId: String,
        key: LayoutKeyModel,
        percentWidth: Float,
        state: com.jobeen.hime.skin.runtime.InputStateSnapshot =
            com.jobeen.hime.skin.runtime.InputStateSnapshot(),
    ): KeyDef {
        val id = LayoutModel.logicalId(layoutId, key.stableId)
        // 符号集合键（九键/数字左竖栏，空标签跨行占位）：建成侧栏
        // 外观，通用布局键盘按 stableId 识别模式并喂符号项；此前
        // 落到空文字键，整列空白（真机 .29 截图左侧金色空列）。
        if (key.stableId == KeyActionMapping.T9_SYMBOLS_COLLECTION_STABLE_ID ||
            key.stableId == KeyActionMapping.NUMERIC_SYMBOLS_COLLECTION_STABLE_ID
        ) {
            return KeyDef(
                appearance = KeyDef.Appearance.SidePannel(
                    rowSpan = key.rowSpan.coerceAtLeast(1),
                    visableRow = 4,
                    percentWidth = percentWidth,
                    variant = KeyDef.Appearance.Variant.Alternative,
                ),
                behaviors = emptySet(),
                id = id,
            )
        }
        val tapAction = key.tap?.let { toRuntimeOrNull(it) }
            ?: KeyboardAction.KeySequenceAction(key.label)
        val variant = when (val tap = key.tap) {
            is SkinAction.Command -> when (tap.action) {
                WhitelistAction.ENTER -> KeyDef.Appearance.Variant.Accent
                else -> KeyDef.Appearance.Variant.Alternative
            }
            else -> KeyDef.Appearance.Variant.Normal
        }
        // 按状态 variants（补缺批）：末匹配胜覆盖 label/样式，
        // 无命中与旧行为逐值一致。
        val (variantOverrides, variantLabel) =
            com.jobeen.hime.skin.runtime.KeyVariant.apply(
                key.variants, state, key.styleOverrides, key.label,
            )
        val appearance: KeyDef.Appearance = if (key.secondaryLabel != null) {
            KeyDef.Appearance.AltText(
                displayText = variantLabel,
                altText = key.secondaryLabel,
                textSize = 20f,
                percentWidth = percentWidth,
                variant = variant,
                rowSpan = key.rowSpan,
                alignSpanEnd = key.alignSpanEnd,
                spanCol = key.spanCol,
                spanColEnd = key.spanColEnd,
                spanStart = key.spanStart?.toFloat(),
            ).also { it.skinAltTextFromSkin = true }
        } else {
            KeyDef.Appearance.Text(
                displayText = variantLabel,
                textSize = 20f,
                percentWidth = percentWidth,
                variant = variant,
                rowSpan = key.rowSpan,
                alignSpanEnd = key.alignSpanEnd,
                spanCol = key.spanCol,
                spanColEnd = key.spanColEnd,
                spanStart = key.spanStart?.toFloat(),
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
        val longPress = key.longPress?.take(MAX_LONG_PRESS)
            ?.mapNotNull { toRuntimeOrNull(it) }
            ?.takeIf { it.isNotEmpty() }
        if (longPress != null) {
            val action = if (longPress.size == 1) longPress[0]
                else KeyboardAction.CombineAction(longPress)
            behaviors += KeyDef.Behavior.LongPress(action)
        }
        // 退格长按重复删除缺省：点按为退格时补 Repeat，与出厂退格键同款；
        // 显式 repeat 映射成功时用显式值。FMT-m23③：repeat 在位但映射
        // 失败时同样回落默认 Repeat——“在位但坏”不应比“缺失”更差。
        val repeatAction = key.repeat?.let { toRuntimeOrNull(it) }
        if (repeatAction != null) {
            behaviors += KeyDef.Behavior.Repeat(repeatAction)
        } else if (tapAction is KeyboardAction.BackspaceAction) {
            behaviors += KeyDef.Behavior.Repeat(tapAction)
        }
        // C20 空格滑行移光标：点按为空格的键（与出厂空格同款）
        // 挂滑行移光标行为，走 BaseKeyboard 与出厂空格同一条手势路径。
        if (tapAction is KeyboardAction.SpaceAction) {
            behaviors += KeyDef.Behavior.SwipeMoveCursor
        }
        val def = KeyDef(appearance = appearance, behaviors = behaviors, id = id)
        def.skinIconSlot = key.iconSlot
        def.skinStyleRef = key.styleRef
        def.skinStyleOverrides = variantOverrides?.entries
            ?.associate { (role, value) -> role.jsonName to value }
        return def
    }

    /** 动作映射失败返回 null（调用方跳过该槽位，tap 槽回落文本键）。 */
    private fun toRuntimeOrNull(action: SkinAction): KeyboardAction? =
        runCatching { KeyActionMapping.toRuntime(action) }.getOrNull()
}
