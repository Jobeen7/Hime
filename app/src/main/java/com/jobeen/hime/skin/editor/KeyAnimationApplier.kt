// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.model.KeyAnimationDef
import com.jobeen.hime.skin.model.KeyAnimationSpec
import com.jobeen.hime.skin.model.SkinStyle

/**
 * 按键动效行装配（SK-N2 接线，纯函数，可 JVM 单测）：
 * 把快照 [SkinStyle] 里的主题级动效规格与动效表，解到行结构上
 * 每个键的外观槽位（`skinKeyAnimation` / `skinAnimations`），
 * KeyView 按既有读分支渲染（见 KeyView.kt:527,531,558,918-1103
 * 与 :1130），本文件不碰视图、不碰解码。
 *
 * 优先级（决定书 SK-N2）：Spec 是主题级默认，Def 是逐键覆写。
 * - Spec：全部键取 [SkinStyle.keyAnimation]；空格键取
 *   [SkinStyle.spaceAnimation]（出现即整体取代通用规格，含
 *   enabled=false 的显式关闭）；`enabled=false` 或
 *   [animationsEnabled] 为 false 时写 null（KeyView 读分支不判
 *   enabled，装配期即是门控）。
 * - Def：键的 `skinStyleRef` 指样式名，该样式的 `animations`
 *   名单经 [SkinStyle.animations] 表解析为定义列表；查无名丢弃，
 *   空名单写 null。渲染侧 Def.Scale 优先于 Spec（KeyView 先判
 *   Transform/Scale 定义，无定义才走 Spec），装配两侧都写、不互斥。
 *
 * 性能门控：[animationsEnabled] 是装配期总开关。`Degradation`
 * 内存降级类型目前不存在（仅 KeyAnimation.kt 头注提及），无现成
 * 降级信号可接；调用方现传默认 true，待降级信号落地后在此参数
 * 上接线——装配本身不因动效加常驻开销（breathe/marquee 类常驻
 * 循环动画不在本次接线范围）。
 *
 * 无事时返回同一行结构引用（零开销；与 KeyFaceImageResolver 同口径）。
 * 出厂外观永不原地修改：写槽时经 [KeyPatchApplier.copyAppearance]
 * 复制外观、重建 KeyDef（与 KeyPatchApplier 同款做法）。
 */
object KeyAnimationApplier {

    /** 对一整份行结构解动效；无任何动效声明时原样返回同一对象。 */
    fun applyToRows(
        rows: List<List<KeyDef>>,
        style: SkinStyle,
        animationsEnabled: Boolean = true,
    ): List<List<KeyDef>> {
        if (style.keyAnimation == null && style.spaceAnimation == null &&
            style.animations.isEmpty()
        ) {
            return rows
        }
        var changed = false
        val out = rows.map { row ->
            row.map { def ->
                val resolved = resolveOne(def, style, animationsEnabled)
                if (resolved !== def) changed = true
                resolved
            }
        }
        return if (changed) out else rows
    }

    private fun resolveOne(
        def: KeyDef,
        style: SkinStyle,
        animationsEnabled: Boolean,
    ): KeyDef {
        val appearance = def.appearance
        val nextSpec = resolveSpec(def, style, animationsEnabled)
        val nextDefs = resolveDefs(def, style)
        if (nextSpec == appearance.skinKeyAnimation &&
            nextDefs == appearance.skinAnimations
        ) {
            return def
        }
        val copy = KeyPatchApplier.copyAppearance(appearance)
        copy.skinKeyAnimation = nextSpec
        copy.skinAnimations = nextDefs
        return KeyDef(copy, def.behaviors, def.popups, def.id)
            .also { it.copyDefVarsFrom(def) }
    }

    /** 主题级规格：空格键取空格专属规格（无则通用规格）；未启用写 null。 */
    private fun resolveSpec(
        def: KeyDef,
        style: SkinStyle,
        animationsEnabled: Boolean,
    ): KeyAnimationSpec? {
        if (!animationsEnabled) return null
        val spec = if (isSpaceKey(def)) {
            style.spaceAnimation ?: style.keyAnimation
        } else {
            style.keyAnimation
        }
        if (spec == null || !spec.enabled) return null
        return spec
    }

    /** 逐键定义：样式名单经动效表解析；查无名丢弃，空名单写 null。 */
    private fun resolveDefs(
        def: KeyDef,
        style: SkinStyle,
    ): List<KeyAnimationDef>? {
        if (style.animations.isEmpty()) return null
        val names = def.skinStyleRef?.let { style.keyStyles[it] }?.animations
            ?: return null
        val resolved = names.mapNotNull { style.animations[it] }
        return resolved.ifEmpty { null }
    }

    /**
     * 空格键判定：登记 id 以 `_SPACE` 结尾（出厂 T9/T14/T15/T17/T18/
     * NUM/KEY_* 全系），或按压行为是 [KeyboardAction.SpaceAction]
     *（自创布局键无登记 id 时的后备；LayoutKeyDefBuilder 对 space
     * 动作即产 SpaceAction）。
     */
    internal fun isSpaceKey(def: KeyDef): Boolean {
        if (def.id?.endsWith("_SPACE") == true) return true
        return def.behaviors.any {
            it is KeyDef.Behavior.Press && it.action is KeyboardAction.SpaceAction
        }
    }
}
