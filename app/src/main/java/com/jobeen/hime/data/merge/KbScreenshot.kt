// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 键盘内截图（E02）纯逻辑：授权判定、裁剪框运算、文件名。
 *
 * 不碰 Android 框架（Bitmap／无障碍服务调用在
 * [com.jobeen.hime.input.accessibility.ScreenshotCoordinator] 与
 * [ScreenshotStore]），主机单测可跑。
 *
 * 口径（施工卡 B11·E02）：
 * - 不出键盘截屏：工具栏按钮触发，走无障碍截屏接口（API 30+），须无障碍授权；
 * - 框选：截取后在预览页拖动裁剪框，只保留框内；
 * - 保存／复制：裁剪后可存相册或复制到剪贴板；
 * - 常驻浮球：未接——F07 的悬浮窗只是键盘窗内几何（FloatingSurface
 *   的层叠／宽度口径），没有系统悬浮窗宿主，浮球无处可挂，不虚构接线；
 * - 识字：未做——本机没有文字识别引擎（手写／OCR 属已剔除范围），
 *   截图后不识别文字，不冒充可用。
 */
object KbScreenshot {

    /** 无障碍截屏接口（AccessibilityService.takeScreenshot）最低 API。 */
    const val MIN_API = 30

    /** 截屏回调超时（毫秒）：超时按失败诚实提示，不无限等。 */
    const val CAPTURE_TIMEOUT_MS = 8_000L

    /** 裁剪框最小边：占图宽／高的 5%，小于此按最小边钳制。 */
    const val MIN_CROP_FRACTION = 0.05f

    /** 裁剪框拖动命中容差：占图宽／高的比例。 */
    const val EDGE_HIT_TOLERANCE = 0.06f

    /** 无障碍授权状态。 */
    enum class AuthStatus { AUTHORIZED, NOT_AUTHORIZED, UNSUPPORTED_API }

    /** 授权判定：先看系统版本，再看本应用无障碍服务是否已启用。 */
    fun authStatus(sdkInt: Int, serviceEnabled: Boolean): AuthStatus = when {
        sdkInt < MIN_API -> AuthStatus.UNSUPPORTED_API
        !serviceEnabled -> AuthStatus.NOT_AUTHORIZED
        else -> AuthStatus.AUTHORIZED
    }

    /** 保存文件名：hime_screenshot_yyyyMMdd_HHmmss.png（本地时区）。 */
    fun fileName(nowMs: Long): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(nowMs))
        return "hime_screenshot_$stamp.png"
    }

    /**
     * 裁剪框：以占图宽／高的比例记（0..1），与预览缩放无关。
     * 全图 = (0, 0, 1, 1)。
     */
    data class CropRect(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    ) {
        fun width(): Float = right - left
        fun height(): Float = bottom - top

        fun isValid(): Boolean =
            left in 0f..1f && top in 0f..1f && right in 0f..1f && bottom in 0f..1f &&
                right - left >= MIN_CROP_FRACTION && bottom - top >= MIN_CROP_FRACTION

        /** 钳进 [0, 1]，并保证最小边；越界的边向内收。 */
        fun clamp(): CropRect {
            var l = left.coerceIn(0f, 1f)
            var t = top.coerceIn(0f, 1f)
            var r = right.coerceIn(0f, 1f)
            var b = bottom.coerceIn(0f, 1f)
            if (r - l < MIN_CROP_FRACTION) {
                r = (l + MIN_CROP_FRACTION).coerceAtMost(1f)
                if (r - l < MIN_CROP_FRACTION) l = (r - MIN_CROP_FRACTION).coerceAtLeast(0f)
            }
            if (b - t < MIN_CROP_FRACTION) {
                b = (t + MIN_CROP_FRACTION).coerceAtMost(1f)
                if (b - t < MIN_CROP_FRACTION) t = (b - MIN_CROP_FRACTION).coerceAtLeast(0f)
            }
            return CropRect(l, t, r, b)
        }

        /** 整体平移（比例位移），移出图的部分钳住不丢框。 */
        fun moveBy(dx: Float, dy: Float): CropRect {
            val w = width()
            val h = height()
            val nl = (left + dx).coerceIn(0f, 1f - w)
            val nt = (top + dy).coerceIn(0f, 1f - h)
            return CropRect(nl, nt, nl + w, nt + h)
        }

        /** 按边拖动改框：[edge] 为命中边，位移为比例；改后钳制。 */
        fun resize(edge: CropEdge, dx: Float, dy: Float): CropRect {
            var l = left
            var t = top
            var r = right
            var b = bottom
            when (edge) {
                CropEdge.LEFT -> l += dx
                CropEdge.RIGHT -> r += dx
                CropEdge.TOP -> t += dy
                CropEdge.BOTTOM -> b += dy
                CropEdge.TOP_LEFT -> { l += dx; t += dy }
                CropEdge.TOP_RIGHT -> { r += dx; t += dy }
                CropEdge.BOTTOM_LEFT -> { l += dx; b += dy }
                CropEdge.BOTTOM_RIGHT -> { r += dx; b += dy }
                CropEdge.MOVE -> return moveBy(dx, dy)
            }
            return CropRect(l, t, r, b).clamp()
        }

        /** 换算成像素框（左、上、宽、高），至少 1px，不越界。 */
        fun toPixels(imageWidth: Int, imageHeight: Int): IntRect {
            val c = clamp()
            val x = (c.left * imageWidth).toInt().coerceIn(0, imageWidth - 1)
            val y = (c.top * imageHeight).toInt().coerceIn(0, imageHeight - 1)
            val w = ((c.right * imageWidth).toInt() - x).coerceIn(1, imageWidth - x)
            val h = ((c.bottom * imageHeight).toInt() - y).coerceIn(1, imageHeight - y)
            return IntRect(x, y, w, h)
        }
    }

    /** 像素框：左、上、宽、高。 */
    data class IntRect(val x: Int, val y: Int, val width: Int, val height: Int)

    /** 裁剪框可拖动的边／角／整体。 */
    enum class CropEdge {
        LEFT, TOP, RIGHT, BOTTOM,
        TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, MOVE,
    }

    /** 全图框。 */
    fun fullCrop(): CropRect = CropRect(0f, 0f, 1f, 1f)

    /**
     * 命中判定：点 (x, y)（比例坐标）落在某边／角容差内即返回该边，
     * 落在框内返回 MOVE，落在框外返回 null（不开始拖动）。
     * 角优先于边，边优先于整体。
     */
    fun edgeAt(rect: CropRect, x: Float, y: Float): CropEdge? {
        val tol = EDGE_HIT_TOLERANCE
        val nearLeft = x >= rect.left - tol && x <= rect.left + tol
        val nearRight = x >= rect.right - tol && x <= rect.right + tol
        val nearTop = y >= rect.top - tol && y <= rect.top + tol
        val nearBottom = y >= rect.bottom - tol && y <= rect.bottom + tol
        val insideX = x in rect.left..rect.right
        val insideY = y in rect.top..rect.bottom
        return when {
            nearLeft && nearTop -> CropEdge.TOP_LEFT
            nearRight && nearTop -> CropEdge.TOP_RIGHT
            nearLeft && nearBottom -> CropEdge.BOTTOM_LEFT
            nearRight && nearBottom -> CropEdge.BOTTOM_RIGHT
            nearLeft && insideY -> CropEdge.LEFT
            nearRight && insideY -> CropEdge.RIGHT
            nearTop && insideX -> CropEdge.TOP
            nearBottom && insideX -> CropEdge.BOTTOM
            insideX && insideY -> CropEdge.MOVE
            else -> null
        }
    }
}
