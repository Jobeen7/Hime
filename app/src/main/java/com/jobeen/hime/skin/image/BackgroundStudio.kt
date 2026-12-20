// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.image

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.jobeen.hime.data.App
import com.jobeen.hime.base.util.AtomicFiles
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 背景摆放／动态轮播／视频背景／镜像延伸的纯逻辑与存储。
 *
 * 摆放与键盘尺寸无关存储（fit/zoom/align），换布局、横竖屏按同一
 * 意思重摆；轮播主图之外最多 8 张（连主图 9 张）；动态轨迹三档
 * 速度 10/18/30 秒、放大上限 1.12、帧距 50ms 起按位移自适应
 * 放宽到 400ms；视频只收有界文件（大小／时长／像素三上限）。
 * 本文件不触 Android 运行时（存储核心可注入 dir＋prefs），主机
 * 单测直测；渲染在 BackgroundRenderView／VideoBackgroundView，
 * 时钟与接线在键盘窗口。
 */
object BackgroundStudioLogic {

    // ---- 摆放 ----

    /** 图片摆放：fit 四式＋zoom＋对齐位置（0 左/上、1 右/下、0.5 居中）。 */
    data class Placement(
        val fit: String = "cover",
        val zoom: Float = 1f,
        val alignX: Float = 0.5f,
        val alignY: Float = 0.5f,
    ) {
        fun encode(): String = "$fit,$zoom,$alignX,$alignY"

        companion object {
            val DEFAULT = Placement()
            val FITS = setOf("cover", "fit_height", "fit_width", "contain")
            const val MIN_ZOOM = 0.2f
            const val MAX_ZOOM = 5f

            /** 坏值回落默认铺满居中，永不空白。 */
            fun decode(value: String?): Placement {
                val parts = value?.split(',') ?: return DEFAULT
                if (parts.size != 4 || parts[0] !in FITS) return DEFAULT
                val numbers = parts.drop(1).map {
                    it.toFloatOrNull()?.takeIf { n -> n.isFinite() } ?: return DEFAULT
                }
                return Placement(
                    parts[0],
                    numbers[0].coerceIn(MIN_ZOOM, MAX_ZOOM),
                    numbers[1].coerceIn(0f, 1f),
                    numbers[2].coerceIn(0f, 1f),
                )
            }
        }
    }

    /** 图片在键盘框里的像素矩形（可超出框）。 */
    data class Frame(val left: Float, val top: Float, val width: Float, val height: Float) {
        val right: Float get() = left + width
        val bottom: Float get() = top + height
        fun covers(dstW: Float, dstH: Float): Boolean =
            left <= EDGE_EPSILON && top <= EDGE_EPSILON &&
                right >= dstW - EDGE_EPSILON && bottom >= dstH - EDGE_EPSILON
    }

    private const val EDGE_EPSILON = 0.5f

    /** 按摆放把 src 图放进 dst 框；尺寸非法回落整框。 */
    fun place(srcW: Float, srcH: Float, dstW: Float, dstH: Float, placement: Placement): Frame {
        if (srcW <= 0f || srcH <= 0f || dstW <= 0f || dstH <= 0f) {
            return Frame(0f, 0f, max(dstW, 0f), max(dstH, 0f))
        }
        val scale = when (placement.fit) {
            "contain" -> min(dstW / srcW, dstH / srcH) * placement.zoom
            "fit_width" -> dstW / srcW
            "fit_height" -> dstH / srcH
            else -> max(dstW / srcW, dstH / srcH) * placement.zoom.coerceAtLeast(1f)
        }
        val width = srcW * scale
        val height = srcH * scale
        fun cleanZero(value: Float) = if (value == 0f) 0f else value
        return Frame(
            cleanZero((dstW - width) * placement.alignX.coerceIn(0f, 1f)),
            cleanZero((dstH - height) * placement.alignY.coerceIn(0f, 1f)),
            width, height,
        )
    }

    /**
     * 旧主题 backgroundImageMode 换算成框（与旧渲染逐式同义）：
     * center 原尺寸居中、fit 等比放进、fill/其余非玻璃拉伸铺满、
     * 玻璃路 fill 为居中裁剪（旧玻璃层 CENTER_CROP）。
     */
    fun legacyFrame(
        srcW: Float,
        srcH: Float,
        dstW: Float,
        dstH: Float,
        mode: String,
        glassCrop: Boolean = false,
    ): Frame = when (mode.trim().lowercase()) {
        "center" -> Frame((dstW - srcW) / 2f, (dstH - srcH) / 2f, srcW, srcH)
        "fit" -> place(srcW, srcH, dstW, dstH, Placement("contain"))
        else -> if (glassCrop) {
            place(srcW, srcH, dstW, dstH, Placement.DEFAULT)
        } else {
            Frame(0f, 0f, dstW, dstH)
        }
    }

    /** 手势吸附：宽/高离框差 threshold 内贴齐，四边与中线吸边/中线。 */
    fun snap(raw: Frame, dstW: Float, dstH: Float, threshold: Float): Frame {
        var width = raw.width
        var height = raw.height
        if (width <= 0f || height <= 0f) return raw
        val aspect = width / height
        val dw = abs(width - dstW)
        val dh = abs(height - dstH)
        if (dw <= threshold && (dw <= dh || dh > threshold)) {
            width = dstW; height = width / aspect
        } else if (dh <= threshold) {
            height = dstH; width = height * aspect
        }
        val centerX = raw.left + raw.width / 2f
        val centerY = raw.top + raw.height / 2f
        return Frame(
            snapAxis(centerX - width / 2f, width, dstW, threshold),
            snapAxis(centerY - height / 2f, height, dstH, threshold),
            width, height,
        )
    }

    /** 不吸附，只钳在可移动范围（手势中原始位置用）。 */
    fun clampFrame(raw: Frame, dstW: Float, dstH: Float): Frame =
        raw.copy(
            left = snapAxis(raw.left, raw.width, dstW, 0f),
            top = snapAxis(raw.top, raw.height, dstH, 0f),
        )

    private fun snapAxis(start: Float, length: Float, span: Float, threshold: Float): Float {
        val low = min(0f, span - length)
        val high = max(0f, span - length)
        val clamped = start.coerceIn(low, high)
        val centered = (span - length) / 2f
        return when {
            threshold <= 0f -> clamped
            abs(clamped - low) <= threshold -> low
            abs(clamped - high) <= threshold -> high
            abs(clamped - centered) <= threshold -> centered
            else -> clamped
        }
    }

    /** 调整页图片框换回与尺寸无关的摆放。 */
    fun placementOf(frame: Frame, srcW: Float, srcH: Float, dstW: Float, dstH: Float): Placement {
        if (srcW <= 0f || srcH <= 0f || dstW <= 0f || dstH <= 0f) return Placement.DEFAULT
        fun align(start: Float, length: Float, span: Float) =
            if (abs(span - length) < EDGE_EPSILON) 0.5f
            else (start / (span - length)).coerceIn(0f, 1f)
        val alignX = align(frame.left, frame.width, dstW)
        val alignY = align(frame.top, frame.height, dstH)
        val scale = frame.width / srcW
        val fullWidth = frame.width >= dstW - EDGE_EPSILON
        val fullHeight = frame.height >= dstH - EDGE_EPSILON
        return when {
            fullWidth && fullHeight -> Placement(
                "cover",
                (scale / max(dstW / srcW, dstH / srcH)).coerceIn(1f, Placement.MAX_ZOOM),
                alignX, alignY,
            )
            abs(frame.height - dstH) < EDGE_EPSILON ->
                Placement("fit_height", 1f, alignX, alignY)
            abs(frame.width - dstW) < EDGE_EPSILON ->
                Placement("fit_width", 1f, alignX, alignY)
            else -> Placement(
                "contain",
                (scale / min(dstW / srcW, dstH / srcH))
                    .coerceIn(Placement.MIN_ZOOM, Placement.MAX_ZOOM),
                alignX, alignY,
            )
        }
    }

    /** 调整页手势缩放的宽度范围：contain 的 0.2 倍到 cover 的 5 倍。 */
    fun widthRange(srcW: Float, srcH: Float, dstW: Float, dstH: Float): ClosedFloatingPointRange<Float> {
        if (srcW <= 0f || srcH <= 0f || dstW <= 0f || dstH <= 0f) return 1f..1f
        val containWidth = srcW * min(dstW / srcW, dstH / srcH)
        val coverWidth = srcW * max(dstW / srcW, dstH / srcH)
        return containWidth * Placement.MIN_ZOOM..coverWidth * Placement.MAX_ZOOM
    }

    // ---- 动态背景轨迹 ----

    enum class MotionEffect(val id: String) {
        ZOOM_IN("zoom_in"), ZOOM_OUT("zoom_out"), PAN("pan"), CYCLE("cycle");

        companion object {
            fun of(id: String?): MotionEffect = entries.firstOrNull { it.id == id } ?: CYCLE
        }
    }

    enum class MotionSpeed(val id: String, val shotMs: Long) {
        SLOW("slow", 30_000L), NORMAL("normal", 18_000L), FAST("fast", 10_000L);

        companion object {
            fun of(id: String?): MotionSpeed = entries.firstOrNull { it.id == id } ?: NORMAL
        }
    }

    /**
     * 一帧的样子：绕框中心放大 [scale]（≥1）再平移（框宽高比例）。
     * [fadeScale] 非空时同图再按该缩放画一层、透明度 [fadeAlpha]
     * 盖上——放大/缩小走到头渐变回起点，不倒着放。
     */
    data class MotionTransform(
        val scale: Float,
        val shiftX: Float,
        val shiftY: Float,
        val fadeScale: Float? = null,
        val fadeAlpha: Float = 0f,
    ) {
        val isIdentity: Boolean
            get() = scale == 1f && shiftX == 0f && shiftY == 0f &&
                (fadeScale == null || fadeAlpha <= 0f)

        companion object {
            val Identity = MotionTransform(1f, 0f, 0f)
        }
    }

    /** 放大 12%：四边各多 6% 供平移，看得出动又不裁太多。 */
    const val MAX_MOTION_SCALE = 1.12f
    const val MAX_MOTION_SHIFT = (MAX_MOTION_SCALE - 1f) / 2f

    /** 帧距下限 50ms（≤20fps）；位移不足半像素时自适应放宽到 400ms。 */
    const val FRAME_INTERVAL_MS = 50L
    const val MAX_FRAME_INTERVAL_MS = 400L
    const val MAX_STEP_PX = 0.5f

    /** 放大/缩小走到头渐变回起点的时长（与轮播换图淡入同长）。 */
    const val RETURN_FADE_MS = 800L
    const val SLIDE_FADE_MS = 800L

    /** 一圈时长：轮播在每圈结束时换下一张。 */
    fun cycleMs(effect: MotionEffect, shotMs: Long): Long {
        val shot = shotMs.coerceAtLeast(1L)
        return when (effect) {
            MotionEffect.ZOOM_IN, MotionEffect.ZOOM_OUT -> shot + RETURN_FADE_MS
            MotionEffect.PAN -> 2 * shot
            MotionEffect.CYCLE -> 3 * shot
        }
    }

    fun slideIndex(effect: MotionEffect, elapsedMs: Long, shotMs: Long, count: Int): Int =
        if (count < 2) 0
        else ((elapsedMs.coerceAtLeast(0L) / cycleMs(effect, shotMs)) % count).toInt()

    fun transformAt(effect: MotionEffect, elapsedMs: Long, shotMs: Long): MotionTransform {
        val shot = shotMs.coerceAtLeast(1L)
        val elapsed = elapsedMs.coerceAtLeast(0L)
        return when (effect) {
            MotionEffect.ZOOM_IN -> zoom(elapsed, shot, from = 1f, to = MAX_MOTION_SCALE)
            MotionEffect.ZOOM_OUT -> zoom(elapsed, shot, from = MAX_MOTION_SCALE, to = 1f)
            MotionEffect.PAN -> {
                val t = elapsed % (2 * shot)
                val x = if (t < shot) {
                    lerp(-MAX_MOTION_SHIFT, MAX_MOTION_SHIFT, ease(t, shot))
                } else {
                    lerp(MAX_MOTION_SHIFT, -MAX_MOTION_SHIFT, ease(t - shot, shot))
                }
                MotionTransform(MAX_MOTION_SCALE, x, 0f)
            }
            MotionEffect.CYCLE -> {
                val t = elapsed % (3 * shot)
                when {
                    t < shot -> ease(t, shot).let { p ->
                        MotionTransform(lerp(1f, MAX_MOTION_SCALE, p), -MAX_MOTION_SHIFT * p, 0f)
                    }
                    t < 2 * shot -> MotionTransform(
                        MAX_MOTION_SCALE,
                        lerp(-MAX_MOTION_SHIFT, MAX_MOTION_SHIFT, ease(t - shot, shot)),
                        0f,
                    )
                    else -> ease(t - 2 * shot, shot).let { p ->
                        MotionTransform(
                            lerp(MAX_MOTION_SCALE, 1f, p),
                            MAX_MOTION_SHIFT * (1f - p), 0f,
                        )
                    }
                }
            }
        }
    }

    /**
     * 下一帧隔多久（50ms 整数倍）：下一帧前最快角移不到半像素就
     * 多等，最长 400ms；渐变段透明度每帧都在变，恒 50ms。
     */
    fun nextFrameIntervalMs(
        effect: MotionEffect,
        elapsedMs: Long,
        shotMs: Long,
        widthPx: Float,
        heightPx: Float,
    ): Long {
        val now = transformAt(effect, elapsedMs, shotMs)
        if (now.fadeScale != null) return FRAME_INTERVAL_MS
        var interval = FRAME_INTERVAL_MS
        var next = 2 * FRAME_INTERVAL_MS
        while (next <= MAX_FRAME_INTERVAL_MS) {
            val then = transformAt(effect, elapsedMs + next, shotMs)
            if (then.fadeScale != null ||
                maxCornerShiftPx(now, then, widthPx, heightPx) > MAX_STEP_PX
            ) break
            interval = next
            next += FRAME_INTERVAL_MS
        }
        return interval
    }

    fun maxCornerShiftPx(
        a: MotionTransform,
        b: MotionTransform,
        widthPx: Float,
        heightPx: Float,
    ): Float {
        val ds = abs(b.scale - a.scale)
        return maxOf(
            ds * widthPx / 2f + abs(b.shiftX - a.shiftX) * widthPx,
            ds * heightPx / 2f + abs(b.shiftY - a.shiftY) * heightPx,
        )
    }

    private fun zoom(elapsed: Long, shot: Long, from: Float, to: Float): MotionTransform {
        val t = elapsed % (shot + RETURN_FADE_MS)
        if (t < shot) return MotionTransform(lerp(from, to, ease(t, shot)), 0f, 0f)
        return MotionTransform(
            to, 0f, 0f,
            fadeScale = from,
            fadeAlpha = ease(t - shot, RETURN_FADE_MS),
        )
    }

    private fun ease(t: Long, duration: Long): Float {
        val p = (t.toFloat() / duration).coerceIn(0f, 1f)
        return p * p * (3f - 2f * p)
    }

    private fun lerp(a: Float, b: Float, p: Float) = a + (b - a) * p

    /** 动态/视频播放门控：开关、可见、省电、系统动画、有图，五者全过才动。 */
    fun gateAllows(
        enabled: Boolean,
        visible: Boolean,
        powerSave: Boolean,
        animationsOn: Boolean,
        hasImage: Boolean,
    ): Boolean = enabled && visible && !powerSave && animationsOn && hasImage

    // ---- 镜像延伸 ----

    /** 一块镜像瓦：左上角＋是否左右/上下翻转（与原图同尺寸）。 */
    data class MirrorTile(
        val left: Float,
        val top: Float,
        val flipX: Boolean,
        val flipY: Boolean,
    )

    /** 镜像瓦总数上限：框内填充不许无界平铺（热路径成本封顶）。 */
    const val MAX_MIRROR_TILES = 64

    /**
     * 框内镜像填充：摆放框没盖满键盘框时，沿框边镜像平铺盖满
     * （含底部导航区与两侧留空），接缝与原图边缘同色。原框已
     * 盖满、或原框小到要平铺超过上限时返回空（回落底色）。
     */
    fun mirrorTiles(dstW: Float, dstH: Float, frame: Frame): List<MirrorTile> {
        if (frame.width <= 0f || frame.height <= 0f || dstW <= 0f || dstH <= 0f) {
            return emptyList()
        }
        if (frame.covers(dstW, dstH)) return emptyList()
        val tiles = mutableListOf<MirrorTile>()
        var kx = 0
        // 向左/右找与框相交的列号范围（有界扫描，步数由上限封顶）。
        val minKx = -MAX_MIRROR_TILES
        val maxKx = MAX_MIRROR_TILES
        var ky = minKx
        while (ky <= maxKx) {
            val top = frame.top + ky * frame.height
            if (top < dstH && top + frame.height > 0f) {
                kx = minKx
                while (kx <= maxKx) {
                    val left = frame.left + kx * frame.width
                    if (left < dstW && left + frame.width > 0f && (kx != 0 || ky != 0)) {
                        tiles += MirrorTile(left, top, flipX = kx % 2 != 0, flipY = ky % 2 != 0)
                        if (tiles.size > MAX_MIRROR_TILES) return emptyList()
                    }
                    kx++
                }
            }
            ky++
        }
        return tiles
    }

    /**
     * 卡外镜像：键盘卡窄于根（单手/居中）或矮于根时，两侧与下方
     * 各放一块卡尺寸镜像（下方两侧再双翻），接缝同色。卡铺满根
     * 时返回空。坐标为根坐标系，瓦尺寸即卡尺寸。
     */
    fun outsideMirrorTiles(
        rootW: Float,
        rootH: Float,
        cardLeft: Float,
        cardTop: Float,
        cardW: Float,
        cardH: Float,
    ): List<MirrorTile> {
        if (cardW <= 0f || cardH <= 0f || rootW <= 0f || rootH <= 0f) return emptyList()
        val tiles = mutableListOf<MirrorTile>()
        val hasLeft = cardLeft > EDGE_EPSILON
        val hasRight = cardLeft + cardW < rootW - EDGE_EPSILON
        val hasBelow = cardTop + cardH < rootH - EDGE_EPSILON
        if (hasLeft) tiles += MirrorTile(cardLeft - cardW, cardTop, flipX = true, flipY = false)
        if (hasRight) tiles += MirrorTile(cardLeft + cardW, cardTop, flipX = true, flipY = false)
        if (hasBelow) {
            tiles += MirrorTile(cardLeft, cardTop + cardH, flipX = false, flipY = true)
            if (hasLeft) {
                tiles += MirrorTile(cardLeft - cardW, cardTop + cardH, flipX = true, flipY = true)
            }
            if (hasRight) {
                tiles += MirrorTile(cardLeft + cardW, cardTop + cardH, flipX = true, flipY = true)
            }
        }
        return tiles
    }

    // ---- 轮播清单与摆放表编解码 ----

    /** 主图之外最多 8 张轮播（连主图 9 张）。 */
    const val MAX_SLIDES = 8

    fun encodeSlides(slides: List<String>): String =
        slides.filter { it.isNotBlank() }.distinct().take(MAX_SLIDES).joinToString("\n")

    fun decodeSlides(raw: String?): List<String> =
        raw?.split('\n')?.map { it.trim() }
            ?.filter { it.isNotEmpty() && SkinImageStoreLogic.isSafeAssetId(it) }
            ?.distinct()?.take(MAX_SLIDES) ?: emptyList()

    fun encodePlacements(map: Map<String, Placement>): String =
        map.entries
            .filter { it.key.isNotBlank() && '\t' !in it.key && '\n' !in it.key }
            .joinToString("\n") { "${it.key}\t${it.value.encode()}" }

    fun decodePlacements(raw: String?): Map<String, Placement> =
        raw?.split('\n')?.mapNotNull { line ->
            val src = line.substringBefore('\t', "").trim()
            val value = line.substringAfter('\t', "")
            if (src.isEmpty() || value.isEmpty() ||
                !SkinImageStoreLogic.isSafeAssetId(src)
            ) {
                null
            } else {
                src to Placement.decode(value)
            }
        }?.toMap() ?: emptyMap()

    // ---- 视频背景 ----

    /** 视频文件上限 32MiB、时长 60 秒、像素 1920×1080（解码成本封顶）。 */
    const val MAX_VIDEO_BYTES = 32L * 1024 * 1024
    const val MAX_VIDEO_DURATION_MS = 60_000L
    const val MAX_VIDEO_PIXELS = 1920L * 1080L
    const val VIDEO_FILE_PREFIX = "video_"

    enum class VideoFailure { OVER_LIMIT, UNSUPPORTED_FORMAT, TOO_LONG, TOO_LARGE_PIXELS, IO_ERROR }

    /** 魔数嗅探视频类型：ftyp 盒（mp4/mov）、EBML 头（webm）；未知返回 null。 */
    fun detectVideoExtension(header: ByteArray): String? {
        if (header.size >= 12 &&
            header.sliceArray(4..7).contentEquals("ftyp".toByteArray(Charsets.US_ASCII))
        ) {
            val brand = header.sliceArray(8..11).toString(Charsets.US_ASCII)
            return if (brand.startsWith("qt")) "mov" else "mp4"
        }
        if (header.size >= 4 &&
            header[0] == 0x1A.toByte() && header[1] == 0x45.toByte() &&
            header[2] == 0xDF.toByte() && header[3] == 0xA3.toByte()
        ) {
            return "webm"
        }
        return null
    }

    /** 视频导入校验（纯判定）：任一超限返回原因，全过返回 null。 */
    fun validateVideo(
        sizeBytes: Long,
        extension: String?,
        durationMs: Long,
        width: Int,
        height: Int,
    ): VideoFailure? = when {
        sizeBytes <= 0L || sizeBytes > MAX_VIDEO_BYTES -> VideoFailure.OVER_LIMIT
        extension == null -> VideoFailure.UNSUPPORTED_FORMAT
        durationMs <= 0L || durationMs > MAX_VIDEO_DURATION_MS -> VideoFailure.TOO_LONG
        width < 1 || height < 1 ||
            width.toLong() * height > MAX_VIDEO_PIXELS -> VideoFailure.TOO_LARGE_PIXELS
        else -> null
    }

    fun isVideoAssetId(assetId: String?): Boolean =
        assetId != null && SkinImageStoreLogic.isSafeAssetId(assetId) &&
            assetId.substringAfterLast('/').startsWith(VIDEO_FILE_PREFIX)
}

/**
 * 背景工作室存储：与用户背景同一偏好文件 `skin_library`（服务侧
 * 已监听，键变化经 onConfigChanged 进窗口刷新）。轮播图与视频
 * 落皮肤库 `assets/user_background/`，内容寻址命名与主图同口径。
 * 背景来源互斥：选视频清图片覆盖、选图片清视频（调用方在选图
 * 成功后调 [clearVideo]），键盘任一时刻只有一个背景来源。
 */
object BackgroundStudioStore {

    const val KEY_PLACEMENTS = "bg_studio_placements"
    const val KEY_SLIDES = "bg_studio_slides"
    const val KEY_MOTION_ENABLED = "bg_studio_motion_enabled"
    const val KEY_MOTION_EFFECT = "bg_studio_motion_effect"
    const val KEY_MOTION_SPEED = "bg_studio_motion_speed"
    const val KEY_MIRROR_ENABLED = "bg_studio_mirror_enabled"
    const val KEY_VIDEO_ASSET = "bg_studio_video_asset"
    const val KEY_BLUR_RADIUS_DP = "bg_studio_blur_radius_dp"
    const val KEY_BRIGHTNESS = "bg_studio_brightness"

    /** 本组全部偏好键（窗口 onConfigChanged 接线用）。 */
    val ALL_KEYS = setOf(
        KEY_PLACEMENTS, KEY_SLIDES, KEY_MOTION_ENABLED, KEY_MOTION_EFFECT,
        KEY_MOTION_SPEED, KEY_MIRROR_ENABLED, KEY_VIDEO_ASSET,
        KEY_BLUR_RADIUS_DP, KEY_BRIGHTNESS,
    )

    data class Settings(
        val motionEnabled: Boolean = false,
        val effect: BackgroundStudioLogic.MotionEffect =
            BackgroundStudioLogic.MotionEffect.CYCLE,
        val speed: BackgroundStudioLogic.MotionSpeed =
            BackgroundStudioLogic.MotionSpeed.NORMAL,
        val slides: List<String> = emptyList(),
        val placements: Map<String, BackgroundStudioLogic.Placement> = emptyMap(),
        val mirrorEnabled: Boolean = false,
        val videoAsset: String? = null,
        /** 背景模糊半径 dp（0–25）；null=未设定，走主题/皮肤值。 */
        val blurRadiusDp: Float? = null,
        /** 背景亮度倍率（0–2）；null=未设定，走主题/皮肤值。 */
        val brightness: Float? = null,
    )

    /** 读设置：轮播/视频文件已丢的条目自愈剔除，不留悬空引用。 */
    fun read(prefs: SharedPreferences, libraryDir: File): Settings {
        val slides = BackgroundStudioLogic.decodeSlides(prefs.getString(KEY_SLIDES, null))
            .filter { UserBackgroundStore.resolveFile(libraryDir, it).isFile }
        val video = prefs.getString(KEY_VIDEO_ASSET, null)
            ?.takeIf {
                BackgroundStudioLogic.isVideoAssetId(it) &&
                    UserBackgroundStore.resolveFile(libraryDir, it).isFile
            }
        return Settings(
            motionEnabled = prefs.getBoolean(KEY_MOTION_ENABLED, false),
            effect = BackgroundStudioLogic.MotionEffect.of(
                prefs.getString(KEY_MOTION_EFFECT, null),
            ),
            speed = BackgroundStudioLogic.MotionSpeed.of(
                prefs.getString(KEY_MOTION_SPEED, null),
            ),
            slides = slides,
            placements = BackgroundStudioLogic.decodePlacements(
                prefs.getString(KEY_PLACEMENTS, null),
            ),
            mirrorEnabled = prefs.getBoolean(KEY_MIRROR_ENABLED, false),
            videoAsset = video,
            blurRadiusDp = if (prefs.contains(KEY_BLUR_RADIUS_DP)) {
                prefs.getFloat(KEY_BLUR_RADIUS_DP, 0f).coerceIn(0f, 25f)
            } else null,
            brightness = if (prefs.contains(KEY_BRIGHTNESS)) {
                prefs.getFloat(KEY_BRIGHTNESS, 1f).coerceIn(0f, 2f)
            } else null,
        )
    }

    fun setMotionEnabled(prefs: SharedPreferences, enabled: Boolean) =
        prefs.edit { putBoolean(KEY_MOTION_ENABLED, enabled) }

    fun setEffect(prefs: SharedPreferences, effect: BackgroundStudioLogic.MotionEffect) =
        prefs.edit { putString(KEY_MOTION_EFFECT, effect.id) }

    fun setSpeed(prefs: SharedPreferences, speed: BackgroundStudioLogic.MotionSpeed) =
        prefs.edit { putString(KEY_MOTION_SPEED, speed.id) }

    fun setMirrorEnabled(prefs: SharedPreferences, enabled: Boolean) =
        prefs.edit { putBoolean(KEY_MIRROR_ENABLED, enabled) }

    fun setBlurRadiusDp(prefs: SharedPreferences, dp: Float) =
        prefs.edit { putFloat(KEY_BLUR_RADIUS_DP, dp.coerceIn(0f, 25f)) }

    fun setBrightness(prefs: SharedPreferences, value: Float) =
        prefs.edit { putFloat(KEY_BRIGHTNESS, value.coerceIn(0f, 2f)) }

    /** 记一张图的摆放；默认摆放不记（删条目），与未调过同义。 */
    fun setPlacement(
        prefs: SharedPreferences,
        assetId: String,
        placement: BackgroundStudioLogic.Placement,
    ) {
        val map = BackgroundStudioLogic.decodePlacements(
            prefs.getString(KEY_PLACEMENTS, null),
        ).toMutableMap()
        if (placement == BackgroundStudioLogic.Placement.DEFAULT) {
            map.remove(assetId)
        } else {
            map[assetId] = placement
        }
        prefs.edit {
            putString(KEY_PLACEMENTS, BackgroundStudioLogic.encodePlacements(map))
        }
    }

    /** 一键同摆放：把同一摆放套到主图与全部轮播图。 */
    fun applyPlacementToAll(
        prefs: SharedPreferences,
        assetIds: List<String>,
        placement: BackgroundStudioLogic.Placement,
    ) {
        val map = BackgroundStudioLogic.decodePlacements(
            prefs.getString(KEY_PLACEMENTS, null),
        ).toMutableMap()
        for (assetId in assetIds) {
            if (placement == BackgroundStudioLogic.Placement.DEFAULT) {
                map.remove(assetId)
            } else {
                map[assetId] = placement
            }
        }
        prefs.edit {
            putString(KEY_PLACEMENTS, BackgroundStudioLogic.encodePlacements(map))
        }
    }

    enum class SlideFailure { FULL, DUPLICATE, INVALID_IMAGE, IO_ERROR }

    sealed interface SlideResult {
        data class Ok(val assetId: String) : SlideResult
        data class Failed(val reason: SlideFailure) : SlideResult
    }

    /**
     * 加一张轮播图：校验与主图同口径（魔数＋界限解码＋大小上限），
     * 内容寻址落盘；满 8 张、与主图/已有轮播重复时拒收且不落盘。
     */
    fun addSlide(
        libraryDir: File,
        prefs: SharedPreferences,
        bytes: ByteArray,
    ): SlideResult {
        if (!UserBackgroundStoreLogic.isValidImage(bytes)) {
            return SlideResult.Failed(SlideFailure.INVALID_IMAGE)
        }
        val assetId = UserBackgroundStoreLogic.assetIdFor(bytes)
            ?: return SlideResult.Failed(SlideFailure.INVALID_IMAGE)
        val current = read(prefs, libraryDir).slides
        if (assetId == prefs.getString(UserBackgroundStore.KEY_OVERRIDE_ASSET, null) ||
            assetId in current
        ) {
            return SlideResult.Failed(SlideFailure.DUPLICATE)
        }
        if (current.size >= BackgroundStudioLogic.MAX_SLIDES) {
            return SlideResult.Failed(SlideFailure.FULL)
        }
        val file = UserBackgroundStore.resolveFile(libraryDir, assetId)
        if (!file.isFile) {
            val written = runCatching {
                AtomicFiles.write(file, bytes)
                true
            }.getOrDefault(false)
            if (!written) return SlideResult.Failed(SlideFailure.IO_ERROR)
        }
        prefs.edit {
            putString(
                KEY_SLIDES,
                BackgroundStudioLogic.encodeSlides(current + assetId),
            )
        }
        return SlideResult.Ok(assetId)
    }

    /** 去掉一张轮播图：清单与摆放条目同删，文件删（主图同文件时保留）。 */
    fun removeSlide(libraryDir: File, prefs: SharedPreferences, assetId: String) {
        val current = BackgroundStudioLogic.decodeSlides(prefs.getString(KEY_SLIDES, null))
        prefs.edit {
            putString(
                KEY_SLIDES,
                BackgroundStudioLogic.encodeSlides(current - assetId),
            )
        }
        setPlacement(prefs, assetId, BackgroundStudioLogic.Placement.DEFAULT)
        if (assetId != prefs.getString(UserBackgroundStore.KEY_OVERRIDE_ASSET, null)) {
            UserBackgroundStore.deleteStoredAsset(libraryDir, assetId)
        }
    }

    /** 清空轮播（主图不动）：文件逐个删（与主图同文件保留）。 */
    fun clearSlides(libraryDir: File, prefs: SharedPreferences) {
        val current = BackgroundStudioLogic.decodeSlides(prefs.getString(KEY_SLIDES, null))
        prefs.edit { remove(KEY_SLIDES) }
        for (assetId in current) {
            setPlacement(prefs, assetId, BackgroundStudioLogic.Placement.DEFAULT)
            if (assetId != prefs.getString(UserBackgroundStore.KEY_OVERRIDE_ASSET, null)) {
                UserBackgroundStore.deleteStoredAsset(libraryDir, assetId)
            }
        }
    }

    sealed interface VideoResult {
        data class Ok(val assetId: String) : VideoResult
        data class Failed(val reason: BackgroundStudioLogic.VideoFailure) : VideoResult
    }

    /**
     * 存视频背景：源文件已由调用方有界流式落临时文件并读元数据
     * （时长/宽高），本函数做上限校验后内容寻址复制进皮肤库，
     * 记 prefs 并清图片覆盖（来源互斥）；任一步失败 prefs 不动。
     */
    fun saveVideo(
        libraryDir: File,
        prefs: SharedPreferences,
        source: File,
        durationMs: Long,
        width: Int,
        height: Int,
    ): VideoResult {
        val header = runCatching {
            source.inputStream().use { it.readNBytesCompat(16) }
        }.getOrNull() ?: return VideoResult.Failed(
            BackgroundStudioLogic.VideoFailure.IO_ERROR,
        )
        val ext = BackgroundStudioLogic.detectVideoExtension(header)
        val failure = BackgroundStudioLogic.validateVideo(
            source.length(), ext, durationMs, width, height,
        )
        if (failure != null) return VideoResult.Failed(failure)
        val hash = runCatching {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            source.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    digest.update(buf, 0, n)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }.take(12)
        }.getOrNull() ?: return VideoResult.Failed(
            BackgroundStudioLogic.VideoFailure.IO_ERROR,
        )
        val assetId = "${UserBackgroundStoreLogic.ASSET_DIR}/" +
            "${BackgroundStudioLogic.VIDEO_FILE_PREFIX}$hash.$ext"
        val previous = prefs.getString(KEY_VIDEO_ASSET, null)
        val target = UserBackgroundStore.resolveFile(libraryDir, assetId)
        if (!target.isFile || target.length() != source.length()) {
            val copied = runCatching {
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, target.name + ".tmp")
                source.inputStream().use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                }
                if (target.exists()) target.delete()
                tmp.renameTo(target)
            }.getOrDefault(false)
            if (!copied) return VideoResult.Failed(
                BackgroundStudioLogic.VideoFailure.IO_ERROR,
            )
        }
        prefs.edit { putString(KEY_VIDEO_ASSET, assetId) }
        // 来源互斥：视频生效即清图片覆盖（文件随覆盖一并删，
        // 轮播清单保留，之后重选主图可继续轮播）。
        UserBackgroundStore.clearIn(libraryDir, prefs)
        if (previous != null && previous != assetId) {
            UserBackgroundStore.deleteStoredAsset(libraryDir, previous)
        }
        return VideoResult.Ok(assetId)
    }

    /** 清视频背景：清 prefs＋删文件（选图片时调用，来源互斥）。 */
    fun clearVideo(libraryDir: File, prefs: SharedPreferences) {
        val current = prefs.getString(KEY_VIDEO_ASSET, null)
        prefs.edit { remove(KEY_VIDEO_ASSET) }
        if (current != null && BackgroundStudioLogic.isVideoAssetId(current)) {
            UserBackgroundStore.deleteStoredAsset(libraryDir, current)
        }
    }

    private fun java.io.InputStream.readNBytesCompat(count: Int): ByteArray {
        val buf = ByteArray(count)
        var total = 0
        while (total < count) {
            val n = read(buf, total, count - total)
            if (n <= 0) break
            total += n
        }
        return buf.copyOf(total)
    }

    // ---- Context 便捷口（薄代理） ----

    private fun prefsOf(context: Context): SharedPreferences =
        context.getSharedPreferences(UserBackgroundStore.PREFS_NAME, Context.MODE_PRIVATE)

    fun read(context: Context): Settings = read(prefsOf(context), App.skinLibraryDir)

    fun setMotionEnabled(context: Context, enabled: Boolean) =
        setMotionEnabled(prefsOf(context), enabled)

    fun setEffect(context: Context, effect: BackgroundStudioLogic.MotionEffect) =
        setEffect(prefsOf(context), effect)

    fun setSpeed(context: Context, speed: BackgroundStudioLogic.MotionSpeed) =
        setSpeed(prefsOf(context), speed)

    fun setMirrorEnabled(context: Context, enabled: Boolean) =
        setMirrorEnabled(prefsOf(context), enabled)

    fun setBlurRadiusDp(context: Context, dp: Float) =
        setBlurRadiusDp(prefsOf(context), dp)

    fun setBrightness(context: Context, value: Float) =
        setBrightness(prefsOf(context), value)

    fun setPlacement(
        context: Context,
        assetId: String,
        placement: BackgroundStudioLogic.Placement,
    ) = setPlacement(prefsOf(context), assetId, placement)

    fun applyPlacementToAll(
        context: Context,
        assetIds: List<String>,
        placement: BackgroundStudioLogic.Placement,
    ) = applyPlacementToAll(prefsOf(context), assetIds, placement)

    fun addSlide(context: Context, bytes: ByteArray): SlideResult =
        addSlide(App.skinLibraryDir, prefsOf(context), bytes)

    fun removeSlide(context: Context, assetId: String) =
        removeSlide(App.skinLibraryDir, prefsOf(context), assetId)

    fun clearSlides(context: Context) = clearSlides(App.skinLibraryDir, prefsOf(context))

    fun saveVideo(
        context: Context,
        source: File,
        durationMs: Long,
        width: Int,
        height: Int,
    ): VideoResult = saveVideo(
        App.skinLibraryDir, prefsOf(context), source, durationMs, width, height,
    )

    fun clearVideo(context: Context) = clearVideo(App.skinLibraryDir, prefsOf(context))

    /** 视频落盘文件（播放用；未设置／文件丢失返回 null）。 */
    fun videoFile(context: Context, assetId: String): File? {
        if (!BackgroundStudioLogic.isVideoAssetId(assetId)) return null
        return UserBackgroundStore.resolveFile(App.skinLibraryDir, assetId)
            .takeIf { it.isFile }
    }
}
