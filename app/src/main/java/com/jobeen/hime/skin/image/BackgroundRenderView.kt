// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.image

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.PowerManager
import android.graphics.RectF
import android.view.View
import com.jobeen.hime.skin.model.SkinBackgroundGradient
import com.jobeen.hime.skin.model.parseSkinHexColor

/**
 * 背景图渲染层：摆放框＋动态变换＋镜像填充＋轮播淡入，一层画完。
 *
 * 两种形态共用同一绘制：卡内层（铺满键盘卡，摆放框没盖满时
 * 镜像瓦填两侧与底部导航区）与卡外镜像层（根视图里垫在键盘
 * 卡下，卡窄于根时两侧/下方镜像延伸，接缝同色）。动态变换
 * （缩放/平移）作用于整层绘制，镜像与主图一起动、接缝不裂。
 * 玻璃模糊由窗口对本层挂 RenderEffect（只作用背景层）。
 *
 * 热路径约束：onDraw 不分配（Paint/RectF/Path 预分配）、不解码、
 * 不读盘；位图由窗口在主题刷新/换图时异步解码后喂入，内存
 * 上限＝当前＋淡出中上一张（窗口持有，本层只引用）。
 */
class BackgroundRenderView(context: Context) : View(context) {

    /** 当前位图（窗口喂入；null 时只铺底色）。 */
    var bitmap: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    /**
     * GIF 动图层（窗口喂入）：非空时盖在首帧位图之上按 cover
     * 绘制并循环播放；不可见/脱窗/省电时停播。镜像层不挂动图
     * （同一 drawable 不能两处设 bounds），镜像仍画首帧。
     */
    // 动图只由 requestAnimated 在 Android 9+ 供给，低版本恒 null。
    @SuppressLint("NewApi")
    var animatedDrawable: AnimatedImageDrawable? = null
        set(value) {
            field?.callback = null
            field?.stop()
            field = value
            value?.callback = this
            refreshAnimatedPlayback()
            invalidate()
        }

    @SuppressLint("NewApi")
    private fun refreshAnimatedPlayback() {
        val drawable = animatedDrawable ?: return
        val powerSave = (context.getSystemService(Context.POWER_SERVICE)
            as? PowerManager)?.isPowerSaveMode == true
        if (isAttachedToWindow && isShown && !powerSave) {
            if (!drawable.isRunning) drawable.start()
        } else if (drawable.isRunning) {
            drawable.stop()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshAnimatedPlayback()
    }

    @SuppressLint("NewApi")
    override fun onDetachedFromWindow() {
        animatedDrawable?.stop()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: android.view.View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        refreshAnimatedPlayback()
    }

    override fun invalidateDrawable(drawable: Drawable) {
        if (drawable === animatedDrawable) invalidate()
        else super.invalidateDrawable(drawable)
    }

    /** 当前位图的摆放；null 表示按旧主题 mode 摆放。 */
    var placement: BackgroundStudioLogic.Placement? = null

    /** 旧主题 backgroundImageMode（placement 为 null 时用）。 */
    var legacyMode: String = "fill"

    /** 玻璃路旧几何：fill 为居中裁剪（非玻璃为拉伸铺满）。 */
    var legacyGlassCrop: Boolean = false

    /** Explicit source image alignment uses cover instead of legacy stretch. */
    var imageVerticalAlignment: String? = null

    /** A shader is built only when theme or bounds change, never on every draw. */
    var gradient: SkinBackgroundGradient? = null
        set(value) {
            if (field == value) return
            field = value
            refreshGradient()
            invalidate()
        }

    /** 轮播淡出中的上一张（淡入完成由窗口清掉引用）。 */
    var previousBitmap: Bitmap? = null
    var previousPlacement: BackgroundStudioLogic.Placement? = null

    /** 当前图淡入透明度 0..1（1＝无淡入）。 */
    var fadeAlpha: Float = 1f

    /** 动态变换（窗口时钟喂入；恒等时静止）。 */
    var motion: BackgroundStudioLogic.MotionTransform =
        BackgroundStudioLogic.MotionTransform.Identity

    /** 镜像延伸开关（框内填充＋卡外延伸同开关）。 */
    var mirrorEnabled: Boolean = false

    /** 底色（图没盖满/未解码时铺）。 */
    var baseColor: Int = 0

    /**
     * 卡外镜像形态：非空时本层是根坐标系镜像层，矩形为键盘卡
     * 在根内的位置（left/top/width/height）；null 为卡内层。
     */
    var outsideCard: RectF? = null

    /** 亮度色滤镜（与 ImageView 同口径的设置口，窗口玻璃路用）。 */
    var colorFilter: ColorFilter? = null
        set(value) {
            field = value
            paint.colorFilter = value
            invalidate()
        }

    fun clearColorFilter() {
        colorFilter = null
    }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val gradientPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        refreshGradient()
    }

    private fun refreshGradient() {
        val ramp = gradient
        val colors = ramp?.colors?.mapNotNull(::parseSkinHexColor).orEmpty()
        gradientPaint.shader = if (width > 0 && height > 0 && colors.size >= 2) {
            val end = backgroundGradientEnd(ramp?.direction, width.toFloat(), height.toFloat())
            LinearGradient(0f, 0f, end.first, end.second, colors.toIntArray(), null, Shader.TileMode.CLAMP)
        } else null
    }

    // 镜像瓦缓存：同一摆放/框尺寸下逐帧复用，不在绘制里重算分配。
    private var tileCacheKey: String? = null
    private var tileCache: List<BackgroundStudioLogic.MirrorTile> = emptyList()

    private fun mirrorTiles(
        w: Float,
        h: Float,
        frame: BackgroundStudioLogic.Frame,
    ): List<BackgroundStudioLogic.MirrorTile> {
        val key = "$w,$h,${frame.left},${frame.top},${frame.width},${frame.height}"
        if (key != tileCacheKey) {
            tileCacheKey = key
            tileCache = BackgroundStudioLogic.mirrorTiles(w, h, frame)
        }
        return tileCache
    }
    private val dstRect = RectF()
    private val clipPath = Path()

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val card = outsideCard
        if (card == null) {
            drawCardContent(canvas, w, h)
            return
        }
        // 卡外镜像：只画卡外区域，卡内由卡内层与键盘本体盖住。
        if (!mirrorEnabled || bitmap == null || card.width() <= 0f || card.height() <= 0f) {
            return
        }
        val tiles = BackgroundStudioLogic.outsideMirrorTiles(
            w, h, card.left, card.top, card.width(), card.height(),
        )
        if (tiles.isEmpty()) return
        canvas.save()
        clipPath.reset()
        clipPath.addRect(0f, 0f, w, h, Path.Direction.CW)
        clipPath.addRect(card, Path.Direction.CCW)
        canvas.clipPath(clipPath)
        for (tile in tiles) {
            canvas.save()
            canvas.translate(tile.left, tile.top)
            canvas.scale(
                if (tile.flipX) -1f else 1f,
                if (tile.flipY) -1f else 1f,
                card.width() / 2f, card.height() / 2f,
            )
            drawCardContent(canvas, card.width(), card.height())
            canvas.restore()
        }
        canvas.restore()
    }

    /** 在 [w]×[h] 框内画底色＋镜像瓦＋主图（动态变换作用于整框）。 */
    @SuppressLint("NewApi") // 动图层只在 Android 9+ 非空。
    private fun drawCardContent(canvas: Canvas, w: Float, h: Float) {
        canvas.drawColor(baseColor)
        if (gradientPaint.shader != null) canvas.drawRect(0f, 0f, w, h, gradientPaint)
        val current = bitmap ?: return
        if (current.isRecycled) return
        canvas.save()
        // 动态变换：绕框中心缩放再平移；|shift|≤(scale-1)/2 时
        // 盖满的图四边不露底（轨迹已保证）。
        val m = motion
        if (!m.isIdentity) {
            canvas.translate(m.shiftX * w, m.shiftY * h)
            canvas.scale(m.scale, m.scale, w / 2f, h / 2f)
        }
        val previous = previousBitmap
        if (previous != null && !previous.isRecycled && fadeAlpha < 1f) {
            drawPlaced(canvas, previous, previousPlacement, w, h, alpha = 1f)
            drawPlaced(canvas, current, placement, w, h, alpha = fadeAlpha)
        } else {
            drawPlaced(canvas, current, placement, w, h, alpha = 1f)
            // 放大/缩小走到头的渐变回起点：同图按 fadeScale 再盖一层。
            val fadeScale = m.fadeScale
            if (fadeScale != null && m.fadeAlpha > 0f) {
                canvas.save()
                val ratio = fadeScale / m.scale
                canvas.scale(ratio, ratio, w / 2f, h / 2f)
                drawPlaced(canvas, current, placement, w, h, alpha = m.fadeAlpha)
                canvas.restore()
            }
        }
        animatedDrawable?.let { drawable ->
            val iw = drawable.intrinsicWidth.coerceAtLeast(1).toFloat()
            val ih = drawable.intrinsicHeight.coerceAtLeast(1).toFloat()
            val scale = maxOf(w / iw, h / ih)
            val dw = (iw * scale).toInt()
            val dh = (ih * scale).toInt()
            drawable.setBounds(
                ((w - dw) / 2f).toInt(), ((h - dh) / 2f).toInt(),
                ((w + dw) / 2f).toInt(), ((h + dh) / 2f).toInt(),
            )
            drawable.alpha = 255
            drawable.colorFilter = colorFilter
            drawable.draw(canvas)
        }
        canvas.restore()
    }

    /** 按摆放画一张图；镜像开时先平铺镜像瓦填没盖满处。 */
    private fun drawPlaced(
        canvas: Canvas,
        bmp: Bitmap,
        place: BackgroundStudioLogic.Placement?,
        w: Float,
        h: Float,
        alpha: Float,
    ) {
        val frame = if (place != null) {
            BackgroundStudioLogic.place(
                bmp.width.toFloat(), bmp.height.toFloat(), w, h, place,
            )
        } else if (imageVerticalAlignment != null) {
            alignedBackgroundImageFrame(bmp.width.toFloat(), bmp.height.toFloat(), w, h, imageVerticalAlignment)
        } else {
            BackgroundStudioLogic.legacyFrame(
                bmp.width.toFloat(), bmp.height.toFloat(), w, h, legacyMode,
                glassCrop = legacyGlassCrop,
            )
        }
        paint.alpha = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        if (mirrorEnabled) {
            for (tile in mirrorTiles(w, h, frame)) {
                canvas.save()
                canvas.scale(
                    if (tile.flipX) -1f else 1f,
                    if (tile.flipY) -1f else 1f,
                    tile.left + frame.width / 2f,
                    tile.top + frame.height / 2f,
                )
                dstRect.set(tile.left, tile.top, tile.left + frame.width, tile.top + frame.height)
                canvas.drawBitmap(bmp, null, dstRect, paint)
                canvas.restore()
            }
        }
        dstRect.set(frame.left, frame.top, frame.right, frame.bottom)
        canvas.drawBitmap(bmp, null, dstRect, paint)
        paint.alpha = 255
    }
}
