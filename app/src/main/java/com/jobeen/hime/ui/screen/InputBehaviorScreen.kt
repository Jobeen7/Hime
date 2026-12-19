// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.SpaceBar
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.ui.theme.prism.PrismHairline
import com.jobeen.hime.R
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.input.InputBehaviorPrefs
import com.jobeen.hime.input.SymbolPairingPrefs
import com.jobeen.hime.skin.symbol.SymbolBarKind
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import com.jobeen.hime.ui.theme.prism.PrismGlassMenu
import com.jobeen.hime.ui.theme.prism.PrismGlassMenuItem
import com.jobeen.hime.ui.theme.prism.PrismHairline
import com.jobeen.hime.ui.theme.prism.PrismIconButton
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType

/**
 * 输入行为页（按外部皮肤「输入行为」屏重排）：
 * 一张卡 8 行：符号成对 / 双击空格输入句号 / 中文与数字间添加空格 /
 * 中文与英文间添加空格 / 纠错(设置) / 返回主键盘(设置) /
 * 数字键盘符号(设置) / 中文九键符号(设置)。
 */
@Composable
fun InputBehaviorScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var pairingEnabled by remember { mutableStateOf(SymbolPairingPrefs.load(context).enabled) }
    var doubleSpacePeriod by remember { mutableStateOf(InputBehaviorPrefs.isDoubleSpacePeriodEnabled(context)) }
    var spaceCjkDigit by remember { mutableStateOf(InputBehaviorPrefs.isSpaceBetweenCjkDigitEnabled(context)) }
    var spaceCjkLatin by remember { mutableStateOf(InputBehaviorPrefs.isSpaceBetweenCjkLatinEnabled(context)) }
    var subPage by rememberSaveable { mutableStateOf<String?>(null) }

    when (subPage) {
        "correction" -> {
            BackHandler { subPage = null }
            CorrectionScreen(onBack = { subPage = null })
            return
        }
        "return_main" -> {
            BackHandler { subPage = null }
            ReturnToMainKeyboardScreen(onBack = { subPage = null })
            return
        }
        "symbol_number" -> {
            BackHandler { subPage = null }
            SymbolBarSettingsScreen(onBack = { subPage = null }, kind = SymbolBarKind.NUMBER)
            return
        }
        "symbol_t9" -> {
            BackHandler { subPage = null }
            SymbolBarSettingsScreen(onBack = { subPage = null }, kind = SymbolBarKind.T9)
            return
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.kb_cat_behavior),
        onBack = onBack,
    ) {
        HcSingleRowCard(
            title = stringResource(R.string.input_behavior_symbol_pairing),
            icon = Icons.Outlined.FormatQuote,
            checked = pairingEnabled,
            onCheckedChange = {
                pairingEnabled = it
                SymbolPairingPrefs.setEnabled(context, it)
            },
        )
        Spacer(Modifier.height(10.dp))
        HcSingleRowCard(
            title = stringResource(R.string.input_behavior_double_space_period),
            icon = Icons.Outlined.SpaceBar,
            checked = doubleSpacePeriod,
            onCheckedChange = {
                doubleSpacePeriod = it
                InputBehaviorPrefs.setDoubleSpacePeriodEnabled(context, it)
            },
        )
        Spacer(Modifier.height(10.dp))
        HcSingleRowCard(
            title = stringResource(R.string.input_behavior_space_cjk_digit),
            icon = Icons.Outlined.Numbers,
            checked = spaceCjkDigit,
            onCheckedChange = {
                spaceCjkDigit = it
                InputBehaviorPrefs.setSpaceBetweenCjkDigitEnabled(context, it)
            },
        )
        Spacer(Modifier.height(10.dp))
        HcSingleRowCard(
            title = stringResource(R.string.input_behavior_space_cjk_latin),
            icon = Icons.Outlined.Translate,
            checked = spaceCjkLatin,
            onCheckedChange = {
                spaceCjkLatin = it
                InputBehaviorPrefs.setSpaceBetweenCjkLatinEnabled(context, it)
            },
        )
        Spacer(Modifier.height(10.dp))
        HcSingleRowCard(
            title = stringResource(R.string.input_behavior_correction),
            icon = Icons.Outlined.Spellcheck,
            trailing = {
                HcPillAction(
                    text = stringResource(R.string.input_behavior_settings),
                    onClick = { subPage = "correction" },
                )
            },
        )
        Spacer(Modifier.height(10.dp))
        HcSingleRowCard(
            title = stringResource(R.string.input_behavior_return_main),
            icon = Icons.Outlined.Undo,
            trailing = {
                HcPillAction(
                    text = stringResource(R.string.input_behavior_settings),
                    onClick = { subPage = "return_main" },
                )
            },
        )
        Spacer(Modifier.height(10.dp))
        HcSingleRowCard(
            title = stringResource(R.string.input_behavior_symbol_number),
            icon = Icons.Outlined.Dialpad,
            trailing = {
                HcPillAction(
                    text = stringResource(R.string.input_behavior_settings),
                    onClick = { subPage = "symbol_number" },
                )
            },
        )
        Spacer(Modifier.height(10.dp))
        HcSingleRowCard(
            title = stringResource(R.string.input_behavior_symbol_t9),
            icon = Icons.Outlined.GridView,
            trailing = {
                HcPillAction(
                    text = stringResource(R.string.input_behavior_settings),
                    onClick = { subPage = "symbol_t9" },
                )
            },
        )
        Spacer(Modifier.height(20.dp))
    }
}

/** 外部皮肤「纠错」页：动态按键区 / 热区强度 / 调试模式 / 邻键纠错。 */
@Composable
private fun CorrectionScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var dynamicArea by remember { mutableStateOf(InputBehaviorPrefs.isCorrectionDynamicAreaEnabled(context)) }
    var hotStrength by remember { mutableStateOf(InputBehaviorPrefs.correctionHotStrength(context)) }
    var debugMode by remember { mutableStateOf(InputBehaviorPrefs.isCorrectionDebugEnabled(context)) }
    var neighborCorrect by remember { mutableStateOf(MergeWiring.isNeighborCorrectEnabled(context)) }
    val strengthLabels = listOf(
        stringResource(R.string.input_behavior_hot_light),
        stringResource(R.string.input_behavior_hot_standard),
        stringResource(R.string.input_behavior_hot_strong),
    )

    SettingsPageScaffold(
        title = stringResource(R.string.input_behavior_correction),
        onBack = onBack,
    ) {
        HcCard {
            HcSwitchRow(
                title = stringResource(R.string.input_behavior_correction_dynamic_area),
                checked = dynamicArea,
                onCheckedChange = {
                    dynamicArea = it
                    InputBehaviorPrefs.setCorrectionDynamicAreaEnabled(context, it)
                },
            )
            var strengthMenuOpen by remember { mutableStateOf(false) }
            Box {
                Row(
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.input_behavior_hot_strength),
                        style = prismType.callout,
                        color = prismColors.label,
                        modifier = Modifier.weight(1f),
                    )
                    HcDropdownText(
                        text = strengthLabels.getOrElse(hotStrength) { strengthLabels[1] },
                        onClick = { strengthMenuOpen = true },
                    )
                }
                PrismGlassMenu(
                    expanded = strengthMenuOpen,
                    onDismiss = { strengthMenuOpen = false },
                    items = strengthLabels.mapIndexed { index, label ->
                        PrismGlassMenuItem(
                            label = (if (index == hotStrength) "✓ " else "") + label,
                            onClick = {
                                strengthMenuOpen = false
                                hotStrength = index
                                InputBehaviorPrefs.setCorrectionHotStrength(context, index)
                            },
                        )
                    },
                    alignment = Alignment.TopEnd,
                    offset = androidx.compose.ui.unit.DpOffset(0.dp, 44.dp),
                )
            }
            PrismHairline()
            HcSwitchRow(
                title = stringResource(R.string.input_behavior_correction_debug),
                checked = debugMode,
                onCheckedChange = {
                    debugMode = it
                    InputBehaviorPrefs.setCorrectionDebugEnabled(context, it)
                },
            )
            Text(
                text = stringResource(R.string.input_behavior_correction_debug_note),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        HcCard {
            HcSwitchRow(
                title = stringResource(R.string.input_behavior_neighbor_correct),
                checked = neighborCorrect,
                onCheckedChange = {
                    neighborCorrect = it
                    MergeWiring.setNeighborCorrectEnabled(context, it)
                },
            )
            Text(
                text = stringResource(R.string.input_behavior_grammar_note),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** 外部皮肤「返回主键盘」页：开关＋说明＋符号列表（新增／保存／删除）。 */
@Composable
private fun ReturnToMainKeyboardScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(InputBehaviorPrefs.isReturnToMainKeyboardEnabled(context)) }
    var symbols by remember { mutableStateOf(InputBehaviorPrefs.returnSymbols(context)) }

    SettingsPageScaffold(
        title = stringResource(R.string.input_behavior_return_main),
        onBack = onBack,
    ) {
        HcCard {
            Row(
                modifier = Modifier.fillMaxWidth().height(54.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.Icon(
                    imageVector = Icons.Outlined.Keyboard,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.input_behavior_return_main_switch),
                        style = prismType.callout,
                        color = prismColors.label,
                    )
                    Text(
                        text = stringResource(R.string.input_behavior_return_main_desc),
                        style = prismType.footnote,
                        color = prismColors.secondaryLabel,
                    )
                }
                com.jobeen.hime.ui.theme.prism.PrismSwitch(
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        InputBehaviorPrefs.setReturnToMainKeyboardEnabled(context, it)
                    },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HcPillAction(
                text = stringResource(R.string.input_behavior_add),
                icon = Icons.Filled.Add,
                onClick = { symbols = symbols + "" },
            )
            HcPillAction(
                text = stringResource(R.string.input_behavior_save),
                icon = Icons.Filled.Check,
                onClick = {
                    InputBehaviorPrefs.setReturnSymbols(context, symbols.filter { it.isNotEmpty() })
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        HcCard {
            symbols.forEachIndexed { index, symbol ->
                Row(
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.Outlined.CheckBox,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .background(
                                prismColors.label.copy(alpha = 0.08f),
                                androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                            )
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        androidx.compose.foundation.text.BasicTextField(
                            value = symbol,
                            onValueChange = { value ->
                                val next = symbols.toMutableList()
                                next[index] = value
                                symbols = next
                            },
                            singleLine = true,
                            textStyle = prismType.callout.copy(color = prismColors.label),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(
                                MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    PrismIconButton(
                        icon = Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.symbol_bar_delete),
                        onClick = {
                            val next = symbols.toMutableList()
                            next.removeAt(index)
                            symbols = next
                        },
                    )
                }
                if (index < symbols.lastIndex) PrismHairline()
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}
