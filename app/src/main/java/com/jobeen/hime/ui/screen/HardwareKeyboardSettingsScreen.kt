// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.data.manager.CandidateManager
import com.jobeen.hime.input.hardware.HardwareKeyboardOptions
import com.jobeen.hime.input.hardware.HardwareKeyboardPrefs
import com.jobeen.hime.input.hardware.HardwareKeyboardStatus
import com.jobeen.hime.input.hardware.HardwareToolbarEdge
import com.jobeen.hime.input.keyboard.window.KeyboardStateManager
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch

/**
 * 硬件键盘设置页（C05）：
 *
 * 分段与参考结构一致：语言切换 / 工具快捷键 / 候选翻页 /
 * 浮窗 / 游戏直通。改动即改即存，下次外接键盘按键即用新值
 * （输入法服务每次按键现读偏好，不缓存旧值）。
 * 顶端状态行是实时读数（是否接外接键盘 + 当前方案/中英/
 * 全半角），不是演示文案；浮动候选条与状态条的真视图待
 * 悬浮宿主合入后挂接（见登记注）。
 */
@Composable
fun HardwareKeyboardSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var options by remember { mutableStateOf(HardwareKeyboardPrefs.load(context)) }

    fun save(key: String, value: Boolean) {
        HardwareKeyboardPrefs.set(context, key, value)
        options = HardwareKeyboardPrefs.load(context)
    }

    val configuration = LocalConfiguration.current
    val connected = remember(configuration) {
        configuration.keyboard != Configuration.KEYBOARD_NOKEYS
    }
    val schema = remember { KeyboardStateManager.getCurrentSchema() }
    val statusText = remember(options) {
        HardwareKeyboardStatus(
            connected = connected,
            schemeLabel = schema?.name,
            asciiMode = !CandidateManager.isAsciiModeEnabled(context),
            punctFullWidth = PunctuationMode.from(schema?.punctuation.orEmpty())
                is PunctuationMode.FullWidth,
            // 设置页没有实时语音态：传 null（未知，不显示），不写假值。
            voiceActive = null,
        ).statusText()
    }
    // 固定在某一边时，靠边停靠、锁定这两项用不上：置灰并在组内写明原因，存的值不变。
    val fixedEdge = options.fixedEdge
    val fixedNote = fixedEdge?.let {
        stringResource(
            R.string.hardware_keyboard_fixed_note,
            stringResource(fixedEdgeShortNameRes(it)),
        )
    }

    SettingsPageScaffold(
        title = stringResource(R.string.hardware_keyboard_title),
        onBack = onBack,
    ) {
        Text(
            text = stringResource(R.string.hardware_keyboard_status) + "：" + statusText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
        )
        SettingsGroup(title = stringResource(R.string.hardware_keyboard_group_language)) {
            PrismRow(
                modifier = Modifier.rowAnchor(stringResource(R.string.hardware_keyboard_ctrl_space)),
                title = stringResource(R.string.hardware_keyboard_ctrl_space),
                subtitle = stringResource(R.string.hardware_keyboard_ctrl_space_sub),
                onClick = { save(HardwareKeyboardPrefs.KEY_CTRL_SPACE, !options.ctrlSpace) },
                showChevron = false,
                trailing = {
                    PrismSwitch(
                        checked = options.ctrlSpace,
                        onCheckedChange = { save(HardwareKeyboardPrefs.KEY_CTRL_SPACE, it) },
                    )
                },
            )
            PrismRow(
                modifier = Modifier.rowAnchor(stringResource(R.string.hardware_keyboard_shift_tap)),
                title = stringResource(R.string.hardware_keyboard_shift_tap),
                subtitle = stringResource(R.string.hardware_keyboard_shift_tap_sub),
                onClick = { save(HardwareKeyboardPrefs.KEY_SHIFT_TAP, !options.shiftTap) },
                showChevron = false,
                trailing = {
                    PrismSwitch(
                        checked = options.shiftTap,
                        onCheckedChange = { save(HardwareKeyboardPrefs.KEY_SHIFT_TAP, it) },
                    )
                },
            )
        }
        SettingsGroup(title = stringResource(R.string.hardware_keyboard_group_tools)) {
            PrismRow(
                modifier = Modifier.rowAnchor(stringResource(R.string.hardware_keyboard_tool_shortcuts)),
                title = stringResource(R.string.hardware_keyboard_tool_shortcuts),
                subtitle = stringResource(R.string.hardware_keyboard_tool_shortcuts_sub),
                onClick = { save(HardwareKeyboardPrefs.KEY_TOOL_SHORTCUTS, !options.toolShortcuts) },
                showChevron = false,
                trailing = {
                    PrismSwitch(
                        checked = options.toolShortcuts,
                        onCheckedChange = { save(HardwareKeyboardPrefs.KEY_TOOL_SHORTCUTS, it) },
                    )
                },
            )
            Text(
                text = stringResource(R.string.hardware_keyboard_tools_note),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp),
            )
        }
        SettingsGroup(title = stringResource(R.string.hardware_keyboard_group_page)) {
            Text(
                text = stringResource(R.string.hardware_keyboard_page_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
            )
            CheckRow(
                title = stringResource(R.string.hardware_keyboard_page_minus_equals),
                subtitle = stringResource(R.string.hardware_keyboard_page_minus_equals_sub),
                checked = options.pageMinusEquals,
                onCheckedChange = { save(HardwareKeyboardPrefs.KEY_PAGE_MINUS_EQUALS, it) },
            )
            CheckRow(
                title = stringResource(R.string.hardware_keyboard_page_brackets),
                subtitle = stringResource(R.string.hardware_keyboard_page_brackets_sub),
                checked = options.pageBrackets,
                onCheckedChange = { save(HardwareKeyboardPrefs.KEY_PAGE_BRACKETS, it) },
            )
            CheckRow(
                title = stringResource(R.string.hardware_keyboard_page_comma_period),
                subtitle = stringResource(R.string.hardware_keyboard_page_comma_period_sub),
                checked = options.pageCommaPeriod,
                onCheckedChange = { save(HardwareKeyboardPrefs.KEY_PAGE_COMMA_PERIOD, it) },
            )
        }
        SettingsGroup(title = stringResource(R.string.hardware_keyboard_group_floating)) {
            FixedEdgeRow(options.fixedEdge) { edge ->
                HardwareKeyboardPrefs.setFixedEdge(context, edge)
                options = HardwareKeyboardPrefs.load(context)
            }
            // 浮窗固定在某一边时，靠边停靠、锁定这两项用不上：在组内写明原因。
            if (fixedNote != null) {
                Text(
                    text = fixedNote,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                )
            }
            PrismRow(
                modifier = Modifier.rowAnchor(stringResource(R.string.hardware_keyboard_follow_cursor)),
                title = stringResource(R.string.hardware_keyboard_follow_cursor),
                subtitle = stringResource(R.string.hardware_keyboard_follow_cursor_sub),
                onClick = { save(HardwareKeyboardPrefs.KEY_FOLLOW_CURSOR, !options.followCursor) },
                showChevron = false,
                trailing = {
                    PrismSwitch(
                        checked = options.followCursor,
                        onCheckedChange = { save(HardwareKeyboardPrefs.KEY_FOLLOW_CURSOR, it) },
                    )
                },
            )
            PrismRow(
                modifier = Modifier.rowAnchor(stringResource(R.string.hardware_keyboard_association_in_window)),
                title = stringResource(R.string.hardware_keyboard_association_in_window),
                subtitle = stringResource(R.string.hardware_keyboard_association_in_window_sub),
                onClick = { save(HardwareKeyboardPrefs.KEY_ASSOCIATION_IN_WINDOW, !options.associationInWindow) },
                showChevron = false,
                trailing = {
                    PrismSwitch(
                        checked = options.associationInWindow,
                        onCheckedChange = {
                            save(HardwareKeyboardPrefs.KEY_ASSOCIATION_IN_WINDOW, it)
                        },
                    )
                },
            )
            PrismRow(
                modifier = Modifier.rowAnchor(stringResource(R.string.hardware_keyboard_avoid_editor)),
                title = stringResource(R.string.hardware_keyboard_avoid_editor),
                subtitle = stringResource(R.string.hardware_keyboard_avoid_editor_sub),
                onClick = { save(HardwareKeyboardPrefs.KEY_AVOID_EDITOR, !options.avoidEditor) },
                showChevron = false,
                trailing = {
                    PrismSwitch(
                        checked = options.avoidEditor,
                        onCheckedChange = { save(HardwareKeyboardPrefs.KEY_AVOID_EDITOR, it) },
                    )
                },
            )
            PrismRow(
                modifier = Modifier.rowAnchor(stringResource(R.string.hardware_keyboard_dock_edge)),
                title = stringResource(R.string.hardware_keyboard_dock_edge),
                subtitle = stringResource(R.string.hardware_keyboard_dock_edge_sub),
                onClick = { save(HardwareKeyboardPrefs.KEY_DOCK_EDGE, !options.dockAtEdge) },
                showChevron = false,
                enabled = fixedNote == null,
                trailing = {
                    PrismSwitch(
                        checked = options.dockAtEdge,
                        onCheckedChange = { save(HardwareKeyboardPrefs.KEY_DOCK_EDGE, it) },
                        enabled = fixedNote == null,
                    )
                },
            )
            // 只在开着靠边停靠时、或固定到底边时显示；存的值不变。
            if (options.fixedEdge == null && options.dockAtEdge ||
                options.fixedEdge == HardwareToolbarEdge.BOTTOM
            ) {
                PrismRow(
                    modifier = Modifier.rowAnchor(stringResource(R.string.hardware_keyboard_bottom_bar)),
                    title = stringResource(R.string.hardware_keyboard_bottom_bar),
                    subtitle = stringResource(R.string.hardware_keyboard_bottom_bar_sub),
                    onClick = { save(HardwareKeyboardPrefs.KEY_BOTTOM_BAR, !options.bottomBar) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = options.bottomBar,
                            onCheckedChange = { save(HardwareKeyboardPrefs.KEY_BOTTOM_BAR, it) },
                        )
                    },
                )
            }
            PrismRow(
                modifier = Modifier.rowAnchor(stringResource(R.string.hardware_keyboard_lock_position)),
                title = stringResource(R.string.hardware_keyboard_lock_position),
                subtitle = stringResource(R.string.hardware_keyboard_lock_position_sub),
                onClick = { save(HardwareKeyboardPrefs.KEY_LOCK_POSITION, !options.lockPosition) },
                showChevron = false,
                enabled = fixedNote == null,
                trailing = {
                    PrismSwitch(
                        checked = options.lockPosition,
                        onCheckedChange = { save(HardwareKeyboardPrefs.KEY_LOCK_POSITION, it) },
                        enabled = fixedNote == null,
                    )
                },
            )
            Text(
                text = stringResource(
                    if (options.lockPosition || options.fixedEdge != null) {
                        R.string.hardware_keyboard_drag_hint_locked
                    } else {
                        R.string.hardware_keyboard_drag_hint
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp),
            )
        }
        SettingsGroup(title = stringResource(R.string.hardware_keyboard_group_game)) {
            PrismRow(
                modifier = Modifier.rowAnchor(stringResource(R.string.hardware_keyboard_game_passthrough)),
                title = stringResource(R.string.hardware_keyboard_game_passthrough),
                subtitle = stringResource(R.string.hardware_keyboard_game_passthrough_sub),
                onClick = { save(HardwareKeyboardPrefs.KEY_GAME_PASSTHROUGH, !options.gamePassthrough) },
                showChevron = false,
                trailing = {
                    PrismSwitch(
                        checked = options.gamePassthrough,
                        onCheckedChange = { save(HardwareKeyboardPrefs.KEY_GAME_PASSTHROUGH, it) },
                    )
                },
            )
            Text(
                text = stringResource(R.string.hardware_keyboard_passthrough_apps),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp),
            )
            Text(
                text = stringResource(R.string.hardware_keyboard_passthrough_apps_sub),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
            )
            PassthroughAppsSection(options) {
                options = HardwareKeyboardPrefs.load(context)
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** 候选翻页多选行：标题 + 说明 + 右侧复选框，整行可点。 */
@Composable
private fun CheckRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .rowAnchor(title)
            .clickable(role = Role.Checkbox) { onCheckedChange(!checked) }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Checkbox(checked = checked, onCheckedChange = null)
    }
}

/** 浮窗固定边的短名（供“浮窗固定在%1$s，这项不起作用”注文用）。 */
private fun fixedEdgeShortNameRes(edge: HardwareToolbarEdge): Int = when (edge) {
    HardwareToolbarEdge.TOP -> R.string.hardware_keyboard_edge_top
    HardwareToolbarEdge.BOTTOM -> R.string.hardware_keyboard_edge_bottom
    HardwareToolbarEdge.LEFT -> R.string.hardware_keyboard_edge_left
    HardwareToolbarEdge.RIGHT -> R.string.hardware_keyboard_edge_right
}

/** 浮窗位置：自由拖动（默认），或固定在顶部、底部、左侧、右侧。 */
@Composable
private fun FixedEdgeRow(
    selected: HardwareToolbarEdge?,
    onSelect: (HardwareToolbarEdge?) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.hardware_keyboard_fixed_edge),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        Text(
            text = stringResource(R.string.hardware_keyboard_fixed_edge_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        val choices = listOf<Pair<HardwareToolbarEdge?, Int>>(
            null to R.string.hardware_keyboard_fixed_free,
            HardwareToolbarEdge.TOP to R.string.hardware_keyboard_fixed_top,
            HardwareToolbarEdge.BOTTOM to R.string.hardware_keyboard_fixed_bottom,
            HardwareToolbarEdge.LEFT to R.string.hardware_keyboard_fixed_left,
            HardwareToolbarEdge.RIGHT to R.string.hardware_keyboard_fixed_right,
        )
        choices.forEach { (edge, labelRes) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.RadioButton) { onSelect(edge) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected == edge, onClick = null)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

/**
 * 按应用直通：列出最近用外接键盘打字的那个应用和已经打开直通的
 * 应用，每个一行开关；不读手机上装了哪些应用。
 */
@Composable
private fun PassthroughAppsSection(
    options: HardwareKeyboardOptions,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val last = remember { HardwareKeyboardPrefs.lastApp(context) }
    val apps = remember(options.passthroughApps) {
        (listOfNotNull(last) + options.passthroughApps.sorted()).distinct()
    }
    apps.forEach { app ->
        val label = remember(app) {
            runCatching {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(app, 0)).toString()
            }.getOrDefault(app)
        }
        PrismRow(
            modifier = Modifier.rowAnchor(label),
            title = label,
            subtitle = app,
            onClick = {
                HardwareKeyboardPrefs.setPassthroughApp(context, app, !(app in options.passthroughApps))
                onChanged()
            },
            showChevron = false,
            trailing = {
                PrismSwitch(
                    checked = app in options.passthroughApps,
                    onCheckedChange = {
                        HardwareKeyboardPrefs.setPassthroughApp(context, app, it)
                        onChanged()
                    },
                )
            },
        )
    }
}
