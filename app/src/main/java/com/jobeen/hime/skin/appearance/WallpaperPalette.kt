// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.appearance

import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import androidx.annotation.StringRes
import com.jobeen.hime.R
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.keyboard.theme.MonetPalette
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.model.SkinStyle

/**
 * 壁纸取色：读系统壁纸派生的 Material You 色调，生成一组 [SkinStyle] 值。
 *
 * 取色链（与内置莫奈色同源，不另建取色算法）：
 * 壁纸 -> 系统 tonal 资源（`android.R.color.system_*`，即 [MonetPalette] 的取色源）
 * -> 深浅两套配色方案 -> 角色映射 -> 对比度审计 -> 草稿样式。
 * 可用性判定：Android 12+ 且系统能返回壁纸颜色；任一环节失败都诚实返回
 * [WallpaperResult.Failed]，不静默回落静态色、不冒充已取色。
 *
 * 本文件的纯函数（色调映射、WCAG 对比度审计）可 JVM 单测；读壁纸与系统
 * 资源的部分是薄适配层，需真机验证。
 */
object WallpaperPalette {

    sealed interface WallpaperResult {
        data class Ok(val style: SkinStyle, val seedArgb: Int) : WallpaperResult
        /**
         * 取色失败（第七遍 G3-P2-3）：只存 strings.xml 模板 id＋参数，
         * 由展示方按当前语言解析；[detail] 仅为无模板时的回落。
         */
        data class Failed(
            val reason: Failure,
            val detail: String = "",
            @StringRes val template: Int? = null,
            val args: List<Any> = emptyList(),
        ) : WallpaperResult {
            fun text(resources: Resources): String =
                template?.let { resources.getString(it, *args.toTypedArray()) } ?: detail
        }
    }

    /**
     * 对比度问题（纯数据；文案在展示方按模板解析）：
     * [ratio] 为 null 表示缺角色，否则为实测对比度（低于 [MIN_CONTRAST]）。
     */
    data class ContrastProblem(
        val mode: String,
        val fgRole: String,
        val bgRole: String,
        val ratio: Double?,
    ) {
        fun text(resources: Resources): String =
            if (ratio == null) {
                resources.getString(R.string.wallpaper_contrast_missing_role, mode, fgRole, bgRole)
            } else {
                resources.getString(R.string.wallpaper_contrast_low, mode, fgRole, bgRole, ratio)
            }
    }

    enum class Failure {
        /** 低于 Android 12：系统无壁纸派生色调。 */
        UNSUPPORTED_SDK,
        /** 系统未返回壁纸颜色（无壁纸 / 动态壁纸未提供颜色 / OEM 未实现）。 */
        NO_WALLPAPER_COLORS,
        /** 系统色调资源读不到（取色源本身不可用）。 */
        TONE_READ_FAILED,
        /** 生成的配色未通过对比度审计：文字在键帽上不可读。 */
        LOW_CONTRAST,
    }

    /** 对比度下限：键帽字形按大号文字 / UI 组件取 3.0（WCAG AA 大号字）。 */
    const val MIN_CONTRAST: Double = 3.0

    /** 取色失败重试冷却：失败即停，冷却内连点不重试、不刷日志。 */
    const val PICK_RETRY_COOLDOWN_MS: Long = 30_000L

    /**
     * 是否放行一次取色（纯函数）：从未失败（[lastFailedAtMs]<=0）
     * 或距上次失败已过冷却才放行。2026-12-12 诊断包：系统未返回
     * 壁纸颜色时 4 秒连点 6 次、刷 6 条失败日志，根子是失败后
     * 按钮立刻恢复可点；冷却内只保留已有失败提示。
     */
    fun shouldRetryPick(lastFailedAtMs: Long, nowMs: Long): Boolean =
        lastFailedAtMs <= 0L || nowMs - lastFailedAtMs >= PICK_RETRY_COOLDOWN_MS

    /** 系统能否返回壁纸颜色（取色入口的可用性判断，不读色调资源）。 */
    fun isAvailable(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return runCatching {
            val manager = WallpaperManager.getInstance(context.applicationContext)
            manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) != null
        }.getOrDefault(false)
    }

    /**
     * 取色并生成草稿样式。调用方在 IO 线程执行：读壁纸颜色与系统资源可能
     * 阻塞；结果写入草稿后由调用方经覆盖层应用（见 SkinOverlayStore），
     * 本函数不写任何持久化状态。
     */
    fun extract(context: Context): WallpaperResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return WallpaperResult.Failed(
                Failure.UNSUPPORTED_SDK,
                template = R.string.wallpaper_unsupported_sdk,
            )
        }
        val appContext = context.applicationContext
        val seedArgb = runCatching {
            val manager = WallpaperManager.getInstance(appContext)
            manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.primaryColor?.toArgb()
        }.getOrNull() ?: return WallpaperResult.Failed(
            Failure.NO_WALLPAPER_COLORS,
            template = R.string.wallpaper_no_colors,
        )
        // 先探针：色调资源本身读不到时，MonetPalette 内部会静默回落静态色板——
        // 壁纸取色不允许这种静默回落，必须在此诚实失败。
        val probe = runCatching {
            contextForDark(appContext, dark = false)
                .getColor(android.R.color.system_accent1_600)
        }
        if (probe.isFailure) {
            return WallpaperResult.Failed(
                Failure.TONE_READ_FAILED,
                template = R.string.wallpaper_tone_read_failed,
            )
        }
        val schemes = runCatching {
            // m3：强制深浅包装 Context 须显式传 dark——UiModeManager 显式值
            // 不受包装影响，直接走 SkinColorMode.isDark 会盖掉强制值。
            val light = MonetPalette.build(
                contextForDark(appContext, dark = false), dark = false,
            )
            val dark = MonetPalette.build(
                contextForDark(appContext, dark = true), dark = true,
            )
            light to dark
        }.getOrNull() ?: return WallpaperResult.Failed(
            Failure.TONE_READ_FAILED,
            template = R.string.wallpaper_tone_read_failed,
        )
        val cornerRadius = runCatching {
            KeyboardManager.Keyboard.KeyRadius.getDp(appContext).toFloat()
        }.getOrDefault(5f)
        val style = styleFromSchemes(schemes.first, schemes.second, cornerRadius)
        val issues = audit(style)
        if (issues.isNotEmpty()) {
            return WallpaperResult.Failed(
                Failure.LOW_CONTRAST,
                template = R.string.wallpaper_low_contrast,
                args = listOf(issues.joinToString("；") { it.text(context.resources) }),
            )
        }
        return WallpaperResult.Ok(style, seedArgb)
    }

    /**
     * 纯函数：深浅两套键盘配色方案 -> 一组 SkinStyle 值。
     * 角色映射（与内置莫奈色同一套取色源的字段对齐）：
     * panel=底板 background；key=普通键；control=功能键；accent=强调键；
     * text/secondaryText/accentText=三档文字；pressed=按压；selected=功能键按压；
     * border=键描边（莫奈色无描边时为透明，borderWidth=0 即不画描边）。
     * 间距不映射：外观 JSON 的 visualInset 是键内留白，与键盘键距语义不同，
     * 映射会改键距——留给编辑器后续按同一口径处理，本函数只取默认值。
     */
    fun styleFromSchemes(
        light: KeyboardColors.ColorScheme,
        dark: KeyboardColors.ColorScheme,
        cornerRadiusDp: Float,
    ): SkinStyle {
        fun roles(s: KeyboardColors.ColorScheme): Map<String, String> = mapOf(
            "panel" to hex(s.background),
            "key" to hex(s.keyBackground),
            "control" to hex(s.specialKeyBackground),
            "accent" to hex(s.accentKeyBackground),
            "accentText" to hex(s.accentKeyText),
            "text" to hex(s.keyText),
            "secondaryText" to hex(s.altText),
            "pressed" to hex(s.keyPressed),
            // m6："selected" 只作首选底——取 panel.preferredBackground；
            // 莫奈方案不设该字段时回落 specialKeyPressed（旧行为）。
            // 另补 audit 新增两对所需的角色（与 applyToScheme 同口径：
            // specialKeyText 取 secondaryText，candidateText 取 text）。
            "selected" to (s.panel.preferredBackground?.let { hex(it) } ?: hex(s.specialKeyPressed)),
            "specialKeyText" to hex(s.altText),
            "candidateText" to hex(s.keyText),
            "border" to hex(s.keyBorderStroke),
        )
        return SkinStyle(
            colors = roles(light),
            darkColors = roles(dark),
            backgroundColor = hex(light.background),
            typography = SkinStyle.Typography(
                family = "system",
                keySize = 22.0,
                secondarySize = 11.0,
                candidateSize = 18.0,
            ),
            keycap = SkinStyle.Keycap(
                cornerRadius = cornerRadiusDp.toDouble(),
                borderWidth = 0.0,
                shadow = "subtle",
            ),
            spacing = SkinStyle.Spacing(visualInsetX = 2.0, visualInsetY = 2.0),
        )
    }

    /**
     * 纯函数：对比度审计。文字必须在所坐的底色上可读：
     * 主文字/次文字坐在键帽上，强调键文字坐在强调键上，主文字同时坐在底板上
     * （候选栏与底板同色）。任一组合低于 [MIN_CONTRAST] 即记一条问题。
     */
    fun audit(style: SkinStyle): List<ContrastProblem> {
        val issues = mutableListOf<ContrastProblem>()
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            val colors = style.colorsFor(dark)
            fun argb(role: String): Int? = colors[role]?.let { SkinStyle.parseHex(it) }
            fun check(fgRole: String, bgRole: String) {
                val fg = argb(fgRole)
                val bg = argb(bgRole)
                if (fg == null || bg == null) {
                    issues += ContrastProblem(mode, fgRole, bgRole, null)
                    return
                }
                val ratio = contrastRatio(fg, bg)
                if (ratio < MIN_CONTRAST) {
                    issues += ContrastProblem(mode, fgRole, bgRole, ratio)
                }
            }
            check("text", "key")
            check("secondaryText", "key")
            check("accentText", "accent")
            check("text", "panel")
            // m6：补两对——功能键文字坐功能键底、候选文字坐候选底（面板底）。
            check("specialKeyText", "control")
            check("candidateText", "panel")
        }
        return issues
    }

    /**
     * WCAG 相对亮度。m5：此前文档称“半透明先与不透明白底合成再算”，
     * 代码却直接算 RGB，半透明的对比度算值失真（RandomTheme 头注已认）。
     * 现按文档补合成：每通道先与不透明白底（1.0）按 alpha 合成再算。
     * 全不透明时与旧算值完全一致。
     */
    fun luminance(argb: Int): Double {
        val alpha = ((argb ushr 24) and 0xFF) / 255.0
        fun channel(shift: Int): Double {
            val raw = ((argb shr shift) and 0xFF) / 255.0
            val value = raw * alpha + (1.0 - alpha)
            return if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    /** WCAG 对比度（1.0..21.0；黑白 = 21.0）。 */
    fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
        val light = maxOf(luminance(fgArgb), luminance(bgArgb))
        val dark = minOf(luminance(fgArgb), luminance(bgArgb))
        return (light + 0.05) / (dark + 0.05)
    }

    private fun hex(argb: Int): String = "#%08X".format(argb)

    /** 深浅分支的配置上下文：让 system_* 色调资源按指定深浅解析。 */
    private fun contextForDark(context: Context, dark: Boolean): Context {
        val config = Configuration(context.resources.configuration)
        val nightBit = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightBit
        return context.createConfigurationContext(config)
    }
}
