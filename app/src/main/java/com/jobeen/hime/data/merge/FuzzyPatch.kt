// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 模糊音补丁生成（纯函数）：把启用组转成引擎 `speller/algebra` 补丁行，
 * 并以标记块方式写入方案 `.custom.yaml`（无 patch 段则新建，有则插入
 * patch 段内，绝不叠加第二个 patch 段）。derive 一律转 fuzz 降权：
 * 准音命中排在模糊派生前面，不重排正确拼写的结果序。
 * 本文件只产文本/调文本，落盘与部署由调用方负责（MergeWiring）。
 */
object FuzzyPatch {

    const val BEGIN = "# BEGIN hime-fuzzy"
    const val END = "# END hime-fuzzy"

    /** 启用组 → fuzz 补丁行（每行一规则，不带缩进）。 */
    fun algebraLines(groups: Set<String>): List<String> {
        val out = mutableListOf<String>()
        for (g in FuzzySound.GROUP_IDS) {
            if (g !in groups) continue
            for (rule in FuzzySound.GROUP_RULES[g].orEmpty()) {
                if (rule.startsWith("derive/")) {
                    out.add("fuzz/" + rule.removePrefix("derive/"))
                } else {
                    out.add(rule)
                }
            }
        }
        return out
    }

    /**
     * 左栏等权规则段（§3.1-18 引擎层）：启用组的 derive/ 规则原文，
     * 不转 fuzz/。只供点选后的完整音节等权派生（点一次 shu/su 即
     * 同时取两种读音的词）；数字阶段仍走 [algebraLines] 的 fuzz/
     * 降权。复用 [FuzzySound.GROUP_RULES]，不另造规则表。
     *
     * 未接入部署：落盘点（MergeWiring 的补丁写入处）未定位，且同一
     * algebra 表里 fuzz/ 与 derive/ 并存的语义未经验证（derive 若
     * 在数字阶段也生效会吃掉降权）。本函数只产规则段 + 单测锁定，
     * 接入方式由协调器定，接线后须真机/回放验收，不报成已可用。
     */
    fun railAlgebraLines(groups: Set<String>): List<String> {
        val out = mutableListOf<String>()
        for (g in FuzzySound.GROUP_IDS) {
            if (g !in groups) continue
            for (rule in FuzzySound.GROUP_RULES[g].orEmpty()) {
                if (rule.startsWith("derive/")) out.add(rule)
            }
        }
        return out
    }

    /** 拼标记块（两空格缩进，位于 patch 段内）。空组返回空串。 */
    fun block(groups: Set<String>): String {
        val lines = algebraLines(groups)
        if (lines.isEmpty()) return ""
        return buildString {
            appendLine("  $BEGIN")
            appendLine("  \"speller/algebra\":")
            for (l in lines) {
                appendLine("    - \"${l.replace("\"", "\\\"")}\"")
            }
            append("  $END")
        }
    }

    /**
     * 把补丁块写入 custom 文本：先删旧块（BEGIN..END 行区间），
     * 再在 patch 段内插入新块；无 patch 段则末尾新建 patch 段。
     * 其余文本原样保留；结果恒以单个换行结尾。空组 = 只删旧块不加新块
     * （关闭模糊音的干净回退）。绝不抛异常，非法输入返回原文本。
     */
    fun applyToCustomYaml(existing: String?, groups: Set<String>): String {
        val text = existing ?: ""
        val cleaned = stripBlock(text)
        val blk = block(groups)
        if (blk.isEmpty()) {
            if (cleaned.isBlank()) return "patch:\n"
            return ensureTrailingNewline(cleaned)
        }
        if (cleaned.isBlank()) {
            return "patch:\n$blk\n"
        }
        val lines = cleaned.lines().toMutableList()
        var patchIdx = -1
        for (i in lines.indices) {
            val line = lines[i]
            if (line.isNotEmpty() && !line.first().isWhitespace() &&
                !line.trimStart().startsWith("#") && line.trim() == "patch:"
            ) {
                patchIdx = i
                break
            }
        }
        if (patchIdx == -1) {
            if (lines.isNotEmpty() && lines.last().isNotEmpty()) lines.add("")
            lines.add("patch:")
            lines.addAll(blk.lines())
        } else {
            lines.addAll(patchIdx + 1, blk.lines())
        }
        return ensureTrailingNewline(lines.joinToString("\n"))
    }

    private fun stripBlock(text: String): String {
        if (!text.contains(BEGIN)) return text
        val out = mutableListOf<String>()
        var inside = false
        for (line in text.lines()) {
            val t = line.trim()
            if (t == BEGIN) {
                inside = true
                continue
            }
            if (t == END) {
                inside = false
                continue
            }
            if (!inside) out.add(line)
        }
        return out.joinToString("\n")
    }

    private fun ensureTrailingNewline(s: String): String {
        val trimmed = s.trimEnd('\n')
        return trimmed + "\n"
    }
}
