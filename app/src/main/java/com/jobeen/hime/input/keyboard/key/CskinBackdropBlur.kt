// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import com.jobeen.hime.skin.compat.cskin.CskinBlurConfig
import java.lang.reflect.Method
import java.util.WeakHashMap

/**
 * Android 16 (API 36)-safe dual-path backdrop blur helper.
 *
 * - Path 1 (Region blur): reflects `ViewRootImpl.createBackgroundBlurDrawable()`
 *   after explicitly probing availability (removed on Android 16 / API 36).
 * - Path 2 (Public window blur): uses public API 31+ `Window.setBackgroundBlurRadius()`
 *   (and `TYPE_APPLICATION_MEDIA` hint flags) whenever Path 1 is unavailable or
 *   `preferPublicWindow` is requested.
 * - Path 3 (Fallback): applies a clean translucent tint scrim when system blur
 *   is unsupported or disabled by the OS.
 *
 * Tracks per-host diagnostic state in a `WeakHashMap<View, String>` so keyboard
 * surfaces and floating panels never overwrite one another.
 */
object CskinBackdropBlur {

    enum class Channel {
        NONE,
        REGION_DRAWABLE,
        PUBLIC_WINDOW,
        TRANSLUCENT_SCRIM,
    }

    private val diagnostics = WeakHashMap<View, String>()
    private val cachedDrawables = WeakHashMap<View, Drawable>()

    @Volatile
    private var regionProbeDone = false

    @Volatile
    private var createBlurMethod: Method? = null

    @Volatile
    private var setBlurRadiusMethod: Method? = null

    @Volatile
    private var setColorMethod: Method? = null

    @Volatile
    private var setCornerRadiusMethod: Method? = null

    fun regionBlurAvailable(host: View): Boolean {
        if (Build.VERSION.SDK_INT >= 36) return false
        if (regionProbeDone) return createBlurMethod != null
        synchronized(this) {
            if (regionProbeDone) return createBlurMethod != null
            regionProbeDone = true
            try {
                val viewRootImpl = host.javaClass.getMethod("getViewRootImpl").invoke(host)
                    ?: return false
                val method = viewRootImpl.javaClass.getMethod("createBackgroundBlurDrawable")
                val sample = method.invoke(viewRootImpl) as? Drawable ?: return false
                val drawableClass = sample.javaClass
                setBlurRadiusMethod = drawableClass.getMethod("setBlurRadius", Int::class.javaPrimitiveType)
                setColorMethod = drawableClass.getMethod("setColor", Int::class.javaPrimitiveType)
                setCornerRadiusMethod = runCatching {
                    drawableClass.getMethod("setCornerRadius", Float::class.javaPrimitiveType)
                }.getOrNull()
                createBlurMethod = method
            } catch (_: Throwable) {
                createBlurMethod = null
            }
            return createBlurMethod != null
        }
    }

    fun apply(
        host: View,
        blurConfig: CskinBlurConfig?,
        tintFallbackColor: Int,
        cornerRadiusPx: Float = 0f,
        window: Window? = null,
    ): Channel {
        if (blurConfig == null || !blurConfig.enabled) {
            clear(host, window)
            return Channel.NONE
        }
        val density = host.resources.displayMetrics.density
        val radiusPx = blurConfig.effectiveRadiusPx(density)
        val tintColor = resolveTintColor(blurConfig, tintFallbackColor)

        if (!blurConfig.preferPublicWindow && radiusPx > 0 && regionBlurAvailable(host)) {
            val applied = tryApplyRegionBlur(host, radiusPx, tintColor, cornerRadiusPx)
            if (applied) {
                diagnostics[host] = "region:${radiusPx}px"
                return Channel.REGION_DRAWABLE
            }
        }

        if (window != null && radiusPx > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val applied = tryApplyPublicWindowBlur(window, radiusPx)
            if (applied) {
                host.background = ColorDrawable(tintColor)
                diagnostics[host] = "window:${radiusPx}px"
                return Channel.PUBLIC_WINDOW
            }
        }

        host.background = ColorDrawable(tintColor)
        diagnostics[host] = "scrim:${Integer.toHexString(tintColor)}"
        return Channel.TRANSLUCENT_SCRIM
    }

    fun clear(host: View, window: Window? = null) {
        cachedDrawables.remove(host)
        if (window != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { window.setBackgroundBlurRadius(0) }
        }
        diagnostics.remove(host)
    }

    fun diagnosticFor(host: View): String? = diagnostics[host]

    private fun tryApplyRegionBlur(
        host: View,
        radiusPx: Int,
        tintColor: Int,
        cornerRadiusPx: Float,
    ): Boolean = runCatching {
        val drawable = cachedDrawables[host] ?: run {
            val viewRootImpl = host.javaClass.getMethod("getViewRootImpl").invoke(host)
                ?: return false
            val created = createBlurMethod?.invoke(viewRootImpl) as? Drawable ?: return false
            cachedDrawables[host] = created
            created
        }
        setBlurRadiusMethod?.invoke(drawable, radiusPx)
        setColorMethod?.invoke(drawable, tintColor)
        if (cornerRadiusPx > 0f) {
            setCornerRadiusMethod?.invoke(drawable, cornerRadiusPx)
        }
        host.background = drawable
        true
    }.getOrDefault(false)

    private fun tryApplyPublicWindowBlur(window: Window, radiusPx: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return runCatching {
            val wm = window.windowManager
            if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !wm.isCrossWindowBlurEnabled) {
                return false
            }
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.setBackgroundBlurRadius(radiusPx)
            val params = window.attributes
            params.blurBehindRadius = radiusPx
            window.attributes = params
            true
        }.getOrDefault(false)
    }

    private fun resolveTintColor(config: CskinBlurConfig, fallback: Int): Int {
        val base = config.tintColor ?: fallback
        val alphaByte = (config.tintAlpha.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        return Color.argb(alphaByte, Color.red(base), Color.green(base), Color.blue(base))
    }
}
