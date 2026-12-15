// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 布局导入（纯函数）：支持 YAML 子集与 INI 两种布局文本转统一键位。
 *
 * A2 真解析子集（无外部 YAML 库时可独立验证）：
 * - 缩进嵌套 map（`parent:\n  child: v` 展平为 `parent:child`）
 * - 锚点 `&name` 与别名 `*name`（标量与 map 均支持，别名深拷贝）
 * - 块序列 `- item` / `- key: value`，流式 `{k: v}` / `[a, b]`
 * - 引号、行内注释 `#`（引号外）、非法行跳过，绝不抛异常
 * 输出键位上限 64，避免解析与渲染失控。登记表仍保持 OFFLINE，
 * 直至与 #101（方案/登记收口）串行合入并完成真机验证。
 */
object LayoutImport {

    data class KeyDef(val label: String, val value: String)

    const val MAX_KEYS = 64

    /** 主题 YAML 输入上限（字节）：超限拒绝，不解析。 */
    const val MAX_YAML_BYTES = 2 * 1024 * 1024

    /** 别名展开预算：每次别名引用计 1，另按展开子树节点数计权重；超限拒绝。 */
    const val MAX_ALIAS_EXPANSIONS = 1000

    /** 嵌套深度上限（流式/块式/别名展开共用）：超限拒绝，不递归到栈溢出。 */
    const val MAX_DEPTH = 32

    /**
     * 公开的 YAML 节点树（主题解析共用；解析逻辑与 [parseYaml] 同源）。
     * Scalar.text 已去引号并按 YAML 双引号转义还原。
     */
    sealed interface YamlNode
    data class Scalar(val text: String) : YamlNode
    data class MapNode(val entries: List<Pair<String, YamlNode>>) : YamlNode
    data class ListNode(val items: List<YamlNode>) : YamlNode

    /** 别名展开预算计数器（引用计 1 + 展开子树节点数）。 */
    private class AliasBudget(var used: Int = 0) {
        fun charge(weight: Int): Boolean {
            used += weight
            return used <= MAX_ALIAS_EXPANSIONS
        }
    }

    private fun countNodes(n: YamlNode, depth: Int = 0): Int {
        if (depth > MAX_DEPTH) return MAX_ALIAS_EXPANSIONS + 1
        return when (n) {
            is Scalar -> 1
            is MapNode -> 1 + n.entries.sumOf { countNodes(it.second, depth + 1) }
            is ListNode -> 1 + n.items.sumOf { countNodes(it, depth + 1) }
        }
    }

    private data class SrcLine(val indent: Int, val content: String)

    /**
     * 去引号：双引号按 YAML 转义还原（`\"`/`\\`/`\n`/`\t`/`\r`/`\0`，未知转义去反斜杠留字符），
     * 单引号按 `''` → `'` 还原；无引号原样返回。
     */
    private fun stripQuotes(s: String): String {
        val v = s.trim()
        if (v.length >= 2 && v[0] == '"' && v.last() == '"') {
            val inner = v.substring(1, v.length - 1)
            val out = StringBuilder()
            var i = 0
            while (i < inner.length) {
                val c = inner[i]
                if (c == '\\' && i + 1 < inner.length) {
                    when (inner[i + 1]) {
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'r' -> out.append('\r')
                        '0' -> out.append('\u0000')
                        '\\', '"', '\'', '/', ' ' -> out.append(inner[i + 1])
                        else -> out.append(inner[i + 1])
                    }
                    i += 2
                } else {
                    out.append(c)
                    i++
                }
            }
            return out.toString()
        }
        if (v.length >= 2 && v[0] == '\'' && v.last() == '\'') {
            return v.substring(1, v.length - 1).replace("''", "'")
        }
        return v
    }

    private fun stripInlineComment(s: String): String {
        // 引号外遇到 " #" 截断（YAML/INI 行内注释）
        var inSingle = false; var inDouble = false
        var i = 0
        while (i < s.length) {
            val step = quoteStep(s, i, inSingle, inDouble)
            if (step == 2) { i += 2; continue }
            val c = s[i]
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '"' && !inSingle) inDouble = !inDouble
            else if (c == '#' && !inSingle && !inDouble && i > 0 && (s[i - 1] == ' ' || s[i - 1] == '\t'))
                return s.substring(0, i).trim()
            i++
        }
        return s.trim()
    }

    private fun splitFlowTopLevel(s: String, sep: Char): List<String> {
        val parts = mutableListOf<String>()
        var inSingle = false; var inDouble = false
        var depthBrace = 0; var depthBracket = 0
        var cur = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val step = quoteStep(s, i, inSingle, inDouble)
            if (step == 2) { cur.append(c).append(s[i + 1]); i += 2; continue }
            if (c == '\'' && !inDouble) inSingle = !inSingle
            if (c == '"' && !inSingle) inDouble = !inDouble
            if (!inSingle && !inDouble) {
                when (c) {
                    '{' -> depthBrace++
                    '}' -> depthBrace--
                    '[' -> depthBracket++
                    ']' -> depthBracket--
                }
                if (c == sep && depthBrace == 0 && depthBracket == 0) {
                    parts.add(cur.toString()); cur = StringBuilder(); i++; continue
                }
            }
            cur.append(c)
            i++
        }
        parts.add(cur.toString())
        return parts
    }

    private fun parseFlow(
        s: String,
        anchors: MutableMap<String, YamlNode>,
        budget: AliasBudget,
        depth: Int = 0,
    ): YamlNode? {
        if (depth > MAX_DEPTH) return null
        val t = s.trim()
        if (t.isEmpty()) return Scalar("")
        // 别名（计预算：引用 1 + 展开子树节点数）
        if (t.startsWith("*")) {
            val name = t.substring(1).trim().split(Regex("\\s+")).firstOrNull().orEmpty()
            if (name.isEmpty()) return null
            val base = anchors[name] ?: return null
            if (!budget.charge(1 + countNodes(base))) return null
            return deepCopy(base)
        }
        // 锚点：&name 后接值或空（嵌套由上层处理）
        if (t.startsWith("&")) {
            val rest = t.substring(1).trim()
            val name = rest.split(Regex("\\s+")).firstOrNull().orEmpty()
            if (name.isEmpty()) return null
            val after = rest.substring(name.length).trim()
            val node = if (after.isEmpty()) Scalar("") else parseFlow(after, anchors, budget, depth + 1) ?: Scalar("")
            anchors[name] = deepCopy(node)
            return node
        }
        // 流式 map {k: v, ...}
        if (t.startsWith("{") && t.endsWith("}")) {
            val inner = t.substring(1, t.length - 1).trim()
            if (inner.isEmpty()) return MapNode(emptyList())
            val entries = mutableListOf<Pair<String, YamlNode>>()
            for (part in splitFlowTopLevel(inner, ',')) {
                val p = part.trim(); if (p.isEmpty()) continue
                val idx = p.indexOf(':')
                if (idx <= 0) continue
                val k = stripQuotes(stripInlineComment(p.substring(0, idx)).trim())
                val vRaw = stripInlineComment(p.substring(idx + 1)).trim()
                if (k.isEmpty()) continue
                val v = parseFlow(vRaw, anchors, budget, depth + 1) ?: continue
                entries.add(k to v)
            }
            return MapNode(entries)
        }
        // 流式 list [a, b]
        if (t.startsWith("[") && t.endsWith("]")) {
            val inner = t.substring(1, t.length - 1).trim()
            if (inner.isEmpty()) return ListNode(emptyList())
            val items = mutableListOf<YamlNode>()
            for (part in splitFlowTopLevel(inner, ',')) {
                val p = part.trim(); if (p.isEmpty()) continue
                val n = parseFlow(p, anchors, budget, depth + 1) ?: continue
                items.add(n)
            }
            return ListNode(items)
        }
        // 普通标量（可能含空格/锚点后缀尾巴已由调用方处理）
        return Scalar(stripQuotes(stripInlineComment(t)))
    }

    private fun deepCopy(n: YamlNode, depth: Int = 0): YamlNode {
        if (depth > MAX_DEPTH) return Scalar("")
        return when (n) {
            is Scalar -> n
            is MapNode -> MapNode(n.entries.map { (k, v) -> k to deepCopy(v, depth + 1) })
            is ListNode -> ListNode(n.items.map { deepCopy(it, depth + 1) })
        }
    }

    private fun toSrcLines(text: String): List<SrcLine> {
        val out = mutableListOf<SrcLine>()
        for (raw in text.lines()) {
            if (raw.isBlank()) continue
            val trimmed = raw.trimEnd('\r', '\n')
            if (trimmed.trimStart().startsWith("#")) continue
            // document marker
            if (trimmed.trim() == "---" || trimmed.trim() == "...") continue
            var indent = 0
            for (c in trimmed) { if (c == ' ' || c == '\t') indent++ else break }
            val content = trimmed.trim()
            if (content.isEmpty()) continue
            if (content.startsWith("#")) continue
            out.add(SrcLine(indent, content))
        }
        return out
    }

    private class Parser(
        private val lines: List<SrcLine>,
        private val anchors: MutableMap<String, YamlNode>,
        private val budget: AliasBudget,
        private val depth: Int = 0,
    ) {
        private var pos = 0
        private var blockDepth = depth
        fun hasNext() = pos < lines.size
        fun peek() = if (hasNext()) lines[pos] else null

        fun parseRoot(): YamlNode {
            val first = peek() ?: return MapNode(emptyList())
            return parseBlock(first.indent)
        }

        private fun advance() { pos++ }

        /** 解析同一 indent 的块：返回 MapNode / ListNode / Scalar。 */
        fun parseBlock(indent: Int): YamlNode {
            if (blockDepth > MAX_DEPTH) {
                // 超深嵌套：跳过本块全部行，返回空，不再递归。
                while (hasNext() && peek()!!.indent >= indent) advance()
                return MapNode(emptyList())
            }
            val first = peek() ?: return MapNode(emptyList())
            if (first.indent < indent) return MapNode(emptyList())
            val atIndent = first.indent == indent
            if (!atIndent) return MapNode(emptyList())
            val isList = first.content == "-" || first.content.startsWith("- ")
            blockDepth++
            try {
                return if (isList) parseList(indent) else parseMap(indent)
            } finally {
                blockDepth--
            }
        }

        private fun parseList(indent: Int): ListNode {
            val items = mutableListOf<YamlNode>()
            while (hasNext()) {
                val line = peek() ?: break
                if (line.indent != indent) break
                if (!(line.content == "-" || line.content.startsWith("- "))) break
                val afterDash = line.content.removePrefix("-").trim()
                advance()
                if (afterDash.isEmpty()) {
                    // 嵌套块在更深 indent 下
                    val nxt = peek()
                    if (nxt == null || nxt.indent <= indent) {
                        items.add(Scalar(""))
                    } else {
                        items.add(parseBlock(nxt.indent))
                    }
                } else {
                    // 行内可能含锚点 + 嵌套 map 的首行形如 "- key: value"
                    // 将该行视作 indent+2 下的一条 map 起点，需吞入后续同/更深缩进
                    val asLine = SrcLine(indent + 2, afterDash)
                    // 若为流式或纯标量，直接解析
                    if (isFlowStart(afterDash) || (!afterDash.contains(':') && !afterDash.startsWith("&") && afterDash != "-")) {
                        val n = parseFlow(afterDash, anchors, budget)
                        if (n != null) items.add(n)
                        continue
                    }
                    // map 形：把 asLine 当作 indent+2 的 map 首行继续解析
                    val subLines = mutableListOf(asLine)
                    while (hasNext()) {
                        val nl = peek() ?: break
                        if (nl.indent <= indent) break
                        // 归一化到 indent+2 相对
                        subLines.add(nl); advance()
                    }
                    // 子解析器共享同一别名预算与深度，预算不按条目重置。
                    val subParser = Parser(subLines, anchors, budget, blockDepth)
                    val node = subParser.parseMap(indent + 2)
                    items.add(node)
                }
            }
            return ListNode(items)
        }

        private fun parseMap(indent: Int): MapNode {
            val entries = mutableListOf<Pair<String, YamlNode>>()
            while (hasNext()) {
                val line = peek() ?: break
                if (line.indent != indent) break
                val content = line.content
                // 兼容顶层混合形（简版此前允许 map 行与 "- A: a" 共存）：
                // dash 行在 map 中视作一条独立 map 项。
                if (content == "-" || content.startsWith("- ")) {
                    val afterDash = content.removePrefix("-").trim()
                    advance()
                    if (afterDash.isEmpty()) continue
                    if (isFlowStart(afterDash)) {
                        val n = parseFlow(afterDash, anchors, budget)
                        if (n is MapNode) {
                            // 流式键描述 map：展开为合成条目（保留 label/click 语义）
                            val lab = (n.entries.firstOrNull { it.first == "label" }?.second as? Scalar)?.text?.trim().orEmpty()
                            if (lab.isNotEmpty()) {
                                val clk = (n.entries.firstOrNull { it.first == "click" }?.second as? Scalar)?.text?.trim().orEmpty()
                                // 以 label 为键追加一项（展平阶段以 label 优先）
                                entries.add(lab to Scalar(clk.ifEmpty { lab }))
                            } else {
                                entries.addAll(n.entries)
                            }
                        } else if (n != null) {
                            entries.add(afterDash to n)
                        }
                        continue
                    }
                    val idx2 = findKeyColon(afterDash)
                    if (idx2 > 0) {
                        val k2 = stripQuotes(afterDash.substring(0, idx2).trim())
                        val v2 = stripInlineComment(afterDash.substring(idx2 + 1)).trim()
                        if (k2.isNotEmpty() && v2.isNotEmpty()) {
                            val n = parseFlow(v2, anchors, budget)
                            if (n != null) entries.add(k2 to n)
                        }
                    }
                    continue
                }
                val idx = findKeyColon(content)
                if (idx <= 0) {
                    // 非法行跳过（不抛）
                    advance()
                    continue
                }
                val key = stripQuotes(content.substring(0, idx).trim())
                val valuePart = stripInlineComment(content.substring(idx + 1)).trim()
                advance()
                if (key.isEmpty()) continue
                if (valuePart.isEmpty()) {
                    // 空值：嵌套块（更深 indent）；块序列可与父键
                    // 同 indent（YAML 合法形，如引号键 + 同级 "- 项"），
                    // 此前误判为空标量，整段序列被吞。
                    val nxt = peek()
                    when {
                        nxt == null || nxt.indent < indent ->
                            entries.add(key to Scalar(""))
                        nxt.indent == indent &&
                            (nxt.content == "-" || nxt.content.startsWith("- ")) ->
                            entries.add(key to parseList(indent))
                        nxt.indent == indent ->
                            entries.add(key to Scalar(""))
                        else -> entries.add(key to parseBlock(nxt.indent))
                    }
                } else if (valuePart.startsWith("&")) {
                    // key: &name（可能带值或跟块）
                    val rest = valuePart.substring(1).trim()
                    val aname = rest.split(Regex("\\s+")).firstOrNull().orEmpty()
                    val after = rest.substring(aname.length).trim()
                    val node: YamlNode = when {
                        after.isNotEmpty() -> parseFlow(after, anchors, budget) ?: Scalar("")
                        else -> {
                            val nxt = peek()
                            when {
                                nxt == null || nxt.indent < indent -> Scalar("")
                                nxt.indent == indent &&
                                    (nxt.content == "-" || nxt.content.startsWith("- ")) ->
                                    parseList(indent)
                                nxt.indent == indent -> Scalar("")
                                else -> parseBlock(nxt.indent)
                            }
                        }
                    }
                    if (aname.isNotEmpty()) anchors[aname] = deepCopy(node)
                    entries.add(key to node)
                } else if (valuePart.startsWith("*")) {
                    val n = parseFlow(valuePart, anchors, budget)
                    if (n != null) entries.add(key to n)
                    // 未知别名：跳过不抛
                } else if (valuePart.startsWith("{") || valuePart.startsWith("[") || valuePart.startsWith("'") || valuePart.startsWith("\"")) {
                    val n = parseFlow(valuePart, anchors, budget)
                    if (n != null) entries.add(key to n) else entries.add(key to Scalar(valuePart))
                } else if (valuePart == "|" || valuePart == ">" || valuePart == "|-" || valuePart == ">-" || valuePart == "|+" || valuePart == ">+") {
                    // 块标量简版：收集更深 indent 行并用空格合并（保留文本，不丢弃）
                    val sb = StringBuilder()
                    val nxt0 = peek()
                    val blockIndent = nxt0?.indent ?: (indent + 2)
                    while (hasNext()) {
                        val bl = peek() ?: break
                        if (bl.indent < blockIndent) break
                        if (sb.isNotEmpty()) sb.append(' ')
                        sb.append(stripInlineComment(bl.content).trim())
                        advance()
                    }
                    entries.add(key to Scalar(sb.toString()))
                } else {
                    val n = parseFlow(valuePart, anchors, budget)
                    if (n != null) entries.add(key to n) else entries.add(key to Scalar(valuePart))
                }
            }
            return MapNode(entries)
        }

        private fun isFlowStart(s: String): Boolean {
            val t = s.trim()
            return t.startsWith("{") || t.startsWith("[") || t.startsWith("&") || t.startsWith("*")
        }

        /** 找映射冒号：键后紧跟 `: ` 或行尾 `:`（避开流式花括号内冒号与引号内冒号；双引号内反斜杠转义）。 */
        private fun findKeyColon(s: String): Int {
            var inS = false; var inD = false
            var i = 0
            while (i < s.length) {
                val step = quoteStep(s, i, inS, inD)
                if (step == 2) { i += 2; continue }
                val c = s[i]
                if (c == '\'' && !inD) inS = !inS
                else if (c == '"' && !inS) inD = !inD
                else if (!inS && !inD && c == ':') {
                    val next = if (i + 1 < s.length) s[i + 1] else ' '
                    if (i == s.lastIndex || next == ' ' || next == '\t') return i
                }
                i++
            }
            return -1
        }
    }

    private fun flatten(node: YamlNode, prefix: String, out: MutableList<KeyDef>, seen: MutableSet<String>, depth: Int = 0) {
        if (out.size >= MAX_KEYS || depth > MAX_DEPTH) return
        when (node) {
            is Scalar -> {
                // 顶层裸标量列表项由上层处理；此处忽略空
                if (prefix.isNotEmpty() && node.text.isNotEmpty()) {
                    if (seen.add(prefix)) out.add(KeyDef(prefix, node.text))
                }
            }
            is MapNode -> {
                // 特殊三仓布局 map：{label: Q, click: q, width: 10, row: 1}
                val label = node.entries.firstOrNull { it.first == "label" }?.second as? Scalar
                val click = node.entries.firstOrNull { it.first == "click" }?.second as? Scalar
                if (label != null && (click != null || prefix.isEmpty() || node.entries.size <= 5)) {
                    // 判定为键描述 map：label 为键名，click（或 label 本身）为值
                    val lab = label.text.trim()
                    if (lab.isNotEmpty()) {
                        val base = click?.text?.trim()?.ifEmpty { lab } ?: lab
                        val width = (node.entries.firstOrNull { it.first == "width" }?.second as? Scalar)?.text
                        val row = (node.entries.firstOrNull { it.first == "row" }?.second as? Scalar)?.text
                        val suffix = buildList {
                            if (width != null) add("w=$width")
                            if (row != null) add("r=$row")
                        }.joinToString(";")
                        val eff = if (suffix.isEmpty()) base else "$base;$suffix"
                        if (seen.add(lab)) out.add(KeyDef(lab, eff))
                        return
                    }
                }
                for ((k, v) in node.entries) {
                    val childPrefix = if (prefix.isEmpty()) k else "$prefix:$k"
                    flatten(v, childPrefix, out, seen, depth + 1)
                    if (out.size >= MAX_KEYS) return
                }
            }
            is ListNode -> {
                for ((index, item) in node.items.withIndex()) {
                    when (item) {
                        is Scalar -> {
                            val lab = if (prefix.isEmpty()) item.text else "$prefix:$index"
                            if (item.text.isNotEmpty() && seen.add(lab)) out.add(KeyDef(lab, item.text))
                        }
                        else -> flatten(item, prefix, out, seen, depth + 1)
                    }
                    if (out.size >= MAX_KEYS) return
                }
            }
        }
    }

    /**
     * 解析为节点树（主题直读入口）：输入超 [MAX_YAML_BYTES] 或别名展开
     * 超 [MAX_ALIAS_EXPANSIONS] 返回 null；非法行跳过不抛，绝不抛异常。
     */
    fun parseTree(text: String): YamlNode? {
        if (text.isBlank()) return null
        if (text.toByteArray(Charsets.UTF_8).size > MAX_YAML_BYTES) return null
        val src = toSrcLines(text)
        if (src.isEmpty()) return null
        val anchors = mutableMapOf<String, YamlNode>()
        val budget = AliasBudget()
        return try {
            // 顶层流式文档（整份 JSON 形 YAML：单行 {…} / […]）：
            // 行式块解析会把首个冒号误当键分隔，整树丢失；流式
            // 本就是 YAML 子集，直接走 parseFlow。
            val trimmed = text.trim()
            val root = if (
                (trimmed.startsWith("{") && trimmed.endsWith("}")) ||
                (trimmed.startsWith("[") && trimmed.endsWith("]"))
            ) {
                parseFlow(trimmed, anchors, budget) ?: return null
            } else {
                Parser(src, anchors, budget).parseRoot()
            }
            if (budget.used > MAX_ALIAS_EXPANSIONS) null else root
        } catch (_: Exception) {
            null
        } catch (_: StackOverflowError) {
            null
        }
    }

    fun parseYaml(text: String): List<KeyDef> {
        if (text.isBlank()) return emptyList()
        if (text.toByteArray(Charsets.UTF_8).size > MAX_YAML_BYTES) return emptyList()
        val src = toSrcLines(text)
        if (src.isEmpty()) return emptyList()
        val anchors = mutableMapOf<String, YamlNode>()
        val root = try {
            Parser(src, anchors, AliasBudget()).parseRoot()
        } catch (_: Exception) {
            // 绝不抛：非法 YAML 返回空由调用方提示
            return emptyList()
        } catch (_: StackOverflowError) {
            return emptyList()
        }
        val out = mutableListOf<KeyDef>()
        val seen = mutableSetOf<String>()
        flatten(root, "", out, seen)
        return out.take(MAX_KEYS)
    }

    fun parseIni(text: String): List<KeyDef> {
        if (text.toByteArray(Charsets.UTF_8).size > MAX_YAML_BYTES) return emptyList()
        val out = mutableListOf<KeyDef>()
        val seen = mutableSetOf<String>()
        var section: String? = null
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length - 1).trim()
                continue
            }
            val idx = line.indexOf('=')
            if (idx <= 0) continue
            val label = line.substring(0, idx).trim()
            val value = stripQuotes(stripInlineComment(line.substring(idx + 1)))
            if (label.isEmpty() || value.isEmpty()) continue
            val full = if (section != null) "$section:$label" else label
            if (!seen.add(full)) continue
            out.add(KeyDef(full, value))
            if (out.size >= MAX_KEYS) break
        }
        return out
    }

    /**
     * 样例往返（供设置页/测试）：把 KeyDef 展平为简单 YAML 再回读。
     * label 含 `:` 时会被 [parseYaml] 当作嵌套路径，故往返断言以展平标签相等为准，
     * 无信息丢失（值原样返回）。
     */
    fun roundTripYaml(keys: List<KeyDef>): List<KeyDef> =
        parseYaml(LayoutConvert.toYaml(keys))
}

/**
 * 引号扫描辅助（文件级，Parser 嵌套类亦可用）：双引号内反斜杠转义下一字符
 *（`\"` 不闭合字符串），单引号内 `''` 为转义单引号；返回处理完当前字符后应前进的步数。
 */
private fun quoteStep(s: String, i: Int, inSingle: Boolean, inDouble: Boolean): Int {
    if (inDouble && s[i] == '\\' && i + 1 < s.length) return 2
    if (inSingle && s[i] == '\'' && i + 1 < s.length && s[i + 1] == '\'') return 2
    return 1
}
