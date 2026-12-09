// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

/**
 * 行级 YAML 键读取（纯 Kotlin，不移植原生解析桥）：
 * 只读方案工具需要的几个标量/列表键，不做通用 YAML 解析。
 * 规则：顶格键为父段；子键只认父段内缩进的直接子键；行尾注释与引号会剥掉；
 * 字面量 `null`/`~`/空值按读不到处理；BOM 先剥掉。
 */
object SchemeYamlKeys {

    fun stripBom(text: String): String =
        if (text.startsWith("\uFEFF")) text.substring(1) else text

    /** 顶格标量 `key: value`。 */
    fun readTopScalar(text: String, key: String): String? {
        for (line in stripBom(text).lines()) {
            if (line.isBlank() || line.trimStart().startsWith("#")) continue
            if (line.first().isWhitespace()) continue
            val match = Regex("""^([A-Za-z_][A-Za-z0-9_-]*)\s*:\s*(.*)$""").matchEntire(line.trimEnd())
                ?: continue
            if (match.groupValues[1] == key) return scalarOrNull(match.groupValues[2])
        }
        return null
    }

    /** 父段内直接子键 `parent:` → `child: value`。 */
    fun readNestedScalar(text: String, parent: String, child: String): String? {
        var parentIndent: Int? = null
        for (rawLine in stripBom(text).lines()) {
            val line = rawLine.trimEnd()
            if (line.isBlank() || line.trimStart().startsWith("#")) continue
            val indent = line.takeWhile { it == ' ' || it == '\t' }.length
            val content = line.trimStart()
            if (parentIndent == null) {
                if (indent == 0 && content.startsWith("$parent:") &&
                    content.removePrefix("$parent:").trim().let { it.isEmpty() || it.startsWith("#") }
                ) {
                    parentIndent = 0
                }
                continue
            }
            if (indent == 0) break
            val match = Regex("""^([A-Za-z_][A-Za-z0-9_-]*)\s*:\s*(.*)$""").matchEntire(content)
                ?: continue
            if (match.groupValues[1] == child) return scalarOrNull(match.groupValues[2])
        }
        return null
    }

    /** 父段内子键的块列表 `- item` 或流式 `[a, b]`。 */
    fun readNestedList(text: String, parent: String, child: String): List<String> {
        val lines = stripBom(text).lines()
        var parentIndent: Int? = null
        var listIndent: Int? = null
        val out = mutableListOf<String>()
        for (rawLine in lines) {
            val line = rawLine.trimEnd()
            if (line.isBlank() || line.trimStart().startsWith("#")) continue
            val indent = line.takeWhile { it == ' ' || it == '\t' }.length
            val content = line.trimStart()
            if (parentIndent == null) {
                if (indent == 0 && content.startsWith("$parent:") &&
                    content.removePrefix("$parent:").trim().let { it.isEmpty() || it.startsWith("#") }
                ) {
                    parentIndent = 0
                }
                continue
            }
            if (listIndent == null) {
                if (indent == 0) break
                val match = Regex("""^([A-Za-z_][A-Za-z0-9_-]*)\s*:\s*(.*)$""").matchEntire(content)
                    ?: continue
                if (match.groupValues[1] != child) continue
                val rest = match.groupValues[2].trim()
                if (rest.startsWith("[")) {
                    rest.removePrefix("[").removeSuffix("]").split(',')
                        .map { scalarOrNull(it) }.filterNotNull()
                        .filter { it.isNotEmpty() }.forEach { out += it }
                    return out
                }
                if (rest.isNotEmpty()) {
                    scalarOrNull(rest)?.takeIf { it.isNotEmpty() }?.let { out += it }
                    return out
                }
                listIndent = indent
                continue
            }
            if (indent <= listIndent) break
            val item = Regex("""^-\s+(\S.*)$""").matchEntire(content)?.groupValues?.get(1)
                ?: continue
            scalarOrNull(item)?.takeIf { it.isNotEmpty() }?.let { out += it }
        }
        return out
    }

    /** schema_id：优先 `schema.schema_id`，兜底顶格 `schema_id`。 */
    fun readSchemaId(text: String): String? =
        readNestedScalar(text, "schema", "schema_id") ?: readTopScalar(text, "schema_id")

    /** 去行尾注释（# 前须有空白）并剥单双引号；`null`/`~`/空按缺失。 */
    fun scalarOrNull(raw: String): String? {
        var s = raw.trim()
        var inSingle = false
        var inDouble = false
        var cut = s.length
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (inDouble && c == '\\' && i + 1 < s.length) {
                i += 2
                continue
            }
            when {
                c == '\'' && !inDouble -> inSingle = !inSingle
                c == '"' && !inSingle -> inDouble = !inDouble
                c == '#' && !inSingle && !inDouble &&
                    (i == 0 || s[i - 1] == ' ' || s[i - 1] == '\t') -> {
                    cut = i
                    break
                }
            }
            i++
        }
        s = s.substring(0, cut).trim()
        if (s.length >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            s = s.substring(1, s.length - 1)
                .replace("\\\"", "\"").replace("\\\\", "\\")
        } else if (s.length >= 2 && s.startsWith("'") && s.endsWith("'")) {
            s = s.substring(1, s.length - 1).replace("''", "'")
        }
        return when {
            s.isEmpty() || s == "null" || s == "~" -> null
            else -> s
        }
    }
}
