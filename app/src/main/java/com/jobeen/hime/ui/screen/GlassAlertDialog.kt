// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jobeen.hime.ui.theme.prism.GlassStyle
import com.jobeen.hime.ui.theme.prism.GlassSurface
import com.jobeen.hime.ui.theme.prism.LocalGlassBackdrop
import com.jobeen.hime.ui.theme.prism.PrismBackdrop
import com.jobeen.hime.ui.theme.prism.PrismCorner
import com.jobeen.hime.ui.theme.prism.rememberLifecycleGatedLayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop

/** 相对亮度：判断当前深浅，决定玻璃档位。 */
private fun Color.luminanceH(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

/**
 * 下拉菜单的玻璃面板：配合 `DropdownMenu(containerColor = Transparent)` 用。
 *
 * M3 的 DropdownMenu 默认容器是不透明 `surfaceContainer`，弹出来是一块灰板；
 * 把容器置透明后，用这一层 glass 接管底色，菜单才有与全应用一致的边光与色阶。
 * 弹出层是独立窗口、采不到主窗口背板，`GlassSurface` 会自动退回
 * 「半透明着色 + 边光」的兜底面（不是假玻璃，只是没有折射）。
 */
@Composable
fun GlassMenuSurface(content: @Composable ColumnScope.() -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminanceH() < 0.35f
    GlassSurface(
        // 下拉菜单用 18dp（对齐 Jime PrismGlassMenu），比对话框的 34dp 收一档。
        cornerRadius = PrismCorner.menu,
        style = GlassStyle.menu(dark),
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) { content() }
    }
}

/**
 * 玻璃版 AlertDialog：参数与 Material3 的 `AlertDialog` 同名同义，
 * 换成它即可，调用点不用改写结构。
 *
 * 为什么不能直接用 `AlertDialog`：M3 的对话框容器是**不透明**的
 * `surfaceContainerHigh`，压在极光上就是一块灰板，与全应用玻璃质感断裂。
 * Dialog 是独立窗口，采不到主窗口的背板，所以这里在弹窗窗口里重建
 * 一份「极光 + 录制层」（与 [SettingsDialog] 同一套做法）。
 *
 * 极光 + 录制层是玻璃面板的**兄弟节点**：录制子树里绝不能包含面板本身，
 * 否则 RenderNode 自引用、libhwui 直接 SIGSEGV。
 */
@Composable
fun GlassAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    val motion = rememberDialogMotion(onDismissRequest)
    Dialog(
        onDismissRequest = { motion.requestDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            // 同 SettingsDialog：铺满状态栏区域，避免顶部横向接缝。
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogBackdrop = rememberLifecycleGatedLayerBackdrop()
        val dark = MaterialTheme.colorScheme.background.luminanceH() < 0.35f
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(
                        if (dialogBackdrop != null) Modifier.layerBackdrop(dialogBackdrop)
                        else Modifier,
                    ),
            ) {
                PrismBackdrop()
                // 遮罩 0.18：太厚会把极光压成一块灰，弹窗里的玻璃就只剩平色。
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color.Black.copy(alpha = 0.18f)),
                )
            }
            CompositionLocalProvider(LocalGlassBackdrop provides dialogBackdrop) {
                GlassSurface(
                    modifier = modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        // 上限 360dp：手机上留 24dp 边距，平板上不被拉成通栏。
                        .widthIn(max = 360.dp)
                        // 进场 404ms 淡入＋0.98→1；退场 150ms 淡出＋微缩（见 DialogMotion）。
                        .graphicsLayer {
                            alpha = motion.alpha
                            scaleX = motion.scale
                            scaleY = motion.scale
                        },
                    cornerRadius = PrismCorner.alert,
                    style = GlassStyle.menu(dark),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                    ) {
                        if (icon != null) {
                            icon()
                            Spacer(Modifier.height(12.dp))
                        }
                        if (title != null) {
                            title()
                        }
                        if (text != null) {
                            if (title != null) Spacer(Modifier.height(10.dp))
                            text()
                        }
                        Spacer(Modifier.height(18.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (dismissButton != null) {
                                dismissButton()
                                Spacer(Modifier.width(8.dp))
                            }
                            confirmButton()
                        }
                    }
                }
            }
        }
    }
}
