// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.icon

import com.jobeen.hime.skin.compat.cskin.CskinStyleDef
import com.jobeen.hime.skin.engine.CleanSkinEngine

/**
 * Standalone icon name -> Material Symbols glyph mapper for Cskin skins.
 *
 * Completely decoupled from any legacy pack converter so the Cskin rendering
 * pipeline has zero dependency on `ExternalSkinPackConverter`.
 */
object CskinIconGlyphMapper {

    private val SYMBOL_ALIASES: Map<String, String> = mapOf(
        "delete.left" to "backspace",
        "delete.left.fill" to "backspace",
        "delete.backward" to "backspace",
        "delete.backward.fill" to "backspace",
        "backspace" to "backspace",
        "shift" to "keyboard_capslock",
        "shift.fill" to "keyboard_capslock",
        "capslock" to "keyboard_capslock",
        "capslock.fill" to "keyboard_capslock",
        "return" to "keyboard_return",
        "return.left" to "keyboard_return",
        "arrow.turn.down.left" to "keyboard_return",
        "space" to "space_bar",
        "globe" to "language",
        "keyboard.chevron.compact.down" to "keyboard_hide",
        "keyboard.chevron.compact.down.fill" to "keyboard_hide",
        "chevron.down" to "expand_more",
        "chevron.up" to "expand_less",
        "chevron.left" to "chevron_left",
        "chevron.right" to "chevron_right",
        "gear" to "settings",
        "gearshape" to "settings",
        "gearshape.fill" to "settings",
        "settings" to "settings",
        "face.smiling" to "sentiment_satisfied",
        "face.smiling.inverse" to "sentiment_satisfied",
        "emoji" to "sentiment_satisfied",
        "mic" to "mic",
        "mic.fill" to "mic",
        "doc.on.clipboard" to "content_paste",
        "clipboard" to "content_paste",
        "paste" to "content_paste",
        "doc.on.doc" to "content_copy",
        "copy" to "content_copy",
        "magnifyingglass" to "search",
        "search" to "search",
        "xmark" to "close",
        "xmark.circle.fill" to "cancel",
        "checkmark" to "check",
        "plus" to "add",
        "minus" to "remove",
        "arrow.left" to "arrow_back",
        "arrow_back" to "arrow_back",
        "arrow.backward" to "arrow_back",
        "arrow.right" to "arrow_forward",
        "arrow.up" to "arrow_upward",
        "arrow.down" to "arrow_downward",
        "arrow.left.arrow.right" to "swap_horiz",
        "arrow.uturn.backward" to "undo",
        "arrow.uturn.forward" to "redo",
        "trash" to "delete",
        "trash.fill" to "delete",
        "square.grid.2x2" to "grid_view",
        "square.grid.2x2.fill" to "grid_view",
        "rectangle.split.2x1" to "vertical_split",
        "hand.draw" to "draw",
        "number" to "tag",
        "character.textbox" to "text_fields",
        "textformat" to "title",
        "text.cursor" to "edit",
        "sparkles" to "auto_awesome",
        "heart" to "favorite",
        "heart.fill" to "favorite",
        "star" to "star",
        "star.fill" to "star",
        "ellipsis" to "more_horiz",
        "line.3.horizontal" to "menu",
        "house" to "home",
        "folder" to "folder",
        "terminal" to "terminal",
        "hexagon" to "hexagon",
        "switch.2" to "tune",
        "slider.horizontal.3" to "tune",
        "keyboard" to "keyboard",
        "keyboard.onehanded.left" to "keyboard_arrow_left",
        "keyboard.onehanded.right" to "keyboard_arrow_right",
    )

    fun mapSystemImageName(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val normalized = raw.trim().lowercase()
        return SYMBOL_ALIASES[normalized] ?: normalized.replace('.', '_')
    }

    fun glyphFor(style: CskinStyleDef): String? {
        val raw = style.androidSystemImage ?: style.iosSystemImage ?: return null
        val mapped = mapSystemImageName(raw) ?: return null
        // 子集字体无 hexagon 等形状：经引擎映射表回落已知字形，禁英文叠画。
        return MaterialSymbols.glyphFor(mapped)
            ?: CleanSkinEngine.mapSystemImage(raw)?.let { MaterialSymbols.glyphFor(it) }
            ?: MaterialSymbols.glyphFor(raw)
    }

    /** Recognizes the 7 toolbar vector icon shapes rendered directly on Canvas. */
    fun toolbarIconKind(style: CskinStyleDef): String? {
        val raw = (style.androidSystemImage ?: style.iosSystemImage ?: style.name)
            .lowercase()
        return when {
            raw.contains("hexagon") || raw.contains("panel") || raw.contains("menu") -> "hexagon"
            raw.contains("number") || raw.contains("hash") || raw.contains("symbol") -> "hash"
            raw.contains("switch") || raw.contains("toggle") || raw.contains("slider") -> "toggle"
            raw.contains("terminal") || raw.contains("script") || raw.contains("command") -> "terminal"
            raw.contains("heart") || raw.contains("phrase") || raw.contains("favorite") -> "heart"
            raw.contains("clipboard") || raw.contains("paste") || raw.contains("search") -> "clipboardSearch"
            raw.contains("chevron.down") || raw.contains("dismiss") || raw.contains("keyboard_hide") || raw.contains("keyboard_arrow_down") || raw.contains("expand_more") -> "chevronDown"
            else -> null
        }
    }
}
