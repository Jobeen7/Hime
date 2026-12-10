// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import com.jobeen.hime.R
import androidx.compose.ui.unit.dp
import com.jobeen.hime.data.keyboard.theme.FontRole
import com.jobeen.hime.data.keyboard.theme.GlobalFonts
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.model.SkinStyle

/**
 * 主题编辑器预览（施工方案 §2.3 第 2 条）：
 * 与真机共用同一份键绘制代码——几何走 [KeyLayoutGeometry]
 * （与 BaseKeyboard 同一套行链数学），键面走
 * [KeyFacePainter]（与 KeyView 同一个 Drawable 构造），
 * 配色走 [SkinRenderContext]（草稿上下文，不碰全局单例）。
 *
 * 预览局限（M-R11）：只画颜色键面，不画逐键贴图
 * （normalImage／pressedImage／左连／右连贴图），不画背景图——
 * 贴图／背景图渲染须异步解码进 Compose Canvas，属功能级工作，
 * 本批只明确标注，不补渲染。编辑贴图／背景图后请以真机键盘为准。
 *
 * 失败必须可见：绘制全程包 runCatching，异常直接画在预览
 * 左上角红字；行宽和超限（键被挤压）同样红字警示，不许静默
 * 画一张挤压后的键盘当正常。
 * 交互与真机同形：按下变色、抬起选中该键（供「按键」页签编辑）、
 * 长按显示 popup 气泡（只读）。不接任何输入逻辑。
 */
@Composable
fun ThemeEditorPreview(
    state: ThemeEditorState,
    baseScheme: KeyboardColors.ColorScheme,
    modifier: Modifier = Modifier,
    // M-U1：已激活的外观样式（调用方从 AppearanceStore 取；null = 无外观激活），
    // 预览按真机顺序算（草稿 → 再叠外观层）。
    appearanceStyle: SkinStyle? = null,
    onKeyTapped: (KeyLayoutGeometry.KeyPath) -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val scheme = remember(
        state.draft.style, state.draft.schemeId, state.draft.revision,
        baseScheme, appearanceStyle,
    ) {
        state.previewScheme(baseScheme, appearanceStyle)
    }
    val keyDefs = remember(state.previewLayout, state.draft.patches, state.draft.revision, scheme) {
        state.previewKeyDefs(scheme)
    }
    val (layoutId, _) = remember(state.previewLayout) { EditorKeyboards.defs(state.previewLayout) }
    // 第七遍 G3-P2-3：诊断模板在组合时按当前语言解析，绘制时只做格式化。
    val rowSqueezedTemplate = stringResource(R.string.theme_editor_preview_row_squeezed)
    val previewFailedTemplate = stringResource(R.string.theme_editor_preview_failed)
    var pressedPath by remember { mutableStateOf<KeyLayoutGeometry.KeyPath?>(null) }
    var popupPath by remember { mutableStateOf<KeyLayoutGeometry.KeyPath?>(null) }
    var drawError by remember { mutableStateOf<String?>(null) }
    // 上次绘制的几何（供命中检测用；绘制时更新）。
    var lastGeometry by remember {
        mutableStateOf<PreviewGeometry?>(null)
    }

    val labelPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    Canvas(
        modifier = modifier.pointerInput(keyDefs, state.previewMode) {
            detectTapGestures(
                onPress = { offset ->
                    val hit = lastGeometry?.hitTest(offset.x, offset.y)
                    if (hit != null) {
                        pressedPath = hit
                        popupPath = null
                        tryAwaitRelease()
                        pressedPath = null
                    }
                },
                onTap = { offset ->
                    val hit = lastGeometry?.hitTest(offset.x, offset.y)
                    if (hit != null) {
                        state.selectKey(hit)
                        onKeyTapped(hit)
                    }
                },
                onLongPress = { offset ->
                    val hit = lastGeometry?.hitTest(offset.x, offset.y)
                    if (hit != null) popupPath = hit
                },
            )
        },
    ) {
        runCatching {
            drawError = null
            drawPreviewContent(
                state = state,
                scheme = scheme,
                keyDefs = keyDefs,
                layoutId = layoutId,
                density = density,
                rowSqueezedTemplate = rowSqueezedTemplate,
                context = context,
                pressedPath = pressedPath,
                popupPath = popupPath,
                labelPaint = labelPaint,
                onGeometry = { lastGeometry = it },
            )
        }.onFailure { e ->
            drawError = e.message ?: e.javaClass.simpleName
            drawPreviewError(drawError!!, density, previewFailedTemplate)
        }
    }
}

private data class PreviewGeometry(
    val rects: List<KeyLayoutGeometry.KeyRect>,
    val scale: Float,
    val tx: Float,
    val ty: Float,
    val contentTop: Float,
) {
    fun hitTest(x: Float, y: Float): KeyLayoutGeometry.KeyPath? {
        val cx = (x - tx) / scale
        val cy = (y - ty) / scale - contentTop
        // 跨行键后画，先命中后画的（与绘制顺序一致）。
        for (rect in rects.asReversed()) {
            if (cx >= rect.left && cx <= rect.right && cy >= rect.top && cy <= rect.bottom) {
                return rect.path
            }
        }
        return null
    }
}

private fun DrawScope.drawPreviewContent(
    state: ThemeEditorState,
    scheme: KeyboardColors.ColorScheme,
    keyDefs: List<List<KeyDef>>,
    layoutId: String,
    density: Float,
    rowSqueezedTemplate: String,
    context: android.content.Context,
    pressedPath: KeyLayoutGeometry.KeyPath?,
    popupPath: KeyLayoutGeometry.KeyPath?,
    labelPaint: Paint,
    onGeometry: (PreviewGeometry) -> Unit,
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f || keyDefs.isEmpty()) return
    val rowH = 54.dp.toPx()
    val candH = 36.dp.toPx()
    val bottomPad = 8.dp.toPx()
    val kbHeight = rowH * keyDefs.size
    val contentW = w
    val contentH = candH + kbHeight + bottomPad
    val scale = when (state.previewMode) {
        PreviewMode.FIT -> minOf(w / contentW, h / contentH)
        PreviewMode.CROP -> maxOf(w / contentW, h / contentH)
    }
    val tx = (w - contentW * scale) / 2f
    val ty = if (contentH * scale < h) (h - contentH * scale) / 2f else 0f

    val geometry = KeyLayoutGeometry.layout(
        layoutId = layoutId,
        keyLayout = keyDefs,
        widthPx = w,
        heightPx = kbHeight,
        hMarginDp = scheme.keyHMargin,
        vMarginDp = scheme.keyVMargin,
        density = density,
    )
    onGeometry(PreviewGeometry(geometry.rects, scale, tx, ty, candH))

    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        native.save()
        native.translate(tx, ty)
        native.scale(scale, scale)
        // 键盘底色
        native.drawColor(scheme.background)
        // 候选栏（示意词固定，样式全取方案）
        drawCandidateBar(native, w, candH, scheme, density)
        native.translate(0f, candH)
        // 键：面与文字都走与真机同一份代码
        for (rect in geometry.rects) {
            val face = KeyFacePainter.resolveFace(scheme, rect.def)
            val pressed = pressedPath == rect.path
            val faceRect = RectF(rect.faceLeft, rect.faceTop, rect.faceRight, rect.faceBottom)
            KeyFacePainter.drawFace(native, faceRect, face, pressed, density)
            val label = KeyFacePainter.labelOf(rect.def)
            if (label.isNotEmpty()) {
                val sizeDp = KeyFacePainter.labelSizeDpOf(rect.def) * face.textScale
                val typeface = runCatching {
                    val a = rect.def.appearance
                    if (a is KeyDef.Appearance.Text) {
                        GlobalFonts.typefaceFor(context, FontRole.KEY, a.textStyle)
                    } else {
                        null
                    }
                }.getOrNull()
                KeyFacePainter.drawLabel(
                    canvas = native,
                    rect = faceRect,
                    text = label,
                    textSizeDp = sizeDp,
                    textColor = if (pressed) face.pressedTextColor else face.textColor,
                    typeface = typeface,
                    density = density,
                    paint = labelPaint,
                )
            }
        }
        // 选中描边
        state.selectedKey?.let { sel ->
            geometry.rectOf(sel)?.let { rect ->
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = 0xFFE8C87A.toInt()
                    strokeWidth = 2f * density
                }
                native.drawRoundRect(
                    RectF(rect.faceLeft, rect.faceTop, rect.faceRight, rect.faceBottom),
                    scheme.cornerRadius * density, scheme.cornerRadius * density, paint,
                )
            }
        }
        // 长按气泡（只读）：popup 的 Preview 文案横排，首格高亮
        popupPath?.let { path ->
            geometry.rectOf(path)?.let { rect ->
                val labels = rect.def.popups
                    ?.filterIsInstance<KeyDef.Popup.Preview>()
                    ?.map { it.content }
                    ?.filter { it.isNotBlank() }
                    .orEmpty()
                if (labels.isNotEmpty()) {
                    drawPopupStrip(native, rect, labels, scheme, density)
                }
            }
        }
        native.restore()
    }
    // 行宽和超限：红字警示（不静默画挤压键盘）
    if (geometry.issues.isNotEmpty()) {
        val first = geometry.issues.first()
        drawContext.canvas.nativeCanvas.apply {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFF6B6B.toInt()
                textSize = 11f * density
            }
            drawText(
                String.format(rowSqueezedTemplate, first.row + 1, first.sum),
                8f * density, 18f * density, paint,
            )
        }
    }
}

private fun drawCandidateBar(
    canvas: android.graphics.Canvas,
    widthPx: Float,
    heightPx: Float,
    scheme: KeyboardColors.ColorScheme,
    density: Float,
) {
    val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = scheme.panel.candidateBackground
    }
    canvas.drawRect(0f, 0f, widthPx, heightPx, bg)
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 16f * density
        color = scheme.panel.candidateText
    }
    val hiBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = scheme.panel.preferredBackground ?: scheme.background
    }
    val hiText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 16f * density
        color = scheme.panel.preferredText ?: scheme.panel.candidateText
    }
    val fm = textPaint.fontMetrics
    val baseline = (heightPx - (fm.bottom - fm.top)) / 2f - fm.top
    var x = 12f * density
    for ((i, word) in listOf("好", "号", "郝", "浩").withIndex()) {
        val w = textPaint.measureText(word)
        if (i == 0) {
            canvas.drawRoundRect(
                RectF(x - 6f * density, 4f * density, x + w + 6f * density, heightPx - 4f * density),
                6f * density, 6f * density, hiBg,
            )
            canvas.drawText(word, x, baseline, hiText)
        } else {
            canvas.drawText(word, x, baseline, textPaint)
        }
        x += w + 20f * density
    }
}

private fun drawPopupStrip(
    canvas: android.graphics.Canvas,
    rect: KeyLayoutGeometry.KeyRect,
    labels: List<String>,
    scheme: KeyboardColors.ColorScheme,
    density: Float,
) {
    val cellW = 44f * density
    val cellH = 40f * density
    val totalW = cellW * labels.size
    val cx = (rect.left + rect.right) / 2f
    var top = rect.top - cellH - 4f * density
    if (top < 0f) top = 0f
    val left = (cx - totalW / 2f).coerceIn(0f, 10000f)
    val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = scheme.panel.candidateBackground
    }
    val selBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = scheme.panel.preferredBackground ?: scheme.background
    }
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 15f * density
        color = scheme.panel.candidateText
        textAlign = Paint.Align.CENTER
    }
    val selText = Paint(text).apply {
        color = scheme.panel.preferredText ?: scheme.panel.candidateText
    }
    labels.forEachIndexed { i, label ->
        val cell = RectF(left + i * cellW, top, left + (i + 1) * cellW, top + cellH)
        canvas.drawRoundRect(cell, 6f * density, 6f * density, if (i == 0) selBg else bg)
        val fm = text.fontMetrics
        canvas.drawText(
            label, cell.centerX(),
            cell.centerY() - (fm.ascent + fm.descent) / 2f,
            if (i == 0) selText else text,
        )
    }
}

private fun DrawScope.drawPreviewError(message: String, density: Float, failedTemplate: String) {
    drawContext.canvas.nativeCanvas.apply {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFF6B6B.toInt()
            textSize = 11f * density
        }
        drawText(String.format(failedTemplate, message).take(60), 8f * density, 18f * density, paint)
    }
}
