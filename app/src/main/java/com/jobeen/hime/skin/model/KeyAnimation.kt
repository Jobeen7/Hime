package com.jobeen.hime.skin.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * 按键动效（2026-10-29 item-1：有界子集）。
 *
 * 皮肤顶层 `keyAnimation`（全部键）与 `spaceAnimation`（仅空格键，
 * 出现即整体取代 keyAnimation 对空格键的规格，含 enabled=false
 * 的显式关闭）：
 * ```json
 * "keyAnimation": {"enabled": true, "pressedScale": 0.96,
 *   "durationMs": 120, "easing": "easeOut"}
 * ```
 * - 本轮只做按压缩放自动回弹（压下缩、抬起回 1.0）：零分配
 *   ViewPropertyAnimator、无逐帧位图、无布局抖动；帧序列／
 *   物理／变换／自定义缓动曲线只留 easing 名（线性／缓出／
 *   缓入缓出／回弹）作模型字段，不展开实现。
 * - 缺省 = 关闭（旧皮肤行为不变）；非法字段逐项回退默认值、
 *   记 issue，绝不拒包。
 * - 性能门控：内存降级（Degradation.ANIMATIONS_DISABLED）时
 *   装配期直接不写动效规格（见 KeyOverrideApplier），视图层
 *   无需再判档位。
 *
 * 纯解析，可直接单测。
 */
data class KeyAnimationSpec(
    val enabled: Boolean = false,
    /** 按压缩放（0.80..1.0）；缺省 0.96。 */
    val pressedScale: Float = DEFAULT_PRESSED_SCALE,
    /** 单程时长 ms（50..300）；缺省 120。 */
    val durationMs: Int = DEFAULT_DURATION_MS,
    val easing: KeyAnimationEasing = KeyAnimationEasing.EASE_OUT,
    /**
     * 审计 H 项：压下/抬起分段时长（对端 scale 的 pressDuration /
     * releaseDuration）；null = 沿用 durationMs。抬起时长只在
     * autoReverse 时生效（非自动回弹时抬起不做缩放动画）。
     */
    val pressDurationMs: Int? = null,
    val releaseDurationMs: Int? = null,
    /** 抬起是否自动回弹到 1.0（对端 isAutoReverse）；缺省 true。 */
    val autoReverse: Boolean = true,
    /**
     * WO38 按压下沉（对端 KeyEffects.pressSink，0..8dp）：压下时
     * 键面整体下移，抬起回 0；0 = 不下沉（缺省，旧皮肤行为不变）。
     * 与 pressedScale 同一动画器、同一分段时长跑（见 KeyView 接线差距）。
     */
    val pressedSinkDp: Float = DEFAULT_PRESSED_SINK_DP,
) {
    companion object {
        const val DEFAULT_PRESSED_SCALE: Float = 0.96f
        const val MIN_PRESSED_SCALE: Float = 0.80f
        const val DEFAULT_DURATION_MS: Int = 120
        const val MIN_DURATION_MS: Int = 50
        const val MAX_DURATION_MS: Int = 300
        const val DEFAULT_PRESSED_SINK_DP: Float = 0f
        const val MAX_PRESSED_SINK_DP: Float = 8f
    }
}

enum class KeyAnimationEasing {
    LINEAR,
    EASE_OUT,
    EASE_IN_OUT,
    OVERSHOOT,
}

/**
 * 皮肤 JSON 读数小工具（本包内复用；[KeyAnimations.parseKeyAnimationDef]
 * 同款）：非法/缺失一律回 null，调用方按“缺省/丢弃”口径处理，绝不抛。
 */
internal fun JsonObject.jsonFloat(name: String): Float? =
    (this[name] as? JsonPrimitive)?.floatOrNull

internal fun JsonObject.jsonInt(name: String): Int? =
    (this[name] as? JsonPrimitive)?.intOrNull

internal fun JsonObject.jsonBool(name: String): Boolean? =
    (this[name] as? JsonPrimitive)?.booleanOrNull

internal fun JsonObject.jsonString(name: String): String? =
    (this[name] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.jsonStringList(name: String): List<String>? {
    val arr = (this[name] as? kotlinx.serialization.json.JsonArray) ?: return null
    val out = mutableListOf<String>()
    for (el in arr) {
        val s = (el as? JsonPrimitive)?.contentOrNull ?: return null
        out += s
    }
    return out
}

internal fun JsonObject.jsonFloatList(name: String): List<Float>? {
    val arr = (this[name] as? kotlinx.serialization.json.JsonArray) ?: return null
    val out = mutableListOf<Float>()
    for (el in arr) {
        out += (el as? JsonPrimitive)?.floatOrNull ?: return null
    }
    return out
}

internal fun JsonObject.jsonObject(name: String): JsonObject? = this[name] as? JsonObject

/**
 * 解析主题级按键动效规格（SK-N2 接线 ①：皮肤顶层 `keyAnimation` /
 * `spaceAnimation` 的产生方；装配见 [com.jobeen.hime.skin.editor.KeyAnimationApplier]）。
 *
 * - 非对象/缺失 → null（未声明 = 关闭，旧皮肤行为不变）；
 * - 非法字段逐项回退默认值（见头注），绝不拒包；
 * - `enabled` 缺省 false；`enabled=false` 的规格照常解析，装配期
 *   写 null（显式关闭，空格键用它整体取代通用规格）。
 */
fun parseKeyAnimationSpec(obj: JsonObject?): KeyAnimationSpec? {
    if (obj == null) return null
    val easing = when (obj.jsonString("easing")?.trim()?.lowercase()) {
        "linear" -> KeyAnimationEasing.LINEAR
        "easeout", "ease_out" -> KeyAnimationEasing.EASE_OUT
        "easeinout", "ease_in_out" -> KeyAnimationEasing.EASE_IN_OUT
        "overshoot" -> KeyAnimationEasing.OVERSHOOT
        else -> KeyAnimationEasing.EASE_OUT
    }
    return KeyAnimationSpec(
        enabled = obj.jsonBool("enabled") ?: false,
        pressedScale = obj.jsonFloat("pressedScale")
            ?.coerceIn(KeyAnimationSpec.MIN_PRESSED_SCALE, 1.0f)
            ?: KeyAnimationSpec.DEFAULT_PRESSED_SCALE,
        durationMs = obj.jsonInt("durationMs")
            ?.coerceIn(KeyAnimationSpec.MIN_DURATION_MS, KeyAnimationSpec.MAX_DURATION_MS)
            ?: KeyAnimationSpec.DEFAULT_DURATION_MS,
        easing = easing,
        pressDurationMs = obj.jsonInt("pressDurationMs")
            ?.coerceIn(KeyAnimationSpec.MIN_DURATION_MS, KeyAnimationSpec.MAX_DURATION_MS),
        releaseDurationMs = obj.jsonInt("releaseDurationMs")
            ?.coerceIn(KeyAnimationSpec.MIN_DURATION_MS, KeyAnimationSpec.MAX_DURATION_MS),
        autoReverse = obj.jsonBool("autoReverse") ?: true,
        pressedSinkDp = obj.jsonFloat("pressedSinkDp")
            ?.coerceIn(0f, KeyAnimationSpec.MAX_PRESSED_SINK_DP)
            ?: KeyAnimationSpec.DEFAULT_PRESSED_SINK_DP,
    )
}
