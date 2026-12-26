package com.jobeen.hime.input.keyboard.key

import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.TextView
import androidx.annotation.FloatRange
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.doOnPreDraw
import androidx.core.view.updateLayoutParams
import com.jobeen.hime.R
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.data.PunctuationMode.CharacterSet
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.keyboard.theme.FontRole
import com.jobeen.hime.data.keyboard.theme.GlobalFonts
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Border
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.input.keyboard.key.widget.SidePanelRender
import com.jobeen.hime.input.keyboard.key.widget.SidePanelView
import com.jobeen.hime.skin.editor.KeyFacePainter
import com.jobeen.hime.skin.icon.IconDrawableInfo
import com.jobeen.hime.skin.icon.MaterialSymbols
import com.jobeen.hime.skin.image.toScaleType
import com.jobeen.hime.skin.model.containsPeerVariable
import com.jobeen.hime.skin.model.resolvePeerVariables
import com.jobeen.hime.skin.runtime.SkinFontRuntime
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.centerInParent
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.parentId
import splitties.views.dsl.core.add
import splitties.views.dsl.core.imageView
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.wrapContent
import splitties.views.imageResource
import splitties.views.padding
import kotlin.math.min
import kotlin.math.roundToInt
import java.util.concurrent.atomic.AtomicInteger

// 对齐计算复用的边界矩形：调用都在主线程、bounds 取到后立即消费，
// 共享一份即可，不再每次按键文本定位新建 Rect
private val alignBoundsScratch = Rect()

/**
 * 可见字形居中位移（纯函数）：字形中心应落在容器中心。
 * 字形在父容器中的中心 = viewLeft + paddingLeft + (boundsLeft + boundsRight) / 2。
 * paddingLeft 不可省：副文字／顶部小字的注解留白（applyAnnotationPadding）
 * 加在 TextView 的 padding 上，省了它，居中就多算一个留白量、整体推右
 * （实测约 4px，见 key-sublabel-not-centered-20261110.md）。
 */
/**
 * 禁用字色（m3）：原色 alpha 乘 0.38（Android 禁用文字惯用透明度），
 * RGB 不动。纯整数运算，可 JVM 单测（不用 android.graphics.Color，
 * 其静态方法在纯 JVM 单测里是 stub）。
 */
internal fun disabledTextColor(color: Int): Int {
    val alpha = (((color ushr 24) * 0.38f).toInt()).coerceIn(0, 255)
    return (color and 0x00FFFFFF) or (alpha shl 24)
}

/**
 * 键面图标染色决议（纯函数，可单测；对照来源仓 iconColorFor）：
 * 单键显式覆写（skinIconTintColor／skinTextColor，作者显式指定，
 * 与档位底不配套时责任在覆写方）最高；空格／删除走独立图标
 * 角色（resolvedSpaceKeyIcon／resolvedBackspaceKeyIcon，此前
 * 角色进了模型却无消费点）；其余按变体走 resolved*Icon（回落
 * 同族文字色）。基类与 Image 键共用同一决议，不再两处口径不一
 * （Image 键此前直取文字色，accentKeyIconColor 对回车/删除/
 * 语言不生效）。
 */
internal fun resolveKeyIconTint(
    colors: KeyboardColors.ColorScheme,
    variant: Variant,
    isSpace: Boolean,
    isBackspace: Boolean,
    skinIconTintColor: Int?,
    skinTextColor: Int?,
): Int = skinIconTintColor ?: skinTextColor ?: when {
    isSpace -> colors.resolvedSpaceKeyIcon
    isBackspace -> colors.resolvedBackspaceKeyIcon
    else -> when (variant) {
        Variant.Normal, Variant.AltForeground -> colors.resolvedKeyIcon
        Variant.Alternative -> colors.resolvedAltKeyIcon
        Variant.Accent -> colors.resolvedAccentKeyIcon
        Variant.None -> colors.resolvedKeyIcon
    }
}

internal fun visibleTextCenterOffset(
    containerWidth: Float,
    viewLeft: Float,
    paddingLeft: Float,
    boundsLeft: Float,
    boundsRight: Float,
): Float = containerWidth / 2f - (viewLeft + paddingLeft + (boundsLeft + boundsRight) / 2f)

private fun TextView.alignVisibleTextCenter() {
    val text = text?.toString().orEmpty()
    val container = parent as? android.view.View ?: return
    if (text.isEmpty() || width == 0 || container.width == 0) {
        translationX = 0f
        return
    }

    val bounds = alignBoundsScratch
    paint.getTextBounds(text, 0, text.length, bounds)
    translationX = visibleTextCenterOffset(
        container.width.toFloat(),
        left.toFloat(),
        paddingLeft.toFloat(),
        bounds.left.toFloat(),
        bounds.right.toFloat(),
    )
}

/**
 * 省略号感知居中：文字被截断（layout 首行有省略号）时，可见行
 * 已占满视图宽度、本身居中，translationX 归零；否则沿用
 * [alignVisibleTextCenter] 的可见字形居中。截断时若仍按全文
 * 字形 bounds 算位移，会把前缀＋“…”整体推出键面。
 */
private fun TextView.alignVisibleTextCenterOrReset() {
    val layout = layout
    if (layout != null && layout.lineCount > 0 && layout.getEllipsisCount(0) > 0) {
        translationX = 0f
        return
    }
    alignVisibleTextCenter()
}

abstract class KeyView(
    ctx: Context,
    protected var colors: KeyboardColors.ColorScheme,
    val def: KeyDef.Appearance,
) : CustomGestureView(ctx), IPunctuationModeKey {

    override fun updateMode(punctuationMode: PunctuationMode) = Unit

    /** Refresh imported fallback fonts after dynamic text/case changes. */
    protected fun updateSkinTypeface(
        view: TextView, style: Int, family: String? = def.skinFontFamily, weight: Int? = def.skinFontWeight,
    ) {
        if (family.isNullOrBlank() && weight == null) return
        val value = view.text.toString()
        val fallback = GlobalFonts.typefaceForLabel(
            context, FontRole.KEY, style, value, Typeface.DEFAULT,
        )
        view.typeface = SkinFontRuntime.typefaceFor(
            context, def.skinFontSnapshot, family, style, fallback, value, weight,
        )
    }

    var bordered: Boolean = true

    /**
     * 运行时底色覆盖（回车键按动作分色用）：非空时 setupBackgroundWithPress
     * 优先用它，不动 KeyDef 的皮肤面色（换回时不丢皮肤原色）。
     * 调用方改值后须调 [refreshBackground] 重建背景。
     */
    var backgroundOverride: Int? = null

    /** 按当前 backgroundOverride/def/变体重建键背景（运行时换色用）。 */
    fun refreshBackground() {
        setupBackgroundWithPress()
    }

    /**
     * M-H3：主题图标着色（G1 icon 角色优先于文字色，无则按变体取色）
     * 与基准边（px）：原只在 ImageKeyView 上，文字键（出厂空格键）
     * 画主题图标时同需，故上提基类；ImageKeyView 的 iconSizeDp
     * 口径由其 override 保留。加载器缩放时再乘 key_icon_scale。
     */
    open val themeIconTintColor: Int
        get() = resolveKeyIconTint(
            colors, def.variant,
            isSpace = def.viewId == button_space,
            isBackspace = def.viewId == button_backspace,
            skinIconTintColor = def.skinIconTintColor,
            skinTextColor = def.skinTextColor,
        )

    /** 主题图标基准边（px）：无 iconSizeDp 的键取 24dp。 */
    open val themeIconBasePx: Int
        get() = ((24f) *
            (resources.displayMetrics.density.takeIf { it > 0f } ?: 1f))
            .roundToInt().coerceAtLeast(1)

    var borderStroke: Boolean = true
        set(value) {
            field = value
            setupBackgroundWithPress()
        }
    var radius = colors.cornerRadius.let { dp(it) }
    // G1 单键几何：附加内缩叠加于皮肤级键间距之上；可视高度乘子
    // 以对称竖向内缩实现（行高由网格固定，见装配器注释）。
    var hMargin: Int = (colors.keyHMargin + (def.skinHInsetDp ?: 0f)).let { dp(it).toInt() }
    var vMargin: Int = (colors.keyVMargin + (def.skinVInsetDp ?: 0f) +
        (def.skinHeightFactor?.let { (1f - it) * 12f } ?: 0f)).let { dp(it).toInt() }
    // L4 四边内缩：单边优先于对称值（缺边回落 h/v）。hMargin/vMargin
    // 仍为可外部置零的对称基值；四边差值 = dp(单边) − dp(对称值)。
    // 对称皮肤（单边缺省或与对称值相等）差值恒为 0，逐像素不变；
    // 网格键／侧栏键外观不带皮肤内缩，差值亦恒为 0，外部置零不受影响。
    private val hMarginLeft: Int get() = hMargin + insetDelta(def.skinLeftInsetDp, def.skinHInsetDp)
    private val hMarginRight: Int get() = hMargin + insetDelta(def.skinRightInsetDp, def.skinHInsetDp)
    private val vMarginTop: Int get() = vMargin + insetDelta(def.skinTopInsetDp, def.skinVInsetDp)
    private val vMarginBottom: Int get() = vMargin + insetDelta(def.skinBottomInsetDp, def.skinVInsetDp)

    private fun insetDelta(side: Float?, symmetric: Float?): Int {
        val sidePx = (side ?: symmetric)?.let { dp(it).toInt() } ?: 0
        val symPx = symmetric?.let { dp(it).toInt() } ?: 0
        return sidePx - symPx
    }
    private var foregroundAttached = false
    var onPressedChanged: ((KeyView) -> Unit)? = null
    private var wasPressed = false

    /**
     * 键面光效分项开关（用户侧，键盘构建时注入）：按下高亮/炫光/动画
     * 各自独立。缺省高亮与动画开（既有行为）、炫光关（零挂载）。
     */
    var userHighlightEnabled: Boolean = true
    var userGlowEnabled: Boolean = false
    var userAnimationEnabled: Boolean = true
    var glowAccentColor: Int = 0xFF1E88E5.toInt()
    private var glowView: KeyGlowView? = null

    private fun startGlow() {
        val view = glowView ?: KeyGlowView(context).also { created ->
            glowView = created
            created.isClickable = false
            created.isFocusable = false
            appearanceView.apply {
                add(created, lParams(0, 0) {
                    startToStart = parentId
                    endToEnd = parentId
                    topToTop = parentId
                    bottomToBottom = parentId
                })
            }
        }
        view.accentColor = glowAccentColor
        view.press()
    }

    private val cachedLocation = intArrayOf(0, 0)
    private val cachedBounds = Rect()
    private var boundsValid = false
    val bounds: Rect
        get() = cachedBounds.also {
            if (!boundsValid) updateBounds()
        }

    @FloatRange(0.0, 1.0)
    var layoutMarginLeft = 0f

    @FloatRange(0.0, 1.0)
    var layoutMarginRight = 0f

    /** 可视区域高度占比（S7）：null = 全高；纵向对齐见 layoutVertical。 */
    var layoutHeightFraction: Float? = null
    var layoutVertical: com.jobeen.hime.skin.model.KeyBoundsVertical =
        com.jobeen.hime.skin.model.KeyBoundsVertical.CENTER

    open val displayText: String? get() = null

    /** 变换目标标签视图（工具项 14）：文本键子类覆写为 mainText，无标签键为 null。 */
    protected open val labelView: android.view.View? get() = null

    /** 常态图片键面（工具项 14 变换目标；无图片面时为 null）。 */
    private var faceView: android.view.View? = null

    /** 按压态独立图片层（重点候选 8-2）：构造期解码、初始隐藏，按压显隐。 */
    private var pressedFaceView: android.view.View? = null
    private var cskinLayersView: CskinLayersView? = null

    protected val appearanceView = constraintLayout {
        isDuplicateParentStateEnabled = true
        setClipChildren(false)
        setClipToPadding(false)
    }

    /** 审计 H 项 cartoon 播放器（帧视图 + 帧表 + 帧率 + 播放状态）。 */
    private class CartoonPlayer(
        val view: android.widget.ImageView,
        val frames: List<android.graphics.Bitmap>,
        val fps: Int,
    ) {
        var index: Int = 0
        var running: Boolean = false
        val step: Runnable = Runnable {
            if (!running) return@Runnable
            view.setImageBitmap(frames[index % frames.size])
            index++
            view.postDelayed(step, (1000L / fps).coerceAtLeast(16L))
        }

        fun start() {
            if (running) return
            running = true
            index = 0
            view.visibility = android.view.View.VISIBLE
            view.post(step)
        }

        fun stop() {
            running = false
            view.removeCallbacks(step)
            view.visibility = android.view.View.GONE
        }
    }

    private val cartoonPlayers = mutableListOf<CartoonPlayer>()
    private val physicsBitmaps =
        mutableListOf<Pair<com.jobeen.hime.skin.model.KeyAnimationDef.Physics,
            List<android.graphics.Bitmap>>>()
    private val physicsViews = mutableListOf<android.view.View>()
    private var transformAnimator: ValueAnimator? = null
    private var transformActive: Boolean = false
    private var transformBase: TransformBase? = null
    /** 当前变换的目标视图（工具项 14：startTransform 解析后记下，复原／脱窗同视图）。 */
    private var transformView: android.view.View? = null
    /** 已记过 WARN 的未知变换目标（每串一次，避免按压刷日志）。 */
    private val loggedUnknownTransformTargets = mutableSetOf<String>()
    private var transformCurrentFraction: Float = 0f
    /**
     * 审计 H 项 transform 代次：取消旧动画器会同步触发其结束
     * 回调，代次让过期回调直接返回，不与新动画器争抢。
     */
    private var transformGeneration: Int = 0

    /** 审计 H 项 transform 起点（启动时捕获的键面变换值）。 */
    private data class TransformBase(
        val scaleX: Float,
        val scaleY: Float,
        val transX: Float,
        val transY: Float,
        val alpha: Float,
        val rotation: Float,
    )

    /**
     * 异步图片回填（施工单 6 第 5 条）：构造期先 [peek]，命中即
     * 同步应用（主线程构造期）；未命中走 [request]，解码完成后
     * 切主线程应用。m13：此处无代次门控——迟到结果直接应用到本
     * 视图（transformGeneration 只门控按压动画，不门控图片回填）；
     * 切换皮肤会重建键盘视图，旧视图上的迟到结果不可见，不冒泡
     * 为新皮肤图片。位图 null（无图／解码失败）时以 null
     * 落定、不应用，颜色／文字占位即回退结果；多图收集仍计入
     * 落定（失败帧跳过、不卡住整组，旧口径 mapNotNull 同理）。
     */
    private fun requestKeyImage(assetId: String, onBitmap: (Bitmap?) -> Unit) {
        // 原生图片资产供给：SkinImageStore 从皮肤库目录/内置资产异步解码，
        // 失败回调 null，调用方以颜色键面回落（回调恒主线程）。
        com.jobeen.hime.skin.image.SkinImageStore.request(context, assetId) { bitmap ->
            onBitmap(bitmap)
        }
    }

    /** 多图异步集齐（卡通帧／物理位图）：按原顺序收集已解出的位图，全部落定（成功或失败）后回调一次；代次已变时不回调。 */
    private fun requestKeyImages(
        assetIdsIn: List<String>,
        onSettled: (List<Bitmap>) -> Unit,
    ) {
        val assetIds = assetIdsIn.take(64)
        if (assetIds.isEmpty()) return
        val results = arrayOfNulls<Bitmap>(assetIds.size)
        val pending = AtomicInteger(assetIds.size)
        assetIds.forEachIndexed { index, assetId ->
            requestKeyImage(assetId) { bitmap ->
                results[index] = bitmap
                if (pending.decrementAndGet() == 0) {
                    // 落定回调一律切主线程（onSettled 建视图）；
                    // 失败帧已记 null，filterNotNull 跳过。
                    post { onSettled(results.filterNotNull()) }
                }
            }
        }
    }

    /** 常态图片面请求（无精灵图引用、或精灵图 sheet 解失败时回落）。 */
    private fun requestFaceBitmap() {
        def.skinImageAssetId?.let { assetId ->
            requestKeyImage(assetId) { bitmap ->
                bitmap?.let { addFaceImageView(it, def.skinFaceContentMode) }
            }
        }
    }

    /** 常态图片面层（位图已就绪时建层；无图时不加层，颜色键面即回退）。 */
    private fun addFaceImageView(bitmap: Bitmap, mode: com.jobeen.hime.skin.model.ImageContentMode?) {
        val faceView = android.widget.ImageView(context).apply {
            isClickable = false
            isFocusable = false
            // 审计 D 项：覆写指定模式时用描述模式，否则旧口径 CENTER_CROP。
            scaleType = mode?.toScaleType()
                ?: android.widget.ImageView.ScaleType.CENTER_CROP
            setImageBitmap(bitmap)
        }
        this.faceView = faceView
        addImportedFaceLayer(faceView, pressed = false)
    }

    /** 精灵图面层（drawable 自带 contentMode 绘制，bounds 即键面，不再经 ImageView scaleType 二次缩放）。 */
    private fun addFaceSpriteView(drawable: Drawable) {
        val faceView = android.view.View(context).apply {
            isClickable = false
            isFocusable = false
            background = drawable
        }
        this.faceView = faceView
        addImportedFaceLayer(faceView, pressed = false)
    }

    /**
     * 点九键面内容区（§3.1-23）：常态面是带 chunk padding 的
     * NinePatchBitmapDrawable 时，返回内容区在键面像素内的矩形；
     * 否则返回 null（无约束，副标签按原区排）。按压面不参与：
     * 副标签按常态面排版，按压只换面不换标签位置。
     */
    protected fun faceContentRect(): com.jobeen.hime.skin.model.ContentModeRect? {
        val drawable = faceView?.background
            as? com.jobeen.hime.skin.image.NinePatchBitmapDrawable ?: return null
        if (appearanceView.width <= 0 || appearanceView.height <= 0) return null
        return drawable.contentRectFor(
            appearanceView.width.toFloat(), appearanceView.height.toFloat(),
        )
    }

    /** 按压图片面请求（无精灵图引用、或精灵图 sheet 解失败时回落）。 */
    private fun requestPressedFaceBitmap() {
        def.skinPressedImageAssetId?.let { assetId ->
            requestKeyImage(assetId) { bitmap ->
                bitmap?.let { addPressedFaceImageView(it, def.skinPressedFaceContentMode) }
            }
        }
    }

    /** 按压图片面层（位图已就绪时建层；无图时不加层，按压态即颜色键面）。 */
    private fun addPressedFaceImageView(
        bitmap: Bitmap,
        mode: com.jobeen.hime.skin.model.ImageContentMode?,
    ) {
        val pressedFaceView = android.widget.ImageView(context).apply {
            isClickable = false
            isFocusable = false
            // 审计 D 项：覆写指定模式时用描述模式，否则旧口径 CENTER_CROP。
            scaleType = mode?.toScaleType()
                ?: android.widget.ImageView.ScaleType.CENTER_CROP
            setImageBitmap(bitmap)
            visibility = android.view.View.GONE
        }
        this.pressedFaceView = pressedFaceView
        addImportedFaceLayer(pressedFaceView, pressed = true)
    }

    /** 按压精灵图面层（drawable 自带 contentMode 绘制，bounds 即键面）。 */
    private fun addPressedFaceSpriteView(drawable: Drawable) {
        val pressedFaceView = android.view.View(context).apply {
            isClickable = false
            isFocusable = false
            background = drawable
            visibility = android.view.View.GONE
        }
        this.pressedFaceView = pressedFaceView
        addImportedFaceLayer(pressedFaceView, pressed = true)
    }

    /** Late image callbacks retain background/pressed/foreground/text order. */
    private fun addImportedFaceLayer(view: android.view.View, pressed: Boolean) {
        appearanceView.apply {
            val index = if (pressed && this@KeyView.faceView?.parent === this) 1 else 0
            addView(view, index, lParams(0, 0) {
                startToStart = parentId
                endToEnd = parentId
                topToTop = parentId
                bottomToBottom = parentId
            })
        }
    }

    /**
     * 精灵图面异步请求（施工单 6 第 5 条）：sheet 位图先 peek，
     * 未命中走异步解码、完成后在主线程裁剪成 drawable 回调；
     * sheet 解失败时回调 null（调用方回落图片面）。裁剪用的
     * spriteMaps 取回调时刻的当前快照——代次已变时请求层已丢
     * 弃回调，不会用新快照的表裁旧 sheet。
     * §3.1-23：优先走点九表请求——PNG 自带 npTc chunk 时按
     * chunk 分段／padding 建面（副标签钳制用同一份 padding）；
     * 无 chunk／表请求失败时回退旧的纯位图路径。
     */
    private fun requestSpriteFace(
        ref: com.jobeen.hime.skin.model.SkinImageRef,
        mode: com.jobeen.hime.skin.model.ImageContentMode?,
        onDrawable: (Drawable?) -> Unit,
    ) {
        com.jobeen.hime.skin.image.SkinImageStore.requestNinePatchSheet(context, ref.file) { sheet ->
            if (sheet == null) {
                requestKeyImage(ref.file) { bitmap ->
                    onDrawable(bitmap?.let { spriteDrawableFor(it, ref, mode) })
                }
                return@requestNinePatchSheet
            }
            val contentMode = mode
                ?: com.jobeen.hime.skin.model.ImageContentMode.SCALE_ASPECT_FILL
            // A named atlas frame owns its nine-slice insets; the PNG's whole-sheet
            // chunk must not replace it. Downsampled sheets need scaled frame coordinates.
            val hasNamedFrame = def.skinSpriteMaps[ref.file]?.containsKey(ref.image) == true
            val ninePatchDrawable = sheet.chunk?.takeUnless { hasNamedFrame }?.let { chunk ->
                com.jobeen.hime.skin.image.drawableForNinePatch(
                    sheet.bitmap, chunk, sheet.imageWidth, sheet.imageHeight, contentMode,
                )
            }
            onDrawable(ninePatchDrawable ?: spriteDrawableFor(
                sheet.bitmap, ref, mode, sheet.imageWidth, sheet.imageHeight,
            ))
        }
    }

    /** 精灵图裁剪（sheet 位图＋描述＋当前快照精灵图表；帧脏时 null）。 */
    private fun spriteDrawableFor(
        bitmap: Bitmap,
        ref: com.jobeen.hime.skin.model.SkinImageRef,
        mode: com.jobeen.hime.skin.model.ImageContentMode?,
        sourceWidth: Int = bitmap.width,
        sourceHeight: Int = bitmap.height,
    ): Drawable? {
        // M-R2：裁剪用的表取回调时刻的当前快照（与 logKeyFaceOnce
        // 同一取法）；代次已变时请求层已丢弃回调，不会用新快照的表
        // 裁旧 sheet；无快照／无表时按整图计（旧口径不变）。
        val spriteMaps: Map<String, Map<String, com.jobeen.hime.skin.model.SpriteFrame>> =
            def.skinSpriteMaps.takeIf { it.isNotEmpty() }
                ?: runCatching { com.jobeen.hime.skin.store.SkinSnapshotFactory.peekActive()?.spriteMaps }
                    .getOrNull() ?: emptyMap()
        val descriptor = com.jobeen.hime.skin.model.SkinImageDescriptor.File(
            normal = ref,
            highlight = null,
            contentMode = mode
                ?: com.jobeen.hime.skin.model.ImageContentMode.SCALE_ASPECT_FILL,
            insets = null,
        )
        val scaledMaps = if (sourceWidth > 0 && sourceHeight > 0 &&
            (sourceWidth != bitmap.width || sourceHeight != bitmap.height)
        ) {
            val frame = spriteMaps[ref.file]?.get(ref.image)
            if (frame != null) mapOf(ref.file to mapOf(ref.image to scaleCskinSpriteFrame(
                frame, bitmap.width.toDouble() / sourceWidth, bitmap.height.toDouble() / sourceHeight,
            ))) else spriteMaps
        } else spriteMaps
        return com.jobeen.hime.skin.image.drawableFor(bitmap, descriptor, scaledMaps, false)
    }

    init {
        isEnabled = true
        isHapticFeedbackEnabled = false
        if (def.viewId > 0) {
            id = def.viewId
        }
        visibility = def.visibility
        // 审计 A 项可视区域：宽度占比 + 横向对齐经既有
        // layoutMargin 机制在 onLayout 落到键面（左/右内缩和
        // = 1 - 宽度占比）；S7：高度占比 + 纵向对齐同样经
        // onLayout 落到键面（无高度占比时纵向对齐不改变全高键面）。
        def.skinVisibleBounds?.let { bounds ->
            val widthFraction = bounds.widthFraction ?: 1f
            val shrink = (1f - widthFraction).coerceIn(0f, 1f)
            layoutMarginLeft = when (bounds.horizontal) {
                com.jobeen.hime.skin.model.KeyBoundsHorizontal.LEFT -> 0f
                com.jobeen.hime.skin.model.KeyBoundsHorizontal.RIGHT -> shrink
                else -> shrink / 2f
            }
            layoutMarginRight = shrink - layoutMarginLeft
            layoutHeightFraction = bounds.heightFraction
            layoutVertical = bounds.vertical
        }

        // 等价化简：旧 if/else 两支殊途同归，只剩「Special 且无边框」一种不建背景
        if (def.border != Border.Special || bordered) {
            setupBackgroundWithPress()
        }
        add(appearanceView, lParams(matchParent, matchParent))
        def.skinCskinLayers?.takeIf { it.isNotEmpty() }?.let { layers ->
            val layerView = CskinLayersView(
                context, layers, ::requestSpriteFace, def.skinFontSnapshot,
            )
            cskinLayersView = layerView
            appearanceView.apply {
                add(layerView, lParams(0, 0) {
                    startToStart = parentId
                    endToEnd = parentId
                    topToTop = parentId
                    bottomToBottom = parentId
                })
            }
        }
        // G1 单键图片键面：有接纳资产且位图可解时铺满键面（在子类
        // 文本/图标加入之前，最底层）；无图或解码失败时不加任何层，
        // 颜色键面即回退结果（失败日志由 SkinImageStore 记一次）。
        // 精灵图键面（工具项 8）：sheet+子图经 drawable 路径裁剪
        // （帧矩形＋cap 边框），不再整图铺面；帧脏/解码失败时无面层。
        // 施工单 6 第 5 条：构造期只读缓存 peek、未命中异步回填，
        // 绝不同步解码；精灵图优先、图片次之（sheet 解失败才回落）。
        val faceSpriteRef = def.skinFaceSpriteRef
        if (faceSpriteRef != null) {
            requestSpriteFace(faceSpriteRef, def.skinFaceContentMode) { drawable ->
                if (drawable != null) {
                    addFaceSpriteView(drawable)
                } else {
                    requestFaceBitmap()
                }
            }
        } else {
            requestFaceBitmap()
        }
        // 按压态独立图片键面（重点候选 8-2）：与常态图片同层叠、同裁剪，
        // 压在常态层之上、初始隐藏；按压显、抬起隐（解码失败则无此层，
        // 按压回退常态图片／颜色键面）。
        // 按压态精灵图键面（工具项 8）：与常态精灵图面同口径。
        // 施工单 6 第 5 条：同常态面，构造期只 peek、未命中异步回填。
        val pressedSpriteRef = def.skinPressedFaceSpriteRef
        if (pressedSpriteRef != null) {
            requestSpriteFace(pressedSpriteRef, def.skinPressedFaceContentMode) { drawable ->
                if (drawable != null) {
                    addPressedFaceSpriteView(drawable)
                } else {
                    requestPressedFaceBitmap()
                }
            }
        } else {
            requestPressedFaceBitmap()
        }
        // 审计 H 项动效层（异步集齐、初始隐藏；无样式动效时零附加层）：
        // cartoon 帧铺满键面（与常态图片同裁剪），physics 位图按定义
        // 备用（按压时生成粒子视图，构造期不加层）。
        val styleAnimations = def.skinAnimations
        if (!styleAnimations.isNullOrEmpty()) {
            for (animation in styleAnimations.take(8)) {
                when (animation) {
                    is com.jobeen.hime.skin.model.KeyAnimationDef.Cartoon -> {
                        // 施工单 6 第 5 条：帧位图异步集齐后才建播放器
                        // （构造期不阻塞；全解失败时无此层，颜色键面
                        // 即回退；帧集齐前按压不播放动画）。
                        requestKeyImages(animation.images) { frames ->
                            if (frames.isEmpty()) return@requestKeyImages
                            val frameView = android.widget.ImageView(ctx).apply {
                                isClickable = false
                                isFocusable = false
                                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                                visibility = android.view.View.GONE
                                animation.targetScale?.let { scale ->
                                    scaleX = scale
                                    scaleY = scale
                                }
                            }
                            cartoonPlayers += CartoonPlayer(frameView, frames, animation.fps)
                            appearanceView.apply {
                                add(frameView, lParams(0, 0) {
                                    startToStart = parentId
                                    endToEnd = parentId
                                    topToTop = parentId
                                    bottomToBottom = parentId
                                })
                            }
                        }
                    }
                    is com.jobeen.hime.skin.model.KeyAnimationDef.Physics -> {
                        // 施工单 6 第 5 条：同 cartoon，异步集齐后备用
                        // （集齐前按压不生成粒子）。
                        requestKeyImages(animation.images) { bitmaps ->
                            if (bitmaps.isNotEmpty()) {
                                physicsBitmaps += animation to bitmaps
                            }
                        }
                    }
                    else -> Unit
                }
            }
        }
    }



    /**
     * 前景层实时变量刷新器（审计 K 余项）：模板 + 文本写盘，
     * 由键盘层在候选/组字变化时与主显动态文字同批刷新；
     * 函数类型参数在最后。
     */
    data class ForegroundDynamic(
        val template: String,
        val setText: (String) -> Unit,
    )

    /** 含实时变量的前景文本层刷新器（attachForegroundLayers 建层时记下）。 */
    val foregroundDynamics = mutableListOf<ForegroundDynamic>()

    /**
     * G1 前景多层叠加（由 BaseKeyboard 在视图建成后调用一次）：
     * 按装配顺序加入 appearanceView，后层压前层、压主文字之上；
     * image 层位图缺失时跳过该层（失败日志由 Store 记一次）。
     */
    fun attachForegroundLayers() {
        if (foregroundAttached) return
        foregroundAttached = true
        // 装饰关：前景层不挂（含图片异步回填与动态刷新登记），
        // 与阴影压制同口径——此前只清阴影，前景层照常显示。
        if (!KeyboardManager.Keyboard.Decoration.isEnabled(context)) return
        val layers = def.skinForegroundLayers?.take(16) ?: return
        for (layer in layers) {
            when (layer.type) {
                "text" -> {
                    // 含对端变量的层：模板取 dynamicTemplate 或原文，
                    // 初值先解析（无值空白），永不原文上屏；刷新登记
                    // 在下方与主显同一供给链。
                    val layerTemplate = layer.dynamicTemplate
                        ?: layer.text?.takeIf { containsPeerVariable(it) }
                    val textView = TextView(context).apply {
                        isClickable = false
                        isFocusable = false
                        background = null
                        includeFontPadding = false
                        text = if (layerTemplate != null) {
                            resolvePeerVariables(layerTemplate, emptyMap())
                        } else {
                            layer.text
                        }
                        setTextSize(
                            TypedValue.COMPLEX_UNIT_DIP,
                            layer.size ?: 11f,
                        )
                        gravity = android.view.Gravity.CENTER
                        setTextColor(layer.color ?: colors.altText)
                    }
                    // 含实时变量的层：记下模板与写盘，供键盘层原地刷新
                    // （初始文本已是构建期快照解析值，此处只记刷新器）。
                    layerTemplate?.let { template ->
                        foregroundDynamics += ForegroundDynamic(template) { text ->
                            textView.text = text
                        }
                    }
                    appearanceView.apply {
                        add(textView, lParams(wrapContent, wrapContent) {
                            startToStart = parentId
                            endToEnd = parentId
                            topToTop = parentId
                            bottomToBottom = parentId
                            horizontalBias = layer.biasX
                            verticalBias = layer.biasY
                        })
                    }
                }
                "image" -> {
                    // 施工单 6 第 5 条：位图异步回填（构造期不阻塞；
                    // 解失败时无此层）。attach 在视图建成后调一次，
                    // 此时视图已挂载，post 回调即时执行。
                    layer.imageAssetId?.let { assetId ->
                        requestKeyImage(assetId) { bitmap ->
                            if (bitmap == null) return@requestKeyImage
                            val imageView = android.widget.ImageView(context).apply {
                                isClickable = false
                                isFocusable = false
                                // 审计 D 项：层指定模式时用描述模式，否则旧口径 FIT_CENTER。
                                scaleType = layer.contentMode?.toScaleType()
                                    ?: android.widget.ImageView.ScaleType.FIT_CENTER
                                setImageBitmap(bitmap)
                            }
                            appearanceView.apply {
                                add(imageView, lParams(dp(24), dp(24)) {
                                    startToStart = parentId
                                    endToEnd = parentId
                                    topToTop = parentId
                                    bottomToBottom = parentId
                                    horizontalBias = layer.biasX
                                    verticalBias = layer.biasY
                                })
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    private var swipeIndicatorsAttached = false

    /**
     * 滑动方向指示（多主类型补充）：由 BaseKeyboard 在视图建成后
     * 调用一次（与 attachForegroundLayers 同批）。flag 为总闸，
     * 方向以调用方传入的合并后滑动动作为准——无动作的方向不置
     * 标，不凭空造标。顶／底边居中各一静态小 chevron（⌃／⌄，
     * 10sp，主文字色）；仅 appearanceView 内加子视图，不碰背景
     * drawable 数学；静态标记，按压不改态；重复调用只挂一次。
     */
    fun attachSwipeIndicators(hasUp: Boolean, hasDown: Boolean) {
        if (swipeIndicatorsAttached) return
        swipeIndicatorsAttached = true
        if (!def.skinShowSwipeIndicators) return
        if (!hasUp && !hasDown) return
        val color = resolveKeyIconTint(
            colors, def.variant,
            isSpace = def.viewId == button_space,
            isBackspace = def.viewId == button_backspace,
            skinIconTintColor = def.skinIconTintColor,
            skinTextColor = def.skinTextColor,
        )
        fun chevron(text: String, top: Boolean) {
            val view = TextView(context).apply {
                isClickable = false
                isFocusable = false
                background = null
                includeFontPadding = false
                this.text = text
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                gravity = android.view.Gravity.CENTER
                setTextColor(color)
            }
            appearanceView.apply {
                add(view, lParams(wrapContent, wrapContent) {
                    startToStart = parentId
                    endToEnd = parentId
                    if (top) topToTop = parentId else bottomToBottom = parentId
                })
            }
        }
        if (hasUp) chevron("⌃", true)
        if (hasDown) chevron("⌄", false)
    }

    private var pressedLayerAlpha = 0
    private var bgAnimator: Animator? = null

    /** 按压态内容切换钩子（重点候选 8-2）：子类按需覆写（字形切换）；基类只切图片层。 */
    protected open fun onPressedContentChanged(pressed: Boolean) {}

    // 按压动画器池（见 drawableStateChanged）：三个动画器终身复用
    private var animTarget: Drawable? = null
    /** 交叉淡化的常态层目标：与 animTarget（按压层）反向淡化。 */
    private var normalTarget: Drawable? = null
    private val alphaUpdateListener = ValueAnimator.AnimatorUpdateListener { animator ->
        val alpha = animator.animatedValue as Int
        pressedLayerAlpha = alpha
        animTarget?.alpha = alpha
        // 交叉淡化：按压层淡入的同时常态层淡出；完全按下时只剩按压
        // 单层，与预览的按压单层逐像素一致（双层叠加时按压面半透明
        // 处——阴影晕、圆角抗锯齿——会透出常态像素，像素比对差一圈
        // 边缘约 496 处）。抬起时反向交叉淡回常态单层。
        normalTarget?.alpha = 255 - alpha
    }
    private val pressFadeAnim = ValueAnimator.ofInt(0, 255).apply {
        addUpdateListener(alphaUpdateListener)
    }
    private val releaseFadeAnim1 = ValueAnimator.ofInt(0, 255).apply {
        addUpdateListener(alphaUpdateListener)
    }
    private val releaseFadeAnim2 = ValueAnimator.ofInt(255, 0).apply {
        addUpdateListener(alphaUpdateListener)
    }
    private val releaseSet = AnimatorSet().apply {
        playSequentially(releaseFadeAnim1, releaseFadeAnim2)
    }

    /** 上次已发面色诊断的签名（快照＋键＋来源＋取值）：变化才重发，压住按压态重建的重复行。 */
    private var lastKeyFaceSig: String? = null

    /**
     * 真机灰诊断行（2026-11-05，诊断-only）：在最终取色点记快照
     * id/代次、逐键样式解析结果与面色最终取值＋来源；签名变化
     * 才发一条（键盘重建／快照换代／覆盖变化），渲染结果不动。
     */
    private fun logKeyFaceOnce(
        variantFace: Int,
        face: com.jobeen.hime.skin.editor.KeyFacePainter.KeyFace,
    ) {
        // 诊断模式关时直接返回：不 peek 快照、不拼签名，热路径零开销。
        if (!com.jobeen.hime.skin.diag.DiagPrefs.isDiagnosticMode(context)) return
        val snapshot = runCatching {
            com.jobeen.hime.skin.store.SkinSnapshotFactory.configure(
                com.jobeen.hime.data.App.skinLibraryDir,
            )
            com.jobeen.hime.skin.store.SkinSnapshotFactory.peekActive()
        }.getOrNull()
        val info = KeyFaceDiag.resolve(
            keyLabel = keyFaceLabel(),
            skinId = snapshot?.skinId,
            generation = snapshot?.generation,
            keyStylesEmpty = snapshot?.style?.keyStyles?.isEmpty() ?: true,
            overrideColor = backgroundOverride,
            skinFaceColor = def.skinFaceColor,
            variantDefaultColor = variantFace,
            // m-08：三态补充取 resolveFace 的已决议值（与渲染同一口径）。
            pressedColor = face.pressedColor,
            textColor = face.textColor,
            strokeColor = face.strokeColor,
            variant = def.variant,
        )
        // m-08：签名加入按压／文字／描边三态与变体——只换按压色也重发。
        val sig = "${info.skinId}|${info.generation}|${info.keyLabel}|${info.source}|" +
            "${info.faceHex}|${info.pressedHex}|${info.textHex}|${info.strokeHex}|${info.variant}"
        if (sig == lastKeyFaceSig) return
        lastKeyFaceSig = sig
        KeyFaceDiag.log(info)
    }

    /** 诊断用键标识：主文字（字母键即字母本身），无文字键用 viewId；不记输入内容。 */
    private fun keyFaceLabel(): String {
        val text = when (val a = def) {
            is KeyDef.Appearance.Text -> a.displayText
            is KeyDef.Appearance.AltText -> a.displayText
            is KeyDef.Appearance.ImageText -> a.displayText
            else -> ""
        }
        return text.ifEmpty { "view:${def.viewId}" }
    }

    /**
     * 背景组装（D12）：Drawable 构造全部委托 [KeyFacePainter]——预览
     * 与真机同一份决议（KeyFace）+ 同一份构造（stateDrawable），
     * 像素比对才有意义。旧版在此内联拼装的两分支（styledFaceDrawable
     * / createShapeBkg）与画笔在四处分叉：全局阴影、内阴影、下边缘
     * 1dp 取整、按压态非样式描边（旧版按压层恒用常态描边色）；
     * 委托后分叉全部消除。常态无边框键全透明、按压态无边框键纯
     * 按压色等分支口径由 stateDrawable 保持。
     * LayerDrawable 结构不变（常态层 + 按压层，压下时按压层淡入），
     * 软件层条件随阴影决议走（face.hasShadow；skinShadow 对象在
     * 但两层皆空时仍保留旧行为）。
     */
    protected fun setupBackgroundWithPress() {
        // 单键样式色优先（2026-10-27 并入项）：有解析色时覆盖变体取色，
        // 无样式时表达式与原逻辑逐字节一致。运行时覆盖最优先。
        val variantFace = when (def.variant) {
            Variant.Normal, Variant.AltForeground -> colors.keyBackground
            Variant.Alternative -> colors.specialKeyBackground
            Variant.Accent -> colors.accentKeyBackground
            Variant.None -> Color.TRANSPARENT
        }
        // 真机灰诊断行（只记元数据，不改渲染）：见 logKeyFaceOnce。
        // m-08：先决议 face 再记诊断（诊断取 resolveFace 的已决议三态值）。
        val density = resources.displayMetrics.density
        val resolvedFace = KeyFacePainter.resolveFace(
            colors, def, backgroundOverride, bordered, borderStroke,
        )
        // 装饰效果开关消费（全仓核查 A3）：关 = 阴影/内阴影/全局阴影不渲染。
        val face = if (KeyboardManager.Keyboard.Decoration.isEnabled(context)) {
            resolvedFace
        } else {
            resolvedFace.copy(
                shadowNormal = null, shadowPressed = null,
                innerShadowNormal = null, innerShadowPressed = null,
                globalShadowColor = null, globalShadowDp = 0f,
            )
        }
        logKeyFaceOnce(variantFace, face)
        val normalBg = KeyFacePainter.stateDrawable(
            face, pressed = false, density,
            hMarginLeft, vMarginTop, hMarginRight, vMarginBottom,
        )
        val pressedBg = KeyFacePainter.stateDrawable(
            face, pressed = true, density,
            hMarginLeft, vMarginTop, hMarginRight, vMarginBottom,
        )
        val layered = LayerDrawable(arrayOf(normalBg, pressedBg))
        pressedBg.alpha = 0
        pressedLayerAlpha = 0
        appearanceView.background = layered
        // 样式阴影用模糊画笔，须软件层（只在有阴影时设置；
        // 无阴影键不碰图层类型，保持既有渲染路径）。内阴影同样
        // 用 BlurMaskFilter，也须软件层，否则硬件画布上直接
        // 忽略模糊、只剩硬边描边。
        if (face.hasShadow) {
            appearanceView.setLayerType(
                android.view.View.LAYER_TYPE_SOFTWARE, null,
            )
        }
    }

    /** 测试缝：取当前背景（像素比对单测读它画图，不碰私有视图）。 */
    internal fun backgroundForTest(): Drawable? = appearanceView.background

    /**
     * 审计 H 项 physics 粒子：按压时生成粒子视图（Hime 粒子数约定：
     * 随机图 5 粒、指定图每图 1 粒、上限 8 粒；对端不给粒子数）。
     * 粒子从起点（含随机偏移）运动到终点，透明开关控制淡出、
     * 旋转开关控制角度插值；动画结束时视图自移除。
     */
    private fun spawnPhysicsParticles() {
        if (physicsBitmaps.isEmpty()) return
        val view = appearanceView
        if (view.width == 0 || view.height == 0) return
        for ((def, bitmaps) in physicsBitmaps.take(8)) {
            val count = if (def.randomImage) 5 else min(bitmaps.size, 8)
            repeat(count) { index ->
                val bitmap = if (def.randomImage) {
                    bitmaps[kotlin.random.Random.nextInt(bitmaps.size)]
                } else {
                    bitmaps[index % bitmaps.size]
                }
                val particle = android.widget.ImageView(context).apply {
                    isClickable = false
                    isFocusable = false
                    scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                    setImageBitmap(bitmap)
                }
                appearanceView.apply {
                    add(particle, lParams(dp(24), dp(24)) {
                        startToStart = parentId
                        endToEnd = parentId
                        topToTop = parentId
                        bottomToBottom = parentId
                    })
                }
                fun offset(value: Float?, size: Int): Float {
                    if (value == null) return 0f
                    return if (def.positionUnit ==
                        com.jobeen.hime.skin.model.KeyAnimationPositionUnit.FRACTION
                    ) {
                        value * size
                    } else {
                        dp(value)
                    }
                }
                val randomX = def.randomOffsetX?.let {
                    (kotlin.random.Random.nextFloat() * 2f - 1f) * offset(it, view.width)
                } ?: 0f
                val randomY = def.randomOffsetY?.let {
                    (kotlin.random.Random.nextFloat() * 2f - 1f) * offset(it, view.height)
                } ?: 0f
                val startX = offset(def.startX, view.width) + randomX
                val startY = offset(def.startY, view.height) + randomY
                val endX = offset(def.endX, view.width) + randomX
                val endY = offset(def.endY, view.height) + randomY
                particle.translationX = startX
                particle.translationY = startY
                if (def.useRotation) {
                    particle.rotation = def.startAngleDeg ?: 0f
                }
                physicsViews += particle
                val animator = particle.animate()
                    .translationX(endX)
                    .translationY(endY)
                    .setDuration(def.durationMs.toLong())
                if (def.useRotation) {
                    animator.rotation(def.endAngleDeg ?: particle.rotation)
                }
                if (def.useOpacity) {
                    animator.alpha(0f)
                }
                animator.withEndAction {
                    appearanceView.removeView(particle)
                    physicsViews -= particle
                }.start()
            }
        }
    }

    /**
     * 工具项 14：transform 目标视图（未知目标回落整键并记一次 WARN；
     * 无对应层时同样回落整键，不丢动画）。
     */
    private fun transformViewFor(
        def: com.jobeen.hime.skin.model.KeyAnimationDef.Transform,
    ): android.view.View {
        return when (resolveTransformTarget(def.target)) {
            TransformTarget.WHOLE_KEY -> appearanceView
            TransformTarget.FACE -> faceView ?: appearanceView
            TransformTarget.PRESSED_FACE -> pressedFaceView ?: appearanceView
            TransformTarget.LABEL -> labelView ?: appearanceView
            null -> {
                val target = def.target ?: ""
                if (loggedUnknownTransformTargets.add(target)) {
                    DiagLog.w(
                        "animation", "transform_target_unknown",
                        mapOf("target" to target),
                    )
                }
                appearanceView
            }
        }
    }

    /**
     * 审计 H 项 transform 启动：从当前键面变换值插值到终态
     * （endScale/endTranslation/endAlpha/endRotationDeg，null
     * 项不变；平移单位 dp 或尺寸占比）。贝塞尔优先于 easing 名；
     * hold 时只跑一程并保持，重复/回弹在 hold 下不生效。
     */
    private fun startTransform(
        def: com.jobeen.hime.skin.model.KeyAnimationDef.Transform,
    ) {
        val view = transformViewFor(def)
        transformView = view
        transformGeneration++
        val generation = transformGeneration
        transformAnimator?.cancel()
        view.animate().cancel()
        transformBase = TransformBase(
            view.scaleX, view.scaleY, view.translationX, view.translationY,
            view.alpha, view.rotation,
        )
        def.anchorX?.let { if (view.width > 0) view.pivotX = it * view.width }
        def.anchorY?.let { if (view.height > 0) view.pivotY = it * view.height }
        transformActive = true
        transformCurrentFraction = 0f
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = def.durationMs.toLong()
            startDelay = def.delayMs.toLong()
            interpolator = def.bezier?.let {
                android.view.animation.PathInterpolator(it[0], it[1], it[2], it[3])
            } ?: interpolatorFor(def.easing)
            if (!def.holdUntilRelease) {
                repeatCount = def.repeatCount
                repeatMode = if (def.autoReverse) {
                    ValueAnimator.REVERSE
                } else {
                    ValueAnimator.RESTART
                }
            }
            addUpdateListener { animated ->
                transformCurrentFraction = animated.animatedValue as Float
                applyTransformFraction(def, transformCurrentFraction)
            }
            addListener(object : Animator.AnimatorListener {
                override fun onAnimationStart(animation: Animator) = Unit
                override fun onAnimationCancel(animation: Animator) = Unit
                override fun onAnimationRepeat(animation: Animator) = Unit
                override fun onAnimationEnd(animation: Animator) {
                    if (generation != transformGeneration) return
                    transformAnimator = null
                    if (def.holdUntilRelease) return
                    val atEnd = !def.autoReverse || def.repeatCount % 2 == 0
                    if (def.restoreOnFinish && atEnd) {
                        restoreTransform(def)
                    } else if (def.restoreOnFinish) {
                        // 自动回弹已回到起点，无须复原。
                        transformActive = false
                    }
                    // restoreOnFinish=false：终态保持，active 保留，
                    // 脱窗时复原（见 onDetachedFromWindow）。
                }
            })
        }
        transformAnimator = animator
        animator.start()
    }

    /** 审计 H 项 transform 复原：按抬起时长从当前进度插值回起点。 */
    private fun restoreTransform(
        def: com.jobeen.hime.skin.model.KeyAnimationDef.Transform,
    ) {
        if (transformView == null) transformView = transformViewFor(def)
        val from = transformCurrentFraction
        transformGeneration++
        val generation = transformGeneration
        transformAnimator?.cancel()
        val animator = ValueAnimator.ofFloat(from, 0f).apply {
            duration = def.releaseDurationMs.toLong()
            interpolator = interpolatorFor(def.easing)
            addUpdateListener { animated ->
                transformCurrentFraction = animated.animatedValue as Float
                applyTransformFraction(def, transformCurrentFraction)
            }
            addListener(object : Animator.AnimatorListener {
                override fun onAnimationStart(animation: Animator) = Unit
                override fun onAnimationCancel(animation: Animator) = Unit
                override fun onAnimationRepeat(animation: Animator) = Unit
                override fun onAnimationEnd(animation: Animator) {
                    if (generation != transformGeneration) return
                    transformAnimator = null
                    transformActive = false
                    applyTransformFraction(def, 0f)
                }
            })
        }
        transformAnimator = animator
        animator.start()
    }

    /** 审计 H 项 transform 插值：终态为绝对目标值（平移按单位换算）。 */
    private fun applyTransformFraction(
        def: com.jobeen.hime.skin.model.KeyAnimationDef.Transform,
        fraction: Float,
    ) {
        val base = transformBase ?: return
        val view = transformView ?: appearanceView
        def.endScale?.let { end ->
            view.scaleX = base.scaleX + (end - base.scaleX) * fraction
            view.scaleY = base.scaleY + (end - base.scaleY) * fraction
        }
        fun translate(value: Float?, size: Int): Float? {
            if (value == null) return null
            return if (def.positionUnit ==
                com.jobeen.hime.skin.model.KeyAnimationPositionUnit.FRACTION
            ) {
                value * size
            } else {
                dp(value)
            }
        }
        translate(def.endTranslationX, view.width)?.let { end ->
            view.translationX = base.transX + (end - base.transX) * fraction
        }
        translate(def.endTranslationY, view.height)?.let { end ->
            view.translationY = base.transY + (end - base.transY) * fraction
        }
        def.endAlpha?.let { end ->
            view.alpha = base.alpha + (end - base.alpha) * fraction
        }
        def.endRotationDeg?.let { end ->
            view.rotation = base.rotation + (end - base.rotation) * fraction
        }
    }

    private fun interpolatorFor(
        easing: com.jobeen.hime.skin.model.KeyAnimationEasing,
    ): TimeInterpolator = when (easing) {
        // m15：插值器无状态（只读张力系数），四档各共享一个实例，
        // 不再每次按压 new（按压是热路径，每键每按一次分配）。
        com.jobeen.hime.skin.model.KeyAnimationEasing.LINEAR -> LINEAR_INTERPOLATOR
        com.jobeen.hime.skin.model.KeyAnimationEasing.EASE_OUT -> EASE_OUT_INTERPOLATOR
        com.jobeen.hime.skin.model.KeyAnimationEasing.EASE_IN_OUT -> EASE_IN_OUT_INTERPOLATOR
        com.jobeen.hime.skin.model.KeyAnimationEasing.OVERSHOOT -> OVERSHOOT_INTERPOLATOR
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        appearanceView.alpha = if (enabled) 1f else 0.3f
    }

    private var savedLabelTextColor: Int? = null
    private var labelDisabled = false

    /**
     * 运行时标签前景色（回车档位前景用）：与底色同档决议后由
     * BaseKeyboard 写入。禁用态下只换基色、仍降 alpha 显示，
     * 恢复时回到新基色，不残留旧档前景。
     */
    fun setLabelColor(color: Int) {
        val label = labelView as? android.widget.TextView ?: return
        if (labelDisabled) {
            savedLabelTextColor = color
            label.setTextColor(disabledTextColor(color))
        } else {
            label.setTextColor(color)
        }
    }

    /**
     * 禁用字色（m3）：只改主标签文字透明度，不动按键行为
     * （与 setEnabled(false) 不同，后者会拦点击；空框禁用档
     * 只是视觉，行为仍由 EnterDecision 定）。
     * 多次置灰不叠加（以保存的原色为准）；恢复时回到原色。
     */
    fun setLabelDisabled(disabled: Boolean) {
        labelDisabled = disabled
        val label = labelView as? android.widget.TextView ?: return
        if (disabled) {
            val base = savedLabelTextColor
                ?: label.currentTextColor.also { savedLabelTextColor = it }
            label.setTextColor(disabledTextColor(base))
        } else {
            savedLabelTextColor?.let {
                label.setTextColor(it)
                savedLabelTextColor = null
            }
        }
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        val pressed = isPressed
        val changed = pressed != wasPressed
        if (changed) {
            wasPressed = pressed
            cskinLayersView?.highlight(pressed && userHighlightEnabled)
            // 按压态内容（重点候选 8-2）：图片层显隐＋子类字形切换，
            // 置于背景层检查之前——无边框特殊键无按压背景层亦然。
            // 键面光效分项：高亮关时按压面/按压字色不变；炫光与动画各自独立。
            pressedFaceView?.visibility =
                if (pressed && userHighlightEnabled) android.view.View.VISIBLE
                else android.view.View.GONE
            if (userHighlightEnabled || !pressed) onPressedContentChanged(pressed)
            if (pressed && userGlowEnabled) startGlow()
            if (!pressed) glowView?.release()
            // 按压回调全键覆盖（涟漪/键缝触发）：不依赖按压背景层是否存在。
            onPressedChanged?.invoke(this)
            // 审计 H 项动效触发（与按压层淡入淡出互不干扰）：
            // - transform 拥有键面变换时，缩放类动效让路（同视图属性）；
            // - 否则样式 scale 定义优先于全局动效规格；
            // - cartoon 按压播、抬起停；physics 按压时抛粒子；
            // - transform 按 trigger 在压下/抬起时启动，hold 时抬起复原。
            val styleAnimations = if (userAnimationEnabled) def.skinAnimations else null
            val transformDef = styleAnimations?.filterIsInstance<
                com.jobeen.hime.skin.model.KeyAnimationDef.Transform
                >()?.firstOrNull()
            if (transformDef == null) {
                val styleScale = styleAnimations?.filterIsInstance<
                    com.jobeen.hime.skin.model.KeyAnimationDef.Scale
                    >()?.firstOrNull()
                if (styleScale != null) {
                    if (pressed || styleScale.autoReverse) {
                        val target = if (pressed) styleScale.scale else 1f
                        val duration = if (pressed) {
                            styleScale.pressDurationMs
                        } else {
                            styleScale.releaseDurationMs
                        }
                        appearanceView.animate()
                            .scaleX(target)
                            .scaleY(target)
                            .setDuration(duration.toLong())
                            .setInterpolator(interpolatorFor(
                                com.jobeen.hime.skin.model.KeyAnimationEasing.EASE_OUT,
                            ))
                            .start()
                    }
                } else {
                    // 按键动效（2026-10-29 item-1）：按压缩放自动回弹；
                    // 分段时长（审计 H 项）未指定时沿用单程时长，
                    // autoReverse=false 时抬起保持缩放（脱窗时复位）。
                    (if (userAnimationEnabled) def.skinKeyAnimation else null)?.let { spec ->
                        if (pressed || spec.autoReverse) {
                            val target = if (pressed) spec.pressedScale else 1f
                            val duration = if (pressed) {
                                spec.pressDurationMs ?: spec.durationMs
                            } else {
                                spec.releaseDurationMs ?: spec.durationMs
                            }
                            appearanceView.animate()
                                .scaleX(target)
                                .scaleY(target)
                                .setDuration(duration.toLong())
                                .setInterpolator(interpolatorFor(spec.easing))
                                .start()
                        }
                    }
                }
            }
            if (pressed) {
                if (userAnimationEnabled) {
                    cartoonPlayers.forEach { it.start() }
                    spawnPhysicsParticles()
                }
                if (transformDef != null &&
                    transformDef.trigger ==
                    com.jobeen.hime.skin.model.KeyAnimationTrigger.PRESS
                ) {
                    startTransform(transformDef)
                }
            } else {
                cartoonPlayers.forEach { it.stop() }
                if (transformDef != null) {
                    if (transformDef.trigger ==
                        com.jobeen.hime.skin.model.KeyAnimationTrigger.RELEASE
                    ) {
                        startTransform(transformDef)
                    } else if (transformDef.holdUntilRelease && transformActive) {
                        restoreTransform(transformDef)
                    }
                }
            }
        }
        val bg = appearanceView.background
        if (bg !is LayerDrawable || bg.numberOfLayers < 2) return
        if (!changed) return
        // 高亮关：按压层恒 0，键面颜色不变（回调已在上方发出）。
        if (!userHighlightEnabled) {
            bgAnimator?.cancel()
            bgAnimator = null
            pressedLayerAlpha = 0
            bg.getDrawable(1)?.alpha = 0
            bg.getDrawable(0)?.alpha = 255
            return
        }

        bgAnimator?.cancel()

        val pressedDrawable = bg.getDrawable(1) ?: return
        // 动画器池化复用：旧实现每次按压新建 1 个、每次抬起新建 3 个
        // Animator（高频打字时持续分配）；三个动画器各建一次反复复用，
        // 监听统一走 animTarget 指向当前按压层
        animTarget = pressedDrawable
        normalTarget = bg.getDrawable(0)
        bgAnimator = if (pressed) {
            pressFadeAnim.setIntValues(pressedLayerAlpha, 255)
            pressFadeAnim.duration = 220
            pressFadeAnim.also { it.start() }
        } else {
            releaseFadeAnim1.setIntValues(pressedLayerAlpha, 255)
            releaseFadeAnim1.duration = 70
            releaseFadeAnim2.setIntValues(255, 0)
            releaseFadeAnim2.duration = 180
            releaseSet.also { it.start() }
        }
    }

    fun updateBounds() {
        val (x, y) = cachedLocation.also { appearanceView.getLocationInWindow(it) }
        cachedBounds.set(x, y, x + appearanceView.width, y + appearanceView.height)
        boundsValid = true
    }

    override fun onDetachedFromWindow() {
        // 本类自有的按压背景动画不随父类（CustomGestureView）的手势
        // runnable 收尾覆盖：分离时取消，避免动画继续改已脱窗按键的
        // 按压层透明度；重挂后下一次状态变化会经 drawableStateChanged
        // 重新启动动画器池，不影响复用
        bgAnimator?.cancel()
        bgAnimator = null
        glowView?.cancelGlow()
        // 按压手势被切断时（长按切键盘、窗口收起等）抬起信号不会再
        // 送达本 View，wasPressed 与按压层会锁死在按压态，重挂后无
        // 状态变化触发淡出（符号键残影）。这里强制复位到已抬起终态：
        // setPressed(false) 引发的状态变化会再启一个淡出动画，随即
        // 取消并把按压层直接归零，保证脱窗后无动画残留
        if (isPressed) {
            setPressed(false)
            bgAnimator?.cancel()
            bgAnimator = null
        }
        if (pressedLayerAlpha != 0) {
            pressedLayerAlpha = 0
            animTarget?.alpha = 0
            normalTarget?.alpha = 255
            val bg = appearanceView.background
            if (bg is LayerDrawable && bg.numberOfLayers >= 2) {
                bg.getDrawable(1)?.alpha = 0
                bg.getDrawable(0)?.alpha = 255
            }
        }
        // 按压态图片层同理复位（脱窗时按压信号不再送达，防残影）。
        pressedFaceView?.visibility = android.view.View.GONE
        cskinLayersView?.highlight(false)
        wasPressed = false
        // 动效复位：脱窗时缩放动画不再送达抬起信号，强制回 1.0 防残影。
        appearanceView.animate().cancel()
        appearanceView.scaleX = 1f
        appearanceView.scaleY = 1f
        // 审计 H 项动效复位：停帧序列、清粒子、停变换并复原
        // （alpha 按启用态复原，不干扰 setEnabled 的 0.3 暗态）。
        cartoonPlayers.forEach { it.stop() }
        physicsViews.toList().forEach { particle ->
            particle.animate().cancel()
            appearanceView.removeView(particle)
        }
        physicsViews.clear()
        transformGeneration++
        transformAnimator?.cancel()
        transformAnimator = null
        if (transformActive) {
            transformActive = false
            val view = transformView ?: appearanceView
            view.translationX = 0f
            view.translationY = 0f
            view.rotation = 0f
            view.alpha = if (isEnabled) 1f else 0.3f
            transformView = null
        }
        super.onDetachedFromWindow()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        boundsValid = false
        val heightFraction = layoutHeightFraction
        if (layoutMarginLeft != 0f || layoutMarginRight != 0f || heightFraction != null) {
            val w = right - left
            val h = bottom - top
            val layoutWidth = (w * (1f - layoutMarginLeft - layoutMarginRight)).roundToInt()
            // S7：高度占比 + 纵向对齐——键面高按占比缩，顶边按
            // 对齐落（TOP 贴顶、CENTER 居中、BOTTOM 贴底）。
            val layoutHeight = if (heightFraction != null) {
                (h * heightFraction.coerceIn(0f, 1f)).roundToInt()
            } else {
                h
            }
            // 局部名避让接收者属性（updateLayoutParams 内 topMargin
            // 指接收者属性，局部同名会被判为 val 重赋值）。
            val topMarginPx = if (heightFraction != null) {
                when (layoutVertical) {
                    com.jobeen.hime.skin.model.KeyBoundsVertical.TOP -> 0
                    com.jobeen.hime.skin.model.KeyBoundsVertical.BOTTOM -> h - layoutHeight
                    else -> (h - layoutHeight) / 2
                }
            } else {
                0
            }
            appearanceView.updateLayoutParams<LayoutParams> {
                leftMargin = (w * layoutMarginLeft).roundToInt()
                rightMargin = (w * layoutMarginRight).roundToInt()
                topMargin = topMarginPx
                height = layoutHeight
            }
            appearanceView.measure(
                MeasureSpec.makeMeasureSpec(layoutWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(layoutHeight, MeasureSpec.EXACTLY),
            )
        }
        super.onLayout(changed, left, top, right, bottom)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (bordered) return
        if (def.viewId == button_space) {
            bgAnimator?.cancel()
            val bkgRadius = dp(3f)
            val minHeight = dp(26)
            val hInset = dp(10)
            val vInset = if (h < minHeight) 0 else min((h - minHeight) / 2, dp(16))
            val normalBg = insetRadiusDrawable(
                hInset, vInset, bkgRadius, def.skinFaceColor ?: colors.keyBackground,
            )
            val pressedBg = insetRadiusDrawable(
                hInset, vInset, bkgRadius, def.skinPressedColor ?: colors.specialKeyPressed,
            )
            val layered = LayerDrawable(arrayOf(normalBg, pressedBg))
            pressedBg.alpha = 0
            pressedLayerAlpha = 0
            appearanceView.background = layered
            appearanceView.padding = 0
        }
    }

    companion object {
        var button_space = R.id.button_space
        var button_return = R.id.button_return
        var button_backspace = R.id.button_backspace
        var button_peroid = R.id.button_period
        var button_caps = R.id.button_caps
        var button_lang = R.id.button_lang

        // m15：共享按压插值器（四档各一实例；TimeInterpolator 实现
        // 无状态，跨动画复用安全，见 interpolatorFor）。
        private val LINEAR_INTERPOLATOR = LinearInterpolator()
        private val EASE_OUT_INTERPOLATOR = DecelerateInterpolator()
        private val EASE_IN_OUT_INTERPOLATOR = AccelerateDecelerateInterpolator()
        private val OVERSHOOT_INTERPOLATOR = OvershootInterpolator(2f)
    }
}

@SuppressLint("ViewConstructor")
class TextKeyView(
    ctx: Context,
    colors: KeyboardColors.ColorScheme,
    def: KeyDef.Appearance.Text,
) : KeyView(ctx, colors, def) {
    override val displayText: String? get() = mainText.text.toString()

    /** 工具项 14：变换 label 目标即主标签视图。 */
    override val labelView: android.view.View? get() = mainText

    override fun updateMode(punctuationMode: PunctuationMode) {
        val text = mainText.text.toString()
        updateText(when (punctuationMode) {
            PunctuationMode.FullWidth -> CharacterSet.fullWidth(text)
            PunctuationMode.HalfWidth -> CharacterSet.halfWidth(text)
        })
    }

    val mainText = TextView(ctx).apply {
        isClickable = false
        isFocusable = false
        background = null
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        text = def.displayText
        if (def.skinHidePrimaryText) visibility = android.view.View.INVISIBLE
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, def.skinTextSize ?: def.textSize)
        gravity = android.view.Gravity.CENTER
        textDirection = TEXT_DIRECTION_FIRST_STRONG_LTR
        val fallbackTypeface = GlobalFonts.typefaceForLabel(
            context, FontRole.KEY, def.textStyle, def.displayText, typeface,
        )
        typeface = SkinFontRuntime.typefaceFor(
            context, def.skinFontSnapshot, def.skinFontFamily, def.textStyle,
            fallbackTypeface, def.displayText, def.skinFontWeight,
        )
        setTextColor(
            def.skinTextColor ?: when (def.variant) {
                Variant.Normal, Variant.AltForeground -> colors.keyText
                Variant.Alternative -> colors.specialKeyText
                Variant.Accent -> colors.accentKeyText
                Variant.None -> colors.keyText
            },
        )
    }

    init {
        appearanceView.apply {
            add(mainText, lParams(matchParent, matchParent) {
                centerInParent()
            })
        }
        // G1 内容中心偏置：有偏置时主文字改 wrapContent + 双向约束偏置
        // （无偏置时保持 matchParent 居中旧布局，一字不改）。
        val biasX = def.skinContentBiasX
        val biasY = def.skinContentBiasY
        if (biasX != null || biasY != null) {
            mainText.updateLayoutParams<ConstraintLayout.LayoutParams> {
                width = ConstraintLayout.LayoutParams.WRAP_CONTENT
                height = ConstraintLayout.LayoutParams.WRAP_CONTENT
                startToStart = parentId
                endToEnd = parentId
                topToTop = parentId
                bottomToBottom = parentId
                horizontalBias = biasX ?: 0.5f
                verticalBias = biasY ?: 0.5f
            }
        }
        // 单键图标（参考项）：注册表内符号以字形代主显文本；
        // 未知名/字体失败时 apply 返回 false，原文本保持不变。
        if (MaterialSymbols.applyToTextView(mainText, ctx, def.skinIconSymbol)) {
            // 集成接线（图标染色角色）：符号字形着色用 keyStyles icon
            // 角色，无 icon 角色时保持既有文字色（既有现状）。
            def.skinIconTintColor?.let { mainText.setTextColor(it) }
        }
    }

    fun updateText(text: CharSequence?) {
        // 值未变不重设：setText 内容相同也会触发 requestLayout，全/半角
        // 切换时 updateMode 逐键调用，未变的键不应连带整排重排（L6）
        if (mainText.text.toString() == text?.toString()) return
        mainText.text = text
        updateSkinTypeface(mainText, (def as KeyDef.Appearance.Text).textStyle)
        // 分段字体（工具项 10）：图标贴回前挂段跨，图标键整体换
        // 文本时段跨随旧文本丢弃，不污染字形。
        // 单键图标（参考项）：大小写/全半角更新会重设文本，
        // 图标键须把字形贴回去；无图标时 apply 返回 false，无行为变化。
        MaterialSymbols.applyToTextView(mainText, context, def.skinIconSymbol)
    }

    // 按压态独立图标（重点候选 8-2）：常态与按压图标双配时按压换字形、
    // 抬起贴回常态字形；任一未配则不切换。注：按压中若 updateText 触发，
    // 会先贴回常态字形（既有行为），下一次状态变化时再按当前态贴一次，
    // 属短暂显示差异、无状态残留。
    // 按压态主文字色（Bin-2 补项）：配了 pressedText 时按压换色；
    // 抬起贴回按压前颜色（按压前已是滑动／大写态色的，贴回该色，
    // 不直接回默认色；与滑动暂显清除的恢复口径一致）。
    private var pressedTextRestoreColor: Int? = null

    override fun onPressedContentChanged(pressed: Boolean) {
        def.skinPressedTextColor?.let { pressedColor ->
            if (pressed) {
                pressedTextRestoreColor = mainText.currentTextColor
                mainText.setTextColor(pressedColor)
            } else {
                pressedTextRestoreColor?.let { mainText.setTextColor(it) }
                pressedTextRestoreColor = null
            }
        }
        val normal = def.skinIconSymbol ?: return
        val pressedSymbol = def.skinPressedIconSymbol ?: return
        MaterialSymbols.applyToTextView(
            mainText, context, if (pressed) pressedSymbol else normal,
        )
    }

    /**
     * M-H3：主题图标（出厂空格键 `keys.space`）：TextKeyView 原无此能力，
     * 主题图标永不绘制（槽位侧早已就绪）。画图标时藏方案名文本
     * （mainText GONE）、把 img 挂进键面中央；清除时摘 img、恢复文本。
     * 无主题图标时不动（回落既有文字逻辑）。同一 Drawable 实例重复
     * 传入时不重设（刷新去重，与 ImageKeyView.applyThemeIcon 同口径）。
     * 主题图标自带颜色（PNG 全彩／SVG 显式 fill），img 的 imageTintList
     * 会把全彩图染成单色，故暂清；隐藏按键符号设置下图标不可见。
     */
    private var themeIconShown = false
    private var themeIconAddedImg = false
    private var themeIconAppliedTint: Int? = null

    /** 隐藏按键符号设置（建键时取值，下次键盘重建生效；与 ImageKeyView 同口径）。 */
    private val hideSymbol: Boolean = KeyboardManager.Keyboard.Display.isHideSymbol(ctx)

    /** 是否正在显示主题图标（与 ImageKeyView.isThemeIconShown 同口径）。 */
    val isThemeIconShown: Boolean get() = themeIconShown

    private val img = imageView {
        isClickable = false
        isFocusable = false
    }

    fun applyThemeIcon(info: IconDrawableInfo, tintColor: Int) {
        val drawable = info.drawable
        // clone 实例每次不同：以 constantState+tint 去重刷新。
        val appliedTint = if (info.tintWithTheme) tintColor else null
        if (themeIconShown && appliedTint == themeIconAppliedTint &&
            drawable.constantState != null &&
            img.drawable?.constantState === drawable.constantState
        ) {
            return
        }
        themeIconAppliedTint = appliedTint
        // 真机 dt14：?123 菜单键被主题图标盖住文字、认不出。
        // 空格键方案名照旧藏（装饰图）；其余文字键保留标签
        // 移到键面下部，图标居中偏上。
        val keepLabelWithThemeIcon = def.viewId != button_space &&
            mainText.text.toString().isNotBlank() && !def.skinHidePrimaryText
        if (keepLabelWithThemeIcon) {
            mainText.visibility = android.view.View.VISIBLE
            mainText.gravity = android.view.Gravity.BOTTOM or
                android.view.Gravity.CENTER_HORIZONTAL
            mainText.setPadding(0, 0, 0, dp(3))
        } else {
            mainText.visibility = android.view.View.GONE
        }
        if (img.parent == null) {
            // M-H3：lParams 须在 appearanceView.apply {} 内取
            // ConstraintLayout 参数（与 ImageKeyView 同款写法），
            // 裸调 appearanceView.add(img, lParams {...}) 会取错参数类型。
            appearanceView.apply {
                add(img, lParams(wrapContent, wrapContent) {
                    centerInParent()
                })
            }
            themeIconAddedImg = true
        }
        // 四修去烘焙：单色图按 tintWithTheme 落 imageTintList
        // （位图/矢量必然生效），全彩图清 tint 保原色。先设
        // tintList 再 setImageDrawable，顺序不可反（清 tint 会
        // 把烘焙色抹掉正是四修断环 2）。
        img.imageTintList = appliedTint?.let { ColorStateList.valueOf(it) }
        img.setImageDrawable(drawable)
        img.visibility = if (hideSymbol) android.view.View.INVISIBLE else android.view.View.VISIBLE
        themeIconShown = true
    }

    /** 清除主题图标，恢复方案名文本（未显示主题图标时无操作）。 */
    fun clearThemeIcon() {
        if (!themeIconShown) return
        themeIconShown = false
        if (themeIconAddedImg) {
            appearanceView.removeView(img)
            themeIconAddedImg = false
        }
        mainText.visibility = android.view.View.VISIBLE
        mainText.gravity = android.view.Gravity.CENTER
        mainText.setPadding(0, 0, 0, 0)
    }
}

@SuppressLint("ViewConstructor")
class AltTextKeyView(
    ctx: Context,
    colors: KeyboardColors.ColorScheme,
    def: KeyDef.Appearance.AltText,
) : KeyView(ctx, colors, def) {

    private var themeIconShown = false
    private var themeIconAddedImg = false
    private var themeIconAppliedTint: Int? = null
    private var mainTextVisibilityBeforeThemeIcon = android.view.View.VISIBLE
    private val hideSymbol: Boolean = KeyboardManager.Keyboard.Display.isHideSymbol(ctx)
    val isThemeIconShown: Boolean get() = themeIconShown

    private val themeIconView = imageView {
        isClickable = false
        isFocusable = false
    }

    /** 图标主题替换主字母，保留键帽上下的副标提示。 */
    fun applyThemeIcon(info: IconDrawableInfo, tintColor: Int) {
        val drawable = info.drawable
        val appliedTint = if (info.tintWithTheme) tintColor else null
        if (themeIconShown && appliedTint == themeIconAppliedTint &&
            drawable.constantState != null &&
            themeIconView.drawable?.constantState === drawable.constantState
        ) return
        themeIconAppliedTint = appliedTint
        if (!themeIconShown) mainTextVisibilityBeforeThemeIcon = mainText.visibility
        mainText.visibility = android.view.View.GONE
        if (themeIconView.parent == null) {
            appearanceView.apply {
                add(themeIconView, lParams(wrapContent, wrapContent) {
                    startToStart = parentId
                    endToEnd = parentId
                    topToTop = parentId
                    bottomToBottom = parentId
                    horizontalBias = def.skinContentBiasX ?: 0.5f
                    verticalBias = def.skinContentBiasY ?: 0.25f
                })
            }
            themeIconAddedImg = true
        }
        themeIconView.imageTintList = appliedTint?.let { ColorStateList.valueOf(it) }
        themeIconView.setImageDrawable(drawable)
        themeIconView.visibility = if (hideSymbol) android.view.View.INVISIBLE else android.view.View.VISIBLE
        themeIconShown = true
    }

    fun clearThemeIcon() {
        if (!themeIconShown) return
        themeIconShown = false
        if (themeIconAddedImg) appearanceView.removeView(themeIconView)
        themeIconAddedImg = false
        mainText.visibility = mainTextVisibilityBeforeThemeIcon
    }

    override val displayText: String? get() = mainText.text.toString()

    /** 工具项 14：变换 label 目标即主标签视图。 */
    override val labelView: android.view.View? get() = mainText

    override fun updateMode(punctuationMode: PunctuationMode) {
        val text = mainText.text.toString()
        updateText(when (punctuationMode) {
            PunctuationMode.FullWidth -> CharacterSet.fullWidth(text)
            PunctuationMode.HalfWidth -> CharacterSet.halfWidth(text)
        })
        val altStr = altText.text.toString()
        updateAltText(when (punctuationMode) {
            PunctuationMode.FullWidth -> CharacterSet.fullWidth(altStr)
            PunctuationMode.HalfWidth -> CharacterSet.halfWidth(altStr)
        })
        val topStr = topText.text.toString()
        updateTopText(when (punctuationMode) {
            PunctuationMode.FullWidth -> CharacterSet.fullWidth(topStr)
            PunctuationMode.HalfWidth -> CharacterSet.halfWidth(topStr)
        })
    }

    val mainText = android.widget.TextView(ctx).apply {
        isClickable = false
        isFocusable = false
        background = null
        includeFontPadding = true
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        text = def.displayText
        if (def.skinHidePrimaryText) visibility = android.view.View.INVISIBLE
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, def.skinTextSize ?: def.textSize)
        gravity = android.view.Gravity.CENTER
        textDirection = TEXT_DIRECTION_FIRST_STRONG_LTR
        val fallbackTypeface = GlobalFonts.typefaceForLabel(
            context, FontRole.KEY, def.textStyle, def.displayText, typeface,
        )
        typeface = SkinFontRuntime.typefaceFor(
            context, def.skinFontSnapshot, def.skinFontFamily, def.textStyle,
            fallbackTypeface, def.displayText, def.skinFontWeight,
        )
        setTextColor(
            def.skinTextColor ?: when (def.variant) {
                Variant.Normal, Variant.AltForeground -> colors.keyText
                Variant.Alternative -> colors.specialKeyText
                Variant.Accent -> colors.accentKeyText
                Variant.None -> colors.keyText
            },
        )
    }

    val altText = android.widget.TextView(ctx).apply {
        isClickable = false
        isFocusable = false
        background = null
        includeFontPadding = true
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, def.skinAltTextSize ?: def.altTextSize)
        val fallbackTypeface = GlobalFonts.typefaceFor(context, FontRole.KEY, Typeface.BOLD) ?: typeface
        typeface = SkinFontRuntime.typefaceFor(
            context, def.skinFontSnapshot, def.skinAltFontFamily, Typeface.BOLD,
            fallbackTypeface, def.altText, def.skinAltFontWeight,
        )
        text = def.altText
        setTextColor(def.skinAltTextColor ?: colors.altText)
        gravity = android.view.Gravity.CENTER
        textDirection = TEXT_DIRECTION_FIRST_STRONG_LTR
    }

    /**
     * 拟态顶部小字（2026-10-29 item-1）：与底部副文字同角色、
     * 同字号，位于主文字之上；无顶部小字时 GONE（不占布局）。
     */
    val topText = android.widget.TextView(ctx).apply {
        isClickable = false
        isFocusable = false
        background = null
        includeFontPadding = true
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, def.skinAltTextSize ?: def.altTextSize)
        val fallbackTypeface = GlobalFonts.typefaceFor(context, FontRole.KEY, Typeface.BOLD) ?: typeface
        typeface = SkinFontRuntime.typefaceFor(
            context, def.skinFontSnapshot, def.skinAltFontFamily, Typeface.BOLD,
            fallbackTypeface, def.skinTopText, def.skinAltFontWeight,
        )
        text = def.skinTopText ?: ""
        visibility = if (def.skinTopText.isNullOrBlank()) {
            android.view.View.GONE
        } else {
            android.view.View.VISIBLE
        }
        setTextColor(def.skinAltTextColor ?: colors.altText)
        gravity = android.view.Gravity.CENTER
        textDirection = TEXT_DIRECTION_FIRST_STRONG_LTR
    }

    init {
        // 隐藏按键提示（2026-10-29 批量第 4 项）：副文字不绘制但占位
        // （INVISIBLE，不扰动主文字布局；GONE 会让约束布局重排）
        if (KeyboardManager.Keyboard.Display.isHideHint(ctx)) {
            altText.visibility = android.view.View.INVISIBLE
        }
        // 助记提示开关消费（全仓核查 A4）：关 = 皮肤顶部小字不渲染，
        // 皮肤副标（带皮肤副标样式者）隐藏；出厂副显不受影响。
        if (!KeyboardManager.Keyboard.Mnemonic.isEnabled(ctx)) {
            topText.visibility = android.view.View.GONE
            if (def.skinAltTextFromSkin || def.skinAltTextColor != null ||
                def.skinAltTextSize != null ||
                def.skinAltFontFamily != null || def.skinTopText != null
            ) {
                altText.visibility = android.view.View.INVISIBLE
            }
        }
        appearanceView.apply {
            add(mainText, lParams(wrapContent, wrapContent))
            add(altText, lParams(wrapContent, wrapContent))
            add(topText, lParams(wrapContent, wrapContent))
        }
        applyLayout()
        // 单键图标（参考项）：主显文本换成符号字形，副显文本不变。
        // 隐藏按键符号时不换字形，主显保持出厂文字（图标键见 ImageKeyView）。
        if (!KeyboardManager.Keyboard.Display.isHideSymbol(ctx) &&
            MaterialSymbols.applyToTextView(mainText, ctx, def.skinIconSymbol)) {
            // 集成接线（图标染色角色）：符号字形着色用 keyStyles icon
            // 角色，无 icon 角色时保持既有文字色（既有现状）。
            def.skinIconTintColor?.let { mainText.setTextColor(it) }
        }

        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updateMainTextPosition()
            updateAltTextPosition()
            updateTopTextPosition()
        }
    }

    private fun applyLayout() {
        mainText.updateLayoutParams<ConstraintLayout.LayoutParams> {
            startToStart = parentId
            endToEnd = parentId
            topToTop = parentId
            bottomToBottom = parentId
            verticalBias = 0.25f
        }
        altText.updateLayoutParams<ConstraintLayout.LayoutParams> {
            startToStart = parentId
            endToEnd = parentId
            topToTop = parentId
            bottomToBottom = parentId
            verticalBias = 0.8f
        }
        topText.updateLayoutParams<ConstraintLayout.LayoutParams> {
            startToStart = parentId
            endToEnd = parentId
            topToTop = parentId
            bottomToBottom = parentId
            verticalBias = 0.1f
        }

        val altDef = def as KeyDef.Appearance.AltText
        mainText.translationY = dp(altDef.mainTextTranslationY).toFloat()
        altText.translationY = dp(altDef.altTextTranslationY).toFloat()
        // G1 内容中心偏置：横向偏置作用于主副两行，纵向偏置只作用
        // 于主文字（副文字保持相对布局，不被顶出键面）。
        def.skinContentBiasX?.let { biasX ->
            mainText.updateLayoutParams<ConstraintLayout.LayoutParams> {
                horizontalBias = biasX
            }
            altText.updateLayoutParams<ConstraintLayout.LayoutParams> {
                horizontalBias = biasX
            }
            topText.updateLayoutParams<ConstraintLayout.LayoutParams> {
                horizontalBias = biasX
            }
        }
        def.skinContentBiasY?.let { biasY ->
            mainText.updateLayoutParams<ConstraintLayout.LayoutParams> {
                verticalBias = biasY
            }
        }
    }

    fun updateText(text: CharSequence?) {
        // 同 TextKeyView：值未变不重设，避免全/半角切换整排重排（L6）
        if (mainText.text.toString() == text?.toString()) return
        mainText.text = text
        updateSkinTypeface(mainText, (def as KeyDef.Appearance.Text).textStyle)
        // 分段字体（工具项 10）：图标贴回前挂段跨。
        // 单键图标（参考项）：文本更新后把字形贴回去（同 TextKeyView）。
        MaterialSymbols.applyToTextView(mainText, context, def.skinIconSymbol)
        mainText.doOnPreDraw {
            updateMainTextPosition()
        }
    }

    // 按压态独立图标（重点候选 8-2，同 TextKeyView）：双配时切换字形。
    // 按压态主文字色（Bin-2 补项，同 TextKeyView）：配了 pressedText
    // 时按压换色、抬起贴回按压前颜色。
    private var pressedTextRestoreColor: Int? = null

    override fun onPressedContentChanged(pressed: Boolean) {
        def.skinPressedTextColor?.let { pressedColor ->
            if (pressed) {
                pressedTextRestoreColor = mainText.currentTextColor
                mainText.setTextColor(pressedColor)
            } else {
                pressedTextRestoreColor?.let { mainText.setTextColor(it) }
                pressedTextRestoreColor = null
            }
        }
        val normal = def.skinIconSymbol ?: return
        val pressedSymbol = def.skinPressedIconSymbol ?: return
        MaterialSymbols.applyToTextView(
            mainText, context, if (pressed) pressedSymbol else normal,
        )
    }

    fun updateAltText(text: CharSequence?) {
        // 与 updateText 同口径：updateMode 总是成对调用两者，只守一处
        // 等于没守
        if (altText.text.toString() == text?.toString()) return
        altText.text = text
        updateSkinTypeface(altText, Typeface.BOLD, def.skinAltFontFamily, def.skinAltFontWeight)
        altText.doOnPreDraw {
            updateAltTextPosition()
        }
    }

    fun updateTopText(text: CharSequence?) {
        if (topText.text.toString() == text?.toString()) return
        topText.text = text
        updateSkinTypeface(topText, Typeface.BOLD, def.skinAltFontFamily, def.skinAltFontWeight)
        topText.doOnPreDraw {
            updateTopTextPosition()
        }
    }

    private fun updateMainTextPosition() {
        mainText.alignVisibleTextCenterOrReset()
    }

    private fun updateAltTextPosition() {
        // 先加留白、后对齐：对齐按当前 paddingLeft 算，首帧即居中；
        // 先对齐后加留白，首帧会把副文字推右一个留白量，直到下次文本更新才纠正。
        applyAnnotationPadding(altText, isTop = false)
        altText.alignVisibleTextCenterOrReset()
    }

    private fun updateTopTextPosition() {
        applyAnnotationPadding(topText, isTop = true)
        topText.alignVisibleTextCenterOrReset()
    }

    /**
     * 注解显示范围（G44）：副文字／顶部小字只能在键内缩进后的
     * 区域内显示。横向留白 = 内边距（缺省 4dp）＋圆角间隙——
     * 行越贴近键顶／键底，可用宽度越小；超宽由 ellipsize 以
     * 省略号截断。左右对称留白，不动视图盒与偏置，短文本的
     * 布局与改前一致。只在留白变化时重设，避免布局循环。
     * §3.1-23：点九键面时再与 chunk 内容区取交集——滑动副标签
     * 留在点九键面内，不出内容区；无点九面时本段不生效。
     */
    private fun applyAnnotationPadding(view: TextView, isTop: Boolean) {
        val keyWidth = appearanceView.width
        val keyHeight = appearanceView.height
        if (keyWidth <= 0 || keyHeight <= 0 || view.height <= 0) return
        val density = resources.displayMetrics.density
        val rawArea = AnnotationDisplayRange.displayRect(
            keyWidth.toFloat(), keyHeight.toFloat(), isTop,
            AnnotationDisplayRange.DEFAULT, density,
        )
        val area = faceContentRect()?.let { content ->
            AnnotationDisplayRange.intersect(
                rawArea, content.left, content.top, content.right, content.bottom,
            )
        } ?: rawArea
        val available = AnnotationDisplayRange.availableWidth(
            area, view.top.toFloat(), view.bottom.toFloat(),
            radius.toFloat(), keyWidth.toFloat(), keyHeight.toFloat(),
        )
        val padding = ((keyWidth - available) / 2f).toInt().coerceAtLeast(0)
        if (view.paddingLeft != padding || view.paddingRight != padding) {
            view.setPadding(padding, view.paddingTop, padding, view.paddingBottom)
        }
    }
}

@SuppressLint("ViewConstructor")
class SidePanelKeyView(
    ctx: Context, colors: KeyboardColors.ColorScheme, def: KeyDef.Appearance.SidePannel,
    keepSelection: Boolean = false,
) : SidePanelView(ctx, colors, def, keepSelection) {
    override val render: SidePanelRender = object : SidePanelRender(
        ctx,
        colors,
        resources.displayMetrics.density,
        visibleItemCount = def.visableRow,
        appearance = def,
    ) {
        override fun cornerRadius(): Float = dp(theme.cornerRadius)

        override fun toItem(itemDef: KeyDef): Item? {
            val itemAppearance = itemDef.appearance as? KeyDef.Appearance.Text ?: return null
            val action = itemDef.behaviors.firstNotNullOfOrNull { behavior ->
                (behavior as? KeyDef.Behavior.Press)?.action
            }
            val textColor = when (itemAppearance.variant) {
                Variant.Normal -> theme.keyText
                Variant.AltForeground, Variant.Alternative -> theme.specialKeyText
                Variant.Accent -> theme.accentKeyText
                Variant.None -> colors.keyText
            }
            return Item(
                label = itemAppearance.displayText,
                textSize = itemAppearance.textSize,
                textStyle = itemAppearance.textStyle,
                textColor = textColor,
                action = action,
            )
        }
    }
}

/**
 * 组字态文字标签字号（dp）：与 returnKey(useTextLabel=true) 的文字回车键同值；
 * 皮肤 G1 分档字号（skinTextSize）有值时优先用它（见 [ImageKeyView.textLabel]）。
 */
internal const val RETURN_KEY_TEXT_LABEL_SIZE_DP = 16f

/**
 * 组字态文字标签字号下限（dp，WO36 大字号边界）：键宽固定时请求字号
 * 放不下，标签字号只缩到此下限为止；再小即不可读，宁可保持下限＋
 * ellipsize END 兜底（显示残缺是已知差距，不静默缩成看不见的字）。
 */
internal const val RETURN_KEY_TEXT_LABEL_MIN_SIZE_DP = 10f

/**
 * 文字标签适配字号（纯函数，可单测；WO36 大字号边界，字宽模型
 * 沿用 WO35 定稿——CJK 字宽按 1em 计，两字 = 2 × 字号）：
 * 键宽固定时请求字号放不下即缩小到放得下为止，只缩不放；键宽未知（<=0）时不缩、沿用请求
 * 字号；放不下且已触下限时返回下限（仍放不下，调用方 ellipsize
 * 兜底）。字号按 DIP 计（与 TextKeyView 同口径）。
 */
internal fun confirmLabelFitSize(
    keyWidthDp: Float,
    textSizeDp: Float,
    horizontalPaddingDp: Float = 8f,
    minTextSizeDp: Float = RETURN_KEY_TEXT_LABEL_MIN_SIZE_DP,
): Float {
    if (keyWidthDp <= 0f || textSizeDp <= 0f) return textSizeDp
    val maxFitting = (keyWidthDp - horizontalPaddingDp) / 2f
    return minOf(textSizeDp, maxOf(maxFitting, minTextSizeDp))
}

@SuppressLint("ViewConstructor")
class ImageKeyView(
    ctx: Context,
    colors: KeyboardColors.ColorScheme,
    def: KeyDef.Appearance.Image,
) : KeyView(ctx, colors, def) {
    /**
     * 图标染色（B3，与 img.imageTintList 同口径）：G1 icon 角色优先于
     * 文字色，无则按变体取色。加载器 tint=1 的 PNG 用它着色；
     * 主题图标显示时 imageTintList 会暂清（见 [applyThemeIcon]），
     * 清除时用此值恢复。
     */
    private var iconTintColor: Int = resolveKeyIconTint(
        colors, def.variant,
        isSpace = def.viewId == button_space,
        isBackspace = def.viewId == button_backspace,
        skinIconTintColor = def.skinIconTintColor,
        skinTextColor = def.skinTextColor,
    )

    /**
     * 回车档位前景（BaseKeyboard 按档写入）：工厂图标 tint、符号
     * 字形与组字标签同换；主题图标由 applyThemeIcon 的 tint 参数
     * 同步（去重键含 tint，换色重贴）。清除主题图标时恢复此值。
     */
    fun applyEnterForeground(color: Int) {
        iconTintColor = color
        symbolView?.setTextColor(color)
        textLabel.setTextColor(color)
        if (!themeIconShown) {
            img.imageTintList = ColorStateList.valueOf(color)
        }
    }

    /** 主题图标着色（B3 调用方传入加载器作 tintColor）。 */
    override val themeIconTintColor: Int get() = iconTintColor

    /**
     * 本键的 Image 外观：构造参数 def（Image 型）只在属性初始化器与
     * init 块可见，成员函数里的 def 是基类 KeyView.def（Appearance
     * 型，无 iconSizeDp／src），故此处转回 Image 型再用。
     */
    private val imageAppearance: KeyDef.Appearance.Image get() = def as KeyDef.Appearance.Image

    /**
     * 主题图标基准边（px）：iconSizeDp 有值时按它，否则 24dp；
     * 供加载器缩放算目标尺寸（加载器再乘 key_icon_scale）。
     */
    override val themeIconBasePx: Int
        get() = ((imageAppearance.iconSizeDp ?: 24f) *
            (resources.displayMetrics.density.takeIf { it > 0f } ?: 1f))
            .roundToInt().coerceAtLeast(1)

    val img = imageView {
        isClickable = false
        isFocusable = false
        imageTintList = ColorStateList.valueOf(iconTintColor)
        imageResource = def.src
    }

    /** 组字态文字标签请求字号（dp）：skinTextSize 优先、缺省 16f；WO36 缩字号只缩不放，永不改它。 */
    private val labelRequestedSizeDp: Float = def.skinTextSize ?: RETURN_KEY_TEXT_LABEL_SIZE_DP

    /** 组字态文字标签当前已应用字号（dp）：初值即请求字号，WO36 缩字号后记缩小值。 */
    private var labelAppliedSizeDp: Float = labelRequestedSizeDp

    /**
     * 文字标签视图（WO35 I-L3 遗留，WO45 回车键删除后无生产调用方）：
     * 默认 GONE；[showTextLabel] 可显示任意文字并隐藏图标，[showIcon]
     * 切回图标态。字号与文字回车键同值（skinTextSize 优先），颜色与
     * TextKeyView 同口径。WO36 大字号边界：请求字号放不下时
     * [showTextLabel] 按实测键宽自动缩小到放得下为止（只缩不放，
     * 下限 10dp），[labelAppliedSizeDp] 记当前已应用字号。
     */
    val textLabel = TextView(ctx).apply {
        isClickable = false
        isFocusable = false
        background = null
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, labelRequestedSizeDp)
        gravity = android.view.Gravity.CENTER
        textDirection = TEXT_DIRECTION_FIRST_STRONG_LTR
        val fallbackTypeface = GlobalFonts.typefaceFor(context, FontRole.KEY, Typeface.NORMAL) ?: typeface
        typeface = SkinFontRuntime.typefaceFor(
            context, def.skinFontSnapshot, def.skinFontFamily, Typeface.NORMAL,
            fallbackTypeface, null, def.skinFontWeight,
        )
        setTextColor(
            def.skinTextColor ?: when (def.variant) {
                Variant.Normal, Variant.AltForeground -> colors.keyText
                Variant.Alternative -> colors.specialKeyText
                Variant.Accent -> colors.accentKeyText
                Variant.None -> colors.keyText
            },
        )
        visibility = android.view.View.GONE
    }

    // 单键图标（参考项）：图片键无文本面，符号字形取
    // 代工厂图片居中显示；未知名/字体失败时沿用工厂图片。
    /** 皮肤图标字形视图（有则显示它，无则显示 img；两者只一其）。 */
    private val symbolView: TextView? = def.skinIconSymbol?.let { name ->
        TextView(ctx).apply {
            isClickable = false
            isFocusable = false
            background = null
            gravity = android.view.Gravity.CENTER
            // S1：图标字形字号取样式，缺省 24。
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, def.skinIconSizeDp ?: 24f)
            setTextColor(
                // 图片键符号字形与图标同一染色决议（icon 角色优先）。
                resolveKeyIconTint(
                    colors, def.variant,
                    isSpace = def.viewId == button_space,
                    isBackspace = def.viewId == button_backspace,
                    skinIconTintColor = def.skinIconTintColor,
                    skinTextColor = def.skinTextColor,
                ),
            )
        }.takeIf { MaterialSymbols.applyToTextView(it, ctx, name) }
    }

    /** 隐藏按键符号设置（建键时取值，下次键盘重建生效）。 */
    private val hideSymbol: Boolean = KeyboardManager.Keyboard.Display.isHideSymbol(ctx)

    /** 图标初始可见性（隐藏符号设置下为 INVISIBLE，showIcon 恢复它、不擅自改回 VISIBLE）。 */
    private val initialIconVisibility: Int =
        if (hideSymbol || def.skinHidePrimaryText) android.view.View.INVISIBLE else android.view.View.VISIBLE

    /** 当前显示的图标视图（字形优先于 img，两者只一其在位）。 */
    private val displayedIconView: android.view.View get() = symbolView ?: img

    /** 文字标签是否正在显示（组字态）。 */
    val isTextLabelShown: Boolean get() = textLabel.visibility == android.view.View.VISIBLE

    /**
     * 显示文字标签、隐藏图标：只切换可见性，不动图标资源——
     * 切回图标态时 [showIcon] 只恢复可见性，图标资源本身从未换过，
     * 故 BaseKeyboard 的 returnKeyIcon 缓存仍有效、纸飞机等图标不丢。
     * （WO45 回车键删除后无生产调用方，机制保留。）
     *
     * WO36 大字号边界：键宽固定，请求字号放不下时按本视图实测宽
     * （[confirmLabelFitSize]）自动缩小标签字号到放得下为止（只缩
     * 不放，下限 10dp）；仍放不下时保持下限＋ellipsize END 兜底。
     * 调用时键盘已布局，width>0；未布局（width==0）时
     * 不缩、沿用请求字号，下次重调时再算。
     */
    fun showTextLabel(text: String) {
        if (textLabel.text.toString() != text) textLabel.text = text
        // F09b：组字标签同样走字体图标链（主键字体缺字时换图标字体）。
        textLabel.typeface = GlobalFonts.typefaceForLabel(
            context, FontRole.KEY, Typeface.NORMAL, text, textLabel.typeface,
        )
        updateSkinTypeface(textLabel, Typeface.NORMAL)
        val density = resources.displayMetrics.density
        if (density > 0f && width > 0) {
            val fitted = confirmLabelFitSize(width / density, labelRequestedSizeDp)
            if (fitted != labelAppliedSizeDp) {
                labelAppliedSizeDp = fitted
                textLabel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, fitted)
            }
        }
        if (!isTextLabelShown) {
            textLabel.visibility = android.view.View.VISIBLE
            displayedIconView.visibility = android.view.View.GONE
        }
    }

    /** 显示图标、隐藏文字标签（非组字态）：恢复建键时的图标可见性。 */
    fun showIcon() {
        if (isTextLabelShown) {
            textLabel.visibility = android.view.View.GONE
            displayedIconView.visibility = initialIconVisibility
        }
    }

    /** 是否正在显示主题图标（B3 回车／大小写刷新去重与回落判断用）。 */
    val isThemeIconShown: Boolean get() = themeIconShown

    /** 主题图标是否在显示（见 [applyThemeIcon]）。 */
    private var themeIconShown = false
    private var themeIconAppliedTint: Int? = null

    /** 主题图标是否由本方法把 img 挂进键面（有字形视图时 img 原本不在键面内）。 */
    private var themeIconAddedImg = false

    /**
     * 显示主题图标（B3）：把加载器给的 Drawable 画到键面中央。
     * - 有字形视图（symbolView）时藏字形、把 img 挂进键面中央；
     *   无字形时直接换 img 资源。
     * - 主题图标自带颜色（PNG 全彩／SVG 显式 fill），img 的
     *   imageTintList 会把全彩图染成单色，故暂清；清除时恢复。
     * - 隐藏按键符号设置下图标不可见（与既有口径一致）。
     * - 同一 Drawable 实例重复传入时不重设（刷新去重）。
     */
    fun applyThemeIcon(info: IconDrawableInfo, tintColor: Int) {
        val drawable = info.drawable
        val appliedTint = if (info.tintWithTheme) tintColor else null
        if (themeIconShown && appliedTint == themeIconAppliedTint &&
            drawable.constantState != null &&
            img.drawable?.constantState === drawable.constantState
        ) {
            return
        }
        themeIconAppliedTint = appliedTint
        if (symbolView != null) {
            symbolView.visibility = android.view.View.GONE
            if (img.parent == null) {
                appearanceView.apply {
                    val iconSize = imageAppearance.iconSizeDp
                    if (iconSize != null) {
                        add(img, lParams(dp(iconSize).toInt(), dp(iconSize).toInt()) {
                            centerInParent()
                        })
                    } else {
                        add(img, lParams(wrapContent, wrapContent) {
                            centerInParent()
                        })
                    }
                }
                themeIconAddedImg = true
            }
        }
        img.imageTintList = appliedTint?.let { ColorStateList.valueOf(it) }
        img.setImageDrawable(drawable)
        img.visibility = if (hideSymbol) android.view.View.INVISIBLE else android.view.View.VISIBLE
        themeIconShown = true
    }

    /**
     * 清除主题图标，恢复建键时的图标（字形或工厂图＋染色）。
     * 未显示主题图标时无操作。回车／大小写键的状态刷新在主题图
     * 消失时调它，再由调用方贴回当前态的既有图标。
     */
    fun clearThemeIcon() {
        if (!themeIconShown) return
        themeIconShown = false
        if (themeIconAddedImg) {
            appearanceView.removeView(img)
            themeIconAddedImg = false
            symbolView?.visibility = initialIconVisibility
        } else {
            img.setImageResource(imageAppearance.src)
            img.imageTintList = ColorStateList.valueOf(iconTintColor)
            img.visibility = initialIconVisibility
        }
    }

    init {
        appearanceView.apply {
            if (symbolView != null) {
                add(symbolView, lParams(wrapContent, wrapContent) {
                    centerInParent()
                })
                // 隐藏按键符号：符号字形不绘制（键面空白，仍可点按）
                if (hideSymbol || def.skinHidePrimaryText) {
                    symbolView.visibility = android.view.View.INVISIBLE
                }
            } else {
                // iconSizeDp 非空时按指定边布局（26 键对端图标尺寸），
                // 否则沿用固有尺寸（wrapContent，旧行为）。
                val iconSize = def.iconSizeDp
                if (iconSize != null) {
                    add(img, lParams(dp(iconSize).toInt(), dp(iconSize).toInt()) {
                        centerInParent()
                    })
                } else {
                    add(img, lParams(wrapContent, wrapContent) {
                        centerInParent()
                    })
                }
                // 隐藏按键符号：工厂图标同样不绘制（键面空白，仍可点按）
                if (hideSymbol || def.skinHidePrimaryText) {
                    img.visibility = android.view.View.INVISIBLE
                }
            }
            add(textLabel, lParams(wrapContent, wrapContent) {
                centerInParent()
            })
        }
    }
}

@SuppressLint("ViewConstructor")
class ImageTextKeyView(
    ctx: Context,
    colors: KeyboardColors.ColorScheme,
    def: KeyDef.Appearance.ImageText,
) : KeyView(ctx, colors, def) {

    private var themeIconShown = false
    private var themeIconAppliedTint: Int? = null
    private val hideSymbol: Boolean = KeyboardManager.Keyboard.Display.isHideSymbol(ctx)
    val isThemeIconShown: Boolean get() = themeIconShown

    /** 图文键仅替换原图标，保留其文字标签和原有上下排布。 */
    fun applyThemeIcon(info: IconDrawableInfo, tintColor: Int) {
        val drawable = info.drawable
        val appliedTint = if (info.tintWithTheme) tintColor else null
        if (themeIconShown && appliedTint == themeIconAppliedTint &&
            drawable.constantState != null && img.drawable?.constantState === drawable.constantState
        ) return
        themeIconAppliedTint = appliedTint
        img.imageTintList = appliedTint?.let { ColorStateList.valueOf(it) }
        img.setImageDrawable(drawable)
        img.visibility = if (hideSymbol) android.view.View.INVISIBLE else android.view.View.VISIBLE
        themeIconShown = true
    }

    fun clearThemeIcon() {
        if (!themeIconShown) return
        themeIconShown = false
        img.imageTintList = ColorStateList.valueOf(
            def.skinIconTintColor ?: def.skinTextColor ?: when (def.variant) {
                Variant.Normal, Variant.AltForeground -> colors.keyText
                Variant.Alternative -> colors.specialKeyText
                Variant.Accent -> colors.accentKeyText
                Variant.None -> colors.keyText
            },
        )
        img.setImageResource((def as KeyDef.Appearance.ImageText).src)
        img.visibility = if (hideSymbol) android.view.View.INVISIBLE else android.view.View.VISIBLE
    }

    override val displayText: String? get() = mainText.text.toString()

    /** 工具项 14：变换 label 目标即主标签视图。 */
    override val labelView: android.view.View? get() = mainText

    override fun updateMode(punctuationMode: PunctuationMode) {
        val text = mainText.text.toString()
        updateText(when (punctuationMode) {
            PunctuationMode.FullWidth -> CharacterSet.fullWidth(text)
            PunctuationMode.HalfWidth -> CharacterSet.halfWidth(text)
        })
    }

    val mainText = android.widget.TextView(ctx).apply {
        isClickable = false
        isFocusable = false
        background = null
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        text = def.displayText
        if (def.skinHidePrimaryText) visibility = android.view.View.INVISIBLE
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, def.skinTextSize ?: def.textSize)
        gravity = android.view.Gravity.CENTER
        textDirection = TEXT_DIRECTION_FIRST_STRONG_LTR
        val fallbackTypeface = GlobalFonts.typefaceForLabel(
            context, FontRole.KEY, def.textStyle, def.displayText, typeface,
        )
        typeface = SkinFontRuntime.typefaceFor(
            context, def.skinFontSnapshot, def.skinFontFamily, def.textStyle,
            fallbackTypeface, def.displayText, def.skinFontWeight,
        )
        setTextColor(
            def.skinTextColor ?: when (def.variant) {
                Variant.Normal, Variant.AltForeground -> colors.keyText
                Variant.Alternative -> colors.specialKeyText
                Variant.Accent -> colors.accentKeyText
                Variant.None -> colors.keyText
            },
        )
    }

    val img = imageView {
        isClickable = false
        isFocusable = false
        imageTintList = ColorStateList.valueOf(
            // G1 图标染色角色优先于文字色（无 icon 角色时与旧口径一致）
            def.skinIconTintColor ?: def.skinTextColor ?: when (def.variant) {
                Variant.Normal, Variant.AltForeground -> colors.keyText
                Variant.Alternative -> colors.specialKeyText
                Variant.Accent -> colors.accentKeyText
                Variant.None -> colors.keyText
            },
        )
        imageResource = def.src
        if (hideSymbol || def.skinHidePrimaryText) visibility = android.view.View.INVISIBLE
    }

    init {
        appearanceView.apply {
            id = if (def.viewId > 0) def.viewId else generateViewId()
            // 使用 wrapContent，并加上适当的上下间距
            add(img, lParams(dp(16), dp(16)))
            add(mainText, lParams(wrapContent, wrapContent))
        }

        // 让图片偏上，但不贴顶（通过 verticalBias = 0.35 并在上方留出空间）
        img.updateLayoutParams<ConstraintLayout.LayoutParams> {
            startToStart = parentId
            endToEnd = parentId
            topToTop = parentId
            bottomToBottom = parentId
            verticalBias = 0.3f // 稍微靠上
        }

        // 让文字偏下，但不贴底
        mainText.updateLayoutParams<ConstraintLayout.LayoutParams> {
            startToStart = parentId
            endToEnd = parentId
            topToTop = parentId
            bottomToBottom = parentId
            verticalBias = 0.75f // 稍微靠下，与图标拉开距离
        }

        // G1 内容中心偏置：只作用于主文字（图标保持原布局）。
        def.skinContentBiasX?.let { biasX ->
            mainText.updateLayoutParams<ConstraintLayout.LayoutParams> {
                horizontalBias = biasX
            }
        }
        def.skinContentBiasY?.let { biasY ->
            mainText.updateLayoutParams<ConstraintLayout.LayoutParams> {
                verticalBias = biasY
            }
        }

        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updateTextPosition()
        }

        // 单键图标（参考项）：主显文本换成符号字形，
        // 工厂图片保留（ImageText 的图文组合口径不变）。
        if (MaterialSymbols.applyToTextView(mainText, ctx, def.skinIconSymbol)) {
            // 集成接线（图标染色角色）：符号字形着色用 keyStyles icon
            // 角色，无 icon 角色时保持既有文字色（既有现状）。
            def.skinIconTintColor?.let { mainText.setTextColor(it) }
        }
    }

    fun updateText(text: CharSequence?) {
        // 同 TextKeyView：值未变不重设，避免全/半角切换整排重排（L6）
        if (mainText.text.toString() == text?.toString()) return
        mainText.text = text
        updateSkinTypeface(mainText, (def as KeyDef.Appearance.Text).textStyle)
        // 分段字体（工具项 10）：图标贴回前挂段跨。
        // 单键图标（参考项）：文本更新后把字形贴回去（同 TextKeyView）。
        MaterialSymbols.applyToTextView(mainText, context, def.skinIconSymbol)
        mainText.doOnPreDraw {
            updateTextPosition()
        }
    }

    // 按压态独立图标（重点候选 8-2，同 TextKeyView）：双配时切换字形。
    // 按压态主文字色（Bin-2 补项，同 TextKeyView）：配了 pressedText
    // 时按压换色、抬起贴回按压前颜色。
    private var pressedTextRestoreColor: Int? = null

    override fun onPressedContentChanged(pressed: Boolean) {
        def.skinPressedTextColor?.let { pressedColor ->
            if (pressed) {
                pressedTextRestoreColor = mainText.currentTextColor
                mainText.setTextColor(pressedColor)
            } else {
                pressedTextRestoreColor?.let { mainText.setTextColor(it) }
                pressedTextRestoreColor = null
            }
        }
        val normal = def.skinIconSymbol ?: return
        val pressedSymbol = def.skinPressedIconSymbol ?: return
        MaterialSymbols.applyToTextView(
            mainText, context, if (pressed) pressedSymbol else normal,
        )
    }

    private fun updateTextPosition() {
        mainText.alignVisibleTextCenterOrReset()
    }
}
