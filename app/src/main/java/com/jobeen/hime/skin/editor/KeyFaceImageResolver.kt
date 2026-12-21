// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.model.SkinImageRef
import com.jobeen.hime.skin.model.SkinStyle

/**
 * 逐键点九贴图行装配（§3.2-6，纯函数，可 JVM 单测）：
 * 把快照 `keyStyles` 表里单键样式的四态贴图引用，解到行结构上
 * 每个键的既有精灵图槽位（`skinFaceSpriteRef` /
 * `skinPressedFaceSpriteRef`），KeyView 面层按既有口径渲染
 * （精灵图裁剪 + 九宫格，解码失败回落颜色键面），本文件不碰
 * 视图、不碰解码。
 *
 * - 寻址：键的 `skinStyleRef` 指样式名；无引用/查无样式时原样返回
 *   同一 KeyDef（不复制、不写槽）。
 * - 连通：左/右连通 = 行内紧邻键的样式亦含任意贴图（有图才有缝
 *   可接；邻键纯颜色面时用常态图）。左右皆连时左连胜出（选型口径
 *   见 [SkinStyle.KeyFaceStyle.imageFor]）。
 * - 按压槽：只在按压选型与常态选型不同时写；相同时留空，KeyView
 *   按压时沿用常态面层（同一张图，不重复解码）。
 * - 无事时返回同一行结构引用（零开销；与 patchedKeyDefs 同口径）。
 * - 出厂外观永不原地修改：写槽时经 [KeyPatchApplier.copyAppearance]
 *   复制外观、重建 KeyDef（与 KeyPatchApplier 同款做法）。
 */
object KeyFaceImageResolver {

    /** 对一整份行结构解逐键贴图；keyStyles 为空时原样返回同一对象。 */
    fun applyToRows(
        rows: List<List<KeyDef>>,
        keyStyles: Map<String, SkinStyle.KeyFaceStyle>,
    ): List<List<KeyDef>> {
        if (keyStyles.isEmpty()) return rows
        var changed = false
        val out = rows.map { row ->
            row.mapIndexed { index, def ->
                val resolved = resolveOne(def, row, index, keyStyles)
                if (resolved !== def) changed = true
                resolved
            }
        }
        return if (changed) out else rows
    }

    private fun resolveOne(
        def: KeyDef,
        row: List<KeyDef>,
        index: Int,
        keyStyles: Map<String, SkinStyle.KeyFaceStyle>,
    ): KeyDef {
        val faceStyle = def.skinStyleRef?.let { keyStyles[it] } ?: return def
        val leftConnected = index > 0 && row[index - 1].hasFaceImage(keyStyles)
        val rightConnected = index < row.lastIndex && row[index + 1].hasFaceImage(keyStyles)
        val face = faceStyle.imageFor(
            pressed = false,
            leftConnected = leftConnected,
            rightConnected = rightConnected,
        )
        val pressed = faceStyle.imageFor(
            pressed = true,
            leftConnected = leftConnected,
            rightConnected = rightConnected,
        )
        val appearance = def.appearance
        val nextFace: SkinImageRef? = face ?: appearance.skinFaceSpriteRef
        val nextMode = if (face != null) faceStyle.imageContentModeFor(pressed = false)
            ?: appearance.skinFaceContentMode else appearance.skinFaceContentMode
        val pressedMode = faceStyle.imageContentModeFor(pressed = true)
        // 按压选型与常态选型相同时不另写按压槽（KeyView 沿用常态面层）。
        val nextPressed: SkinImageRef? =
            if (pressed != null && (pressed != face || pressedMode != nextMode)) pressed
            else appearance.skinPressedFaceSpriteRef
        val nextPressedMode = if (nextPressed != null && pressed != null) pressedMode
            ?: appearance.skinPressedFaceContentMode else appearance.skinPressedFaceContentMode
        if (nextFace == appearance.skinFaceSpriteRef &&
            nextPressed == appearance.skinPressedFaceSpriteRef &&
            nextMode == appearance.skinFaceContentMode &&
            nextPressedMode == appearance.skinPressedFaceContentMode
        ) {
            return def
        }
        val copy = KeyPatchApplier.copyAppearance(appearance)
        copy.skinFaceSpriteRef = nextFace
        copy.skinPressedFaceSpriteRef = nextPressed
        copy.skinFaceContentMode = nextMode
        copy.skinPressedFaceContentMode = nextPressedMode
        return KeyDef(copy, def.behaviors, def.popups, def.id).also { it.copyDefVarsFrom(def) }
    }

    /** 邻键样式含任意贴图（连通判定用；查无样式/无引用 = 无图）。 */
    private fun KeyDef.hasFaceImage(keyStyles: Map<String, SkinStyle.KeyFaceStyle>): Boolean =
        skinStyleRef?.let { keyStyles[it] }?.hasAnyImage() ?: false

}
