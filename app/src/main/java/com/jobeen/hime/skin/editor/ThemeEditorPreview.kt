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
import com.jobeen.hime.data.keyboard.theme.FontRole
import com.jobeen.hime.data.keyboard.theme.GlobalFonts
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.icon.KeyIconResolver
import com.jobeen.hime.skin.model.SkinStyle

/**
 * 主题编辑器预览（施工方案 §2.3 第 2 条）：
 * 与真机共用同一份键绘制代码——几何走 [KeyLayoutGeometry]
 * （与 BaseKeyboard 同一套行链数学），键面走
 * [KeyFacePainter]（与 KeyView 同一个 Drawable 构造），
 * 配色走 [SkinRenderContext]（草稿上下文，不碰全局单例）。
 *
 * 逐键贴图与背景图同链绘制（皮肤第一批 C 组，取代 M-R11 局限）：
 * 贴图经 [rememberPreviewKeyImages] 异步装载（精灵槽点九/裁剪、
 * 整图资产回落，与 KeyView 面层同口径），盖在颜色键面之上、
 * 文字/图标之下；背景图经 [rememberPreviewBackground] 装载
 * （有效资产决议、模糊/亮度变换、摆放模式与窗口同口径），
 * 垫在候选栏与键盘之下。未就绪/解码失败时回落纯色底与颜色
 * 键面，与真机一致，绝不空白。
 * 图标主题 keys.* 已同口径绘制（KeyIconResolver 与真机同一
 * 解析器：退格／大小写／回车／空格等有主题图时画主题图，
 * 文字键有主题图时藏主文字，与真机 TextKeyView 一致）。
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
    // 调用方状态修订号：状态机是普通类，字段变化不触发重组；
    // 修订号变化保证预览按最新布局/草稿重算（切布局不生效根因）。
    revision: Int = 0,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val scheme = remember(
        state.draft.style, state.draft.schemeId, state.draft.revision,
        baseScheme, appearanceStyle, revision,
    ) {
        state.previewScheme(baseScheme, appearanceStyle)
    }
    val keyDefs = remember(
        state.previewLayout, state.draft.patches, state.draft.revision, scheme, revision,
    ) {
        state.previewKeyDefs(scheme)
    }
    val (layoutId, _) = remember(state.previewLayout, revision) {
        EditorKeyboards.defs(state.previewLayout)
    }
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
    // 图标主题解析器与真机同一入口；revision 变化（切布局／换
    // 主题后重进编辑页）时重建，不读旧主题。解码走加载器缓存，
    // 绘制期逐键取图不重复解码。
    val keyIconResolver = remember(context, revision) {
        KeyIconResolver.forActiveTheme(context)
    }
    // 逐键贴图 + 背景图（与真机同一装载链，见 PreviewFaceImages）。
    val keyImages = rememberPreviewKeyImages(keyDefs, revision)
    val backgroundBitmap = rememberPreviewBackground(scheme, revision)
    // 候选表面图 + 背景摆放/镜像：与真机同一装载与决议（此前
    // 预览方案已投影表面资产却不画、背景不按摆放画，与真机分叉）。
    val candidateSurface = rememberPreviewCandidateSurface(scheme, revision)
    val (backgroundPlacement, backgroundMirror) =
        rememberPreviewBackgroundPlacement(scheme, revision)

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
                keyIconResolver = keyIconResolver,
                keyImages = keyImages,
                backgroundBitmap = backgroundBitmap,
                candidateSurface = candidateSurface,
                backgroundPlacement = backgroundPlacement,
                backgroundMirror = backgroundMirror,
                onGeometry = { lastGeometry = it },
            )
        }.onFailure { e ->
            drawError = e.message ?: e.javaClass.simpleName
            drawPreviewError(drawError!!, density, previewFailedTemplate)
        }
    }
}

/** 预览几何量（纯函数，可单测）：缩放、横移、行高、内容宽。 */
internal data class PreviewMetrics(
    val scale: Float,
    val tx: Float,
    val ty: Float,
    val rowHeightPx: Float,
    val candidateHeightPx: Float,
    val contentWidthPx: Float,
    val contentHeightPx: Float,
)

/**
 * 预览量算：真机键盘铺满窗口宽，预览同口径铺满框宽。
 * 等比（FIT）：不缩放，行高由框高推出（候选栏+底距外均分），
 * 框高不足时键变矮但不左右留黑边——旧口径按内容高 260dp
 * 等比缩小整块键盘，200dp 默认框高下左右各留约 11% 黑边，
 * 键位比例与真机不符（录屏实测）。
 * 1:1（CROP）：行高取真机 54dp，内容超出框高时居中裁剪。
 */
internal fun previewMetrics(
    widthPx: Float,
    heightPx: Float,
    rows: Int,
    mode: PreviewMode,
    density: Float,
): PreviewMetrics {
    val candH = 36f * density
    val bottomPad = 8f * density
    val rowH = when (mode) {
        PreviewMode.FIT ->
            ((heightPx - candH - bottomPad) / rows.coerceAtLeast(1)).coerceAtLeast(1f)
        PreviewMode.CROP -> 54f * density
    }
    val contentH = candH + rowH * rows + bottomPad
    val ty = if (contentH < heightPx) (heightPx - contentH) / 2f else 0f
    return PreviewMetrics(
        scale = 1f, tx = 0f, ty = ty,
        rowHeightPx = rowH, candidateHeightPx = candH,
        contentWidthPx = widthPx, contentHeightPx = contentH,
    )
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
    keyIconResolver: KeyIconResolver,
    keyImages: Map<Pair<Int, Int>, PreviewFaceImages.KeyImages>,
    backgroundBitmap: android.graphics.Bitmap?,
    candidateSurface: android.graphics.drawable.Drawable? = null,
    backgroundPlacement: com.jobeen.hime.skin.image.BackgroundStudioLogic.Placement? = null,
    backgroundMirror: Boolean = false,
    onGeometry: (PreviewGeometry) -> Unit,
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f || keyDefs.isEmpty()) return
    val metrics = previewMetrics(w, h, keyDefs.size, state.previewMode, density)
    val candH = metrics.candidateHeightPx
    val kbHeight = metrics.rowHeightPx * keyDefs.size
    val scale = metrics.scale
    val tx = metrics.tx
    val ty = metrics.ty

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

    // 图标主题 keys.* 主题图（与真机 BaseKeyboard.applyKeyThemeIcon
    // 同口径：取第一个 Press 动作查槽位，tint 取键文字色，基准边
    // 取图标尺寸）；无图回落现有文字／src 图标，绝不留空白键。
    val themedIcons = HashMap<KeyLayoutGeometry.KeyPath, com.jobeen.hime.skin.icon.IconDrawableInfo>()
    for (rect in geometry.rects) {
        val face = KeyFacePainter.resolveFace(scheme, rect.def)
        val basePx = (KeyFacePainter.iconSizeDpOf(rect.def) * density)
            .toInt().coerceAtLeast(1)
        keyIconResolver.drawableInfoForKey(
            def = rect.def,
            tintColor = if (pressedPath == rect.path) face.pressedTextColor else face.textColor,
            baseWidthPx = basePx,
            baseHeightPx = basePx,
        )?.let { themedIcons[rect.path] = it }
    }

    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        native.save()
        native.translate(tx, ty)
        native.scale(scale, scale)
        // 键盘底色 + 背景图（真机窗口同口径：先纯色底，图就绪后
        // 盖图；候选栏半透明时透出背景，与真机一致）。
        native.drawColor(scheme.background)
        if (backgroundBitmap != null) {
            drawPreviewBackground(
                native, backgroundBitmap,
                RectF(0f, 0f, w, candH + kbHeight + 8f * density), scheme,
                placement = backgroundPlacement,
                mirrorEnabled = backgroundMirror,
            )
        }
        // 候选栏（示意词固定，样式全取方案）
        drawCandidateBar(native, w, candH, scheme, density, candidateSurface)
        native.translate(0f, candH)
        // 键：面与文字都走与真机同一份代码
        for (rect in geometry.rects) {
            val face = KeyFacePainter.resolveFace(scheme, rect.def)
            val pressed = pressedPath == rect.path
            val faceRect = RectF(rect.faceLeft, rect.faceTop, rect.faceRight, rect.faceBottom)
            KeyFacePainter.drawFace(native, faceRect, face, pressed, density)
            // 逐键贴图盖在颜色键面之上（真机 KeyView 面层同层序）；
            // 按压有独立贴图时换按压图，无则沿用常态图。
            val images = keyImages[rect.path.row to rect.path.column]
            val faceImage = if (pressed) images?.pressed ?: images?.normal else images?.normal
            if (faceImage != null) {
                faceImage.setBounds(
                    faceRect.left.toInt(), faceRect.top.toInt(),
                    faceRect.right.toInt(), faceRect.bottom.toInt(),
                )
                faceImage.draw(native)
            }
            val label = KeyFacePainter.labelOf(rect.def)
            // 文字键有主题图时藏主文字（真机 TextKeyView 同口径，
            // 如空格装饰图）；图标键本无主文字，不受影响。
            if (label.isNotEmpty() && rect.path !in themedIcons) {
                val sizeDp = KeyFacePainter.labelSizeDpOf(rect.def) * face.textScale
                val typeface = runCatching {
                    val a = rect.def.appearance
                    if (a is KeyDef.Appearance.Text) {
                        GlobalFonts.typefaceFor(context, FontRole.KEY, a.textStyle)
                    } else {
                        null
                    }
                }.getOrNull()
                // 有副文字时主文字上移（真机 bias 0.25/0.8 同口径）。
                val mainRect = if (KeyFacePainter.altLabelOf(rect.def).isNotEmpty()) {
                    RectF(
                        faceRect.left, faceRect.top,
                        faceRect.right, faceRect.top + faceRect.height() * 0.7f,
                    )
                } else {
                    faceRect
                }
                KeyFacePainter.drawLabel(
                    canvas = native,
                    rect = mainRect,
                    text = label,
                    textSizeDp = sizeDp,
                    textColor = if (pressed) face.pressedTextColor else face.textColor,
                    typeface = typeface,
                    density = density,
                    paint = labelPaint,
                )
            }
        }
        // 图标键与副文字：与真机同一份 src/尺寸/染色口径，
        // 不再画空白键（上档/退格/回车/中英此前全空白）。
        for (rect in geometry.rects) {
            val face = KeyFacePainter.resolveFace(scheme, rect.def)
            val pressed = pressedPath == rect.path
            val faceRect = RectF(rect.faceLeft, rect.faceTop, rect.faceRight, rect.faceBottom)
            val themedInfo = themedIcons[rect.path]
            val themed = themedInfo?.drawable
            if (themed != null) {
                if (themedInfo.tintWithTheme) {
                    themed.setTint(
                        if (pressed) face.pressedTextColor else face.textColor,
                    )
                } else {
                    themed.setTintList(null)
                }
                val side = KeyFacePainter.iconSizeDpOf(rect.def) * density
                val cx = faceRect.centerX()
                val cy = faceRect.centerY()
                themed.setBounds(
                    (cx - side / 2f).toInt(), (cy - side / 2f).toInt(),
                    (cx + side / 2f).toInt(), (cy + side / 2f).toInt(),
                )
                themed.draw(native)
            }
            val iconSrc = if (themed != null) 0 else KeyFacePainter.iconSrcOf(rect.def)
            if (iconSrc != 0) {
                val icon = runCatching {
                    androidx.core.content.ContextCompat.getDrawable(context, iconSrc)
                        ?.mutate()
                }.getOrNull()
                if (icon != null) {
                    val side = KeyFacePainter.iconSizeDpOf(rect.def) * density
                    val cx = faceRect.centerX()
                    val cy = faceRect.centerY()
                    icon.setTint(if (pressed) face.pressedTextColor else face.textColor)
                    icon.setBounds(
                        (cx - side / 2f).toInt(), (cy - side / 2f).toInt(),
                        (cx + side / 2f).toInt(), (cy + side / 2f).toInt(),
                    )
                    icon.draw(native)
                }
            }
            val alt = KeyFacePainter.altLabelOf(rect.def)
            if (alt.isNotEmpty()) {
                // 副文字在主文字下方（真机 verticalBias 0.8 同口径），
                // 色取方案 altText，字号取外观副字号。
                val altRect = RectF(
                    faceRect.left,
                    faceRect.top + faceRect.height() * 0.55f,
                    faceRect.right,
                    faceRect.bottom,
                )
                KeyFacePainter.drawLabel(
                    canvas = native,
                    rect = altRect,
                    text = alt,
                    textSizeDp = KeyFacePainter.altLabelSizeDpOf(rect.def),
                    textColor = scheme.altText,
                    typeface = null,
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
    candidateSurface: android.graphics.drawable.Drawable? = null,
) {
    val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = scheme.panel.candidateBackground
    }
    canvas.drawRect(0f, 0f, widthPx, heightPx, bg)
    // 候选字号与真机同投影：主题指定值优先，未指定回落 18 基线。
    val candidateTextSize = (scheme.candidateTextSizeSp ?: 18f) * density
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = candidateTextSize
        color = scheme.panel.candidateText
    }
    val hiBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = scheme.panel.preferredBackground ?: scheme.background
    }
    val hiText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = candidateTextSize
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
        } else if (candidateSurface != null) {
            // 常态药丸底画表面图（真机 KawaiiPanelRenderer 同口径：
            // 首选仍色底、表面图只垫常态候选）。
            candidateSurface.setBounds(
                (x - 6f * density).toInt(), (4f * density).toInt(),
                (x + w + 6f * density).toInt(), (heightPx - 4f * density).toInt(),
            )
            candidateSurface.draw(canvas)
            canvas.drawText(word, x, baseline, textPaint)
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
