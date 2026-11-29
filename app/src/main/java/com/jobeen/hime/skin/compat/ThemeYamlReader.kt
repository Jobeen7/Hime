// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

/**
 * YAML 主题子集解析（A2 真解析子集）：两空格缩进 key: value / "- label" /
 * 九宫格 keys 子集 + 标量锚点 `&name` / 别名 `*name`。
 * 真 来源仓-A 主题完整 YAML（含嵌套 map 流/块标量/kaml 全部特性）仍未全等；
 * 来源仓-D 形状直接报不支持，不得冒充免转换。登记表保持 OFFLINE。
 */
object ThemeYamlReader {

    fun parse(yamlText: String, fallbackId: String): CompatLayout? {
        if (yamlText.isBlank()) return null
        val lines = yamlText.lines().map { it.removeSuffix("\r") }
        val anchors = mutableMapOf<String, String>()
        var name: String? = null
        var backgroundPath: String? = null
        var accent: String? = null
        val rows = mutableListOf<List<CompatKey>>()
        var currentRow = mutableListOf<CompatKey>()
        var inKeys = false
        var inNineGrid = false

        fun resolve(raw: String): String {
            var v = stripQuotes(raw.substringAfter(":", "").trim())
            // 单行锚点：&name [value]
            if (v.startsWith("&")) {
                val rest = v.substring(1).trim()
                val parts = rest.split(Regex("\\s+"), limit = 2)
                val aname = parts.firstOrNull().orEmpty()
                v = if (parts.size > 1) stripQuotes(parts[1].trim()) else ""
                if (aname.isNotEmpty()) anchors[aname] = v
                return v
            }
            // 别名：*name
            if (v.startsWith("*")) {
                val aname = v.substring(1).trim().split(Regex("\\s+")).firstOrNull().orEmpty()
                return anchors[aname].orEmpty()
            }
            // 值本身带锚点尾巴形如 "val &name"（极简兼容）
            return v
        }

        fun flushRow() {
            if (currentRow.isNotEmpty()) {
                rows.add(currentRow.toList())
                currentRow = mutableListOf()
            }
        }

        for (raw in lines) {
            val line = raw.trimEnd()
            if (line.isBlank() || line.trimStart().startsWith("#")) continue
            val indent = line.length - line.trimStart().length
            val content = line.trim()
            val lower = content.lowercase()
            when {
                lower.startsWith("name:") -> name = resolve(content).ifBlank { null }
                lower.startsWith("background") && lower.contains(":") -> {
                    val v = resolve(content)
                    if (v.isNotBlank()) backgroundPath = v
                }
                lower.startsWith("accent") && lower.contains(":") -> {
                    val v = resolve(content)
                    if (v.isNotBlank()) accent = v
                }
                lower == "keys:" || content == "keys:" -> { inKeys = true; inNineGrid = false }
                lower == "nine_grid:" || lower.startsWith("nine_grid:") -> { inKeys = false; inNineGrid = true }
                (inKeys || inNineGrid) && content.startsWith("-") -> {
                    var body = content.removePrefix("-").trim()
                    if (body.isBlank()) { flushRow(); continue }
                    // 别名键：- *alias（展开为 "label: text" 形式需锚点存复合串，极简：原串作 label）
                    if (body.startsWith("*")) {
                        val aname = body.substring(1).trim().split(Regex("\\s+")).firstOrNull().orEmpty()
                        val expanded = anchors[aname].orEmpty()
                        if (expanded.isBlank()) continue
                        body = expanded
                    }
                    if (body.startsWith("&")) {
                        val rest = body.substring(1).trim()
                        val parts = rest.split(Regex("\\s+"), limit = 2)
                        val aname = parts.firstOrNull().orEmpty()
                        if (parts.size > 1) {
                            anchors[aname] = parts[1].trim()
                            body = parts[1].trim()
                        } else {
                            continue
                        }
                    }
                    val label = stripQuotes(body.substringBefore(":").trim())
                    val text = stripQuotes(body.substringAfter(":", "").trim())
                    if (label.isBlank()) continue
                    // 别名 text 也展开
                    val resolvedText = if (text.startsWith("*")) {
                        anchors[text.substring(1).trim().split(Regex("\\s+")).firstOrNull().orEmpty()].orEmpty()
                    } else text
                    currentRow.add(CompatKey(label = label, text = resolvedText.ifBlank { label }))
                }
                indent == 0 && currentRow.isNotEmpty() && !content.startsWith("-") -> {
                    flushRow()
                    inKeys = false
                    inNineGrid = false
                }
            }
        }
        flushRow()
        if (rows.isEmpty()) return null
        return CompatLayout(layoutId = fallbackId, name = name ?: fallbackId, rows = rows, style = CompatStyleSnapshot(backgroundPath = backgroundPath, accentColor = accent))
    }

    private fun stripQuotes(s: String): String = s.trim().trim('"').trim('\'')
}
