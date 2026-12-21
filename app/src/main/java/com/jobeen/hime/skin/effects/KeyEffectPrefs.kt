package com.jobeen.hime.skin.effects

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.jobeen.hime.data.manager.KeyboardManager
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 键盘顶部样式三选一。存的仍是「顶部圆角」「柔化顶部边缘」两个值；
 * [of] 和键盘实际画法一致：圆角优先（圆角缺口里没法渐变），
 * 柔化只在玻璃开着、顶部直角时生效。
 */
enum class KeyboardTopStyle(val roundedTop: Boolean, val softTopEdge: Boolean) {
    ROUNDED(roundedTop = true, softTopEdge = false),
    SQUARE(roundedTop = false, softTopEdge = false),
    SOFT(roundedTop = false, softTopEdge = true);

    companion object {
        fun of(roundedTop: Boolean, softTopEdge: Boolean, glass: Boolean): KeyboardTopStyle = when {
            roundedTop -> ROUNDED
            softTopEdge && glass -> SOFT
            else -> SQUARE
        }
    }
}

/** 键面光效只有一个选择；动画（键帽回弹）是独立开关。 */
enum class KeyFaceLight(val highlight: Boolean, val glow: Boolean) {
    OFF(false, false), HIGHLIGHT(true, false), GLOW(true, true);

    companion object {
        fun from(highlight: Boolean, glow: Boolean) = when {
            glow -> GLOW
            highlight -> HIGHLIGHT
            else -> OFF
        }
    }
}

/** 键缝动效的样式；[id] 是存进设置里的值，不要改。 */
enum class KeyGapLightStyle(val id: String) {
    /** 光线沿着键缝往四面八方走。 */
    TRACE("trace"),
    /** 从按下的键往外扩的方框。 */
    FRAME("frame"),
    /** 从按下的键往外扩的菱形。 */
    DIAMOND("diamond");

    companion object {
        fun of(id: String?): KeyGapLightStyle = entries.firstOrNull { it.id == id } ?: TRACE
    }
}

/** 键缝动效七种触发，各自独立开关。 */
enum class KeyGapEvent { TYPING, DELETE, COMMIT, SWITCH, HOLD, SPACE, VOICE }

/**
 * 键缝动效：光画在键帽下面一层，只从键缝里露出来，颜色取主题强调色。
 * [enabled] 默认关；关着时其余各项都不起作用，键盘上也不多挂任何东西。
 */
data class KeyGapLightConfig(
    val enabled: Boolean = false,
    val style: KeyGapLightStyle = KeyGapLightStyle.TRACE,
    /** 速度倍数，1 = 按键 200 ms。 */
    val speed: Float = 1f,
    /** 走多远，单位是一个键。 */
    val reach: Float = 2f,
    /** 线宽（dp）；画的时候不会超过键缝的宽度。 */
    val widthDp: Float = 2f,
    val brightness: Float = .9f,
    /** 拖尾长短，0 最短，1 最长。 */
    val tail: Float = .6f,
    /** 一次按键跟着几道。 */
    val layers: Int = 2,
    /** 打字时往外走。 */
    val typing: Boolean = true,
    /** 删除时往里收。 */
    val delete: Boolean = true,
    /** 上屏和发送：点空格一块色带往上走，点回车整排往上扫。 */
    val commit: Boolean = true,
    /** 切换扩散：大写、中英、语言、符号页切换时从点的那个键扩开。 */
    val switch: Boolean = true,
    /** 长按进度：按住有长按的键，线沿键边走一圈。 */
    val hold: Boolean = true,
    /** 空格移光标：轨道、色块与光柱跟着手指走，每走一格留一个刻度。 */
    val space: Boolean = true,
    /** 语音音量：两排键之间的键缝当音量条，从中间往两边长。 */
    val voice: Boolean = true,
) {
    fun eventOn(event: KeyGapEvent): Boolean = when (event) {
        KeyGapEvent.TYPING -> typing
        KeyGapEvent.DELETE -> delete
        KeyGapEvent.COMMIT -> commit
        KeyGapEvent.SWITCH -> switch
        KeyGapEvent.HOLD -> hold
        KeyGapEvent.SPACE -> space
        KeyGapEvent.VOICE -> voice
    }

    /** 这一种现在画不画：总开关开着，并且它自己开着（分项默认开）。 */
    fun eventEnabled(event: KeyGapEvent): Boolean = enabled && eventOn(event)

    fun withEvent(event: KeyGapEvent, on: Boolean): KeyGapLightConfig = when (event) {
        KeyGapEvent.TYPING -> copy(typing = on)
        KeyGapEvent.DELETE -> copy(delete = on)
        KeyGapEvent.COMMIT -> copy(commit = on)
        KeyGapEvent.SWITCH -> copy(switch = on)
        KeyGapEvent.HOLD -> copy(hold = on)
        KeyGapEvent.SPACE -> copy(space = on)
        KeyGapEvent.VOICE -> copy(voice = on)
    }

    fun normalized(): KeyGapLightConfig = copy(
        speed = speed.coerceIn(KeyEffectPrefs.SPEED_RANGE),
        reach = reach.coerceIn(KeyEffectPrefs.REACH_RANGE),
        widthDp = widthDp.coerceIn(KeyEffectPrefs.WIDTH_RANGE),
        brightness = brightness.coerceIn(KeyEffectPrefs.BRIGHTNESS_RANGE),
        tail = tail.coerceIn(KeyEffectPrefs.TAIL_RANGE),
        layers = layers.coerceIn(KeyEffectPrefs.LAYERS_RANGE),
    )
}

/** 一次读全的动效状态（键盘构建/刷新时读，不进按键热路径）。 */
data class KeyEffectState(
    val roundedTop: Boolean = true,
    val softTopEdge: Boolean = false,
    val highlight: Boolean = true,
    val glow: Boolean = false,
    /**
     * 键帽回弹/皮肤按键动画总门。缺省开：Hime 既有皮肤动效链
     * （keyAnimation/样式 scale）一直生效，缺省关会把现皮肤动效
     * 全关掉；用户关掉后视图层不再跑缩放/帧序列/粒子/变换。
     */
    val animation: Boolean = true,
    val gap: KeyGapLightConfig = KeyGapLightConfig(),
) {
    val faceLight: KeyFaceLight get() = KeyFaceLight.from(highlight, glow)

    fun topStyle(glass: Boolean): KeyboardTopStyle =
        KeyboardTopStyle.of(roundedTop, softTopEdge, glass)

    companion object {
        /** 纯解析（可单测）：缺失/类型不符逐项回落缺省，绝不抛。 */
        fun fromMap(map: Map<String, *>): KeyEffectState {
            fun bool(key: String, default: Boolean) = map[key] as? Boolean ?: default
            fun float(key: String, default: Float) = (map[key] as? Number)?.toFloat() ?: default
            fun int(key: String, default: Int) = (map[key] as? Number)?.toInt() ?: default
            val defaults = KeyGapLightConfig()
            return KeyEffectState(
                roundedTop = bool(KeyEffectPrefs.KEY_ROUNDED_TOP, true),
                softTopEdge = bool(KeyEffectPrefs.KEY_SOFT_TOP_EDGE, false),
                highlight = bool(KeyEffectPrefs.KEY_HIGHLIGHT, true),
                glow = bool(KeyEffectPrefs.KEY_GLOW, false),
                animation = bool(KeyEffectPrefs.KEY_ANIMATION, true),
                gap = KeyGapLightConfig(
                    enabled = bool(KeyEffectPrefs.KEY_GAP_ENABLED, false),
                    style = KeyGapLightStyle.of(map[KeyEffectPrefs.KEY_GAP_STYLE] as? String),
                    speed = float(KeyEffectPrefs.KEY_GAP_SPEED, defaults.speed),
                    reach = float(KeyEffectPrefs.KEY_GAP_REACH, defaults.reach),
                    widthDp = float(KeyEffectPrefs.KEY_GAP_WIDTH, defaults.widthDp),
                    brightness = float(KeyEffectPrefs.KEY_GAP_BRIGHTNESS, defaults.brightness),
                    tail = float(KeyEffectPrefs.KEY_GAP_TAIL, defaults.tail),
                    layers = int(KeyEffectPrefs.KEY_GAP_LAYERS, defaults.layers),
                    typing = bool(KeyEffectPrefs.KEY_GAP_TYPING, true),
                    delete = bool(KeyEffectPrefs.KEY_GAP_DELETE, true),
                    commit = bool(KeyEffectPrefs.KEY_GAP_COMMIT, true),
                    switch = bool(KeyEffectPrefs.KEY_GAP_SWITCH, true),
                    hold = bool(KeyEffectPrefs.KEY_GAP_HOLD, true),
                    space = bool(KeyEffectPrefs.KEY_GAP_SPACE, true),
                    voice = bool(KeyEffectPrefs.KEY_GAP_VOICE, true),
                ).normalized(),
            )
        }
    }
}

object KeyEffectPrefs {
    const val KEY_ROUNDED_TOP = "keyboard.rounded_top"
    const val KEY_SOFT_TOP_EDGE = "keyboard.glass_soft_top_edge"
    const val KEY_HIGHLIGHT = "keyboard.key_press_highlight"
    const val KEY_GLOW = "keyboard.key_glow_enabled"
    const val KEY_ANIMATION = "keyboard.key_animation_enabled"
    const val KEY_GAP_ENABLED = "keyboard.key_gap_light_enabled"
    const val KEY_GAP_STYLE = "keyboard.key_gap_light_style"
    const val KEY_GAP_SPEED = "keyboard.key_gap_light_speed"
    const val KEY_GAP_REACH = "keyboard.key_gap_light_reach"
    const val KEY_GAP_WIDTH = "keyboard.key_gap_light_width"
    const val KEY_GAP_BRIGHTNESS = "keyboard.key_gap_light_brightness"
    const val KEY_GAP_TAIL = "keyboard.key_gap_light_tail"
    const val KEY_GAP_LAYERS = "keyboard.key_gap_light_layers"
    const val KEY_GAP_TYPING = "keyboard.key_gap_light_typing"
    const val KEY_GAP_DELETE = "keyboard.key_gap_light_delete"
    const val KEY_GAP_COMMIT = "keyboard.key_gap_light_commit"
    const val KEY_GAP_SWITCH = "keyboard.key_gap_light_switch"
    const val KEY_GAP_HOLD = "keyboard.key_gap_light_hold"
    const val KEY_GAP_SPACE = "keyboard.key_gap_light_space"
    const val KEY_GAP_VOICE = "keyboard.key_gap_light_voice"

    /** 正在显示的键盘监听这些键，改了立即生效。 */
    val ALL_KEYS: Set<String> = setOf(
        KEY_ROUNDED_TOP, KEY_SOFT_TOP_EDGE, KEY_HIGHLIGHT, KEY_GLOW, KEY_ANIMATION,
        KEY_GAP_ENABLED, KEY_GAP_STYLE, KEY_GAP_SPEED, KEY_GAP_REACH, KEY_GAP_WIDTH,
        KEY_GAP_BRIGHTNESS, KEY_GAP_TAIL, KEY_GAP_LAYERS, KEY_GAP_TYPING, KEY_GAP_DELETE,
        KEY_GAP_COMMIT, KEY_GAP_SWITCH, KEY_GAP_HOLD, KEY_GAP_SPACE, KEY_GAP_VOICE,
    )

    val SPEED_RANGE = .5f..2f
    val REACH_RANGE = 1f..4f
    val WIDTH_RANGE = 1f..4f
    val BRIGHTNESS_RANGE = .3f..1f
    val TAIL_RANGE = 0f..1f
    val LAYERS_RANGE = 1..3

    // 顶部样式数值：圆角半径与柔化段高同为 16dp，柔化切 6 级。
    const val TOP_CORNER_RADIUS_DP = 16f
    const val SOFT_TOP_FEATHER_DP = 16f
    const val SOFT_TOP_FEATHER_STEPS = 6

    // 炫光数值：整段 500ms、键帽回弹 235ms、按住保留 0.4、松手淡出 180ms。
    const val GLOW_DURATION_MS = 500
    const val CAP_DURATION_MS = 235
    const val GLOW_HOLD_ALPHA = 0.4f
    const val GLOW_RELEASE_MS = 180

    // 键缝数值：按键脉冲 200ms（速度 1 时）、拖尾 5 级、同时最多 8 个、
    // 切换波速 2.6dp/ms、上屏色带 190ms、回车扫 260ms、顶边亮条 240ms、
    // 移光标刻度 260ms、松手收尾 120ms、色块半宽 22dp、光柱半宽 11dp、
    // 刻度最窄 2dp、移光标亮度提升 1.35 倍、轨道/光柱相对亮度 .34/.62、
    // 音量量化 48 级、滑动 80ms、最多 8 排。
    const val GAP_PRESS_MS = 200
    const val GAP_TAIL_STEPS = 5
    const val GAP_MAX_PULSES = 8
    const val GAP_WAVE_DP_PER_MS = 2.6f
    const val GAP_RISE_MS = 190
    const val GAP_SWEEP_MS = 260
    const val GAP_FLASH_MS = 240
    const val GAP_TICK_MS = 260
    const val GAP_BEAD_FADE_MS = 120L
    const val GAP_BEAD_HALF_DP = 22f
    const val GAP_BEAM_HALF_DP = 11f
    const val GAP_TICK_MIN_DP = 2f
    const val GAP_CURSOR_BOOST = 1.35f
    const val GAP_RAIL_SHADE = .34f
    const val GAP_BEAM_SHADE = .62f
    const val GAP_VOICE_LEVELS = 48
    const val GAP_VOICE_GLIDE_MS = 80L
    const val GAP_VOICE_MAX_ROWS = 8

    /** 强调色近灰时用的固定七彩光。 */
    val FALLBACK_GLOW_PALETTE: IntArray = intArrayOf(
        0xFF83E8AC.toInt(), 0xFFFFD58F.toInt(), 0xFF9C9AEC.toInt(),
        0xFFB19BCC.toInt(), 0xFFEFACD2.toInt(), 0xFFD9ED8B.toInt(), 0xFF89E9D0.toInt(),
    )

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): KeyEffectState = KeyEffectState.fromMap(prefs(context).all)

    fun setTopStyle(context: Context, style: KeyboardTopStyle) {
        prefs(context).edit {
            putBoolean(KEY_ROUNDED_TOP, style.roundedTop)
            putBoolean(KEY_SOFT_TOP_EDGE, style.softTopEdge)
        }
    }

    fun setFaceLight(context: Context, light: KeyFaceLight) {
        val prefs = prefs(context)
        // 先记住当前回弹值，切换光效才不会改变键帽动作。
        val animation = prefs.getBoolean(KEY_ANIMATION, true)
        prefs.edit {
            putBoolean(KEY_ANIMATION, animation)
            putBoolean(KEY_HIGHLIGHT, light.highlight)
            putBoolean(KEY_GLOW, light.glow)
        }
    }

    fun setAnimation(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_ANIMATION, enabled) }
    }

    /** 设置页改细调项用；总开关与分项都经此落盘。 */
    fun saveGap(context: Context, config: KeyGapLightConfig) {
        val c = config.normalized()
        prefs(context).edit {
            putBoolean(KEY_GAP_ENABLED, c.enabled)
            putString(KEY_GAP_STYLE, c.style.id)
            putFloat(KEY_GAP_SPEED, c.speed)
            putFloat(KEY_GAP_REACH, c.reach)
            putFloat(KEY_GAP_WIDTH, c.widthDp)
            putFloat(KEY_GAP_BRIGHTNESS, c.brightness)
            putFloat(KEY_GAP_TAIL, c.tail)
            putInt(KEY_GAP_LAYERS, c.layers)
            putBoolean(KEY_GAP_TYPING, c.typing)
            putBoolean(KEY_GAP_DELETE, c.delete)
            putBoolean(KEY_GAP_COMMIT, c.commit)
            putBoolean(KEY_GAP_SWITCH, c.switch)
            putBoolean(KEY_GAP_HOLD, c.hold)
            putBoolean(KEY_GAP_SPACE, c.space)
            putBoolean(KEY_GAP_VOICE, c.voice)
        }
    }

    /** 拨分项用：开一种时总开关没开就一起开；关只关这一种。 */
    fun setGapEvent(context: Context, event: KeyGapEvent, on: Boolean) {
        val key = when (event) {
            KeyGapEvent.TYPING -> KEY_GAP_TYPING
            KeyGapEvent.DELETE -> KEY_GAP_DELETE
            KeyGapEvent.COMMIT -> KEY_GAP_COMMIT
            KeyGapEvent.SWITCH -> KEY_GAP_SWITCH
            KeyGapEvent.HOLD -> KEY_GAP_HOLD
            KeyGapEvent.SPACE -> KEY_GAP_SPACE
            KeyGapEvent.VOICE -> KEY_GAP_VOICE
        }
        prefs(context).edit {
            putBoolean(key, on)
            if (on) putBoolean(KEY_GAP_ENABLED, true)
        }
    }

    fun gapPulseDurationMs(speed: Float): Long =
        (GAP_PRESS_MS / speed.coerceIn(SPEED_RANGE)).roundToInt().toLong().coerceAtLeast(1L)

    /** 柔化第 [step] 级（0 起）的透明度系数：1/(steps+1) … steps/(steps+1)。 */
    fun featherAlpha(step: Int, steps: Int = SOFT_TOP_FEATHER_STEPS): Float =
        (step + 1f) / (steps + 1f)

    /** 音量（0～1）量化成 0～48 级。 */
    fun voiceLevel(level: Float): Int =
        (level.coerceIn(0f, 1f) * GAP_VOICE_LEVELS).toInt()

    /** 炫光不透明度有独立平滑尾巴，贯穿整段 500ms。 */
    fun glowRemaining(t: Float): Float {
        val remaining = 1f - t.coerceIn(0f, 1f)
        return remaining * remaining * (3f - 2f * remaining)
    }

    /** 方块尾段保持可见面，不缩成点。 */
    fun glowSquareSize(t: Float): Float = 0.3f + 0.7f * (1f - t.coerceIn(0f, 1f))

    /** 旋转与外移起步快、连续减速。 */
    fun glowTravel(t: Float): Float {
        val remaining = 1f - t.coerceIn(0f, 1f)
        return 1f - remaining * remaining * remaining * remaining
    }

    /**
     * 强调色两侧 ±40° 的五个色相，统一成柔和高亮。
     * 强调色接近灰时没有色相可跟，返回 null 用固定七彩光。
     * 纯 HSV 数学（不碰 android.graphics.Color，可 JVM 单测）。
     */
    fun themedGlowPalette(accent: Int): IntArray? {
        val r = ((accent shr 16) and 0xFF) / 255f
        val g = ((accent shr 8) and 0xFF) / 255f
        val b = (accent and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val saturation = if (maxC == 0f) 0f else delta / maxC
        if (saturation < .15f) return null
        val hue = when {
            delta == 0f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * ((b - r) / delta + 2f)
            else -> 60f * ((r - g) / delta + 4f)
        }.let { if (it < 0f) it + 360f else it }
        val sat = saturation.coerceIn(.35f, .55f)
        return intArrayOf(0, -20, 20, -40, 40).map { shift ->
            hsvToArgb((hue + shift + 360f) % 360f, sat, .96f)
        }.toIntArray()
    }

    private fun hsvToArgb(hue: Float, saturation: Float, value: Float): Int {
        val c = value * saturation
        val x = c * (1f - kotlin.math.abs((hue / 60f) % 2f - 1f))
        val m = value - c
        val (r, g, b) = when {
            hue < 60f -> Triple(c, x, 0f)
            hue < 120f -> Triple(x, c, 0f)
            hue < 180f -> Triple(0f, c, x)
            hue < 240f -> Triple(0f, x, c)
            hue < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return (0xFF shl 24) or
            (((r + m) * 255f).roundToInt() shl 16) or
            (((g + m) * 255f).roundToInt() shl 8) or
            ((b + m) * 255f).roundToInt()
    }
}
