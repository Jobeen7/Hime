// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.content.Intent
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import com.jobeen.hime.ui.screen.ScreenComponent.GroupDivider
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.merge.KbScreenshot
import com.jobeen.hime.data.merge.KbScreenshotPrefs
import com.jobeen.hime.data.merge.ScreenshotStore
import com.jobeen.hime.input.accessibility.ScreenshotCoordinator
import com.jobeen.hime.input.accessibility.ScreenshotHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.jobeen.hime.ui.theme.prism.PrismWideButton

/**
 * 键盘内截图设置页（E02，Hime 原生 Compose 屏）。
 *
 * - 开关：启用／停用（默认关，走合并门控，见 [KbScreenshotPrefs]）；
 * - 授权状态：无障碍服务已开启／未开启／系统版本不支持，未开启时
 *   截屏按钮不静默失败，给出原因与“去开启无障碍”入口；
 * - 截屏：点“立即截屏”走无障碍接口截当前屏（工具栏按钮同路）；
 * - 框选：预览图上拖动裁剪框（拖框内移动、拖边／角改大小），
 *   保存／复制只取框内；
 * - 保存／复制：存相册（Pictures/Hime）或复制图片 Uri 到剪贴板；
 * - 诚实遗留：常驻浮球未接（F07 悬浮窗只有键盘窗内形态，无系统
 *   悬浮窗宿主）；识字未做（本机无文字识别引擎）。
 *
 * 字符串资源见 strings.xml；回调里不直接调 context.getString，
 * 格式串与文案一律在组合顶层用 stringResource 预取。
 */
@Composable
fun KbScreenshotScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(KbScreenshotPrefs.isEnabled(context)) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var bitmap by remember { mutableStateOf<Bitmap?>(ScreenshotHolder.take()) }
    var crop by remember { mutableStateOf(KbScreenshot.fullCrop()) }
    var refresh by remember { mutableStateOf(0) }

    val auth = remember(refresh) { ScreenshotCoordinator.authStatus(context) }
    val authText = when (auth) {
        KbScreenshot.AuthStatus.AUTHORIZED ->
            stringResource(R.string.kb_screenshot_auth_authorized)
        KbScreenshot.AuthStatus.NOT_AUTHORIZED ->
            stringResource(R.string.kb_screenshot_auth_not_authorized)
        KbScreenshot.AuthStatus.UNSUPPORTED_API ->
            stringResource(R.string.kb_screenshot_auth_unsupported)
    }
    // Lint LocalContextGetResourceValueCall：回调里禁 context.getString，
    // 文案一律在组合顶层预取。
    val disabledText = stringResource(R.string.kb_screenshot_disabled)
    val notAuthorizedText = stringResource(R.string.kb_screenshot_not_authorized)
    val unsupportedText = stringResource(R.string.kb_screenshot_unsupported)
    val unavailableText = stringResource(R.string.kb_screenshot_service_unavailable)
    val failedFormat = stringResource(R.string.kb_screenshot_failed)
    val secureWindowText = stringResource(R.string.kb_screenshot_secure_window)
    val timeoutText = stringResource(R.string.kb_screenshot_timeout)
    val savedText = stringResource(R.string.kb_screenshot_saved)
    val saveFailedText = stringResource(R.string.kb_screenshot_save_failed)
    val copiedText = stringResource(R.string.kb_screenshot_copied)
    val copyFailedText = stringResource(R.string.kb_screenshot_copy_failed)
    val capturingText = stringResource(R.string.kb_screenshot_capturing)

    fun failureMessage(reason: String): String = when (reason) {
        "secure_window" -> secureWindowText
        "timeout" -> timeoutText
        else -> failedFormat.format(reason)
    }

    fun requestCapture() {
        if (!enabled) {
            message = disabledText
            return
        }
        when (ScreenshotCoordinator.authStatus(context)) {
            KbScreenshot.AuthStatus.UNSUPPORTED_API -> {
                message = unsupportedText
                return
            }
            KbScreenshot.AuthStatus.NOT_AUTHORIZED -> {
                message = notAuthorizedText
                return
            }
            KbScreenshot.AuthStatus.AUTHORIZED -> Unit
        }
        busy = true
        message = capturingText
        ScreenshotCoordinator.requestScreenshot(context) { outcome ->
            busy = false
            when (outcome) {
                is ScreenshotCoordinator.Outcome.Captured -> {
                    bitmap = outcome.bitmap
                    crop = KbScreenshot.fullCrop()
                    message = ""
                }
                ScreenshotCoordinator.Outcome.NotAuthorized -> {
                    message = notAuthorizedText
                    refresh++
                }
                ScreenshotCoordinator.Outcome.UnsupportedApi -> {
                    message = unsupportedText
                }
                ScreenshotCoordinator.Outcome.ServiceUnavailable -> {
                    message = unavailableText
                }
                is ScreenshotCoordinator.Outcome.Failed -> {
                    message = failureMessage(outcome.reason)
                }
            }
        }
    }

    fun saveCropped() {
        val source = bitmap ?: return
        scope.launch(Dispatchers.IO) {
            val cropped = ScreenshotStore.crop(source, crop)
            val uri = cropped?.let {
                ScreenshotStore.saveToGallery(
                    context, it, KbScreenshot.fileName(System.currentTimeMillis())
                )
            }
            withContext(Dispatchers.Main) {
                message = if (uri != null) savedText else saveFailedText
            }
        }
    }

    fun copyCropped() {
        val source = bitmap ?: return
        scope.launch(Dispatchers.IO) {
            val cropped = ScreenshotStore.crop(source, crop)
            val uri = cropped?.let {
                ScreenshotStore.saveToGallery(
                    context, it, KbScreenshot.fileName(System.currentTimeMillis())
                )
            }
            val ok = uri != null &&
                ScreenshotStore.copyToClipboard(context, uri, "Hime screenshot")
            withContext(Dispatchers.Main) {
                message = if (ok) copiedText else copyFailedText
            }
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.kb_screenshot_title),
        onBack = onBack,
    ) {
        // Jime 行式：开关进 GroupCard（SwitchRow），授权状态一行、动作按钮竖排
        // 整宽。原来是「Column + 手写 Row/PrismSwitch + 两个整宽按钮并排」：
        // 整页裸在极光上，两个整宽按钮挤在一行还会把文字压窄。
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GroupCard {
                SwitchRow(
                    title = stringResource(R.string.kb_screenshot_enable),
                    subtitle = stringResource(R.string.kb_screenshot_enable_desc),
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        KbScreenshotPrefs.setEnabled(context, it)
                    },
                )
                GroupDivider()
                Text(
                    text = stringResource(R.string.kb_screenshot_auth_status, authText),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }

            if (message.isNotEmpty()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }

            PrismWideButton(
                text = stringResource(R.string.kb_screenshot_open_accessibility),
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        },
                    )
                },
                primary = false,
                modifier = Modifier.fillMaxWidth(),
            )
            PrismWideButton(
                text = stringResource(R.string.kb_screenshot_capture_now),
                onClick = { requestCapture() },
                enabled = enabled && !busy && auth == KbScreenshot.AuthStatus.AUTHORIZED,
                modifier = Modifier.fillMaxWidth(),
            )

            val current = bitmap
            if (current == null) {
                Text(
                    text = stringResource(R.string.kb_screenshot_no_image),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = stringResource(R.string.kb_screenshot_crop_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 约束未被使用（只用 fillMaxWidth + aspectRatio），不用
                // BoxWithConstraints（UnusedBoxWithConstraintsScope）。
                Box(modifier = Modifier.fillMaxWidth()) {
                    val ratio = current.width.toFloat() / current.height.toFloat()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(ratio)
                            .pointerInput(current) {
                                var dragEdge: KbScreenshot.CropEdge? = null
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        val x = offset.x / size.width
                                        val y = offset.y / size.height
                                        dragEdge = KbScreenshot.edgeAt(crop, x, y)
                                    },
                                    onDragEnd = { dragEdge = null },
                                    onDragCancel = { dragEdge = null },
                                    onDrag = { change, dragAmount ->
                                        val edge = dragEdge ?: return@detectDragGestures
                                        change.consume()
                                        val dx = dragAmount.x / size.width
                                        val dy = dragAmount.y / size.height
                                        crop = crop.resize(edge, dx, dy)
                                    },
                                )
                            },
                    ) {
                        Image(
                            bitmap = current.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Canvas(modifier = Modifier.fillMaxWidth().aspectRatio(ratio)) {
                            val w = size.width
                            val h = size.height
                            val left = crop.left * w
                            val top = crop.top * h
                            val right = crop.right * w
                            val bottom = crop.bottom * h
                            // 框外遮暗，框内不挡图。
                            drawRect(Color.Black.copy(alpha = 0.45f), Offset.Zero, Size(w, top))
                            drawRect(
                                Color.Black.copy(alpha = 0.45f),
                                Offset(0f, bottom), Size(w, h - bottom),
                            )
                            drawRect(
                                Color.Black.copy(alpha = 0.45f),
                                Offset(0f, top), Size(left, bottom - top),
                            )
                            drawRect(
                                Color.Black.copy(alpha = 0.45f),
                                Offset(right, top), Size(w - right, bottom - top),
                            )
                            drawRect(
                                color = Color.White,
                                topLeft = Offset(left, top),
                                size = Size(right - left, bottom - top),
                                style = Stroke(width = 2.dp.toPx()),
                            )
                        }
                    }
                }
                PrismWideButton(
                    text = stringResource(R.string.kb_screenshot_save),
                    onClick = { saveCropped() },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                PrismWideButton(
                    text = stringResource(R.string.kb_screenshot_copy),
                    onClick = { copyCropped() },
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Text(
                text = stringResource(R.string.kb_screenshot_float_ball_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.kb_screenshot_ocr_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
