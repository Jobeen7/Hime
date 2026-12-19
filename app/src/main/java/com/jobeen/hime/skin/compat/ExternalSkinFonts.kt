// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.skin.model.SkinFontFace
import com.jobeen.hime.skin.pack.KeyboardSkinDocument

/** Import only declared, local SFNT fonts. No family or global font preference is installed. */
internal object ExternalSkinFonts {
    data class Result(val faces: List<SkinFontFace>, val assets: Map<String, ByteArray>)

    fun parse(
        node: LayoutImport.YamlNode?,
        read: (String) -> ByteArray?,
        issue: (String) -> Unit,
    ): Result {
        if (node == null) return Result(emptyList(), emptyMap())
        val entries = when (node) {
            is LayoutImport.ListNode -> node.items
            is LayoutImport.MapNode, is LayoutImport.Scalar -> listOf(node)
            else -> emptyList()
        }
        val faces = mutableListOf<SkinFontFace>()
        val assets = linkedMapOf<String, ByteArray>()
        val seenNames = mutableSetOf<Pair<String, Int?>>()
        for (entry in entries.take(KeyboardSkinDocument.MAX_FONT_FACES)) {
            val fields = (entry as? LayoutImport.MapNode)?.entries?.toMap().orEmpty()
            fun text(key: String): String? = (fields[key] as? LayoutImport.Scalar)?.text?.trim()
            // Local samples only declare `url`; the external ranges wire syntax is
            // unverified. Ignoring a restriction would turn a PUA face into a general
            // font, so retain no such declaration until its contract is evidenced.
            if ("ranges" in fields) {
                issue("字体范围语法尚未确认，已回退系统字体")
                continue
            }
            val source = text("url") ?: (entry as? LayoutImport.Scalar)?.text?.trim()
            if (source.isNullOrBlank() || source.length > 256 ||
                source.contains('/') || source.contains('\\') || source.contains(':') ||
                source == "." || source == ".." || source.any { it.code < 32 }
            ) {
                issue("字体引用无效，已回退系统字体")
                continue
            }
            val ext = source.substringAfterLast('.', "").lowercase()
            if (ext !in setOf("ttf", "otf", "ttc")) {
                issue("字体格式不支持：$source")
                continue
            }
            val bytes = read("fonts/$source") ?: read(source)
            if (bytes == null) {
                issue("字体资源缺失：$source")
                continue
            }
            val assetId = "fonts/${DigestUtil.sha256Hex(bytes).take(20)}.$ext"
            if (!KeyboardSkinDocument.isValidFont(assetId, bytes)) {
                issue("字体资源格式或尺寸不支持：$source")
                continue
            }
            if (assets.values.sumOf { it.size.toLong() } + bytes.size > KeyboardSkinDocument.MAX_TOTAL_ASSET_BYTES) {
                issue("字体资源总量超限：$source")
                continue
            }
            val name = (text("name") ?: text("family") ?: source.substringBeforeLast('.')).take(128)
            if (name.isBlank()) continue
            val rawWeight = text("weight")
            val weight = rawWeight?.toIntOrNull()?.takeIf { it in 100..900 }
            if (rawWeight != null && weight == null) issue("字体字重无效，按默认字重导入：$source")
            if (!seenNames.add(name.lowercase() to weight)) {
                issue("字体名称重复：$name")
                continue
            }
            faces += SkinFontFace(name, assetId, weight)
            assets[assetId] = bytes
        }
        if (entries.size > KeyboardSkinDocument.MAX_FONT_FACES) issue("字体数量超限，保留前 ${KeyboardSkinDocument.MAX_FONT_FACES} 项")
        if (faces.isNotEmpty()) issue("已导入 ${faces.size} 个皮肤字体；保持源文件声明的回退顺序")
        return Result(faces, assets)
    }
}
