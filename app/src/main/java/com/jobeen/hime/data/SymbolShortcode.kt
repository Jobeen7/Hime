// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data

/**
 * 符号短码（§3.1-16）：以 `/` 起首的短码换符号，如 `/tm`→™、`/alpha`→α、
 * `/Alpha`→Α。纯查表，不依赖 Android、不读配置。
 *
 * 触发口径（与候选栏前缀注入同款，见计算器候选）：
 * - 只认完整短码：未知短码、空码、码后带杂字符一律不触发，不做前缀／
 *   模糊匹配，避免误吞拼音输入；无 `/` 前缀的裸码（如 `tm`）是普通
 *   拼音输入，绝不拦截。
 * - 大小写：精确匹配优先（如 `Alpha`→Α），否则回落小写（如 `TM`→™）。
 * - 前缀 `/` 与 Rime 侧 `CommandSymbol` 同口径：`/` 起首输入不走无候
 *   选直出兜底（见 Rime.emitResponse），故 `/tm` 能到达候选阶段。
 * - 表内每个符号都须在 [Symbol.Symbol] 里有收录（测试锁定）。
 *
 * 接线（未在本项文件范围内，合入时由协调器落，约 15 行，照计算器候选
 * 同款）：CandidatePrefix 内加 `symbolShortcodePrefixCandidates`
 * （本文件 [resolveInput] 的结果成帧为 Candidate，type 另起
 * `symbolShortcode`、序号基数 6_000_000、text=符号、comment=`/码`），
 * RimeEngine.restoreCandidates 内在计算器前缀旁注入，点选分支按
 * IDS 反查同口径只上屏符号文本、不进 Rime 选词，并把该 type 排进
 * 排序快照的 filterNot。最终帧顺序：短码在前、计算器居中、Rime
 * 候选在后（外层先包短码、内层再包计算器；两前缀输入互斥，永不
 * 同时出现）。
 */
object SymbolShortcode {

    /** 一次短码命中：code 为规范码（小写回落后的键），symbol 为上屏符号。 */
    data class Hit(val code: String, val symbol: String)

    /**
     * 短码表（码不含 `/` 前缀）：`/tm` 等常用符号短码 + 希腊字母英文名
     * （小写→小写字母，首字母大写→大写字母）。
     */
    val SHORTCODES: Map<String, String> = mapOf(
        "tm" to "™",
        "copyright" to "©",
        "registered" to "®",
        "degree" to "°",
        "plusminus" to "±",
        "times" to "×",
        "divide" to "÷",
        "sqrt" to "√",
        "infinity" to "∞",
        "section" to "§",
        "para" to "¶",
        "dagger" to "†",
        "bullet" to "•",
        "check" to "✓",
        "star" to "★",
        "left" to "←",
        "right" to "→",
        "up" to "↑",
        "down" to "↓",
        "alpha" to "α",
        "beta" to "β",
        "gamma" to "γ",
        "delta" to "δ",
        "epsilon" to "ε",
        "zeta" to "ζ",
        "eta" to "η",
        "theta" to "θ",
        "iota" to "ι",
        "kappa" to "κ",
        "lambda" to "λ",
        "mu" to "μ",
        "nu" to "ν",
        "xi" to "ξ",
        "omicron" to "ο",
        "pi" to "π",
        "rho" to "ρ",
        "sigma" to "σ",
        "tau" to "τ",
        "upsilon" to "υ",
        "phi" to "φ",
        "chi" to "χ",
        "psi" to "ψ",
        "omega" to "ω",
        "Alpha" to "Α",
        "Beta" to "Β",
        "Gamma" to "Γ",
        "Delta" to "Δ",
        "Epsilon" to "Ε",
        "Zeta" to "Ζ",
        "Eta" to "Η",
        "Theta" to "Θ",
        "Iota" to "Ι",
        "Kappa" to "Κ",
        "Lambda" to "Λ",
        "Mu" to "Μ",
        "Nu" to "Ν",
        "Xi" to "Ξ",
        "Omicron" to "Ο",
        "Pi" to "Π",
        "Rho" to "Ρ",
        "Sigma" to "Σ",
        "Tau" to "Τ",
        "Upsilon" to "Υ",
        "Phi" to "Φ",
        "Chi" to "Χ",
        "Psi" to "Ψ",
        "Omega" to "Ω",
    )

    /** 查码（不含 `/` 前缀）：精确匹配优先，否则回落小写；空码／未知码返回 null。 */
    fun resolve(code: String): String? {
        if (code.isEmpty()) return null
        return SHORTCODES[code] ?: SHORTCODES[code.lowercase()]
    }

    /**
     * 触发路径：原始输入以 `/` 起首且其后为完整短码时返回命中，否则 null。
     * 码只允许字母，码后带空格／数字／标点一律不触发。
     */
    fun resolveInput(rawInput: String): Hit? {
        val text = rawInput.trim()
        if (!text.startsWith("/")) return null
        val code = text.removePrefix("/").trim()
        if (code.isEmpty() || !code.all { it.isLetter() }) return null
        val key = if (SHORTCODES.containsKey(code)) code else code.lowercase()
        val symbol = SHORTCODES[key] ?: return null
        return Hit(key, symbol)
    }
}
