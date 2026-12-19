// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.appearance

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.model.SkinStyle

/**
 * 外观样式 -> 键盘配色的映射（纯函数，可 JVM 单测）。
 *
 * 角色映射（外观 JSON 的 10 角色 -> ColorScheme 字段；未在样式里出现的
 * 角色保留基线值，不抛错）：
 * - panel -> 底板 background / 候选栏底 / 工具栏底
 * - key -> 普通键底 / 悬浮条底
 * - control -> 功能键底
 * - accent -> 强调键底 / 工具栏激活色
 * - text -> 键文字 / 工具栏文字 / 候选文字 / 悬浮条主文字
 * - secondaryText -> 次要文字 / 候选序号 / 悬浮条次文字
 * - accentText -> 强调键文字
 * - pressed -> 键按压 / 工具栏按压
 * - selected -> 首选候选底（高亮候选的底色，最接近“选中”语义的字段）
 *   E1 m6：specialKeyPressed 改取 pressed（selected 是淡彩 tint，
 *   作按压色极淡）；accentKeyPressed 故意不映射（强调键按压无外观
 *   角色，保留基线值，不借用 pressed / selected 拼一个近似值；
 *   改动此处前须先确认强调键按压色的产品口径）。
 * - border -> 三档键描边；仅当 keycap.borderWidth > 0 时上色，否则透明
 *   （与内置主题 2026-11-05 去描边口径一致）
 * - keycap.cornerRadius -> 圆角（分层优先级：外观指定值 > 用户全局设置，
 *   故本映射在 KeyboardColors.resolve() 的用户值之后应用）
 * - spacing 不映射：外观 JSON 的 visualInset 是键内留白，与键盘键距
 *   （keyHMargin/keyVMargin）语义不同，映射会改键距——留给编辑器
 *   后续按同一口径处理。
 *
 * m21 同步注：三处手写映射之一，另两处见 SkinColorRoles.roleMapToScheme
 * 与 KeyboardColors.applySnapshotColors——改任一处时同步核对另外两处。
 */
object AppearanceStyleMapping {

    fun applyToScheme(
        base: KeyboardColors.ColorScheme,
        style: SkinStyle,
        dark: Boolean,
    ): KeyboardColors.ColorScheme {
        val colors = style.colorsFor(dark)
        fun role(name: String): Int? = colors[name]?.let { SkinStyle.parseHex(it) }
        val panel = base.panel
        val pinner = base.pinner
        val borderStroke = if ((style.keycap.borderWidth ?: 0.0) > 0.0) {
            role("border") ?: 0x00000000
        } else {
            0x00000000
        }
        return base.copy(
            background = role("panel") ?: base.background,
            keyBackground = role("key") ?: base.keyBackground,
            specialKeyBackground = role("control") ?: base.specialKeyBackground,
            accentKeyBackground = role("accent") ?: base.accentKeyBackground,
            keyText = role("text") ?: base.keyText,
            specialKeyText = role("secondaryText") ?: base.specialKeyText,
            accentKeyText = role("accentText") ?: base.accentKeyText,
            altText = role("secondaryText") ?: base.altText,
            keyPressed = role("pressed") ?: base.keyPressed,
            // m6：一 role 两义拆开——"selected" 只作首选底（preferredBackground，
            // 预设里是淡彩 tint，作按压色极淡）；功能键按压改取 "pressed"
            //（与普通键按压同口径，按压反馈本来就该与键按压一致）。
            specialKeyPressed = role("pressed") ?: base.specialKeyPressed,
            keyBorderStroke = borderStroke,
            specialKeyBorderStroke = borderStroke,
            accentKeyBorderStroke = borderStroke,
            cornerRadius = style.keycap.cornerRadius?.toFloat() ?: base.cornerRadius,
            candidateTextSizeSp = style.typography.candidateSize?.toFloat()?.coerceIn(8f, 28f)
                ?: base.candidateTextSizeSp,
            panel = panel.copy(
                background = role("panel") ?: panel.background,
                toolbarText = role("text") ?: panel.toolbarText,
                toolbarActived = role("accent") ?: panel.toolbarActived,
                toolbarIcon = role("secondaryText") ?: panel.toolbarIcon,
                candidateBackground = role("panel") ?: panel.candidateBackground,
                candidateText = role("text") ?: panel.candidateText,
                candidateIndex = role("secondaryText") ?: panel.candidateIndex,
                toolbarPressed = role("pressed") ?: panel.toolbarPressed,
                preferredBackground = role("selected") ?: panel.preferredBackground,
                candidateBarUsesNinePatch = style.candidateBarUsesNinePatch
                    ?: panel.candidateBarUsesNinePatch,
                floatingCandidatesUseNinePatch = style.floatingCandidatesUseNinePatch
                    ?: panel.floatingCandidatesUseNinePatch,
                candidateSurfaceImageAsset = style.candidateSurfaceImage
                    ?: panel.candidateSurfaceImageAsset,
                floatingSurfaceImageAsset = style.floatingSurfaceImage
                    ?: panel.floatingSurfaceImageAsset,
            ),
            pinner = pinner.copy(
                background = role("key") ?: pinner.background,
                textColor = role("text") ?: pinner.textColor,
                secondaryTextColor = role("secondaryText") ?: pinner.secondaryTextColor,
            ),
        )
    }
}
