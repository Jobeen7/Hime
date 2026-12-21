// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.ui.screen.GlassAlertDialog

/**
 * 取色器（Hime 自有 Compose 实现）：
 * 横向色相条 + 饱和度/明度方块 + 透明度滑条 + 手输 hex + 预设色。
 * 只负责颜色本身（HSV）；透明度由滑条单独控制。
 * 设置颜色时保留 HSV 分量，只更新 alpha，避免抖动。
 */
@Composable
fun ThemeColorPicker(
    initialArgb: Int,
    onColorChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var hsv by remember(initialArgb) {
        mutableStateOf(FloatArray(3).also { AndroidColor.colorToHSV(initialArgb, it) })
    }
    var alpha by remember(initialArgb) { mutableStateOf(AndroidColor.alpha(initialArgb)) }
    var hexText by remember(initialArgb) {
        mutableStateOf(SkinColorRoles.hexOf(initialArgb))
    }

    fun emit() {
        val argb = AndroidColor.HSVToColor(alpha, hsv)
        hexText = SkinColorRoles.hexOf(argb)
        onColorChange(argb)
    }

    Column(modifier = modifier) {
        // 色相条
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        val x = change.position.x / size.width.toFloat()
                        hsv = hsv.copyOf().also { it[0] = (x.coerceIn(0f, 1f) * 359.9f) }
                        emit()
                    }
                },
        ) {
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    listOf(
                        Color.Red, Color.Yellow, Color.Green,
                        Color.Cyan, Color.Blue, Color.Magenta, Color.Red,
                    ),
                ),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(11.dp.toPx(), 11.dp.toPx()),
            )
            val hx = (hsv[0] / 360f) * size.width
            drawCircle(
                color = Color.White,
                radius = 7.dp.toPx(),
                center = Offset(hx.coerceIn(6.dp.toPx(), size.width - 6.dp.toPx()), size.height / 2f),
                style = Stroke(width = 2.5.dp.toPx()),
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        // 饱和度/明度方块：底色 = 当前色相的全饱和色，左白右透、上透下黑。
        val hueColor = Color(AndroidColor.HSVToColor(floatArrayOf(hsv[0], 1f, 1f)))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        val x = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val y = (change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                        hsv = hsv.copyOf().also { it[1] = x; it[2] = 1f - y }
                        emit()
                    }
                },
        ) {
            drawRect(color = hueColor)
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(Color.White, Color.Transparent),
                ),
            )
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black),
                ),
            )
            val px = hsv[1] * size.width
            val py = (1f - hsv[2]) * size.height
            drawCircle(
                color = Color.White,
                radius = 7.dp.toPx(),
                center = Offset(px, py),
                style = Stroke(width = 2.5.dp.toPx()),
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        // 透明度
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = stringResource(R.string.theme_color_alpha), fontSize = 12.sp)
            Slider(
                value = alpha.toFloat(),
                onValueChange = {
                    alpha = it.toInt().coerceIn(0, 255)
                    emit()
                },
                valueRange = 0f..255f,
                modifier = Modifier.weight(1f),
            )
            Text(text = alpha.toString(), fontSize = 12.sp)
        }
        // m-18：alpha 为 0 时提示完全透明（不钳制——背景等角色用透明
        // 是合法的，只是不提示用户容易以为颜色没生效）。
        if (alpha == 0) {
            Text(
                text = stringResource(R.string.theme_color_alpha_zero),
                fontSize = 12.sp,
                color = androidx.compose.material3.MaterialTheme.colorScheme.error,
            )
        }
        // 十六进制 + 预览块
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = hexText,
                onValueChange = { text ->
                    hexText = text
                    SkinColorRoles.parseHex(text)?.let { parsed ->
                        val next = FloatArray(3)
                        AndroidColor.colorToHSV(parsed, next)
                        hsv = next
                        alpha = AndroidColor.alpha(parsed)
                        onColorChange(parsed)
                    }
                },
                label = { Text(text = "#AARRGGBB", fontSize = 11.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .size(44.dp, 28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(AndroidColor.HSVToColor(alpha, hsv)))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(6.dp)),
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        // 预设色
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (preset in PRESET_COLORS) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color(preset))
                        .border(1.dp, Color(0x33FFFFFF), CircleShape)
                        .clickable {
                            val next = FloatArray(3)
                            AndroidColor.colorToHSV(preset, next)
                            hsv = next
                            alpha = AndroidColor.alpha(preset)
                            emit()
                        },
                )
            }
        }
    }
}

private val PRESET_COLORS = intArrayOf(
    0xFF1F2023.toInt(), 0xFF33363B.toInt(), 0xFF15171C.toInt(), 0xFFE3E6EB.toInt(),
    0xFF8AB4F8.toInt(), 0xFFF07E6C.toInt(), 0xFFF9CD9C.toInt(), 0xFF93AAD6.toInt(),
    0xFFC9B6D4.toInt(), 0xFF8E3B30.toInt(), 0xFFFFFFFF.toInt(), 0x00000000,
)

/** 取色对话框：色相条 + 饱和度/明度方块 + 透明度 + 手输 hex + 预设色。 */
@Composable
fun ThemeColorPickerDialog(
    title: String,
    initialArgb: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var current by remember(initialArgb) { mutableStateOf(initialArgb) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title, fontSize = 15.sp) },
        text = {
            ThemeColorPicker(
                initialArgb = initialArgb,
                onColorChange = { current = it },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(current) }) { Text(text = stringResource(android.R.string.ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = stringResource(android.R.string.cancel)) }
        },
    )
}
