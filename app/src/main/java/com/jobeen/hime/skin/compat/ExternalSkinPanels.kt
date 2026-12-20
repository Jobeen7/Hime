// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.skin.model.*

/** Maps declared panel fields to Hime's existing candidate/preedit renderer. */
internal object ExternalSkinPanels {
    private fun LayoutImport.YamlNode?.map() = (this as? LayoutImport.MapNode)?.entries?.toMap().orEmpty()
    private fun LayoutImport.YamlNode?.text() = (this as? LayoutImport.Scalar)?.text
    private fun LayoutImport.YamlNode?.list() = (this as? LayoutImport.ListNode)?.items.orEmpty()
    private fun LayoutImport.YamlNode?.number(min: Float = 0f, max: Float = 96f): Float? =
        text()?.removeSuffix("pt")?.toFloatOrNull()?.takeIf { it.isFinite() && it in min..max }

    fun parse(doc: Map<String, LayoutImport.YamlNode>, issue: (String) -> Unit): ExternalPanelStyle? {
        fun resolve(node: LayoutImport.YamlNode?) = node.text()?.let { doc[it].map() } ?: node.map()
        fun color(node: LayoutImport.YamlNode?) = ExternalSkinPackConverter.parseColor(node.text())
        fun insets(node: LayoutImport.YamlNode?): AreaInsets {
            val m = node.map()
            return AreaInsets(m["left"].number() ?: 0f, m["top"].number() ?: 0f,
                m["right"].number() ?: 0f, m["bottom"].number() ?: 0f)
        }
        fun background(node: LayoutImport.YamlNode?): Int? {
            val m = resolve(node)
            if (m.isEmpty()) return null
            if (m["buttonStyleType"].text() !in setOf(null, "geometry")) {
                issue("候选/预编辑区域图片背景尚未映射，使用主题背景")
            }
            return color(m["normalColor"])
        }
        fun area(name: String): CandidateAreaStyleSpec? {
            val m = resolve(doc[name]); if (m.isEmpty()) return null
            return CandidateAreaStyleSpec(
                insets = insets(m["insets"]), background = background(m["backgroundStyle"]),
                pillPadDp = m["pillPadDp"].number(), pillGapDp = m["pillGapDp"].number(),
                cellPadDp = m["cellPadDp"].number(), minWordSpaceDp = m["minWordSpaceDp"].number(),
                minRowHeightDp = m["minRowHeightDp"].number(1f),
                dividerVisible = m["dividerVisible"].text()?.toBooleanStrictOrNull(),
            )
        }
        fun candidateText(type: String): ExternalCandidateTextStyle? {
            val collection = doc.values.map { it.map() }.firstOrNull { it["type"].text() == type }
            val m = resolve(collection?.get("candidateStyle"))
                .ifEmpty { resolve(doc[if (type == "horizontalCandidates") "horizontalCandidateStyle" else "verticalCandidateStyle"]) }
            if (m.isEmpty()) return null
            if (type == "verticalCandidates") {
                val ignored = m.keys.intersect(setOf("indexColor", "commentColor", "preferredIndexColor",
                    "preferredCommentColor", "indexFontSize", "commentFontSize"))
                if (ignored.isNotEmpty()) issue("竖向候选网格仅绘制主文字，序号/注释样式未生效: ${ignored.sorted().joinToString()}")
            }
            return ExternalCandidateTextStyle(
                color(m["textColor"]), color(m["indexColor"]), color(m["commentColor"]),
                color(m["preferredTextColor"]), color(m["preferredIndexColor"]),
                color(m["preferredCommentColor"]), color(m["preferredBackgroundColor"]),
                color(m["highlightBackgroundColor"]), m["textFontSize"].number(4f),
                m["indexFontSize"].number(4f), m["commentFontSize"].number(4f),
            )
        }
        val p = resolve(doc["preeditStyle"])
        val preedit = p.takeIf { it.isNotEmpty() || doc["preeditHeight"] != null }?.let {
            val fg = resolve(it["foregroundStyle"])
            val bg = resolve(it["backgroundStyle"])
            val padding = insets(it["insets"])
            PreeditStyleSpec(
                heightDp = doc["preeditHeight"].number(4f, 128f) ?: it["heightDp"].number(4f, 128f),
                cornerRadiusDp = bg["cornerRadius"].number(), paddingDp = it["insets"].map()["left"].number(),
                fontSizeDp = fg["fontSize"].number(4f), textColor = color(fg["normalColor"]),
                background = background(it["backgroundStyle"]), insets = padding,
            )
        }
        fun cells(node: LayoutImport.YamlNode?, depth: Int = 0): List<String> {
            if (node == null || depth > 32) return emptyList()
            if (node is LayoutImport.ListNode) return node.items.flatMap { cells(it, depth + 1) }
            val m = node.map()
            if (m.isEmpty()) return emptyList()
            m["Cell"].text()?.let { return listOf(it) }
            return listOf("HStack", "VStack").flatMap { key -> cells(m[key].map()["subviews"], depth + 1) }
        }
        val hCells = cells(doc["horizontalCandidatesLayout"])
        fun shortcut(node: LayoutImport.YamlNode?): String? {
            val a = node.map()
            return a["shortcut"].text() ?: a["shortcutCommand"].text() ?: node.text()
        }
        val expandLeft = hCells.firstOrNull()?.let { name ->
            doc[name].map()["type"].text() != "horizontalCandidates" &&
                shortcut(doc[name].map()["action"]) in setOf("expandCandidates", "#toggleCandidates", "#candidatesBarStateToggle")
        } ?: false
        val bottomActions = cells(doc["verticalCandidatesLayout"])
            .map { shortcut(doc[it].map()["action"]) }.toSet()
        val bottom = VerticalBottomRowSpec(
            pageUp = "#verticalCandidatesPageUp" in bottomActions,
            pageDown = "#verticalCandidatesPageDown" in bottomActions,
            returnOrCollapse = bottomActions.any { it in setOf("#candidatesBarStateToggle", "#toggleCandidates", "expandCandidates") },
            backspace = "backspace" in bottomActions,
            order = bottomActions.mapNotNull {
                when (it) {
                    "#verticalCandidatesPageUp" -> VerticalBottomRowAction.PAGE_UP
                    "#verticalCandidatesPageDown" -> VerticalBottomRowAction.PAGE_DOWN
                    "#candidatesBarStateToggle", "#toggleCandidates", "expandCandidates" -> VerticalBottomRowAction.RETURN_OR_COLLAPSE
                    "backspace" -> VerticalBottomRowAction.BACKSPACE
                    else -> null
                }
            },
        ).takeIf { it.hasAny }

        var toolbarIds: List<String>? = null
        var toolbarSlots: List<ToolbarSlot>? = null
        var menuAction = MenuAction.MENU
        if (doc["toolbarLayout"] != null) {
            // Hime has one horizontal toolbar. Do not silently flatten several rows.
            val roots = doc["toolbarLayout"].list()
            val root = roots.singleOrNull().map()
            if (root["HStack"] == null || root["VStack"] != null ||
                root["HStack"].map()["subviews"].list().any { it.map()["Cell"].text() == null }) {
                issue("多行或嵌套工具栏布局尚未映射，使用 Hime 工具栏")
            } else {
                val ids = mutableListOf<String>()
                val slots = mutableListOf<ToolbarSlot>()
                fun center(id: String) {
                    if (slots.lastOrNull() != ToolbarSlot.CENTER) slots += ToolbarSlot.CENTER
                    ids += id
                }
                fun action(node: LayoutImport.YamlNode?) {
                    val m = node.map()
                    val raw = shortcut(node)
                    when {
                        raw == "#keyboardMenu" || m["floatKeyboardType"].text() == "panel" ||
                            m["keyboardType"].text() == "panel" -> {
                            slots += ToolbarSlot.MENU
                            if (raw != "#keyboardMenu") menuAction = MenuAction.PANEL
                        }
                        raw == "dismissKeyboard" -> slots += ToolbarSlot.CLOSE
                        raw in setOf(null, "none") && m.isEmpty() -> Unit
                        m["keyboardType"].text() in setOf("symbolic", "symbolics") -> center("symbol")
                        m["keyboardType"].text() in setOf("emoji", "emojis", "kaomoji") -> center("emoji")
                        else -> {
                            val id = when (raw) {
                                "#copy" -> "copy"
                                "#paste" -> "paste"
                                "#selectText" -> "select_all"
                                "#showPasteboardView" -> "clipboard"
                                "#showPhraseView" -> "phrases"
                                "#undo" -> "undo"
                                "#redo" -> "redo"
                                "#简繁切换" -> "traditional_chinese"
                                "#toggleCommandView", "#toggleScriptView" -> "command_panel"
                                "#RimeSwitcher", "#方案切换" -> "schema_settings"
                                "#keyboardPerformance" -> "performance"
                                "#cut" -> "cut"
                                "switchRimeSchema" -> "schema_settings"
                                "#toggleSplitState", "#toggleSplitKeyboard" -> "toggle_split"
                                "#toggleFloatingKeyboard", "toggleFloatingKeyboard" -> "toggle_floating"
                                else -> null
                            }
                            if (id == null) issue("工具栏动作尚未映射: ${raw ?: m.keys.joinToString()}") else center(id)
                        }
                    }
                }
                for (name in cells(doc["toolbarLayout"])) {
                    val cell = doc[name].map()
                    // horizontalSymbols cells name their data source; the
                    // entries live in a top-level list under that name.
                    val data = cell["dataSource"].list().ifEmpty {
                        cell["dataSource"].text()?.let { doc[it].list() }.orEmpty()
                    }
                    if (data.isNotEmpty()) data.forEach { action(it.map()["action"]) }
                    else action(cell["action"])
                }
                if (slots.distinct().size != slots.size) {
                    issue("重复固定槽工具栏尚未映射，使用 Hime 工具栏")
                    menuAction = MenuAction.MENU
                } else {
                    if (ids.size > 9) issue("工具栏超过 9 项，仅保留前 9 项")
                    toolbarIds = ids.take(9)
                    toolbarSlots = slots.ifEmpty { listOf(ToolbarSlot.CENTER) }
                }
            }
        }
        val horizontal = area("horizontalCandidatesStyle")
        val vertical = area("verticalCandidatesStyle")
        val hText = candidateText("horizontalCandidates")
        val vText = candidateText("verticalCandidates")
        val vCollection = doc.values.map { it.map() }.firstOrNull { it["type"].text() == "verticalCandidates" }.orEmpty()
        fun count(name: String, max: Int) = vCollection[name].text()?.toIntOrNull()?.takeIf { it in 1..max }
        val maxRows = count("maxRows", 16)
        val maxColumns = count("maxColumns", 16)
        val keyboardStyle = resolve(doc["keyboardStyle"])
        val outer = keyboardStyle["insets"].takeIf { it.map().isNotEmpty() }?.let { insets(it) }
        val scaleMap = doc["floatTargetScale"].map()
        val scaleNum = doc["floatTargetScale"].number(0.1f, 1f)
        val floatingScaleX = scaleNum ?: scaleMap["x"].number(0.1f, 1f)
        val floatingScaleY = scaleNum ?: scaleMap["y"].number(0.1f, 1f)
        val floatingAlpha = doc["floatKeyboardAlpha"].number(0.1f, 1f)
        val floatingLocked = (doc["floatKeyboardLocked"].text() ?: doc["floatKeyboardLockedState"].text())?.toBooleanStrictOrNull()
        return ExternalPanelStyle(preedit, horizontal, vertical, hText, vText, expandLeft,
            bottom, toolbarIds, toolbarSlots, menuAction, maxRows, maxColumns,
            outerInsets = outer, floatingScaleX = floatingScaleX,
            floatingScaleY = floatingScaleY, floatingAlpha = floatingAlpha,
            floatingLocked = floatingLocked)
            .takeIf { preedit != null || horizontal != null || vertical != null || hText != null || vText != null || expandLeft || bottom != null || toolbarIds != null || maxRows != null || maxColumns != null || outer != null || floatingScaleX != null || floatingAlpha != null || floatingLocked != null }
    }
}
