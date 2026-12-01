// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.jobeen.hime.R
import com.jobeen.hime.skin.symbol.SharedPrefsUserSymbolBarStore
import com.jobeen.hime.skin.symbol.UserSymbolBarConfig
import com.jobeen.hime.skin.symbol.UserSymbolBarOps

/**
 * 自定义符号栏设置页（2026-11-12 符号栏重做）：
 *
 * - 无置顶：列表本身就是符号面板左侧竖栏那排符号，没东西可置顶；
 * - 顶部整行输入框（新增符号＋保存）→ 说明 → 符号列表直接排在
 *   背景上（不包卡片），每行左侧 ⋮⋮ 拖动手柄、中间符号、右侧上移／
 *   下移按钮＋垃圾桶；删到空即恢复默认 16 符号（WO30 §3(7)）；
 * - 列表默认 16 符号，不再是空表；拖动排序、删除、新增都即改即存；
 * - 改动在下次打开符号面板时生效（键盘侧每附着重建竖栏）。
 * 拖拽机制与 SchemaSettingsScreen 的 ManageEnabledList 同款
 * （长按后跟手位移、落点按行高取整、拖动时微放大 + 阴影）。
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
        OutlinedTextField(
            shape = MaterialTheme.shapes.medium,
            value = draft,
            onValueChange = { draft = it },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.symbol_bar_add_hint)) },
            trailingIcon = {
                TextButton(
                    onClick = { saveDraft() },
                    enabled = draft.isNotBlank(),
                ) {
                    Text(stringResource(R.string.symbol_bar_save))
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { saveDraft() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(R.string.symbol_bar_list_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = SettingsMetrics.Spacing.gapSmall, top = SettingsMetrics.Spacing.rowGap),
        )
        Spacer(Modifier.height(SettingsMetrics.Spacing.touchSpacing))
        if (config.symbols.isEmpty()) {
            Text(
                text = stringResource(R.string.symbol_bar_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = SettingsMetrics.Spacing.gapSmall, top = SettingsMetrics.Spacing.touchSpacing),
            )
        } else {
            SymbolList(
                symbols = config.symbols,
                onMove = { from, to -> persist(UserSymbolBarOps.move(config, from, to)) },
                onDelete = { index -> persist(UserSymbolBarOps.removeAtOrRestoreDefault(config, index)) },
            )
        }
        Text(
            text = stringResource(R.string.symbol_bar_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = SettingsMetrics.Spacing.gapSmall, top = SettingsMetrics.Spacing.pageMargin),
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

    Column {
        symbols.forEachIndexed { index, symbol ->
            val isDragging = dragState.dragIndex == index

            // 拖拽态视觉（放大 1.02＋阴影 2dp＋跟手偏移）由 ReorderRow 接管；
            // 外层只留手势接线与行高测量。WO30 §3(6)：上下移动按钮保留，
            // 与 onMove 同款 move(index, index±1)。
            Box(
                modifier = Modifier
                    .zIndex(if (isDragging) 1f else 0f)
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
            if (index < symbols.lastIndex) {
                HorizontalDivider()
            }
        }
    }
}

