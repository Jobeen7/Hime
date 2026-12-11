/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.jobeen.hime.skin.compat

/**
 * 皮肤包 INI 解析：只认精确 ASCII 段名与键名（`[A-Z0-9_]` / `[A-Z0-9_]+`）。
 * 不合规的段/键一律忽略——形似的诱饵字段（如带零宽字符的段名）不会覆盖真字段。
 * 无段头的键归入 `GLOBAL` 段；`;`/`#` 开头行不是键值行。
 * FMT-m11：注释不只在行首判——段行先剥行尾注释再匹配（`[PANEL] ; 注释`
 * 不再作废整个段），值同样按 `;`/`#` 剥内联注释（`SIZE=1080, 240 ; x`
 * 不再判坏尺寸）。
 */
class BdsIni(text: String) {
    val sections = linkedMapOf<String, MutableMap<String, String>>()

    init {
        var section = "GLOBAL"
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.startsWith('[')) {
                // FMT-m11：段行先剥行尾注释再匹配。
                val head = line.substringBefore(';').substringBefore('#').trim()
                section = if (head.matches(Regex("\\[[A-Za-z0-9_]+]"))) {
                    head.substring(1, head.length - 1)
                } else {
                    ""
                }
                if (section.isNotEmpty()) sections.getOrPut(section) { linkedMapOf() }
            } else if ('=' in line && !line.startsWith(';') && !line.startsWith('#')) {
                val key = line.substringBefore('=').trim()
                if (section.isNotEmpty() && key.matches(Regex("[A-Z0-9_]+"))) {
                    // FMT-m11：值按 `;`/`#` 剥内联注释。
                    val value = line.substringAfter('=')
                        .substringBefore(';').substringBefore('#').trim()
                    sections.getOrPut(section) { linkedMapOf() }[key] = value
                }
            }
        }
    }

    operator fun get(section: String): Map<String, String> = sections[section].orEmpty()
}
