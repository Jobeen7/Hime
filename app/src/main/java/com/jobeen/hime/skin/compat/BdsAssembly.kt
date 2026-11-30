// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

/**
 * 皮肤包真装配（纯函数）：把包内条目装成可渲染布局，不再只列清单。
 *
 * 装配规则（有界、诚实）：
 * - 元信息：包内 Info.txt / info.txt（或 *.ini 首部）的 `name=` 行取名，
 *   缺失回退 fallbackId；
 * - 键位：优先取首个按键位文本（.txt/.ini，与清单同口径）逐行装配，
 *   每行按空白/逗号/分号切分多键（单键包即一行一键）；INI 另支持
 *   `label=value` 行（label 为键名，value 为上屏文本）；
 * - 背景：首个 png/jpg 条目名记入 style（字节由存储层另行落盘）；
 * - 无文本键位时返回 null（纯图片键面无文本无法装配，诚实报无，
 *   绝不编造按键）。
 * 上限与清单一致：键位 64、单键 64 字符；非法输入返回 null 不抛异常。
 */
object BdsAssembly {

    private const val MAX_KEYS = 64
    private const val MAX_KEY_CHARS = 64

    fun assemble(entries: List<Pair<String, ByteArray>>, fallbackId: String): CompatLayout? {
        if (entries.isEmpty()) return null
        val names = entries.map { it.first }
        val textEntries = entries.filter {
            it.first.endsWith(".txt", true) || it.first.endsWith(".ini", true)
        }
        val name = metadataName(entries, fallbackId)
        val rows = mutableListOf<List<CompatKey>>()
        var budget = MAX_KEYS
        for ((entryName, bytes) in textEntries) {
            if (budget <= 0) break
            // Info.txt 只供元信息，不当键位文件（除非它是唯一文本文件）
            val isInfo = entryName.substringAfterLast('/').equals("Info.txt", true)
            if (isInfo && textEntries.size > 1) continue
            val text = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull() ?: continue
            val parsed = parseKeyText(text, budget)
            if (parsed.isNotEmpty()) {
                rows.addAll(parsed)
                budget -= parsed.sumOf { it.size }
            }
        }
        if (rows.isEmpty()) return null
        val background = names.firstOrNull {
            it.endsWith(".png", true) || it.endsWith(".jpg", true)
        }
        return CompatLayout(
            layoutId = fallbackId,
            name = name,
            rows = rows,
            style = CompatStyleSnapshot(backgroundPath = background),
        )
    }

    private fun metadataName(entries: List<Pair<String, ByteArray>>, fallbackId: String): String {
        val info = entries.firstOrNull {
            it.first.substringAfterLast('/').equals("Info.txt", true)
        } ?: return fallbackId
        val text = runCatching { String(info.second, Charsets.UTF_8) }.getOrNull() ?: return fallbackId
        for (line in text.lines()) {
            val t = line.trim()
            if (t.startsWith("name=", true)) {
                val v = t.removePrefix("name=").trim()
                    .trim('"', '\'')
                if (v.isNotEmpty()) return v.take(MAX_KEY_CHARS)
            }
        }
        return fallbackId
    }

    private fun parseKeyText(text: String, budget: Int): List<List<CompatKey>> {
        val rows = mutableListOf<List<CompatKey>>()
        var used = 0
        for (raw in text.lines()) {
            if (used >= budget) break
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            if (line.startsWith("[") && line.endsWith("]")) continue
            val eq = line.indexOf('=')
            if (eq > 0) {
                val label = line.substring(0, eq).trim()
                val value = line.substring(eq + 1).trim().trim('"', '\'')
                if (label.isEmpty() || value.isEmpty()) continue
                rows.add(
                    listOf(
                        CompatKey(
                            label = label.take(MAX_KEY_CHARS),
                            text = value.take(MAX_KEY_CHARS),
                        ),
                    ),
                )
                used++
                continue
            }
            val tokens = line.split(Regex("[\\s,;]+")).map { it.trim() }.filter { it.isNotEmpty() }
            if (tokens.isEmpty()) continue
            val row = tokens.take(budget - used).map {
                CompatKey(label = it.take(MAX_KEY_CHARS), text = it.take(MAX_KEY_CHARS))
            }
            if (row.isNotEmpty()) {
                rows.add(row)
                used += row.size
            }
        }
        return rows
    }
}
