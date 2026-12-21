// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.skin.symbol.SharedPrefsUserSymbolBarStore
import com.jobeen.hime.skin.symbol.SymbolBarKind
import com.jobeen.hime.skin.symbol.UserSymbolBarConfig
import com.jobeen.hime.skin.symbol.UserSymbolBarOps
import com.jobeen.hime.ui.theme.prism.PrismHairline
import com.jobeen.hime.ui.theme.prism.PrismIconButton
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import kotlin.math.roundToInt

/**
 * 自定义符号栏编辑页（按外部皮肤「符号编辑器」屏重画）：
 * 右上「新增」「保存」两枚强调色药丸按钮；玻璃卡内每行＝强调色勾选图标＋
 * 深色输入框＋红色垃圾桶；长按整行仍可拖动排序。
 */
@Composable
fun SymbolBarSettingsScreen(onBack: () -> Unit, kind: SymbolBarKind = SymbolBarKind.T9) {
    val context = LocalContext.current
    val defaults = UserSymbolBarOps.defaultsFor(kind)
    val store = remember(kind) { SharedPrefsUserSymbolBarStore.storeFor(context, kind) }
    var config by remember(kind) { mutableStateOf(store.load()) }
    var rows by remember(kind) { mutableStateOf(config.symbols) }

    fun persist(next: UserSymbolBarConfig) {
        config = next
        rows = next.symbols
        store.save(next)
    }

    SettingsPageScaffold(
        title = stringResource(
            if (kind == SymbolBarKind.NUMBER) R.string.symbol_bar_number_title
            else R.string.symbol_bar_t9_title,
        ),
        onBack = onBack,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HcPillAction(
                text = stringResource(R.string.input_behavior_add),
                icon = Icons.Filled.Add,
                onClick = { rows = rows + "" },
            )
            HcPillAction(
                text = stringResource(R.string.input_behavior_save),
                icon = Icons.Filled.Check,
                onClick = {
                    val cleaned = rows.map { it.trim() }.filter { it.isNotEmpty() }
                    val next = if (cleaned.isEmpty()) {
                        UserSymbolBarConfig(symbols = defaults)
                    } else {
                        UserSymbolBarConfig(symbols = cleaned.take(UserSymbolBarOps.MAX_SYMBOLS))
                    }
                    persist(next)
                },
            )
        }
        Spacer(Modifier.height(10.dp))
        HcCard {
            if (rows.isEmpty()) {
                Text(
                    text = stringResource(R.string.symbol_bar_empty),
                    style = prismType.footnote,
                    color = prismColors.secondaryLabel,
                    modifier = Modifier.padding(vertical = 10.dp),
                )
            } else {
                val dragState = remember { DragReorderState() }
                Column {
                    rows.forEachIndexed { index, symbol ->
                        val isDragging = dragState.dragIndex == index
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(0, if (isDragging) dragState.dragOffset.roundToInt() else 0) }
                                .onGloballyPositioned {
                                    if (dragState.itemHeight == 0f) {
                                        dragState.itemHeight = it.size.height.toFloat()
                                    }
                                }
                                .pointerInput(index, rows.size) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { dragState.onDragStart(index) },
                                        onDragEnd = {
                                            dragState.onDragEnd(rows.size)?.let { (from, target) ->
                                                val next = rows.toMutableList()
                                                val moved = next.removeAt(from)
                                                next.add(target, moved)
                                                rows = next
                                            }
                                        },
                                        onDragCancel = { dragState.onDragCancel() },
                                        onDrag = { change, amount ->
                                            if (!dragState.isDragging) return@detectDragGesturesAfterLongPress
                                            change.consume()
                                            dragState.onDrag(amount.y)
                                        },
                                    )
                                },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().height(54.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckBox,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.size(12.dp))
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .background(
                                            prismColors.label.copy(alpha = 0.08f),
                                            RoundedCornerShape(8.dp),
                                        )
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    BasicTextField(
                                        value = symbol,
                                        onValueChange = { value ->
                                            val next = rows.toMutableList()
                                            next[index] = value
                                            rows = next
                                        },
                                        singleLine = true,
                                        textStyle = prismType.callout.copy(color = prismColors.label),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                Spacer(Modifier.size(8.dp))
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clickable {
                                            val next = rows.toMutableList()
                                            next.removeAt(index)
                                            rows = next
                                            if (next.isEmpty()) {
                                                persist(UserSymbolBarConfig(symbols = defaults))
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = stringResource(R.string.symbol_bar_delete),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                        if (index < rows.lastIndex) PrismHairline()
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** 拖动手柄 ⋮⋮（两列三点），仅作拖动示意；拖动由整行接。 */
@Composable
internal fun DragHandle() {
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.padding(start = 4.dp),
    ) {
        repeat(2) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(3) {
                    Box(
                        Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(prismColors.secondaryLabel),
                    )
                }
            }
        }
    }
}
