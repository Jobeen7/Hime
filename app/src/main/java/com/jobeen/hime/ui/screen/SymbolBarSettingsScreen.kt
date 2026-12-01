// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.zIndex
import com.jobeen.hime.R
import com.jobeen.hime.skin.symbol.SharedPrefsUserSymbolBarStore
import com.jobeen.hime.skin.symbol.UserSymbolBarConfig
import com.jobeen.hime.skin.symbol.UserSymbolBarOps
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.RestoreDefaultsRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.TextInputRow
import kotlin.math.abs

/**
 * 自定义符号栏设置页（2026-11-12 符号栏重做；2026-12-01 设计图收尾迁移）：
 *
 * - 内容进 SettingsGroup 分组卡（新增符号／符号列表），行间无分隔线；
 * - 顶部新增符号为 TextInputRow（点完成即保存）；
 * - 列表每行左侧 ⋮⋮ 拖动手柄、中间符号、右侧上移／下移按钮＋垃圾桶；
 *   删到空即恢复默认 16 符号（WO30 §3(7)）；页首“恢复本页默认”回 16 符号；
 * - 列表默认 16 符号，不再是空表；拖动排序、删除、新增都即改即存；
 * - 改动在下次打开符号面板时生效（键盘侧每附着重建竖栏）。
 * 拖拽机制与 SchemaSettingsScreen 的 ManageEnabledList 同款
 * （长按后跟手位移、落点按行高取整、拖动时微放大 + 阴影），
 * 邻项涟漪让位按 Vibe §十.3（偏移 10px × 0.7ⁿ、延迟 24ms × n，
 * 只动 transform，不动布局；减弱动效时只留插入线）。
 */
@Composable
fun SymbolBarSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SharedPrefsUserSymbolBarStore(context) }
    var config by remember { mutableStateOf(store.load()) }
    var draft by remember { mutableStateOf("") }

    fun persist(next: UserSymbolBarConfig) {
        config = next
        store.save(next)
    }

    fun saveDraft() {
        val next = UserSymbolBarOps.add(config, draft)
        if (next != config) {
            persist(next)
            draft = ""
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.symbol_bar_title),
        onBack = onBack,
    ) {
        // 每页首行：恢复本页默认（回 16 个默认符号）。
        GroupCard {
            RestoreDefaultsRow(
                onRestore = { persist(UserSymbolBarOps.defaultConfig()) },
            )
        }
        Spacer(Modifier.height(SettingsMetrics.Spacing.rowIconSize))
        SettingsGroup(title = stringResource(R.string.symbol_bar_add_hint)) {
            // 新增符号：文本输入行（§四.7），输入即改本地草稿，
            // 点完成（Done）即校验保存；非法输入由 add() 静默拒绝。
            TextInputRow(
                title = stringResource(R.string.symbol_bar_add_hint),
                value = draft,
                onValueChange = { draft = it },
                onCommit = { saveDraft() },
            )
        }
        SettingsGroup(title = stringResource(R.string.symbol_bar_list_title)) {
            Text(
                text = stringResource(R.string.symbol_bar_list_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(SettingsMetrics.Spacing.gapSmall))
            if (config.symbols.isEmpty()) {
                Text(
                    text = stringResource(R.string.symbol_bar_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                SymbolList(
                    symbols = config.symbols,
                    onMove = { from, to -> persist(UserSymbolBarOps.move(config, from, to)) },
                    onDelete = { index -> persist(UserSymbolBarOps.removeAtOrRestoreDefault(config, index)) },
                )
            }
        }
        Text(
            text = stringResource(R.string.symbol_bar_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = SettingsMetrics.Spacing.gapSmall),
        )
        Spacer(Modifier.height(SettingsMetrics.Spacing.rowIconSize))
    }
}

/** 符号列表：拖动手柄排序（长按拖动）＋上下移动按钮＋垃圾桶删除。 */
@Composable
private fun SymbolList(
    symbols: List<String>,
    onMove: (fromIndex: Int, toIndex: Int) -> Unit,
    onDelete: (index: Int) -> Unit,
) {
    val dragState = remember { DragReorderState() }
    val reduceMotion = ScreenComponent.isReduceMotionEnabled()
    val density = LocalDensity.current
    val primary = MaterialTheme.colorScheme.primary
    // 插入目标行（拖拽中才有效）：邻项涟漪与插入线都按它算。
    val targetIndex = if (dragState.isDragging) {
        dragState.targetIndex(symbols.size)
    } else {
        -1
    }

    Column {
        symbols.forEachIndexed { index, symbol ->
            val isDragging = dragState.dragIndex == index

            // 拖拽态视觉（放大 1.02＋阴影 2dp＋跟手偏移）由 ReorderRow 接管；
            // 外层只留手势接线与行高测量。WO30 §3(6)：上下移动按钮保留，
            // 与 onMove 同款 move(index, index±1)。
            // 涟漪让位（Vibe §十.3）：邻项按距插入线的行距偏移
            // 10px × 0.7ⁿ、延迟 24ms × n，只动 transform（graphicsLayer），
            // 不动布局；减弱动效时位移为 0，只留插入线。
            val distance = if (targetIndex >= 0) abs(index - targetIndex) else 0
            val rippleTarget = ScreenComponent.reorderRippleOffsetY(
                index = index,
                dragIndex = dragState.dragIndex,
                targetIndex = targetIndex,
                isDragging = dragState.isDragging,
                reduceMotion = reduceMotion,
            )
            val ripple by animateDpAsState(
                targetValue = rippleTarget,
                animationSpec = tween(
                    durationMillis = SettingsMetrics.Motion.stateChangeDurationMs,
                    delayMillis = ScreenComponent.reorderRippleDelayMs(distance),
                ),
                label = "reorderRipple",
            )
            // 插入线画在目标行顶（目标行不是拖拽行本身时）；减弱动效时也留。
            val showInsertionLine = dragState.isDragging &&
                targetIndex == index && index != dragState.dragIndex
            Box(
                modifier = Modifier
                    .zIndex(if (isDragging) 1f else 0f)
                    .then(
                        ScreenComponent.reorderInsertionLineModifier(
                            show = showInsertionLine,
                            atBottom = false,
                            color = primary,
                        ),
                    )
                    .graphicsLayer {
                        translationY = with(density) { ripple.toPx() }
                    }
                    .onGloballyPositioned {
                        if (dragState.itemHeight == 0f) {
                            dragState.itemHeight = it.size.height.toFloat()
                        }
                    }
                    .pointerInput(index) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragState.onDragStart(index) },
                            onDragEnd = {
                                dragState.onDragEnd(symbols.size)?.let { (from, target) ->
                                    onMove(from, target)
                                }
                            },
                            // U-S7：取消同样复位拖拽态，否则被打断的行永久卡在
                            // 放大＋阴影＋偏移态。
                            onDragCancel = { dragState.onDragCancel() },
                            onDrag = { change, amount ->
                                if (!dragState.isDragging) return@detectDragGesturesAfterLongPress
                                change.consume()
                                dragState.onDrag(amount.y)
                            },
                        )
                    },
            ) {
                ScreenComponent.ReorderRow(
                    title = symbol,
                    index = index,
                    count = symbols.size,
                    onMoveUp = { onMove(index, index - 1) },
                    onMoveDown = { onMove(index, index + 1) },
                    onDelete = { onDelete(index) },
                    isDragging = isDragging,
                    insertOffsetPx = if (isDragging) dragState.dragOffset else 0f,
                )
            }
        }
    }
}

