// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.keyboard.theme

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.theme.CompactTheme
import com.jobeen.hime.skin.image.SkinImageStoreLogic
import com.jobeen.hime.skin.image.UserBackgroundStoreLogic
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.Serializable

/**
 * 皮肤包归档（ZIP）导出/导入 v2。
 *
 * 与二维码分享并存的新口径，不替换、不砍现有二维码：归档内
 * theme.json 就是二维码体的同一份 CompactTheme JSON（ThemeCode
 * encode 去掉 `IMEKBTHEME:` 前缀后的体，同一序列化，不另造一套）；
 * manifest.json 只做格式/版本/主题 id 校验。导入走主题清单 JSON
 * 的同一主题模型（CompactTheme.toKeyboardTheme），不另写主题解析。
 * 纯 JVM 逻辑，不触 Android 框架，可主机单测。
 *
 * 背景图资产（L1 接线）：theme.json 的 `backgroundImageAsset`
 * 只记资产 id；非内置背景图的字节随包嵌为第三条目（条目名即资产
 * id，导入时按 theme.json 的 id 认领）。内置资产（APK 包内
 * `skin/` 下，如风景图（`scenery/` 目录内 png）不嵌字节——对端同版本
 * 应用已有，嵌字节只会冲破单条目 1 MiB／整包 2 MiB 上限（风景
 * 照片单张可达 2.2 MiB）；只嵌皮肤库文件（用户背景图等，导入
 * 校验上限 1 MiB，恰好 fits）。调用方（皮肤页）负责分辨内置与
 * 皮肤库文件，见 BuiltinThemeScreen.resolveArchiveBackground。
 *
 * v2 合并口径（B 批 M-H8 × D 批 L1，合入时统一为一种格式）：
 * 条目命名取 D 批（条目名即资产 id，精确可逆、无基名碰撞，不取
 * B 批的 `assets/<基名>` 写法）；不嵌内置（D 批导出三条件门控
 * 不变）；版本号取 B 批的 2，导入接受 v1/v2 两版（v1 归档仍可
 * 导入）；结果取一种类型（D 批的 [ArchiveImport]，另加 B 批的
 * 丢图标志 [ArchiveImport.backgroundImageMissing]）。B 批的
 * `sanitizeAssetEntryName`／`isSafeAssetEntryName` 不留——D 批命
 * 名下条目名即经 `isSafeAssetId` 校验的资产 id 本身，不做有损的
 * 基名变换，无需另设清洗函数。
 *
 * 落盘/分享的 UI 入口：皮肤库页（BuiltinThemeScreen，设置页）
 * ⋮ 菜单“导出归档 ZIP”项（L1 已接线）与“导入归档 ZIP”项；
 * 调用方用 [writeArchiveZip] 写 cacheDir/shared/ 下的文件后走
 * 既有 FileProvider 分享（与 shareTheme 同款路径）。
 */
object ThemeArchive {

    const val FORMAT = "hime-theme-archive"
    const val VERSION = 2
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

    /**
     * 归档内嵌的背景图资产：资产 id 与字节（内容寻址 id 与字节须一致，
     * 由导入恢复方校验；此处只做等值比较，字节按内容判等）。
     */
    data class BackgroundAsset(val assetId: String, val bytes: ByteArray) {
        override fun equals(other: Any?): Boolean =
            other is BackgroundAsset &&
                assetId == other.assetId && bytes.contentEquals(other.bytes)

        override fun hashCode(): Int = 31 * assetId.hashCode() + bytes.contentHashCode()
    }

    /**
     * 导入结果：主题 + 随包的背景图资产（无则 null）。
     * [backgroundImageMissing] 为 true = 主题声明了背景图但归档内无
     * 对应条目（v1 归档，或导出时未给字节）——图已丢，调用方须如实
     * 提示用户，不静默当作纯色主题导入。
     */
    data class ArchiveImport(
        val theme: KeyboardTheme,
        val backgroundAsset: BackgroundAsset?,
        val backgroundImageMissing: Boolean,
    )

    /**
     * 导出：主题 → ZIP 字节（theme.json + manifest.json 两条目；
     * 有 [background] 时加第三条目，条目名即资产 id）。
     * 背景只在同时满足三条时才嵌：id 与主题声明的
     * backgroundImageAsset 一致、id 安全、字节 ≤ 单条目上限；
     * 任一不满足即不嵌（fail-closed，不写悬空条目），id 仍在
     * theme.json 里，对端按缺失资产回落颜色。
     */
    fun export(theme: KeyboardTheme, background: BackgroundAsset? = null): ByteArray {
        val compact = CompactTheme.from(theme)
        val themeJson = json.encodeToString(compact)
        val manifestJson = json.encodeToString(
            Manifest(FORMAT, VERSION, theme.id, theme.name),
        )
        val bg = background?.takeIf {
            it.assetId == compact.colors.backgroundImageAsset &&
                SkinImageStoreLogic.isSafeAssetId(it.assetId) &&
                it.bytes.size <= MAX_ENTRY_BYTES
        }
        return ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zos ->
                zos.putNextEntry(ZipEntry(THEME_ENTRY))
                zos.write(themeJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry(MANIFEST_ENTRY))
                zos.write(manifestJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                if (bg != null) {
                    zos.putNextEntry(ZipEntry(bg.assetId))
                    zos.write(bg.bytes)
                    zos.closeEntry()
                }
            }
        }.toByteArray()
    }

    /**
     * 导入：ZIP 字节 → 主题；任一校验失败返回 null，不抛。
     * 只认本格式 v1/v2 的两个已知条目 + 至多一个背景图条目：缺 theme.json、
     * 缺 manifest、格式/版本不对（v1/v2 之外）、manifest 主题 id 与 theme.json 不符、
     * 未知条目、重复条目、条目超限，一律拒收。背景条目按 theme.json
     * 的 backgroundImageAsset 认领（与之不符的条目按未知条目拒收）；
     * 条目顺序不限（背景条目可在 theme.json 之前）。主题声明了背景图
     * 但归档内无对应条目时不拒收（v1 归档仍可导入），以
     * [ArchiveImport.backgroundImageMissing] 标明丢图。
     */
    fun import(bytes: ByteArray): KeyboardTheme? = importWithAssets(bytes)?.theme

    /** 导入（含背景图资产）：与 [import] 同校验，另带认领到的背景字节。 */
    fun importWithAssets(bytes: ByteArray): ArchiveImport? {
        if (bytes.isEmpty() || bytes.size > MAX_ARCHIVE_BYTES) return null
        return runCatching {
            var themeJson: String? = null
            var manifest: Manifest? = null
            val backgroundCandidates = mutableMapOf<String, ByteArray>()
            var entries = 0
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    entries++
                    if (entries > MAX_ENTRIES) return null
                    val name = entry.name
                    val data = zip.readCapped(MAX_ENTRY_BYTES) ?: return null
                    when {
                        name == THEME_ENTRY -> {
                            if (themeJson != null) return null
                            themeJson = data.toString(Charsets.UTF_8)
                        }
                        name == MANIFEST_ENTRY -> {
                            if (manifest != null) return null
                            manifest = json.decodeFromString(
                                data.toString(Charsets.UTF_8),
                            )
                        }
                        else -> {
                            // 背景图候选：名字须为安全资产 id；是否真是本主题
                            // 的背景图，待 theme.json 解析后按 id 认领。
                            if (!SkinImageStoreLogic.isSafeAssetId(name)) return null
                            if (backgroundCandidates.putIfAbsent(name, data) != null) return null
                        }
                    }
                    entry = zip.nextEntry
                }
            }
            val meta = manifest ?: return null
            if (meta.format != FORMAT || (meta.version != 1 && meta.version != VERSION)) return null
            val themeText = themeJson ?: return null
            val compact = json.decodeFromString<CompactTheme>(themeText)
            val theme = compact.toKeyboardTheme()
            if (meta.themeId != theme.id) return null
            val backgroundAssetId = compact.colors.backgroundImageAsset
            // 除认领的背景条目外不得有其他未知条目（严格口径不变）。
            if (backgroundCandidates.keys.any { it != backgroundAssetId }) return null
            val background = backgroundAssetId?.let { id ->
                backgroundCandidates[id]?.let { BackgroundAsset(id, it) }
            }
            ArchiveImport(
                theme,
                background,
                backgroundAssetId != null && background == null,
            )
        }.getOrNull()
    }

    /** 归档文件名：hime-theme-<主题 id 清洗后>.zip（只留字母数字 . - _）。 */
    fun archiveFileName(theme: KeyboardTheme): String {
        val safe = theme.id.map {
            if (it.isLetterOrDigit() || it == '-' || it == '_' || it == '.') it else '_'
        }.joinToString("").ifBlank { "theme" }
        return "hime-theme-$safe.zip"
    }

    /**
     * 恢复随包背景图到皮肤库 `assets/<assetId>`（与导出侧
     * resolveArchiveBackground 读的路径同口径：皮肤库相对路径
     * 资产，如 `skins/pack-x/assets/bg.png`，不只内容寻址的
     * 用户背景 id）。校验：id 安全、字节是合法图片且不超单条目
     * 上限、目标 canonical 路径在 assets/ 内；内容寻址 id 另须
     * 字节哈希与 id 一致。目标已有不同字节文件时拒绝覆盖
     * （可能是已装皮肤的图），返回 false 由调用方如实提示丢图。
     */
    fun restoreBackgroundAsset(libraryDir: File, asset: BackgroundAsset): Boolean {
        val assetId = asset.assetId
        if (!SkinImageStoreLogic.isSafeAssetId(assetId)) return false
        if (asset.bytes.size > MAX_ENTRY_BYTES) return false
        if (!UserBackgroundStoreLogic.isValidImage(asset.bytes)) return false
        if (assetId.startsWith(UserBackgroundStoreLogic.ASSET_DIR + "/") &&
            UserBackgroundStoreLogic.assetIdFor(asset.bytes) != assetId
        ) {
            return false
        }
        val assetsDir = File(libraryDir, "assets")
        val file = File(assetsDir, assetId)
        val assetsCanonical = runCatching { assetsDir.canonicalPath }.getOrNull()
            ?: return false
        val fileCanonical = runCatching { file.canonicalPath }.getOrNull()
            ?: return false
        if (!fileCanonical.startsWith(assetsCanonical + File.separator)) return false
        if (file.isFile) {
            return runCatching { file.readBytes().contentEquals(asset.bytes) }
                .getOrDefault(false)
        }
        return runCatching {
            file.parentFile?.mkdirs()
            file.writeBytes(asset.bytes)
            true
        }.getOrDefault(false)
    }

    /** 写 zip 到文件（DiagExport.writeDiagZip 同款：自动建父目录），返回落盘文件。 */
    fun writeArchiveZip(
        zipFile: File,
        theme: KeyboardTheme,
        background: BackgroundAsset? = null,
    ): File {
        zipFile.parentFile?.mkdirs()
        zipFile.writeBytes(export(theme, background))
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
