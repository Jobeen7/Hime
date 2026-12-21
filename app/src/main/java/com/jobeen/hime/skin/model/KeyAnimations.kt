package com.jobeen.hime.skin.model

import kotlinx.serialization.json.JsonObject

/**
 * 按键动效定义（审计 H 项）：对端四类动效的 Hime 模型。
 *
 * - scale：按压缩放（对端唯一在参考皮肤中实际出现的类型）；
 * - cartoon：帧序列（图片资产 id 列表 + 帧率 + 目标缩放 + 层级）；
 * - physics：粒子（图片/随机图 + 起止位置 + 随机偏移 + 透明/
 *   旋转开关 + 角度）；位置单位见 [KeyAnimationPositionUnit]；
 * - transform：变换（目标层/触发/时长/延迟/缓动/重复/自动回弹/
 *   完成恢复/按住保持/抬起时长/锚点/位置单位/脱离 + Hime 终态）。
 *
 * 终态说明：审计列出的 transform 字段未含终态属性（动画到
 * 哪里）；Hime 终态字段（endScale / endTranslation / endAlpha /
 * endRotationDeg）为本模型补齐的必填语义——无终态的 transform
 * 只记时序、不产生可见变化，渲染层按终态插值。
 * 回退口径：scale/cartoon/physics 缺关键字段（缩放值/图片）
 * 时整条丢弃；transform 其余字段非法时逐项回退默认值。
 * 纯解析，可直接单测；渲染见 KeyView（仅新字段触发时生效）。
 */
sealed interface KeyAnimationDef {

    /** 按压缩放：压下缩、抬起回弹（autoReverse=false 时抬起保持缩放）。 */
    data class Scale(
        val scale: Float,
        val pressDurationMs: Int,
        val releaseDurationMs: Int,
        val autoReverse: Boolean,
    ) : KeyAnimationDef

    /** 帧序列：按压时循环播放图片帧，抬起停止并隐藏。 */
    data class Cartoon(
        /** 图片资产逻辑 id（装配期过滤为已接纳资产）。 */
        val images: List<String>,
        val fps: Int,
        val targetScale: Float?,
        val zPosition: Float?,
    ) : KeyAnimationDef

    /** 粒子：按压时从起点向终点抛图片（随机图时每粒随机取图）。 */
    data class Physics(
        val images: List<String>,
        val randomImage: Boolean,
        val startX: Float?,
        val startY: Float?,
        val endX: Float?,
        val endY: Float?,
        val randomOffsetX: Float?,
        val randomOffsetY: Float?,
        val useOpacity: Boolean,
        val useRotation: Boolean,
        val startAngleDeg: Float?,
        val endAngleDeg: Float?,
        val durationMs: Int,
        val positionUnit: KeyAnimationPositionUnit,
    ) : KeyAnimationDef

    /** 变换：触发时对键面做终态插值动画。 */
    data class Transform(
        /**
         * 目标（工具项 14 渲染口径，见 resolveTransformTarget）：
         * null/空白 = 整键；face = 常态图片面；pressedFace = 按压
         * 图片面；label = 主标签；未知串回落整键并记一次 WARN。
         * 前景层无名称身份，不在本词汇内。
         */
        val target: String?,
        val trigger: KeyAnimationTrigger,
        val durationMs: Int,
        val delayMs: Int,
        /** 三次贝塞尔控制点 [x1, y1, x2, y2]；null = 用 easing。 */
        val bezier: List<Float>?,
        val easing: KeyAnimationEasing,
        val repeatCount: Int,
        val autoReverse: Boolean,
        val restoreOnFinish: Boolean,
        val holdUntilRelease: Boolean,
        val releaseDurationMs: Int,
        val anchorX: Float?,
        val anchorY: Float?,
        val positionUnit: KeyAnimationPositionUnit,
        val detached: Boolean,
        /** 终态（null = 该属性不变）。 */
        val endScale: Float?,
        val endTranslationX: Float?,
        val endTranslationY: Float?,
        val endAlpha: Float?,
        val endRotationDeg: Float?,
    ) : KeyAnimationDef
}

enum class KeyAnimationTrigger {
    PRESS,
    RELEASE,
}

enum class KeyAnimationPositionUnit {
    DP,
    FRACTION,
}

/**
 * 解析逐键动效定义（SK-N2 接线 ②：主题级 `animations` 动效表的
 * 产生方；表名 → 定义，键样式的 `animations` 名单经表解析后写
 * [com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.skinAnimations]，
 * 装配见 [com.jobeen.hime.skin.editor.KeyAnimationApplier]）。
 *
 * JSON 形状（`type` 必填，小写）：
 * - scale：`{type:"scale", scale, pressDuration, releaseDuration, autoReverse}`
 * - cartoon：`{type:"cartoon", images[], fps, targetScale, zPosition}`
 * - physics：`{type:"physics", images[], randomImage, startX/Y, endX/Y,
 *   randomOffsetX/Y, useOpacity, useRotation, startAngle, endAngle, duration, unit}`
 * - transform：`{type:"transform", target, trigger, duration, delay, bezier[],
 *   easing, repeat, autoReverse, restoreOnFinish, holdUntilRelease,
 *   releaseDuration, anchorX/Y, unit, detached,
 *   endScale, endTranslationX/Y, endAlpha, endRotation}`
 *
 * 回落口径（模型头注）：scale/cartoon/physics 缺关键字段（缩放值/
 * 图片）时整条丢弃（返回 null）；transform 其余字段非法时逐项回
 * 退默认值；未知 `type`/非对象 → null。
 */
fun parseKeyAnimationDef(obj: JsonObject?): KeyAnimationDef? {
    if (obj == null) return null
    return when (obj.jsonString("type")?.trim()?.lowercase()) {
        "scale" -> {
            val scale = obj.jsonFloat("scale") ?: return null
            KeyAnimationDef.Scale(
                scale = if (scale.isFinite()) scale.coerceIn(0.1f, 3.0f) else return null,
                pressDurationMs = obj.jsonInt("pressDuration")
                    ?.coerceIn(KeyAnimationSpec.MIN_DURATION_MS, KeyAnimationSpec.MAX_DURATION_MS)
                    ?: KeyAnimationSpec.DEFAULT_DURATION_MS,
                releaseDurationMs = obj.jsonInt("releaseDuration")
                    ?.coerceIn(KeyAnimationSpec.MIN_DURATION_MS, KeyAnimationSpec.MAX_DURATION_MS)
                    ?: KeyAnimationSpec.DEFAULT_DURATION_MS,
                autoReverse = obj.jsonBool("autoReverse") ?: true,
            )
        }
        "cartoon" -> {
            val images = obj.jsonStringList("images")?.filter { it.isNotBlank() && it.length <= 256 }?.take(32)
                ?.takeIf { it.isNotEmpty() } ?: return null
            KeyAnimationDef.Cartoon(
                images = images,
                fps = obj.jsonInt("fps")?.coerceIn(1, 60) ?: 12,
                targetScale = obj.jsonFloat("targetScale").clamped(0.1f..4f),
                zPosition = obj.jsonFloat("zPosition").clamped(-100f..100f),
            )
        }
        "physics" -> {
            val images = obj.jsonStringList("images")?.filter { it.isNotBlank() && it.length <= 256 }?.take(32)
                ?.takeIf { it.isNotEmpty() } ?: return null
            KeyAnimationDef.Physics(
                images = images,
                randomImage = obj.jsonBool("randomImage") ?: false,
                startX = obj.jsonFloat("startX").clamped(-2000f..2000f),
                startY = obj.jsonFloat("startY").clamped(-2000f..2000f),
                endX = obj.jsonFloat("endX").clamped(-2000f..2000f),
                endY = obj.jsonFloat("endY").clamped(-2000f..2000f),
                randomOffsetX = obj.jsonFloat("randomOffsetX").clamped(-500f..500f),
                randomOffsetY = obj.jsonFloat("randomOffsetY").clamped(-500f..500f),
                useOpacity = obj.jsonBool("useOpacity") ?: false,
                useRotation = obj.jsonBool("useRotation") ?: false,
                startAngleDeg = obj.jsonFloat("startAngle").clamped(-720f..720f),
                endAngleDeg = obj.jsonFloat("endAngle").clamped(-720f..720f),
                durationMs = obj.jsonInt("duration")?.coerceIn(50, 2000) ?: 300,
                positionUnit = parsePositionUnit(obj.jsonString("unit")),
            )
        }
        "transform" -> KeyAnimationDef.Transform(
            target = obj.jsonString("target")?.takeIf { it.isNotBlank() },
            trigger = when (obj.jsonString("trigger")?.trim()?.lowercase()) {
                "release" -> KeyAnimationTrigger.RELEASE
                else -> KeyAnimationTrigger.PRESS
            },
            durationMs = obj.jsonInt("duration")?.coerceIn(50, 3000)
                ?: KeyAnimationSpec.DEFAULT_DURATION_MS,
            delayMs = obj.jsonInt("delay")?.coerceIn(0, 5000) ?: 0,
            bezier = obj.jsonFloatList("bezier")?.takeIf { it.size == 4 && it.all { v -> v.isFinite() } }
                ?.map { it.coerceIn(-2f, 2f) },
            easing = when (obj.jsonString("easing")?.trim()?.lowercase()) {
                "linear" -> KeyAnimationEasing.LINEAR
                "easeout", "ease_out" -> KeyAnimationEasing.EASE_OUT
                "easeinout", "ease_in_out" -> KeyAnimationEasing.EASE_IN_OUT
                "overshoot" -> KeyAnimationEasing.OVERSHOOT
                else -> KeyAnimationEasing.EASE_OUT
            },
            repeatCount = obj.jsonInt("repeat")?.coerceIn(0, 100) ?: 0,
            autoReverse = obj.jsonBool("autoReverse") ?: true,
            restoreOnFinish = obj.jsonBool("restoreOnFinish") ?: true,
            holdUntilRelease = obj.jsonBool("holdUntilRelease") ?: false,
            releaseDurationMs = obj.jsonInt("releaseDuration")
                ?.coerceIn(KeyAnimationSpec.MIN_DURATION_MS, KeyAnimationSpec.MAX_DURATION_MS)
                ?: KeyAnimationSpec.DEFAULT_DURATION_MS,
            anchorX = obj.jsonFloat("anchorX").clamped(-2f..2f),
            anchorY = obj.jsonFloat("anchorY").clamped(-2f..2f),
            positionUnit = parsePositionUnit(obj.jsonString("unit")),
            detached = obj.jsonBool("detached") ?: false,
            endScale = obj.jsonFloat("endScale").clamped(0.1f..4f),
            endTranslationX = obj.jsonFloat("endTranslationX").clamped(-2000f..2000f),
            endTranslationY = obj.jsonFloat("endTranslationY").clamped(-2000f..2000f),
            endAlpha = obj.jsonFloat("endAlpha").clamped(0f..1f),
            endRotationDeg = obj.jsonFloat("endRotation").clamped(-720f..720f),
        )
        else -> null
    }
}

private fun parsePositionUnit(raw: String?): KeyAnimationPositionUnit =
    when (raw?.trim()?.lowercase()) {
        "fraction" -> KeyAnimationPositionUnit.FRACTION
        else -> KeyAnimationPositionUnit.DP
    }


/** 非有限值丢弃、有限值钳制到安全区间。 */
private fun Float?.clamped(range: ClosedFloatingPointRange<Float>): Float? =
    this?.takeIf { it.isFinite() }?.coerceIn(range.start, range.endInclusive)
