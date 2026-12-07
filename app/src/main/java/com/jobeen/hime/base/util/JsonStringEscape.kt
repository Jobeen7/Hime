// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.util

/**
 * JSON 字符串转义（纯 Kotlin，无依赖）：
 * 将字符串转义为 JSON 字符串内容（不含外层引号），口径 RFC 8259——
 * `"`、`\`、`\n`、`\r`、`\t`、`\b`、`\f` 用短式，其余 U+0020 以下
 * 控制字符用 `\uXXXX`。
 *
 * 原先三份同形手写转义并存（AiRealClient／UserDictMergeSafety／
 * TranslationService），且 `\b`／`\f` 覆盖已分叉（两份作 `\u0008`／
 * `\u000c`，一份作短式）；现只此一处定义，三处改调这里。
 * （第七遍 w7-g2 N7-P2-1。）
 *
 * 不走 [JsonUtil]：engine/rime 层不引 kotlinx.serialization（UserDict
 * 的迷你 JSON 解析器 KDoc 明言不引入新依赖），共享版须为纯 Kotlin。
 */
object JsonStringEscape {

    /** 转义为 JSON 字符串内容（不含外层引号）。 */
    fun escape(s: String): String = buildString(s.length + 16) {
        for (c in s) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> {
                    if (c < ' ') {
                        append("\\u")
                        append(c.code.toString(16).padStart(4, '0'))
                    } else {
                        append(c)
                    }
                }
            }
        }
    }

    /** 转义并加外层引号。 */
    fun quote(s: String): String = "\"" + escape(s) + "\""
}
