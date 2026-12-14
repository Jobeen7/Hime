// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.calculator

import kotlin.math.pow
import kotlin.math.sqrt

/**
 * F15 候选栏计算器：无编码或特定算式输入时计算表达式。
 * 支持 + - * /（× ÷ − 同义）^ ! √ %、比较 < > <= >= = ==、括号、
 * 一元正负号与小数；不支持函数。
 * 阶乘：后缀 !，仅非负整数，操作数 ≤1000（1000! 本身溢出 Double 时仍返回 null，
 * 见 evaluate 的有限性口径）；幂：右结合，指数绝对值 ≤10000；开方：前缀 √，
 * 负数返回 null；比较：最低优先级，真值 1.0、假值 0.0。
 * 纯函数：不读输入法状态、不做 UI 注入。调用方在拿到非 null 结果后
 * 把结果写入首屏/扩展候选；null 表示不是合法算式或除零/非法，调用方按普通输入处理。
 * 除零返回 null（不抛、不返回 Infinity），避免误把除零当作合法候选。
 *
 * 接线说明：候选栏入口为 [candidateForCandidateBar]（经 MergeWiring.calculatorCandidate
 * 复用），生产热路径由 RimeEngine.restoreCandidates 直接注入候选帧首
 * （text=结果、comment=表达式）；真机候选验证未验。
 */
object CalculatorExpression {
    private const val MAX_INPUT_LEN = 64
    private const val MAX_FACTORIAL = 1000
    private const val MAX_EXPONENT = 10000.0

    /**
     * 直送提交后已上屏算式的求值结果（F15 数字键盘补线）：
     * [result] 为计算结果（点选上屏的文本），[expression] 为光标前
     * 已上屏的算式原文（点选时要先删掉的字符数即其长度）。
     */
    data class CommittedCalculator(val result: String, val expression: String)

    /** 候选栏入口别名：与 [resolveCandidate] 同口径，供候选栏/接线桥调用。 */
    fun candidateForCandidateBar(input: String): String? = resolveCandidate(input)

    /**
     * 直送提交（数字键盘等 CommitAction）后的计算器候选：落屏后
     * 前文尾部是合法四则算式时返回结果与算式；否则 null。
     * 只取尾部算式字符（数字 / `.` / `+ - * / × ÷ − √ % ^ ! < > ( )` /
     * 空白 / 末尾 `=`），遇其他字符即断；首尾空白不计入算式
     * （点选只删算式本身，留分隔空格）。
     * 末尾空白表示用户已离开算式（继续打了空格），返回 null。
     * 纯函数：不读输入法状态。复用 [resolveCandidate] 的运算口径
     * （纯数字不是算式；除零 null）。
     */
    fun resolveCommittedCandidate(beforeCursor: String): CommittedCalculator? {
        if (beforeCursor.isEmpty() || beforeCursor.last().isWhitespace()) return null
        var start = beforeCursor.length
        while (start > 0) {
            val c = beforeCursor[start - 1]
            if (c.isDigit() || c == '.' || c in "+-*/×÷−√%^!<>()" ||
                c.isWhitespace() || c == '='
            ) {
                start--
            } else {
                break
            }
        }
        val expression = beforeCursor.substring(start).trim()
        if (expression.isEmpty()) return null
        val result = resolveCandidate(expression) ?: return null
        return CommittedCalculator(result, expression)
    }


    fun isLikelyExpression(input: String): Boolean {
        val s = input.trim().trimEnd('=')
        if (s.isEmpty() || s.length > MAX_INPUT_LEN) return false
        if (s.none { it.isDigit() }) return false
        // 裸数字不是算式：九键原始输入恒为数字串，无运算符的输入
        // 不应被当作表达式求值拼到候选首。
        if (s.none { it in "+-*/×÷−√%^!<>=" }) return false
        return s.all { it.isDigit() || it == '.' || it in "+-*/×÷−√%^!<>=()" || it.isWhitespace() }
    }

    /** 计算 [input]（可带末尾 '='）；非法或除零返回 null。 */
    fun evaluate(input: String): Double? {
        val s = input.trim().trimEnd('=').trim()
        if (!isLikelyExpression(s)) return null
        return try {
            // × ÷ − 为显示兼上屏字形，归一为 * / - 再解析；其余运算符
            // 恒半角进计算器，不做全角标点换算。
            val normalized = s.replace(" ", "")
                .replace('×', '*').replace('÷', '/').replace('−', '-')
            val v = Parser(normalized).parse()
            if (v.isFinite()) v else null
        } catch (e: Exception) {
            null
        }
    }

    /** 调用方直接可用的候选文本：格式化后的结果，失败返回 null。 */
    fun resolveCandidate(input: String): String? {
        val v = evaluate(input) ?: return null
        // 整数去尾零；非整数保留至多 6 位小数（HALF_UP），避免 0.1+0.2 长尾。
        // 超出 Long 安全整数范围的整数结果保留科学计数法原样：
        // "1.0E20" 尾部的 0 是指数的一部分，剥掉会变成 "1.0E2"。
        val s = if (v == v.toLong().toDouble() && v in -9e15..9e15) {
            v.toLong().toString()
        } else if (v == v.toLong().toDouble()) {
            v.toString()
        } else {
            val scaled = java.math.BigDecimal.valueOf(v)
                .setScale(6, java.math.RoundingMode.HALF_UP)
            if (scaled.signum() == 0 && v != 0.0) {
                java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()
            } else {
                scaled.stripTrailingZeros().toPlainString()
            }
        }
        return s.ifEmpty { null }
    }

    private class Parser(val s: String) {
        private var pos = 0
        fun parse(): Double {
            val v = parseComparison()
            if (pos != s.length) throw IllegalArgumentException("trailing")
            return v
        }
        // 比较最低优先级，左结合；真值 1.0、假值 0.0。
        private fun parseComparison(): Double {
            var v = parseExpr()
            while (pos < s.length && (s[pos] == '<' || s[pos] == '>' || s[pos] == '=')) {
                val op = s[pos++]
                val hasEq = pos < s.length && s[pos] == '='
                if (hasEq) pos++
                val rhs = parseExpr()
                v = when {
                    op == '<' && hasEq -> if (v <= rhs) 1.0 else 0.0
                    op == '<' -> if (v < rhs) 1.0 else 0.0
                    op == '>' && hasEq -> if (v >= rhs) 1.0 else 0.0
                    op == '>' -> if (v > rhs) 1.0 else 0.0
                    else -> if (v == rhs) 1.0 else 0.0
                }
            }
            return v
        }
        private fun parseExpr(): Double {
            var v = parseTerm()
            while (pos < s.length && (s[pos] == '+' || s[pos] == '-')) {
                val op = s[pos++]
                val rhs = parseTerm()
                v = if (op == '+') v + rhs else v - rhs
            }
            return v
        }
        private fun parseTerm(): Double {
            var v = parsePower()
            while (pos < s.length && (s[pos] == '*' || s[pos] == '/')) {
                val op = s[pos++]
                val rhs = parsePower()
                if (op == '*') v *= rhs else {
                    if (rhs == 0.0) throw IllegalArgumentException("div0")
                    v /= rhs
                }
            }
            return v
        }
        // 幂右结合：2^3^2 = 2^(3^2) = 512；指数绝对值 ≤10000。
        private fun parsePower(): Double {
            val base = parseFactor()
            if (pos < s.length && s[pos] == '^') {
                pos++
                val exp = parsePower()
                if (exp > MAX_EXPONENT || exp < -MAX_EXPONENT) throw IllegalArgumentException("exp")
                val v = base.pow(exp)
                if (!v.isFinite()) throw IllegalArgumentException("pow")
                return v
            }
            return base
        }
        // 后缀 %（除以 100）与 !（阶乘）同级，可连写：50%%、5!%。
        private fun parseFactor(): Double {
            var v = parsePrimary()
            while (pos < s.length && (s[pos] == '%' || s[pos] == '!')) {
                if (s[pos] == '%') { pos++; v /= 100.0 } else { pos++; v = factorial(v) }
            }
            return v
        }
        private fun parsePrimary(): Double {
            if (pos >= s.length) throw IllegalArgumentException("eof")
            if (s[pos] == '-') { pos++; return -parsePrimary() }
            if (s[pos] == '+') { pos++; return parsePrimary() }
            if (s[pos] == '√') {
                pos++
                val v = parsePrimary()
                if (v < 0.0) throw IllegalArgumentException("sqrt")
                return sqrt(v)
            }
            if (s[pos] == '(') {
                pos++
                val v = parseExpr()
                if (pos >= s.length || s[pos] != ')') throw IllegalArgumentException("paren")
                pos++
                return v
            }
            val start = pos
            var dot = false
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) {
                if (s[pos] == '.') {
                    if (dot) throw IllegalArgumentException("dot")
                    dot = true
                }
                pos++
            }
            if (start == pos) throw IllegalArgumentException("number")
            return s.substring(start, pos).toDouble()
        }
        // 阶乘仅非负整数，操作数 ≤1000；中途溢出即非法。
        private fun factorial(v: Double): Double {
            if (v < 0.0 || v > MAX_FACTORIAL || v != v.toLong().toDouble()) throw IllegalArgumentException("fact")
            var r = 1.0
            var n = v.toLong()
            while (n > 1) {
                r *= n--
                if (!r.isFinite()) throw IllegalArgumentException("fact")
            }
            return r
        }
    }
}
