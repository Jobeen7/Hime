// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.ui.theme.LauncherIcon

/**
 * 图标选择框（三列网格）：每格图标图 56dp + 下方中文名，选中态沿用
 * 通用单选做法（primaryContainer 底色 + 圆底对勾）。
 * 不改通用 SingleChoiceDialog（全库十余处在用，无图插槽）。
 * options 每项：图标 slug（null = 无图项，如“不改桌面图标”）+ 中文名。
 */
@Composable
fun IconPickerDialog(
    title: String,
    options: List<Pair<String?, String>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    SettingsDialog(
        onDismissRequest = onDismiss,
        title = title,
        scrollable = false,
        body = {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.heightIn(max = 360.dp),
            ) {
                itemsIndexed(options) { index, (slug, label) ->
                    val isSelected = index == selectedIndex
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = { onSelect(index) },
                            )
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                else Color.Transparent,
                            )
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                    ) {
                        Box {
                            if (slug != null) {
                                Image(
                                    painter = painterResource(LauncherIcon.iconRes(context, slug)),
                                    contentDescription = null,
                                    modifier = Modifier.size(56.dp),
                                )
                            } else {
                                // 无图项占同高，格子不错位。
                                Box(modifier = Modifier.size(56.dp))
                            }
                            if (isSelected) {
                                ScreenComponent.SelectedCheckBadge(
                                    modifier = Modifier.align(Alignment.TopEnd),
                                )
                            }
                        }
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        },
        actions = listOf(
            SettingsDialogAction(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
            ),
        ),
    )
}
