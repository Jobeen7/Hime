// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 对话框进出场动效——对齐 Jime `ui/screen/SettingsPage.kt` 里的同名状态机。
 *
 * 为什么需要：`Dialog` 一旦从组合里移除就立刻消失，没有任何过渡。这套主题
 * 是「大圆角 + 连续极光」的软过渡语言，弹窗硬闪出来会明显破节奏。
 * 这里补两段：
 * - 进场 404ms 淡入 + 0.98→1 微放大（大面从 0.98 起，不能从 0.92 起，
 *   否则像「弹出来」而不是「浮上来」）。
 * - 退场 150ms 淡出 + 微缩到 0.99，播完再回调调用方真正撤掉对话框。
 *
 * 退场兜底：回调后 500ms 对话框仍在组合里（漏标不关闭的操作字、或异步
 * 关闭尚未完成），把退场播回可见、恢复可点按，避免留一个透明框卡住界面。
 */
internal const val DialogEnterMs = 404
internal const val DialogExitMs = 150
private const val DialogExitRestoreGraceMs = 500L

/** 进场缩放：progress 0→1 对应 0.98→1。 */
internal fun dialogEnterScale(progress: Float): Float = 0.98f + 0.02f * progress

/** 退场缩放：progress 1→0 对应 1→0.99。 */
internal fun dialogExitScale(progress: Float): Float = 0.99f + 0.01f * progress

/** 对话框动效状态：面板读 [alpha] / [scale]，关闭走 [requestDismissThen]。 */
@Stable
internal class DialogMotion(
    private val enter: Animatable<Float, AnimationVector1D>,
    private val exit: Animatable<Float, AnimationVector1D>,
    private val scope: CoroutineScope,
    private val onDismiss: () -> Unit,
) {
    var dismissing by mutableStateOf(false)
        private set

    val alpha: Float get() = enter.value * exit.value
    val scale: Float get() = dialogEnterScale(enter.value) * dialogExitScale(exit.value)

    /**
     * 先播 150ms 退场，再执行 [afterExit]（通常是调用方撤掉对话框）。
     * 已在退场中则忽略重复请求（连点不会叠两段动画）。
     */
    fun requestDismissThen(afterExit: () -> Unit) {
        if (dismissing) return
        dismissing = true
        scope.launch {
            try {
                exit.animateTo(0f, tween(DialogExitMs, easing = EaseOutCubic))
            } finally {
                // 点按已经发生，回调不能因为退出动画被取消而丢失。
                withContext(NonCancellable) { afterExit() }
            }
            // 兜底：调用方没撤掉对话框时播回可见、恢复可点按。
            delay(DialogExitRestoreGraceMs)
            exit.animateTo(1f, tween(DialogExitMs, easing = EaseOutCubic))
            dismissing = false
        }
    }

    /** 返回键／点框外：播退场后回调 [onDismissRequest]。 */
    fun requestDismiss() = requestDismissThen(onDismiss)
}

@Composable
internal fun rememberDialogMotion(onDismissRequest: () -> Unit): DialogMotion {
    val enter = remember { Animatable(0f) }
    val exit = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val latestDismiss = rememberUpdatedState(onDismissRequest)
    LaunchedEffect(Unit) {
        enter.animateTo(1f, tween(DialogEnterMs, easing = EaseOutCubic))
    }
    return remember {
        DialogMotion(enter, exit, scope) { latestDismiss.value() }
    }
}
