// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import com.jobeen.hime.base.util.JsonUtil
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.encodeToString

/**
 * 图标主题导出 ZIP（纯 JVM，可单测）：包内一份 `<安全名>.json`，
 * 内容与落盘文件同一序列化（[IconThemeStore.save] 同口径），
 * 空值条目先规范化掉。Hime 图标值全是内联（SVG／PNG data URI／
 * 注册表名），无外置图片文件要随包——与来源仓导出（JSON＋PNG
 * 文件）形态一致、条目按 Hime 值形态收敛为单 JSON。
 */
object IconThemeZipExport {

    private val json = JsonUtil.lenient

    /** 导出文件名：主题名小写化只留 `[a-z0-9_-]`，空则 `icon-theme`。 */
    fun fileName(themeName: String): String {
        val slug = themeName.trim().lowercase()
            .map { c -> if (c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_') c else '-' }
            .joinToString("").trim('-')
            .take(48).trim('-')
        return (slug.ifBlank { "icon-theme" }) + ".zip"
    }

    /** 主题 → ZIP 字节（单条目 `<安全名>.json`）。 */
    fun export(theme: HimeIconTheme): ByteArray {
        val normalized = theme.normalized()
        val entryName = fileName(normalized.name).removeSuffix(".zip") + ".json"
        val jsonBytes = json.encodeToString(normalized).toByteArray(Charsets.UTF_8)
        return ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry(entryName))
                zip.write(jsonBytes)
                zip.closeEntry()
            }
        }.toByteArray()
    }
}
