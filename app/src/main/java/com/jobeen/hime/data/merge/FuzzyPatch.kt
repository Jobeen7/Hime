// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import com.jobeen.hime.base.util.PinYinUtil

/**
 * 模糊音补丁生成（纯函数）：把启用组转成引擎 `speller/algebra` 补丁行，
 * 并以标记块方式写入方案 `.custom.yaml`（无 patch 段则新建，有则插入
 * patch 段内，绝不叠加第二个 patch 段）。数字阶段 derive 一律转 fuzz
 * 降权：准音命中排在模糊派生前面，不重排正确拼写的结果序；左栏点选
 * 后的完整音节另走锚定的 derive/ 规则（[railDerivedLines]），等权派生，
 * 不经过 derive→fuzz 转换。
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
     * 注意：本函数是未锚定的前缀 derive/ 原文，不直接落盘（数字阶段
     * 也会生效，会吃掉 fuzz/ 降权）。可部署的锚定形式见
     * [railDerivedLines]，由 [block] 写入。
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

    /**
     * 左栏等权派生规则（§3.1-18 引擎层，锚定完整音节，可部署形式）：
     * 对每个启用组，把每个音节 E 的模糊派生 V（与读音索引同一来源
     * [NineKeyFuzzyReadings.fuzzyVariants]，含两段连锁；只取双边都
     * 是实有音节的对，与左栏可合并的对子一致）写成
     * `derive/^(E)$/<带圈 V>/`，双向都写；末尾附一条 xlit 把带圈
     * 字母换回普通字母。锚定保证只在输入已是完整音节（左栏点选钉住
     * 后）时才触发；带圈临时字符保证派生结果不再触发另一条 derive/
     * 规则。数字阶段的 fuzz/ 规则保持原样（仍降权），由 [block] 与
     * fuzz/ 行同写进同一 speller/algebra 表；fuzz/ 与 derive/ 并存
     * 及 xlit 顺序须真机/回放验收，不报成已验证。
     */
    fun railDerivedLines(groups: Set<String>): List<String> {
        if (groups.isEmpty()) return emptyList()
        val pairs = LinkedHashSet<Pair<String, String>>()
        for (syllable in PinYinUtil.allPinyin) {
            for (variant in NineKeyFuzzyReadings.fuzzyVariants(syllable, groups)) {
                if (variant !in PinYinUtil.allPinyin) continue
                pairs.add(syllable to variant)
                pairs.add(variant to syllable)
            }
        }
        if (pairs.isEmpty()) return emptyList()
        val out = ArrayList<String>(pairs.size + 1)
        for ((from, to) in pairs) {
            out.add("derive/^($from)\$/${circled(to)}/")
        }
        out.add("xlit/$CIRCLED_ALPHABET/$PLAIN_ALPHABET/")
        return out
    }

    /** 带圈小写字母表（U+24D0–U+24E9），与 a–z 一一对应。 */
    private val CIRCLED_ALPHABET: String =
        ('a'..'z').joinToString("") { ((0x24D0 + (it - 'a')).toChar()).toString() }
    private const val PLAIN_ALPHABET = "abcdefghijklmnopqrstuvwxyz"

    /** 字母串逐字换成带圈临时字符（非 a–z 原样保留）。 */
    private fun circled(letters: String): String = buildString(letters.length) {
        for (c in letters) {
            append(if (c in 'a'..'z') (0x24D0 + (c - 'a')).toChar() else c)
        }
    }

    /** 拼标记块（两空格缩进，位于 patch 段内）。空组返回空串。 */
    fun block(groups: Set<String>): String {
        val lines = algebraLines(groups) + railDerivedLines(groups)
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
        // 无配对 END 的 BEGIN 不删：未闭合标记后可能是用户自己的配置，
        // 整段删掉会静默销毁 patch 设置；当普通文本保留。
        val lines0 = text.lines()
        val beginIdx = lines0.indexOfFirst { it.trim() == BEGIN }
        if (beginIdx < 0) return text
        if (lines0.drop(beginIdx + 1).none { it.trim() == END }) return text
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
