// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.skin.symbol.SymbolBarKind
import com.jobeen.hime.skin.symbol.SymbolBarStylePrefs
import com.jobeen.hime.ui.theme.prism.PrismChevron
import com.jobeen.hime.ui.theme.prism.PrismHairline
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType

/**
 * 符号栏设置页（按外部皮肤「符号栏设置」屏 1:1 重画）：
 * 分组标题「符号类型」＋卡（符号类型行：›＋拖拽手柄）／
 * 分组标题「布局偏好」＋卡（关闭键在左侧开关／符号栏背景色浅·深／长按提示颜色浅·深／
 * 符号栏高度与单元格四向内距 ± 步进器）。
 */
@Composable
fun SymbolBarSettingsPage(
    onBack: () -> Unit,
    onOpenKind: (SymbolBarKind) -> Unit,
) {
    val context = LocalContext.current
    var height by remember { mutableIntStateOf(SymbolBarStylePrefs.heightDp(context)) }
    var padLeft by remember { mutableIntStateOf(SymbolBarStylePrefs.padLeftDp(context)) }
    var padRight by remember { mutableIntStateOf(SymbolBarStylePrefs.padRightDp(context)) }
    var padTop by remember { mutableIntStateOf(SymbolBarStylePrefs.padTopDp(context)) }
    var padBottom by remember { mutableIntStateOf(SymbolBarStylePrefs.padBottomDp(context)) }
    var bgDark by remember { mutableStateOf(SymbolBarStylePrefs.isBgDark(context)) }
    var hintDark by remember { mutableStateOf(SymbolBarStylePrefs.isHintDark(context)) }
    var closeLeft by remember { mutableStateOf(SymbolBarStylePrefs.isCloseKeyLeft(context)) }

    Column(modifier = Modifier.fillMaxWidth()) {
        GroupLabel(stringResource(R.string.symbol_bar_type_title))
        HcCard {
            SymbolTypeRow(
                title = stringResource(R.string.symbol_bar_t9_title),
                onClick = { onOpenKind(SymbolBarKind.T9) },
            )
            PrismHairline()
            SymbolTypeRow(
                title = stringResource(R.string.symbol_bar_number_title),
                onClick = { onOpenKind(SymbolBarKind.NUMBER) },
            )
        }

        GroupLabel(stringResource(R.string.symbol_bar_layout_pref))
        HcCard {
            HcSwitchRow(
                title = stringResource(R.string.symbol_bar_close_key_left),
                checked = closeLeft,
                onCheckedChange = {
                    closeLeft = it
                    SymbolBarStylePrefs.setCloseKeyLeft(context, it)
                },
            )
            PrismHairline()
            ColorPrefRow(
                title = stringResource(R.string.symbol_bar_bg_color),
                dark = bgDark,
                onSelect = {
                    bgDark = it
                    SymbolBarStylePrefs.setBgDark(context, it)
                },
            )
            PrismHairline()
            ColorPrefRow(
                title = stringResource(R.string.symbol_bar_long_press_color),
                dark = hintDark,
                onSelect = {
                    hintDark = it
                    SymbolBarStylePrefs.setHintDark(context, it)
                },
            )
            PrismHairline()
            SymbolStepperRow(
                title = stringResource(R.string.symbol_bar_height),
                value = height,
                min = SymbolBarStylePrefs.HEIGHT_MIN,
                max = SymbolBarStylePrefs.HEIGHT_MAX,
                onChange = {
                    height = it
                    SymbolBarStylePrefs.setHeightDp(context, it)
                },
            )
            PrismHairline()
            SymbolStepperRow(
                title = stringResource(R.string.symbol_bar_padding_left),
                value = padLeft,
                min = SymbolBarStylePrefs.PAD_MIN,
                max = SymbolBarStylePrefs.PAD_MAX,
                onChange = {
                    padLeft = it
                    SymbolBarStylePrefs.setPadLeftDp(context, it)
                },
            )
            PrismHairline()
            SymbolStepperRow(
                title = stringResource(R.string.symbol_bar_padding_right),
                value = padRight,
                min = SymbolBarStylePrefs.PAD_MIN,
                max = SymbolBarStylePrefs.PAD_MAX,
                onChange = {
                    padRight = it
                    SymbolBarStylePrefs.setPadRightDp(context, it)
                },
            )
            PrismHairline()
            SymbolStepperRow(
                title = stringResource(R.string.symbol_bar_padding_top),
                value = padTop,
                min = SymbolBarStylePrefs.PAD_MIN,
                max = SymbolBarStylePrefs.PAD_MAX,
                onChange = {
                    padTop = it
                    SymbolBarStylePrefs.setPadTopDp(context, it)
                },
            )
            PrismHairline()
            SymbolStepperRow(
                title = stringResource(R.string.symbol_bar_padding_bottom),
                value = padBottom,
                min = SymbolBarStylePrefs.PAD_MIN,
                max = SymbolBarStylePrefs.PAD_MAX,
                onChange = {
                    padBottom = it
                    SymbolBarStylePrefs.setPadBottomDp(context, it)
                },
            )
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** 分组标题（外部皮肤：符号类型／布局偏好，左缩对齐卡内文字）。 */
@Composable
private fun GroupLabel(text: String) {
    Text(
        text = text,
        style = prismType.footnote,
        color = prismColors.secondaryLabel,
        modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp),
    )
}

/** 符号类型行：标题＋›＋拖拽手柄（外部皮肤行尾顺序）。 */
@Composable
private fun SymbolTypeRow(title: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .rowAnchor(title)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = prismType.callout,
            color = prismColors.label,
            modifier = Modifier.weight(1f),
        )
        PrismChevron()
        Spacer(Modifier.width(12.dp))
        SymbolDragHandle()
    }
}

/** 拖拽手柄（≡ 三横线，次级文字色）。 */
@Composable
private fun SymbolDragHandle() {
    val color = prismColors.secondaryLabel
    Canvas(Modifier.size(width = 20.dp, height = 18.dp)) {
        val w = size.width
        val stroke = 1.6.dp.toPx()
        val ys = listOf(size.height * 0.2f, size.height * 0.5f, size.height * 0.8f)
        ys.forEach { y ->
            drawLine(color, Offset(w * 0.1f, y), Offset(w * 0.9f, y), strokeWidth = stroke)
        }
    }
}

/** 颜色偏好行（外部皮肤：符号栏背景色／长按提示颜色）：标题＋浅色/深色色块。 */
@Composable
private fun ColorPrefRow(
    title: String,
    dark: Boolean,
    onSelect: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .rowAnchor(title),
    ) {
        Text(
            text = title,
            style = prismType.callout,
            color = prismColors.label,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ColorSwatchOption(
                label = stringResource(R.string.symbol_bar_color_light),
                selected = !dark,
                swatchColor = Color(0xFFF2F2F7),
                lineColor = Color(0xFF8E8E93),
                onClick = { onSelect(false) },
                modifier = Modifier.weight(1f),
            )
            ColorSwatchOption(
                label = stringResource(R.string.symbol_bar_color_dark),
                selected = dark,
                swatchColor = Color(0xFF1C1C1E),
                lineColor = Color(0xFFD1D1D6),
                onClick = { onSelect(true) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ColorSwatchOption(
    label: String,
    selected: Boolean,
    swatchColor: Color,
    lineColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier = modifier
            .height(40.dp)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = prismType.footnote,
            color = if (selected) prismColors.label else prismColors.secondaryLabel,
        )
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .size(width = 34.dp, height = 22.dp)
                .background(swatchColor, RoundedCornerShape(6.dp))
                .border(
                    width = if (selected) 1.6.dp else 0.8.dp,
                    color = if (selected) accent else Color.White.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(6.dp),
                ),
        ) {
            Canvas(Modifier.size(width = 34.dp, height = 22.dp)) {
                drawLine(
                    color = lineColor,
                    start = Offset(size.width * 0.18f, size.height * 0.78f),
                    end = Offset(size.width * 0.82f, size.height * 0.22f),
                    strokeWidth = 1.6.dp.toPx(),
                )
            }
        }
    }
}

/** 符号栏数值行：标题＋数值＋[−｜+] 步进器药丸（外部皮肤符号栏高度/四向内距）。 */
@Composable
private fun SymbolStepperRow(
    title: String,
    value: Int,
    min: Int,
    max: Int,
    onChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .rowAnchor(title),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = prismType.callout,
            color = prismColors.label,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value.toString(),
            style = prismType.subheadline,
            color = prismColors.secondaryLabel,
        )
        Spacer(Modifier.width(12.dp))
        HcStepper(
            value = value.toFloat(),
            min = min.toFloat(),
            max = max.toFloat(),
            step = 1f,
            onChange = { onChange(it.toInt()) },
        )
    }
}
