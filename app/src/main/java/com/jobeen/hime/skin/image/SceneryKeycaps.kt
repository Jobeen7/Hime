// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.image

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.editor.KeyPatchApplier

/**
 * 风景包逐键键帽消费（来源仓 A 风景整套：每套 26 字母键帽 +
 * 空格/退格/回车/换档/模式/逗号/句号，素材供给见 [SceneryPack]）。
 *
 * 生效主题背景图是风景底图（`scenery/<slug>.png`）时，建键前把
 * 对应套的逐键键帽资产 id 写进键面图片槽
 * （`Appearance.skinImageAssetId`），KeyView 既有面层经
 * SkinImageStore 异步解码绘制（首次取图懒安装整套素材），解码
 * 失败回落颜色键面。非风景主题原样返回同一行结构（零开销）；
 * 已有逐键贴图（皮肤覆写/单键补丁）的键不覆盖，用户贴图优先。
 * 出厂外观永不原地修改：写槽走复制外观 + 重建 KeyDef。
 */
object SceneryKeycaps {

    /** 背景图资产 id → 风景套；非风景底图返回 null。 */
    fun familyForBackground(backgroundAssetId: String?): SceneryPack.Family? {
        val id = backgroundAssetId ?: return null
        val slug = SceneryBackgrounds.ALL.firstOrNull { it.assetId == id }?.id
            ?: return null
        return SceneryPack.familyBySlug(slug)
    }

    /** 一键的键帽素材名；无对应素材（数字/符号/布局切换等）返回 null。 */
    fun materialNameFor(def: KeyDef): String? {
        val action = def.behaviors
            .filterIsInstance<KeyDef.Behavior.Press>()
            .firstOrNull()?.action
        when (action) {
            // 窄空格（数字面右栏 miniSpace）不贴宽空格键帽图，否则图错位压邻键。
            is KeyboardAction.SpaceAction ->
                return if (def.appearance.percentWidth >= 0.3f) "space.png" else null
            is KeyboardAction.BackspaceAction -> return "delete.png"
            is KeyboardAction.ReturnAction -> return "enter.png"
            is KeyboardAction.CapsAction,
            is KeyboardAction.MomentaryShiftAction -> return "shift.png"
            is KeyboardAction.LangSwitchAction,
            is KeyboardAction.ToggleAsciiModeAction,
            // 中/英键（RotateSchema）与 ?123 布局切换同为模式键：
            // 无键帽时底行只剩深色块，与整盘键帽不一致（真机残口）。
            is KeyboardAction.RotateSchema,
            is KeyboardAction.ResumeAction,
            is KeyboardAction.ClearAction,
            -> return "mode.png"
            is KeyboardAction.LayoutSwitchAction -> return when (action.target) {
                // !?# 进符号面：句号键帽；?123 进数字面：模式键帽。
                "Symbol" -> "period.png"
                else -> "mode.png"
            }
            is KeyboardAction.KeySequenceAction -> when (action.sequence) {
                ",", "，" -> return "comma.png"
                ".", "。" -> return "period.png"
                else -> Unit
            }
            is KeyboardAction.CommitAction -> when (action.text) {
                ",", "，" -> return "comma.png"
                ".", "。" -> return "period.png"
                else -> Unit
            }
            else -> Unit
        }
        val label = (def.appearance as? KeyDef.Appearance.Text)
            ?.displayText?.trim().orEmpty()
        if (label.length == 1) {
            val c = label[0].lowercaseChar()
            if (c in 'a'..'z') return "$c.png"
            if (label == "," || label == "，") return "comma.png"
            if (label == "." || label == "。") return "period.png"
        }
        return null
    }

    /**
     * 对一整份行结构写风景键帽；非风景背景或无一键命中时原样
     * 返回同一对象。
     */
    fun applyToRows(
        rows: List<List<KeyDef>>,
        backgroundAssetId: String?,
    ): List<List<KeyDef>> {
        val family = familyForBackground(backgroundAssetId) ?: return rows
        var changed = false
        val out = rows.map { row ->
            row.map { def ->
                val material = materialNameFor(def)
                if (material == null ||
                    def.appearance.skinImageAssetId != null ||
                    def.appearance.skinFaceSpriteRef != null
                ) {
                    def
                } else {
                    changed = true
                    val copy = KeyPatchApplier.copyAppearance(def.appearance)
                    copy.skinImageAssetId =
                        SceneryPack.materialAssetId(family, material)
                    KeyDef(copy, def.behaviors, def.popups, def.id)
                        .also { it.copyDefVarsFrom(def) }
                }
            }
        }
        return if (changed) out else rows
    }
}
