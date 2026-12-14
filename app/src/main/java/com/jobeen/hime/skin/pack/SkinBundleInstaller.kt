// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import android.content.Context
import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.App
import com.jobeen.hime.data.keyboard.theme.FontChoice
import com.jobeen.hime.data.keyboard.theme.GlobalFonts
import com.jobeen.hime.data.keyboard.theme.ThemeArchive
import com.jobeen.hime.skin.compat.CustomLayoutStore
import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.icon.IconThemeStore
import com.jobeen.hime.skin.store.SkinCatalog
import java.io.File
import java.util.UUID
import kotlinx.serialization.encodeToString

/**
 * 整套皮肤包安装／导出漏斗（[SkinBundleArchive] 的落盘半边）。
 *
 * 导入：图标主题／布局／字体先装，主题包绑定改指随包安装的组件
 * 后落为用户主题包；任一步失败回滚本轮已装组件（主题包、图标
 * 主题、布局、字体文件），不留半套。重名不覆盖：主题家族名、
 * 图标主题名冲突时加「（导入）」后缀分配新名，内容与既有图标
 * 主题全同则复用既有（不重复落盘）。
 *
 * 导出：以家族为单位，主题包原文 + 绑定指向的图标主题／布局／
 * 字体一并入包；绑定组件找不到或浅深绑定不一致时整包失败并给
 * 原因码，不静默丢组件导出半套。调用方在 IO 线程调。
 */
object SkinBundleInstaller {

    /** 批量导入上限（与来源仓批量管理同口径）。 */
    const val MAX_BATCH_IMPORTS = 50

    data class InstallResult(
        val themePacks: List<ThemePack>,
        val iconThemeName: String?,
        val layoutId: String?,
    )

    /** 导出失败原因码（UI 只展示通用文案，原因进诊断日志）。 */
    sealed class ExportResult {
        data class Ok(val bytes: ByteArray, val fileName: String) : ExportResult()
        data class Failed(val reason: String) : ExportResult()
    }

    fun install(context: Context, bundle: SkinBundleArchive.Bundle): InstallResult? {
        val root = App.skinLibraryDir
        var createdIconName: String? = null
        var createdLayoutId: String? = null
        var createdFontFileId: String? = null
        val savedPacks = ArrayList<ThemePack>()
        val writtenSoundFiles = ArrayList<File>()
        return runCatching {
            // 字体先装：导入文件经 GlobalFonts 校验落盘，绑定改指新 fileId。
            var fontChoice: FontChoice? = null
            bundle.font?.let { font ->
                fontChoice = when (val choice = font.choice) {
                    is FontChoice.Imported -> {
                        val ext = choice.fileId.substringAfterLast('.', "")
                        val existed = File(
                            GlobalFonts.fontsDir(context), choice.fileId,
                        ).isFile
                        val result = GlobalFonts.importFont(
                            context, font.fileBytes!!, ext,
                        )
                        val ok = result as? GlobalFonts.ImportResult.Ok
                            ?: error("font_import_failed")
                        if (!existed) createdFontFileId = ok.fileId
                        FontChoice.Imported(ok.fileId)
                    }
                    else -> choice
                }
            }
            // 图标主题：内容全同复用既有，否则唯一名落盘。
            var iconName: String? = null
            bundle.iconTheme?.let { icon ->
                val existing = IconThemeStore.list(context).firstOrNull {
                    it.copy(name = icon.name) == icon
                }
                if (existing != null) {
                    iconName = existing.name
                } else {
                    val taken = IconThemeStore.list(context).map { it.name }.toSet()
                    val name = allocateUniqueName(icon.name, taken)
                    IconThemeStore.save(context, icon.copy(name = name))
                    createdIconName = name
                    iconName = name
                }
            }
            // 布局：新 id 落盘，不覆盖用户既有布局。
            var layoutId: String? = null
            bundle.layout?.let { decoded ->
                val taken = CustomLayoutStore.listIds(context).toSet()
                var candidate = "bundle-layout-" + UUID.randomUUID().toString().take(8)
                while (candidate in taken) {
                    candidate = "bundle-layout-" + UUID.randomUUID().toString().take(8)
                }
                val model = decoded.model.copy(layoutId = candidate)
                if (!CustomLayoutStore.saveModel(context, model, decoded.sourceTree)) {
                    error("layout_save_failed")
                }
                createdLayoutId = candidate
                layoutId = candidate
            }
            // 背景图恢复（失败整包回滚，不静默丢图）。
            bundle.background?.let { bg ->
                if (!ThemeArchive.restoreBackgroundAsset(root, bg)) {
                    error("background_restore_failed")
                }
            }
            // 主题包：家族名冲突加后缀，绑定改指随包组件后落盘。
            val existingNames = ThemePackStore.packs().map { it.name }.toSet()
            val existingFamilies = ThemePackStore.families().map { it.familyId }.toSet()
            val packs = listOfNotNull(bundle.lightTheme, bundle.darkTheme)
            val needsRename = packs.any { pack ->
                pack.name in existingNames ||
                    familyIdFor(pack.name) in existingFamilies
            }
            val suffix = if (needsRename) {
                var index = 1
                var candidate = "（导入）"
                while (packs.any { it.name + candidate in existingNames }) {
                    index++
                    candidate = "（导入 $index）"
                }
                candidate
            } else {
                ""
            }
            for (pack in packs) {
                var skinId = UserThemePack.ID_PREFIX + "bundle-" +
                    UUID.randomUUID().toString().take(8)
                while (SkinCatalog.get(root, skinId) != null) {
                    skinId = UserThemePack.ID_PREFIX + "bundle-" +
                        UUID.randomUUID().toString().take(8)
                }
                val binding = pack.binding.copy(
                    font = fontChoice ?: pack.binding.font,
                    // 字体集指向导入文件时改指随包安装的新 fileId；
                    // 命名字体集（无注册表）原样保留名字。
                    fontSet = if (fontChoice != null &&
                        pack.binding.fontSet?.startsWith("file:") == true
                    ) {
                        FontChoice.store(fontChoice)
                    } else {
                        pack.binding.fontSet
                    },
                    iconThemeId = iconName ?: pack.binding.iconThemeId,
                    layoutId = layoutId ?: pack.binding.layoutId,
                )
                val installed = pack.copy(
                    skinId = skinId,
                    assetPath = "skins/$skinId/${UserThemePack.PACK_FILE_NAME}",
                    name = pack.name + suffix,
                    binding = binding,
                )
                if (!UserThemePack.savePack(root, installed)) {
                    error("theme_save_failed")
                }
                savedPacks.add(installed)
                // keySounds 音频落进包目录（引用相对路径不变，
                // installFiles 按新 skinId 解析）；失败整包回滚。
                if (bundle.sounds.isNotEmpty()) {
                    val packDir = SkinCatalog.skinDir(root, skinId).canonicalFile
                    for ((ref, data) in bundle.sounds) {
                        val target = File(packDir, ref).canonicalFile
                        if (!target.path.startsWith(
                                packDir.path + File.separator,
                            )
                        ) {
                            error("sound_path_invalid")
                        }
                        target.parentFile?.mkdirs()
                        target.writeBytes(data)
                        writtenSoundFiles.add(target)
                    }
                }
            }
            savedPacks.forEach { ThemePackStore.addUserPack(it) }
            InstallResult(savedPacks.toList(), iconName, layoutId)
        }.getOrElse { error ->
            // 回滚本轮已装组件（逆序），既有组件不动。
            writtenSoundFiles.forEach { runCatching { it.delete() } }
            savedPacks.asReversed().forEach { pack ->
                runCatching { UserThemePack.delete(root, pack.skinId) }
                ThemePackStore.removeUserPack(pack.skinId)
            }
            createdLayoutId?.let {
                runCatching { CustomLayoutStore.delete(context, it) }
            }
            createdIconName?.let {
                runCatching { IconThemeStore.delete(context, it) }
            }
            createdFontFileId?.let {
                runCatching { GlobalFonts.deleteImported(context, it) }
            }
            DiagLog.w(
                "skin-bundle", "install_failed",
                mapOf("error" to error.javaClass.simpleName),
            )
            null
        }
    }

    /** 导出一家族整套包（双模主题＋绑定图标／布局／字体＋背景图）。 */
    fun exportFamily(context: Context, family: ThemePackFamily): ExportResult {
        val root = App.skinLibraryDir
        fun packBytes(pack: ThemePack): ByteArray? {
            val bytes = if (pack.skinId.startsWith(UserThemePack.ID_PREFIX)) {
                val file = UserThemePack.packFile(root, pack.skinId)
                if (!file.isFile || file.length() > ThemePackParser.MAX_THEME_BYTES) {
                    null
                } else {
                    runCatching { file.readBytes() }.getOrNull()
                }
            } else {
                runCatching {
                    context.assets.open(pack.assetPath).use { it.readBytes() }
                }.getOrNull()?.takeIf { it.size <= ThemePackParser.MAX_THEME_BYTES }
            }
            // 原文须能解析回同一包（防盘上文件被外部改坏后导出坏包）。
            val parsed = bytes?.let {
                ThemePackParser.parse(it, pack.skinId, pack.assetPath)
            }
            return bytes?.takeIf { parsed is ThemePackResult.Ok }
        }
        val lightBytes = family.light?.let {
            packBytes(it) ?: return ExportResult.Failed("light_theme_unreadable")
        }
        val darkBytes = family.dark?.let {
            packBytes(it) ?: return ExportResult.Failed("dark_theme_unreadable")
        }
        if (lightBytes == null && darkBytes == null) {
            return ExportResult.Failed("no_theme")
        }
        // 浅深绑定须一致才整套导出（不一致分别导出，不猜哪套为准）。
        val lightBinding = family.light?.binding
        val darkBinding = family.dark?.binding
        if (lightBinding != null && darkBinding != null) {
            val sameIcon = lightBinding.iconThemeId == darkBinding.iconThemeId ||
                lightBinding.iconThemeId == null || darkBinding.iconThemeId == null
            val sameLayout = lightBinding.layoutId == darkBinding.layoutId ||
                lightBinding.layoutId == null || darkBinding.layoutId == null
            val sameFont = lightBinding.font == darkBinding.font ||
                lightBinding.font == null || darkBinding.font == null
            val sameFontSet = lightBinding.fontSet == darkBinding.fontSet ||
                lightBinding.fontSet == null || darkBinding.fontSet == null
            if (!sameIcon || !sameLayout || !sameFont || !sameFontSet) {
                return ExportResult.Failed("binding_mismatch")
            }
        }
        val binding = family.binding(isDark = false)
        var iconBytes: ByteArray? = null
        binding.iconThemeId?.takeIf { it.isNotBlank() }?.let { id ->
            val stored = IconThemeStore.load(context, id)
                ?: IconThemeStore.load(context, id.removePrefix("icon:"))
            val theme: HimeIconTheme? = stored ?: ThemePackStore.iconPackFor(context, id)
                ?.let { pack ->
                    runCatching {
                        context.assets.open(pack.assetPath).use { it.readBytes() }
                    }.getOrNull()?.let { IconThemeParser.parseFullTheme(it) }
                }
            if (theme == null) return ExportResult.Failed("icon_theme_missing")
            iconBytes = JsonUtil.lenient.encodeToString(theme)
                .toByteArray(Charsets.UTF_8)
        }
        var layoutBytes: ByteArray? = null
        binding.layoutId?.takeIf { it.isNotBlank() }?.let { id ->
            val decoded = CustomLayoutStore.loadModel(context, id)
            layoutBytes = when {
                decoded != null -> LayoutModelJson.encode(
                    decoded.model, decoded.sourceTree,
                ).toByteArray(Charsets.UTF_8)
                else -> LayoutPackStore.model(id)?.let { model ->
                    LayoutModelJson.encode(model).toByteArray(Charsets.UTF_8)
                }
            } ?: return ExportResult.Failed("layout_missing")
        }
        var font: SkinBundleArchive.FontComponent? = null
        binding.font?.let { choice ->
            font = when (choice) {
                is FontChoice.Imported -> {
                    val file = File(GlobalFonts.fontsDir(context), choice.fileId)
                    if (!file.isFile ||
                        file.length() > GlobalFonts.MAX_IMPORT_BYTES
                    ) {
                        return ExportResult.Failed("font_file_missing")
                    }
                    val bytes = runCatching { file.readBytes() }.getOrNull()
                        ?: return ExportResult.Failed("font_file_missing")
                    SkinBundleArchive.FontComponent(choice, choice.fileId, bytes)
                }
                else -> SkinBundleArchive.FontComponent(choice)
            }
        }
        // 字体集指向导入字体文件时，文件经 font 组件随包（单字体
        // 绑定缺席时补上；两者都指向导入文件且不同则整包失败，
        // 不静默丢一套）。
        binding.fontSet?.let { setName ->
            val resolved = GlobalFonts.resolveFontSetName(setName)
            if (resolved is FontChoice.Imported) {
                val existing = font?.choice
                if (existing != null && existing != resolved) {
                    return ExportResult.Failed("font_set_conflict")
                }
                if (font == null) {
                    val file = File(GlobalFonts.fontsDir(context), resolved.fileId)
                    if (!file.isFile ||
                        file.length() > GlobalFonts.MAX_IMPORT_BYTES
                    ) {
                        return ExportResult.Failed("font_file_missing")
                    }
                    val bytes = runCatching { file.readBytes() }.getOrNull()
                        ?: return ExportResult.Failed("font_file_missing")
                    font = SkinBundleArchive.FontComponent(
                        resolved, resolved.fileId, bytes,
                    )
                }
            }
        }
        // keySounds 音频文件随包：引用缺文件整包失败，不静默丢音效。
        val soundRefs = listOfNotNull(family.light, family.dark)
            .flatMap { pack ->
                listOfNotNull(
                    pack.keySounds.click,
                    pack.keySounds.delete,
                    pack.keySounds.modifier,
                )
            }.toSet()
        val sounds = LinkedHashMap<String, ByteArray>()
        for (ref in soundRefs) {
            var data: ByteArray? = null
            for (pack in listOfNotNull(family.light, family.dark)) {
                data = if (pack.skinId.startsWith(UserThemePack.ID_PREFIX)) {
                    val file = File(SkinCatalog.skinDir(root, pack.skinId), ref)
                    if (file.isFile &&
                        file.length() in 1..SkinBundleArchive.MAX_SOUND_BYTES
                    ) {
                        runCatching { file.readBytes() }.getOrNull()
                    } else {
                        null
                    }
                } else {
                    val dir = pack.assetPath.substringBeforeLast('/', "")
                    val assetPath = if (dir.isEmpty()) ref else "$dir/$ref"
                    runCatching {
                        context.assets.open(assetPath).use { it.readBytes() }
                    }.getOrNull()?.takeIf {
                        it.isNotEmpty() &&
                            it.size <= SkinBundleArchive.MAX_SOUND_BYTES
                    }
                }
                if (data != null) break
            }
            sounds[ref] = data
                ?: return ExportResult.Failed("sound_file_missing")
        }
        // 背景图：皮肤库文件嵌字节；内置资产对端同版本已有，不嵌；
        // 两处都没有即绑定资产已丢，整包失败不静默。
        var background: ThemeArchive.BackgroundAsset? = null
        val backgroundId = listOfNotNull(family.light, family.dark)
            .firstNotNullOfOrNull { it.backgroundImage }
        if (backgroundId != null) {
            val file = File(root, "assets/$backgroundId")
            val builtin = runCatching {
                context.assets.open("skin/$backgroundId").use { true }
            }.getOrNull() != null
            when {
                file.isFile -> {
                    if (file.length() > ThemeArchive.MAX_ENTRY_BYTES) {
                        return ExportResult.Failed("background_too_large")
                    }
                    val bytes = runCatching { file.readBytes() }.getOrNull()
                        ?: return ExportResult.Failed("background_unreadable")
                    background = ThemeArchive.BackgroundAsset(backgroundId, bytes)
                }
                builtin -> Unit
                else -> return ExportResult.Failed("background_missing")
            }
        }
        val bytes = SkinBundleArchive.export(
            SkinBundleArchive.Components(
                name = family.displayName,
                lightThemeJson = lightBytes,
                darkThemeJson = darkBytes,
                iconThemeJson = iconBytes,
                layoutJson = layoutBytes,
                font = font,
                background = background,
                sounds = sounds,
            ),
        ) ?: return ExportResult.Failed("bundle_invalid")
        val safeName = family.familyId.ifBlank { "skin" }
        return ExportResult.Ok(bytes, "hime-skin-$safeName.zip")
    }

    /**
     * 批量删除用户主题包：逐套删文件＋登记＋内存缓存，返回
     * (已删 skinId, 失败 skinId)。生效家族清理归调用方（UI 态）。
     */
    fun batchDeleteUserPacks(packs: List<ThemePack>): Pair<List<String>, List<String>> {
        val deleted = ArrayList<String>()
        val failed = ArrayList<String>()
        for (pack in packs) {
            val ok = runCatching {
                UserThemePack.delete(App.skinLibraryDir, pack.skinId)
            }.getOrDefault(false)
            if (ok) {
                ThemePackStore.removeUserPack(pack.skinId)
                deleted.add(pack.skinId)
            } else {
                failed.add(pack.skinId)
            }
        }
        return deleted to failed
    }

    private fun allocateUniqueName(preferred: String, taken: Set<String>): String {
        val base = preferred.trim().take(60).ifBlank { "导入图标主题" }
        if (base !in taken) return base
        val imported = base + "（导入）"
        if (imported !in taken) return imported
        var index = 2
        while (true) {
            val candidate = imported + " " + index
            if (candidate !in taken) return candidate
            index++
        }
    }
}
