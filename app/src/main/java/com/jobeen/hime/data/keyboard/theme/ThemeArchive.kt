// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.keyboard.theme

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.theme.CompactTheme
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.Serializable

/**
 * 皮肤包归档（ZIP）导出/导入 v1。
 *
 * 与二维码分享并存的新口径，不替换、不砍现有二维码：归档内
 * theme.json 就是二维码体的同一份 CompactTheme JSON（ThemeCode
 * encode 去掉 `IMEKBTHEME:` 前缀后的体，同一序列化，不另造一套）；
 * manifest.json 只做格式/版本/主题 id 校验。导入走主题清单 JSON
 * 的同一主题模型（CompactTheme.toKeyboardTheme），不另写主题解析。
 * 纯 JVM 逻辑，不触 Android 框架，可主机单测。
 *
 * 落盘/分享的 UI 入口不在本对象：皮肤库页（BuiltinThemeScreen，
 * 设置页）本批禁碰，⋮ 菜单的“导出归档 ZIP”项由后续接线补；
 * 调用方用 [writeArchiveZip] 写 cacheDir/shared/ 下的文件后走
 * 既有 FileProvider 分享（与 shareTheme 同款路径）。
 */
object ThemeArchive {

    const val FORMAT = "hime-theme-archive"
    const val VERSION = 1
    const val THEME_ENTRY = "theme.json"
    const val MANIFEST_ENTRY = "manifest.json"

    /** 单条目上限 1 MiB（主题 JSON 只有几 KB；Zip bomb 防护）。 */
    const val MAX_ENTRY_BYTES = 1024 * 1024

    /** 整包上限 2 MiB（与 SkinOverrides.MAX_PATCH_BYTES 同口径）。 */
    const val MAX_ARCHIVE_BYTES = 2 * 1024 * 1024

    private const val MAX_ENTRIES = 16

    private val json = JsonUtil.lenient

    @Serializable
    data class Manifest(
        val format: String,
        val version: Int,
        val themeId: String,
        val themeName: String,
    )

    /** 导出：主题 → ZIP 字节（theme.json + manifest.json 两条目）。 */
    fun export(theme: KeyboardTheme): ByteArray {
        val themeJson = json.encodeToString(CompactTheme.from(theme))
        val manifestJson = json.encodeToString(
            Manifest(FORMAT, VERSION, theme.id, theme.name),
        )
        return ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zos ->
                zos.putNextEntry(ZipEntry(THEME_ENTRY))
                zos.write(themeJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry(MANIFEST_ENTRY))
                zos.write(manifestJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }.toByteArray()
    }

    /**
     * 导入：ZIP 字节 → 主题；任一校验失败返回 null，不抛。
     * 只认本格式 v1 的两个已知条目：缺 theme.json、缺 manifest、
     * 格式/版本不对、manifest 主题 id 与 theme.json 不符、未知条目、
     * 重复条目、条目超限，一律拒收。
     */
    fun import(bytes: ByteArray): KeyboardTheme? {
        if (bytes.isEmpty() || bytes.size > MAX_ARCHIVE_BYTES) return null
        return runCatching {
            var themeJson: String? = null
            var manifest: Manifest? = null
            var entries = 0
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    entries++
                    if (entries > MAX_ENTRIES) return null
                    val name = entry.name
                    if (name != THEME_ENTRY && name != MANIFEST_ENTRY) return null
                    val data = zip.readCapped(MAX_ENTRY_BYTES) ?: return null
                    when (name) {
                        THEME_ENTRY -> {
                            if (themeJson != null) return null
                            themeJson = data.toString(Charsets.UTF_8)
                        }
                        MANIFEST_ENTRY -> {
                            if (manifest != null) return null
                            manifest = json.decodeFromString(
                                data.toString(Charsets.UTF_8),
                            )
                        }
                    }
                    entry = zip.nextEntry
                }
            }
            val meta = manifest ?: return null
            if (meta.format != FORMAT || meta.version != VERSION) return null
            val themeText = themeJson ?: return null
            val theme = json.decodeFromString<CompactTheme>(themeText).toKeyboardTheme()
            if (meta.themeId != theme.id) return null
            theme
        }.getOrNull()
    }

    /** 归档文件名：hime-theme-<主题 id 清洗后>.zip（只留字母数字 . - _）。 */
    fun archiveFileName(theme: KeyboardTheme): String {
        val safe = theme.id.map {
            if (it.isLetterOrDigit() || it == '-' || it == '_' || it == '.') it else '_'
        }.joinToString("").ifBlank { "theme" }
        return "hime-theme-$safe.zip"
    }

    /** 写 zip 到文件（DiagExport.writeDiagZip 同款：自动建父目录），返回落盘文件。 */
    fun writeArchiveZip(zipFile: File, theme: KeyboardTheme): File {
        zipFile.parentFile?.mkdirs()
        zipFile.writeBytes(export(theme))
        return zipFile
    }

    /** 限长读一条目：超限返回 null（ZipInputStream 本身不设上限）。 */
    private fun ZipInputStream.readCapped(limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = read(buf)
            if (n < 0) break
            total += n
            if (total > limit) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
