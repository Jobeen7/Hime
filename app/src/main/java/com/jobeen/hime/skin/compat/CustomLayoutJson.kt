// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * 自定义布局 JSON 序列化（纯函数，无文件 IO）：CompatLayout 与存储文件
 * `rows[].keys[]` 互转，与 CustomLayoutReader 同结构同口径。
 * 序列化不抛异常（非法返回 null）；反序列化复用 CustomLayoutReader。
 * 落盘（原子写、容量上限）由 CustomLayoutStore 负责。
 */
object CustomLayoutJson {

    fun toJson(layout: CompatLayout): String {
        val sb = StringBuilder()
        sb.append("{\"name\":").append(quoted(layout.name))
        sb.append(",\"background\":").append(quoted(layout.style.backgroundPath.orEmpty()))
        sb.append(",\"accent\":").append(quoted(layout.style.accentColor.orEmpty()))
        sb.append(",\"rows\":[")
        layout.rows.forEachIndexed { ri, row ->
            if (ri > 0) sb.append(",")
            sb.append("{\"keys\":[")
            row.forEachIndexed { ki, key ->
                if (ki > 0) sb.append(",")
                sb.append("{\"label\":").append(quoted(key.label))
                sb.append(",\"text\":").append(quoted(key.text))
                sb.append(",\"width\":").append(key.widthWeight.toString())
                sb.append("}")
            }
            sb.append("]}")
        }
        sb.append("]}")
        return sb.toString()
    }

    fun fromJson(text: String, layoutId: String): CompatLayout? {
        if (text.isBlank()) return null
        val tree = runCatching {
            Json.parseToJsonElement(text).jsonObject
        }.getOrNull() ?: return null
        return CustomLayoutReader.parse(tree, layoutId)
    }

    private fun quoted(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (c < ' ') sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                    else sb.append(c)
                }
            }
        }
        sb.append("\"")
        return sb.toString()
    }
}
