// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.keyboard.theme.FontRole
import com.jobeen.hime.data.keyboard.theme.GlobalFonts
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.editor.KeyFacePainter
import com.jobeen.hime.skin.editor.KeyLayoutGeometry
import com.jobeen.hime.skin.editor.PreviewFaceImages
import com.jobeen.hime.skin.editor.drawPreviewBackground
import com.jobeen.hime.skin.editor.rememberPreviewBackground
import com.jobeen.hime.skin.editor.rememberPreviewBackgroundPlacement
import com.jobeen.hime.skin.editor.rememberPreviewKeyImages
import com.jobeen.hime.skin.icon.KeyIconResolver
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.layout.LayoutModel

/**
 * 布局编辑器整页真键盘预览（皮肤第一批 C 组）。
 *
 * 对照来源仓 B 的整页预览形态（左栏+中央网格+右栏+底行同屏、
 * 点选网格/栏位键、选中描边）与真键盘预览形态（预览内嵌真键盘
 * 同一渲染链、按键检查器点选）：Hime 布局模型只有左栏
 * （aux_bar）+ 行（底行即末行），故整页 = 左栏全高 + 全部行
 * 同屏；绘制不另造一套——键定义走真机自创布局同一装配
 * （[PreviewFaceImages.layoutKeyDefs]：LayoutKeyDefBuilder +
 * keyStyles 逐键贴图装配），几何走 [KeyLayoutGeometry]（与
 * BaseKeyboard 同一行链数学），键面走 [KeyFacePainter]，图标
 * 主题、逐键贴图、背景图与主题编辑器预览同一装载链。
 *
 * 点选网格键/侧栏键经 [onSelect] 交检查器编辑；按下变色与
 * 真机同形，不接任何输入逻辑。
 */
sealed interface LayoutPreviewSelection {
    data class Grid(val row: Int, val column: Int) : LayoutPreviewSelection
    data class Aux(val index: Int) : LayoutPreviewSelection
}

/** 侧栏项矩形（纯函数，可单测）：栏面框内等分全高，与真机侧栏竖排同序。 */
internal fun auxItemRects(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    count: Int,
    vMarginPx: Float,
): List<RectF> {
    if (count <= 0 || right <= left || bottom <= top) return emptyList()
    val itemH = (bottom - top) / count
    return (0 until count).map { i ->
        RectF(
            left,
            top + i * itemH + vMarginPx,
            right,
            top + (i + 1) * itemH - vMarginPx,
        )
    }
}

@Composable
fun LayoutFullPreview(
    model: LayoutModel,
    scheme: KeyboardColors.ColorScheme,
    selected: LayoutPreviewSelection?,
    onSelect: (LayoutPreviewSelection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    // 真机同一装配：布局模型 → 键定义 → keyStyles 逐键贴图装配。
    val keyDefs = remember(model) {
        val keyStyles = runCatching {
            com.jobeen.hime.skin.store.SkinSnapshotFactory.peekActive()?.style?.keyStyles
        }.getOrNull() ?: emptyMap()
        PreviewFaceImages.layoutKeyDefs(model, keyStyles)
    }
    val keyImages = rememberPreviewKeyImages(keyDefs)
    val backgroundBitmap = rememberPreviewBackground(scheme)
    val (backgroundPlacement, backgroundMirror) =
        rememberPreviewBackgroundPlacement(scheme)
    val keyIconResolver = remember(context) { KeyIconResolver.forActiveTheme(context) }
    val labelPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val rowSqueezedTemplate = stringResource(R.string.theme_editor_preview_row_squeezed)
    val previewDescription = stringResource(R.string.layout_editor_preview)
    var pressed by remember { mutableStateOf<LayoutPreviewSelection?>(null) }
    var hitTargets by remember {
        mutableStateOf<List<Pair<LayoutPreviewSelection, RectF>>>(emptyList())
    }
    val rows = keyDefs.size.coerceAtLeast(1)
    val heightDp = (rows * 54).coerceIn(54, 380)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .testTag("layout_full_preview")
            .semantics { contentDescription = previewDescription }
            .pointerInput(keyDefs) {
                detectTapGestures(
                    onPress = { offset ->
                        val hit = hitTargets.asReversed().firstOrNull { (_, rect) ->
                            offset.x >= rect.left && offset.x <= rect.right &&
                                offset.y >= rect.top && offset.y <= rect.bottom
                        }?.first
                        if (hit != null) {
                            pressed = hit
                            tryAwaitRelease()
                            pressed = null
                        }
                    },
                    onTap = { offset ->
                        hitTargets.asReversed().firstOrNull { (_, rect) ->
                            offset.x >= rect.left && offset.x <= rect.right &&
                                offset.y >= rect.top && offset.y <= rect.bottom
                        }?.first?.let(onSelect)
                    },
                )
            },
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f || keyDefs.isEmpty()) return@Canvas
        val geometry = KeyLayoutGeometry.layout(
            layoutId = model.layoutId,
            keyLayout = keyDefs,
            widthPx = w,
            heightPx = h,
            hMarginDp = scheme.keyHMargin,
            vMarginDp = scheme.keyVMargin,
            density = density,
            rowHeightWeights = model.rowHeightWeights?.map { it.toFloat() },
        )
        // 侧栏占位键（SidePannel 跨行）→ 栏项矩形；其余键即网格键。
        val auxKeys = model.auxBar?.keys.orEmpty()
        val placeholder = geometry.rects.firstOrNull {
            it.def.appearance is KeyDef.Appearance.SidePannel
        }
        val auxRects = if (placeholder != null && auxKeys.isNotEmpty()) {
            auxItemRects(
                placeholder.faceLeft, placeholder.faceTop,
                placeholder.faceRight, placeholder.faceBottom,
                auxKeys.size, scheme.keyVMargin * density,
            )
        } else {
            emptyList()
        }
        // 占位键占首行首列：网格键列号须扣掉占位，才与模型行内下标一致。
        fun modelColumn(rect: KeyLayoutGeometry.KeyRect): Int =
            if (placeholder != null && rect.path.row == 0) {
                rect.path.column - 1
            } else {
                rect.path.column
            }
        val targets = ArrayList<Pair<LayoutPreviewSelection, RectF>>()
        for (rect in geometry.rects) {
            if (rect.def.appearance is KeyDef.Appearance.SidePannel) continue
            targets += LayoutPreviewSelection.Grid(rect.path.row, modelColumn(rect)) to
                RectF(rect.left, rect.top, rect.right, rect.bottom)
        }
        auxRects.forEachIndexed { index, rect ->
            targets += LayoutPreviewSelection.Aux(index) to rect
        }
        hitTargets = targets

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.drawColor(scheme.background)
            if (backgroundBitmap != null) {
                drawPreviewBackground(
                    native, backgroundBitmap, RectF(0f, 0f, w, h), scheme,
                    placement = backgroundPlacement,
                    mirrorEnabled = backgroundMirror,
                )
            }
            // 网格键：面 + 贴图 + 文字/副文字/图标，与主题预览同一画法。
            for (rect in geometry.rects) {
                if (rect.def.appearance is KeyDef.Appearance.SidePannel) continue
                val at = LayoutPreviewSelection.Grid(rect.path.row, modelColumn(rect))
                val isPressed = pressed == at
                val face = KeyFacePainter.resolveFace(scheme, rect.def)
                val faceRect = RectF(rect.faceLeft, rect.faceTop, rect.faceRight, rect.faceBottom)
                KeyFacePainter.drawFace(native, faceRect, face, isPressed, density)
                val images = keyImages[rect.path.row to rect.path.column]
                val faceImage = if (isPressed) {
                    images?.pressed ?: images?.normal
                } else {
                    images?.normal
                }
                if (faceImage != null) {
                    faceImage.setBounds(
                        faceRect.left.toInt(), faceRect.top.toInt(),
                        faceRect.right.toInt(), faceRect.bottom.toInt(),
                    )
                    faceImage.draw(native)
                }
                drawKeyForeground(
                    native, rect.def, faceRect, face, isPressed, scheme,
                    density, labelPaint, keyIconResolver, context,
                )
                if (selected == at) drawSelection(native, faceRect, scheme, density)
            }
            // 侧栏项：全高竖排，面色/文字与真机侧栏同口径
            // （Alternative 变体、15dp 字号，见 toSidePanelDefs）。
            val sideDefs = LayoutKeyDefBuilder.toSidePanelDefs(model)
            auxRects.forEachIndexed { index, rect ->
                val def = sideDefs.getOrNull(index) ?: return@forEachIndexed
                val at = LayoutPreviewSelection.Aux(index)
                val isPressed = pressed == at
                val face = KeyFacePainter.resolveFace(scheme, def)
                KeyFacePainter.drawFace(native, rect, face, isPressed, density)
                KeyFacePainter.drawLabel(
                    canvas = native,
                    rect = rect,
                    text = KeyFacePainter.labelOf(def),
                    textSizeDp = 15f,
                    textColor = if (isPressed) face.pressedTextColor else face.textColor,
                    typeface = null,
                    density = density,
                    paint = labelPaint,
                )
                if (selected == at) drawSelection(native, rect, scheme, density)
            }
            // 行宽和超限红字警示（与主题预览同口径，不静默画挤压键盘）。
            if (geometry.issues.isNotEmpty()) {
                val first = geometry.issues.first()
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFFF6B6B.toInt()
                    textSize = 11f * density
                }
                native.drawText(
                    String.format(rowSqueezedTemplate, first.row + 1, first.sum),
                    8f * density, 18f * density, paint,
                )
            }
        }
    }
}

/** 选中描边：与主题编辑器预览同一金色描边。 */
private fun drawSelection(
    canvas: android.graphics.Canvas,
    rect: RectF,
    scheme: KeyboardColors.ColorScheme,
    density: Float,
) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFFE8C87A.toInt()
        strokeWidth = 2f * density
    }
    canvas.drawRoundRect(
        rect, scheme.cornerRadius * density, scheme.cornerRadius * density, paint,
    )
}

/** 键前景：图标主题图 > 主文字 + 副文字，与主题预览同一口径。 */
private fun drawKeyForeground(
    canvas: android.graphics.Canvas,
    def: KeyDef,
    faceRect: RectF,
    face: KeyFacePainter.KeyFace,
    pressed: Boolean,
    scheme: KeyboardColors.ColorScheme,
    density: Float,
    labelPaint: Paint,
    keyIconResolver: KeyIconResolver,
    context: android.content.Context,
) {
    val basePx = (KeyFacePainter.iconSizeDpOf(def) * density).toInt().coerceAtLeast(1)
    val themedInfo = keyIconResolver.drawableInfoForKey(
        def = def,
        tintColor = if (pressed) face.pressedTextColor else face.textColor,
        baseWidthPx = basePx,
        baseHeightPx = basePx,
    )
    val label = KeyFacePainter.labelOf(def)
    if (label.isNotEmpty() && themedInfo == null) {
        val mainRect = if (KeyFacePainter.altLabelOf(def).isNotEmpty()) {
            RectF(
                faceRect.left, faceRect.top,
                faceRect.right, faceRect.top + faceRect.height() * 0.7f,
            )
        } else {
            faceRect
        }
        val typeface = runCatching {
            val a = def.appearance
            if (a is KeyDef.Appearance.Text) {
                GlobalFonts.typefaceFor(context, FontRole.KEY, a.textStyle)
            } else {
                null
            }
        }.getOrNull()
        KeyFacePainter.drawLabel(
            canvas = canvas,
            rect = mainRect,
            text = label,
            textSizeDp = KeyFacePainter.labelSizeDpOf(def) * face.textScale,
            textColor = if (pressed) face.pressedTextColor else face.textColor,
            typeface = typeface,
            density = density,
            paint = labelPaint,
        )
    }
    val themed = themedInfo?.drawable
    if (themed != null) {
        if (themedInfo.tintWithTheme) {
            themed.setTint(if (pressed) face.pressedTextColor else face.textColor)
        } else {
            themed.setTintList(null)
        }
        val side = KeyFacePainter.iconSizeDpOf(def) * density
        val cx = faceRect.centerX()
        val cy = faceRect.centerY()
        themed.setBounds(
            (cx - side / 2f).toInt(), (cy - side / 2f).toInt(),
            (cx + side / 2f).toInt(), (cy + side / 2f).toInt(),
        )
        themed.draw(canvas)
    } else {
        val iconSrc = KeyFacePainter.iconSrcOf(def)
        if (iconSrc != 0) {
            val icon = runCatching {
                androidx.core.content.ContextCompat.getDrawable(context, iconSrc)?.mutate()
            }.getOrNull()
            if (icon != null) {
                val side = KeyFacePainter.iconSizeDpOf(def) * density
                val cx = faceRect.centerX()
                val cy = faceRect.centerY()
                icon.setTint(if (pressed) face.pressedTextColor else face.textColor)
                icon.setBounds(
                    (cx - side / 2f).toInt(), (cy - side / 2f).toInt(),
                    (cx + side / 2f).toInt(), (cy + side / 2f).toInt(),
                )
                icon.draw(canvas)
            }
        }
    }
    val alt = KeyFacePainter.altLabelOf(def)
    if (alt.isNotEmpty()) {
        KeyFacePainter.drawLabel(
            canvas = canvas,
            rect = RectF(
                faceRect.left, faceRect.top + faceRect.height() * 0.55f,
                faceRect.right, faceRect.bottom,
            ),
            text = alt,
            textSizeDp = KeyFacePainter.altLabelSizeDpOf(def),
            textColor = scheme.altText,
            typeface = null,
            density = density,
            paint = labelPaint,
        )
    }
}
