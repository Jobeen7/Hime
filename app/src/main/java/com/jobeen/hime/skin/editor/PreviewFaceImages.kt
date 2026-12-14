// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.window.BackgroundImageEffect
import com.jobeen.hime.skin.image.BackgroundStudioLogic
import com.jobeen.hime.skin.image.BackgroundStudioStore
import com.jobeen.hime.skin.image.SkinImageDrawable
import com.jobeen.hime.skin.image.SkinImageStore
import com.jobeen.hime.skin.image.UserBackgroundStore
import com.jobeen.hime.skin.image.drawableFor
import com.jobeen.hime.skin.image.drawableForNinePatch
import com.jobeen.hime.skin.image.requestSurfaceDrawable
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.ImageContentMode
import com.jobeen.hime.skin.model.SkinImageDescriptor
import com.jobeen.hime.skin.model.SkinImageRef
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.contentModeDstRect

/**
 * 编辑器预览的逐键贴图与背景图（皮肤第一批 C 组）：与真机同一条
 * 渲染链，不另造绘制口径。
 *
 * - 逐键贴图：精灵槽优先（[SkinImageStore.requestNinePatchSheet]
 *   → 点九 drawable / 精灵裁剪，spriteMaps 取当前快照），失败回落
 *   整图资产（[SkinImageStore.request] → [SkinImageDrawable]，
 *   contentMode 缺省 SCALE_ASPECT_FILL = 真机 CENTER_CROP）；与
 *   KeyView.requestSpriteFace / requestFaceBitmap 逐条同义。
 *   解码全异步、回调主线程；未就绪/失败时无图，颜色键面即回退
 *   （真机同口径，绝不空白）。
 * - 背景图：有效资产 = 用户自选覆盖 ?: 方案资产（真机窗口同决议
 *   [KeyboardColors.effectiveWindowBackgroundAsset]）；模糊/亮度走
 *   同一 [BackgroundImageEffect.transformBitmap]；摆放模式与窗口
 *   同口径（玻璃层 center/fit/其余裁剪铺满，非玻璃拉伸铺满）。
 */
object PreviewFaceImages {

    /** 一键一态的贴图请求（纯数据，可单测）。 */
    data class Request(
        val row: Int,
        val column: Int,
        val pressed: Boolean,
        val spriteRef: SkinImageRef?,
        val assetId: String?,
        val mode: ImageContentMode?,
    )

    /** 一键已就绪的常态/按压贴图；null = 无图（颜色键面回退）。 */
    data class KeyImages(
        val normal: Drawable? = null,
        val pressed: Drawable? = null,
    )

    /** 从行结构收集全部贴图请求（精灵槽或整图资产任一在位才请求）。 */
    fun requests(keyDefs: List<List<KeyDef>>): List<Request> {
        val out = ArrayList<Request>()
        for ((row, keys) in keyDefs.withIndex()) {
            for ((column, def) in keys.withIndex()) {
                val a = def.appearance
                if (a.skinFaceSpriteRef != null || a.skinImageAssetId != null) {
                    out += Request(
                        row, column, pressed = false,
                        spriteRef = a.skinFaceSpriteRef,
                        assetId = a.skinImageAssetId,
                        mode = a.skinFaceContentMode,
                    )
                }
                if (a.skinPressedFaceSpriteRef != null || a.skinPressedImageAssetId != null) {
                    out += Request(
                        row, column, pressed = true,
                        spriteRef = a.skinPressedFaceSpriteRef,
                        assetId = a.skinPressedImageAssetId,
                        mode = a.skinPressedFaceContentMode,
                    )
                }
            }
        }
        return out
    }

    /**
     * 布局模型 → 预览键定义：与真机自创布局键盘同一装配
     * （[LayoutKeyDefBuilder.toKeyDefs] → [KeyFaceImageResolver]
     * 解 keyStyles 逐键贴图到精灵槽）。
     */
    fun layoutKeyDefs(
        model: LayoutModel,
        keyStyles: Map<String, SkinStyle.KeyFaceStyle>,
    ): List<List<KeyDef>> = KeyFaceImageResolver.applyToRows(
        LayoutKeyDefBuilder.toKeyDefs(model),
        keyStyles,
    )

    /** 背景摆放模式：与窗口背景同口径（见类注）。 */
    fun backgroundMode(mode: String, glassEnabled: Boolean): ImageContentMode =
        if (!glassEnabled) {
            ImageContentMode.SCALE_TO_FILL
        } else {
            when (mode.trim().lowercase()) {
                "center" -> ImageContentMode.CENTER
                "fit" -> ImageContentMode.SCALE_ASPECT_FIT
                else -> ImageContentMode.SCALE_ASPECT_FILL
            }
        }

    /**
     * 候选表面图请求（资产 to 点九开关）：与真机
     * KawaiiPanelPaints.syncCandidateSurface 同口径——资产空白
     * 即无表面图，药丸底回落纯色。
     */
    fun candidateSurfaceRequest(
        scheme: KeyboardColors.ColorScheme,
    ): Pair<String, Boolean>? =
        scheme.panel.candidateSurfaceImageAsset
            ?.takeIf { it.isNotBlank() }
            ?.let { it to scheme.panel.candidateBarUsesNinePatch }

    /**
     * 背景摆放决议：与窗口 currentPlacement 同口径——登记摆放
     * 优先，用户图（主图/轮播）默认铺满，主题图无登记返回
     * null 走旧 backgroundImageMode。
     */
    fun placementDecision(
        asset: String?,
        placements: Map<String, BackgroundStudioLogic.Placement>,
        isUserAsset: Boolean,
    ): BackgroundStudioLogic.Placement? {
        if (asset == null) return null
        placements[asset]?.let { return it }
        return if (isUserAsset) BackgroundStudioLogic.Placement.DEFAULT else null
    }

    /** 有效背景资产：用户自选覆盖优先，其次方案资产（真机窗口同决议）。 */
    fun effectiveBackgroundAsset(context: Context, scheme: KeyboardColors.ColorScheme): String? =
        KeyboardColors.effectiveWindowBackgroundAsset(
            runCatching { UserBackgroundStore.getOverrideAssetId(context) }.getOrNull(),
            scheme.backgroundImageAsset,
        )
}

/**
 * 逐键贴图异步装载：keyDefs 变化时重发请求，结果按 (行,列) 落状态；
 * 旧请求迟到结果以代次丢弃，不贴到新布局上。
 */
@Composable
fun rememberPreviewKeyImages(
    keyDefs: List<List<KeyDef>>,
    revision: Int = 0,
): Map<Pair<Int, Int>, PreviewFaceImages.KeyImages> {
    val context = LocalContext.current
    var images by remember {
        mutableStateOf<Map<Pair<Int, Int>, PreviewFaceImages.KeyImages>>(emptyMap())
    }
    LaunchedEffect(keyDefs, revision) {
        images = emptyMap()
        val requests = PreviewFaceImages.requests(keyDefs)
        if (requests.isEmpty()) return@LaunchedEffect
        for (request in requests) {
            loadFaceImage(context, request) { drawable ->
                if (drawable == null) return@loadFaceImage
                val at = request.row to request.column
                val current = images[at] ?: PreviewFaceImages.KeyImages()
                images = images + (at to if (request.pressed) {
                    current.copy(pressed = drawable)
                } else {
                    current.copy(normal = drawable)
                })
            }
        }
    }
    return images
}

/** 单请求装载：精灵优先、整图回落（KeyView 同口径）；回调恒主线程。 */
private fun loadFaceImage(
    context: Context,
    request: PreviewFaceImages.Request,
    onDrawable: (Drawable?) -> Unit,
) {
    val spriteRef = request.spriteRef
    if (spriteRef == null) {
        loadAssetImage(context, request, onDrawable)
        return
    }
    SkinImageStore.requestNinePatchSheet(context, spriteRef.file) { sheet ->
        if (sheet == null) {
            loadAssetImage(context, request, onDrawable)
            return@requestNinePatchSheet
        }
        val mode = request.mode ?: ImageContentMode.SCALE_ASPECT_FILL
        val ninePatch = sheet.chunk?.let { chunk ->
            drawableForNinePatch(sheet.bitmap, chunk, sheet.imageWidth, sheet.imageHeight, mode)
        }
        if (ninePatch != null) {
            onDrawable(ninePatch)
            return@requestNinePatchSheet
        }
        val spriteMaps = runCatching {
            com.jobeen.hime.skin.store.SkinSnapshotFactory.peekActive()?.spriteMaps
        }.getOrNull() ?: emptyMap()
        val descriptor = SkinImageDescriptor.File(
            normal = spriteRef,
            highlight = null,
            contentMode = mode,
            insets = null,
        )
        val cropped = drawableFor(sheet.bitmap, descriptor, spriteMaps, false)
        if (cropped != null) onDrawable(cropped) else loadAssetImage(context, request, onDrawable)
    }
}

private fun loadAssetImage(
    context: Context,
    request: PreviewFaceImages.Request,
    onDrawable: (Drawable?) -> Unit,
) {
    val assetId = request.assetId ?: request.spriteRef?.file
    if (assetId == null) {
        onDrawable(null)
        return
    }
    SkinImageStore.request(context, assetId) { bitmap ->
        onDrawable(
            bitmap?.let {
                SkinImageDrawable(it, request.mode ?: ImageContentMode.SCALE_ASPECT_FILL)
            },
        )
    }
}

/**
 * 背景图异步装载 + 效果变换：资产变化重发请求；模糊/亮度经同一
 * [BackgroundImageEffect.transformBitmap] 一次变换后缓存（不进
 * 绘制热路径逐帧算）。无图/失败返回 null，调用方画纯色底。
 */
@Composable
fun rememberPreviewBackground(
    scheme: KeyboardColors.ColorScheme,
    revision: Int = 0,
): Bitmap? {
    val context = LocalContext.current
    val assetId = remember(context, scheme.backgroundImageAsset, revision) {
        PreviewFaceImages.effectiveBackgroundAsset(context, scheme)
    }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(assetId, scheme.backgroundBlurRadiusDp, scheme.backgroundBrightness) {
        bitmap = null
        if (assetId == null) return@LaunchedEffect
        SkinImageStore.request(context, assetId, 1080, 720) { decoded ->
            bitmap = decoded?.let { raw ->
                val blurPx = BackgroundImageEffect.blurRadiusPx(
                    scheme.backgroundBlurRadiusDp,
                    context.resources.displayMetrics.density,
                )
                val brightness = BackgroundImageEffect.normalizeBrightness(
                    scheme.backgroundBrightness,
                )
                if (BackgroundImageEffect.needsTransform(
                        scheme.backgroundBlurRadiusDp, brightness,
                    )
                ) {
                    runCatching {
                        BackgroundImageEffect.transformBitmap(raw, blurPx, brightness)
                    }.getOrDefault(raw)
                } else {
                    raw
                }
            }
        }
    }
    return bitmap
}

/**
 * 候选表面图异步装载：经真机同一 requestSurfaceDrawable
 * （点九开关决定切片/拉伸）；请求变化丢弃迟到结果。
 * 无表面图/失败返回 null，候选药丸回落纯色（真机同口径）。
 */
@Composable
fun rememberPreviewCandidateSurface(
    scheme: KeyboardColors.ColorScheme,
    revision: Int = 0,
): Drawable? {
    val context = LocalContext.current
    val request = remember(scheme, revision) {
        PreviewFaceImages.candidateSurfaceRequest(scheme)
    }
    var drawable by remember { mutableStateOf<Drawable?>(null) }
    LaunchedEffect(request) {
        drawable = null
        if (request == null) return@LaunchedEffect
        requestSurfaceDrawable(context, request.first, request.second) { loaded ->
            if (PreviewFaceImages.candidateSurfaceRequest(scheme) == request) {
                drawable = loaded
            }
        }
    }
    return drawable
}

/**
 * 预览背景摆放+镜像：读同一 BackgroundStudioStore 设置，
 * 决议与窗口 currentPlacement/configureRenderViews 同口径。
 * 动态变换/轮播/视频是运行时时钟行为，预览只画静止首帧
 * （摆放与镜像为静态决议，须与真机一致）。
 */
@Composable
fun rememberPreviewBackgroundPlacement(
    scheme: KeyboardColors.ColorScheme,
    revision: Int = 0,
): Pair<BackgroundStudioLogic.Placement?, Boolean> {
    val context = LocalContext.current
    return remember(context, scheme.backgroundImageAsset, revision) {
        runCatching {
            val settings = BackgroundStudioStore.read(context)
            val override = UserBackgroundStore.getOverrideAssetId(context)
            val asset = KeyboardColors.effectiveWindowBackgroundAsset(
                override, scheme.backgroundImageAsset,
            )
            val isUserAsset = asset != null &&
                (asset == override || asset in settings.slides)
            PreviewFaceImages.placementDecision(
                asset, settings.placements, isUserAsset,
            ) to settings.mirrorEnabled
        }.getOrDefault(null to false)
    }
}

/** 把背景位图按窗口同口径画进矩形（裁剪到矩形内，不越界）。
 * placement 非空时按摆放框画（镜像开时先平铺镜像瓦填没盖满处，
 * 与 BackgroundRenderView.drawPlaced 同口径）；为空走旧 mode。 */
fun drawPreviewBackground(
    canvas: Canvas,
    bitmap: Bitmap,
    rect: RectF,
    scheme: KeyboardColors.ColorScheme,
    placement: BackgroundStudioLogic.Placement? = null,
    mirrorEnabled: Boolean = false,
) {
    if (rect.isEmpty || bitmap.isRecycled) return
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val checkpoint = canvas.save()
    canvas.clipRect(rect)
    canvas.translate(rect.left, rect.top)
    if (placement != null) {
        val frame = BackgroundStudioLogic.place(
            bitmap.width.toFloat(), bitmap.height.toFloat(),
            rect.width(), rect.height(), placement,
        )
        if (mirrorEnabled) {
            for (tile in BackgroundStudioLogic.mirrorTiles(
                rect.width(), rect.height(), frame,
            )) {
                canvas.save()
                canvas.scale(
                    if (tile.flipX) -1f else 1f,
                    if (tile.flipY) -1f else 1f,
                    tile.left + frame.width / 2f,
                    tile.top + frame.height / 2f,
                )
                canvas.drawBitmap(
                    bitmap, null,
                    RectF(tile.left, tile.top, tile.left + frame.width, tile.top + frame.height),
                    paint,
                )
                canvas.restore()
            }
        }
        canvas.drawBitmap(
            bitmap, null,
            RectF(frame.left, frame.top, frame.right, frame.bottom), paint,
        )
    } else {
        val mode = PreviewFaceImages.backgroundMode(
            scheme.backgroundImageMode, scheme.glassEnabled,
        )
        val dst = contentModeDstRect(
            mode, bitmap.width, bitmap.height, rect.width(), rect.height(),
        )
        canvas.drawBitmap(
            bitmap,
            Rect(0, 0, bitmap.width, bitmap.height),
            RectF(dst.left, dst.top, dst.right, dst.bottom),
            paint,
        )
    }
    canvas.restoreToCount(checkpoint)
}
