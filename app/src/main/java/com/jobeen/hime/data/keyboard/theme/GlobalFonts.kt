// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.keyboard.theme

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.edit
import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.ui.theme.AppAppearance
import java.io.File

/**
 * 全局字体（外观轮第 3 项）：按 Hime 文本角色重映射的 8 角色。
 *
 * 分层链与全局样式一致：皮肤内逐角色 ＞ 皮肤内字体 ＞ 全局字体
 * ＞ 系统默认（2026-10-29 item-1 补皮肤逐角色层；此前为皮肤
 * 单值 fontFamily 指定时全部角色都用它）。皮肤未指定时各角色
 * 独立取全局选择。未知字体／缺失文件一律回落系统默认，绝不
 * 空白、绝不崩。
 *
 * 偏好文件与应用外观共用 `appearance_settings`（键名前缀
 * `font.*`）；每次字体保存版本＋1（缓存失效与键盘刷新门控用）。
 */
enum class FontRole(val stored: String) {
    KEY("key"),
    CANDIDATE("candidate"),
    COMMENT("comment"),
    INDEX("index"),
    POPUP("popup"),
    PREEDIT("preedit"),
    TOOLBAR("toolbar"),
    SIDEPANEL("sidepanel"),
}

/** 字体选择：跟随／系统族／导入文件／内置主题字体。 */
sealed class FontChoice {
    data object Follow : FontChoice()
    data class System(val family: String) : FontChoice()
    data class Imported(val fileId: String) : FontChoice()
    /** 内置主题字体（C7）：fontId 为 [BundledThemeFonts] 登记清单内的 id。 */
    data class Bundled(val fontId: String) : FontChoice()

    companion object {
        fun parse(raw: String?): FontChoice {
            return when {
                raw == null || raw == "follow" -> Follow
                raw == "sans" -> System("sans-serif")
                raw == "serif" -> System("serif")
                raw == "mono" -> System("monospace")
                // 导入字体只认 fonts 目录内的合法文件名：恢复/绑定来的
                // file:../../ 等穿越路径一律回落跟随，不喂原生字体解析。
                raw.startsWith("file:") &&
                    GlobalFonts.isDeletableFileName(raw.removePrefix("file:")) ->
                    Imported(raw.removePrefix("file:"))
                raw.startsWith("bundled:") -> {
                    val id = raw.removePrefix("bundled:").trim().lowercase()
                    val known = com.jobeen.hime.skin.font.BundledThemeFonts.isKnown(id)
                    if (known) Bundled(id) else Follow
                }
                else -> Follow
            }
        }

        fun store(choice: FontChoice): String = when (choice) {
            Follow -> "follow"
            is System -> when (choice.family) {
                "sans-serif" -> "sans"
                "serif" -> "serif"
                "monospace" -> "mono"
                else -> "follow"
            }
            is Imported -> "file:${choice.fileId}"
            is Bundled -> "bundled:${choice.fontId}"
        }
    }
}

object GlobalFonts {
    const val PREFS_NAME = AppAppearance.PREFS_NAME
    private const val KEY_VERSION = "font.version"
    private const val KEY_ENABLED = "font.enabled"
    private const val FONTS_DIR = "fonts"
    const val MAX_IMPORT_BYTES = 32L * 1024 * 1024
    val IMPORT_EXTENSIONS: Set<String> = setOf("ttf", "otf")

    /**
     * 可删除的导入字体扩展名（增量①口径：ttf/otf/ttc/otc；
     * 导入只收 ttf/otf，ttc/otc 可能随备份恢复落盘，列表同样
     * 覆盖，删时一并清理）。
     */
    val DELETABLE_EXTENSIONS: Set<String> = setOf("ttf", "otf", "ttc", "otc")

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun keyFor(role: FontRole): String = "font.${role.stored}"

    /** 全部字体偏好键（服务监听路由用：字体键变化→强制刷新）。 */
    val ALL_KEYS: Set<String> =
        FontRole.entries.map { keyFor(it) }.toSet() + KEY_VERSION + KEY_ENABLED

    /** 字体版本（每次字体保存＋1；0＝未保存过）。 */
    fun version(context: Context): Int =
        prefs(context).getInt(KEY_VERSION, 0)

    /** 「启用键盘字体」总开关（外部皮肤键盘字体→设置页）：关闭时全部角色回落系统默认。 */
    fun isKeyboardFontEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, true)

    /** 切换「启用键盘字体」：与字体保存同口径版本＋1、清缓存。 */
    fun setKeyboardFontEnabled(context: Context, enabled: Boolean) {
        val p = prefs(context)
        p.edit {
            putBoolean(KEY_ENABLED, enabled)
            putInt(KEY_VERSION, p.getInt(KEY_VERSION, 0) + 1)
        }
        clearCaches()
    }

    fun getChoice(context: Context, role: FontRole): FontChoice =
        FontChoice.parse(prefs(context).getString(keyFor(role), null))

    /**
     * 生效字体选择（皮肤第一批 A，覆盖不改写）：主题绑定字体集＞
     * 绑定单字体＞用户全局选择。字体集名解析：内置主题字体 id
     * （大小写不敏感）或 FontChoice 存储串（serif／sans／mono／
     * file:／bundled:）；解析不到（未知集名）回落下一层，不空白。
     * 对照来源仓 D FontSets.snapshot 生效优先级与
     * syncThemeBinding「字体集在时清遗留单字体」。
     */
    fun getEffectiveChoice(context: Context, role: FontRole): FontChoice {
        // 总开关关：键盘字体整体不生效，全部角色回落系统默认。
        if (!isKeyboardFontEnabled(context)) return FontChoice.Follow
        BoundThemeOverrides.fontSet(context)?.let { setName ->
            // 命名字体集注册表优先（逐角色）；集内未写角色回落用户值。
            NamedSets.fontSet(context, setName)?.let { set ->
                return set[role] ?: getChoice(context, role)
            }
            resolveFontSetName(setName)?.let { return it }
        }
        BoundThemeOverrides.font(context)?.let { return FontChoice.parse(it) }
        return getChoice(context, role)
    }

    /** 字体集名 → 字体选择；未知返回 null（调用方回落）。 */
    fun resolveFontSetName(setName: String): FontChoice? {
        val name = setName.trim()
        if (name.isEmpty()) return null
        if (com.jobeen.hime.skin.font.BundledThemeFonts.isKnown(name)) {
            return FontChoice.Bundled(name.lowercase())
        }
        val parsed = FontChoice.parse(name)
        return if (parsed == FontChoice.Follow && name != "follow") null else parsed
    }

    /** 保存选择并把版本＋1（选择与版本同一次编辑提交）。 */
    fun setChoice(context: Context, role: FontRole, choice: FontChoice) {
        val p = prefs(context)
        p.edit {
            putString(keyFor(role), FontChoice.store(choice))
            putInt(KEY_VERSION, p.getInt(KEY_VERSION, 0) + 1)
        }
        clearCaches()
    }

    /** 全部角色当前选择（主题绑定快照用）。 */
    fun getAllChoices(context: Context): Map<FontRole, FontChoice> =
        FontRole.entries.associateWith { getChoice(context, it) }

    /**
     * 批量保存角色选择（主题绑定应用／恢复用）：给定角色一次写完，
     * 版本只＋1、缓存只清一次（逐角色调 setChoice 会连 bump 多次）。
     */
    fun setChoices(context: Context, choices: Map<FontRole, FontChoice>) {
        if (choices.isEmpty()) return
        val p = prefs(context)
        p.edit {
            choices.forEach { (role, choice) ->
                putString(keyFor(role), FontChoice.store(choice))
            }
            putInt(KEY_VERSION, p.getInt(KEY_VERSION, 0) + 1)
        }
        clearCaches()
    }

    /** 全 8 角色一次写成同一选择（主题绑定字体用）。 */
    fun setAllChoices(context: Context, choice: FontChoice) {
        setChoices(context, FontRole.entries.associateWith { choice })
    }

    fun fontsDir(context: Context): File = File(context.filesDir, FONTS_DIR)

    /** 导入字体文件：扩展名＋大小＋平台可建三重校验，失败返回原因（不抛）。 */
    fun importFont(context: Context, bytes: ByteArray, ext: String): ImportResult {
        val normExt = ext.lowercase()
        if (normExt !in IMPORT_EXTENSIONS) return ImportResult.Failed("ext_unsupported")
        if (bytes.isEmpty() || bytes.size > MAX_IMPORT_BYTES) {
            return ImportResult.Failed("size_invalid")
        }
        val dir = fontsDir(context)
        if (!dir.exists() && !dir.mkdirs()) return ImportResult.Failed("dir_failed")
        val id = sha12(bytes) + "." + normExt
        val target = File(dir, id)
        if (!target.exists()) {
            val tmp = File(dir, "$id.tmp")
            try {
                tmp.writeBytes(bytes)
                // 平台建字族失败＝文件不可用：删暂存、拒绝导入。
                Typeface.createFromFile(tmp)
                if (!tmp.renameTo(target)) {
                    tmp.delete()
                    return ImportResult.Failed("move_failed")
                }
            } catch (e: Exception) {
                tmp.delete()
                DiagLog.w(
                    "font", "font_import_invalid",
                    mapOf("reason" to (e.javaClass.simpleName ?: "unknown")),
                )
                return ImportResult.Failed("font_invalid")
            }
        }
        return ImportResult.Ok(id)
    }

    sealed class ImportResult {
        data class Ok(val fileId: String) : ImportResult()
        data class Failed(val reason: String) : ImportResult()
    }

    /** 已导入字体文件（管理列表用）。 */
    data class ImportedFont(
        val fileId: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
        /** 引用该文件的角色（为空＝无角色在用，删后不影响当前选择）。 */
        val usedBy: List<FontRole>,
    )

    sealed class DeleteResult {
        /** 文件已删；resetRoles＝被改回跟随的角色（空＝无角色在用）。 */
        data class Deleted(val resetRoles: List<FontRole>) : DeleteResult()
        /** 文件不存在，但残留引用已清理（resetRoles 同上；都不存在时为空）。 */
        data class NotFound(val resetRoles: List<FontRole>) : DeleteResult()
        data class Failed(val reason: String) : DeleteResult()
    }

    /**
     * 导入字体文件名校验（纯函数）：单段文件名、无路径穿越、
     * 扩展名在可删除集合内。导入 id 是内容寻址（sha12＋扩展名），
     * 手动落盘的同扩展名文件同样可管。
     */
    fun isDeletableFileName(fileId: String): Boolean {
        if (fileId.isEmpty()) return false
        if (fileId.contains('/') || fileId.contains('\\') || fileId.contains("..")) {
            return false
        }
        val ext = fileId.substringAfterLast('.', "").lowercase()
        if (ext !in DELETABLE_EXTENSIONS) return false
        return fileId.substringBeforeLast('.', "").isNotEmpty()
    }

    /**
     * 删除后的引用清理（纯函数）：把引用该文件的所有角色改回跟随，
     * 返回（新选择表，被重置的角色）。文件不存在但有引用时同样清理，
     * 残留引用不留死角。
     */
    fun purgeReferences(
        choices: Map<FontRole, FontChoice>,
        fileId: String,
    ): Pair<Map<FontRole, FontChoice>, List<FontRole>> {
        val reset = choices.filter { (_, choice) ->
            choice is FontChoice.Imported && choice.fileId == fileId
        }.keys.toList()
        if (reset.isEmpty()) return choices to emptyList()
        val updated = choices.toMutableMap()
        reset.forEach { updated[it] = FontChoice.Follow }
        return updated to reset
    }

    /**
     * 列出已导入字体文件（管理列表用）：fonts 目录下四种扩展名的
     * 文件，按文件名排序，附引用角色。Hime 只有一个导入目录
     * （filesDir/fonts），参考实现的 custom_fonts＋rime fonts 两目录
     * 在此合为一处。
     */
    fun listImported(context: Context): List<ImportedFont> {
        val dir = fontsDir(context)
        val files = dir.listFiles()?.toList().orEmpty()
        val choices = FontRole.entries.associateWith { getChoice(context, it) }
        return files
            .filter { it.isFile && isDeletableFileName(it.name) }
            .sortedBy { it.name }
            .map { file ->
                ImportedFont(
                    fileId = file.name,
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified(),
                    usedBy = choices.filter { (_, choice) ->
                        choice is FontChoice.Imported && choice.fileId == file.name
                    }.keys.toList(),
                )
            }
    }

    /**
     * 删除已导入字体＋purge（增量①）：
     * 删文件（不存在也继续）→ 引用该文件的全部角色改回跟随
     * → 版本＋1（一次编辑提交）→ 清缓存（刷新 fallback）。
     * 文件名非法（路径穿越）直接拒绝，不动任何状态。
     */
    fun deleteImported(context: Context, fileId: String): DeleteResult {
        if (!isDeletableFileName(fileId)) return DeleteResult.Failed("invalid_name")
        val dir = fontsDir(context)
        val target = File(dir, fileId)
        val existed = target.isFile
        if (existed && !target.delete()) return DeleteResult.Failed("delete_failed")
        val choices = FontRole.entries.associateWith { getChoice(context, it) }
        val (_, reset) = purgeReferences(choices, fileId)
        if (existed || reset.isNotEmpty()) {
            val p = prefs(context)
            p.edit {
                reset.forEach { putString(keyFor(it), FontChoice.store(FontChoice.Follow)) }
                putInt(KEY_VERSION, p.getInt(KEY_VERSION, 0) + 1)
            }
            clearCaches()
            loggedMissingFiles.remove(fileId)
        }
        return if (existed) DeleteResult.Deleted(reset) else DeleteResult.NotFound(reset)
    }

    // ---- 解析 ----

    /**
     * 缓存上限（P0-4，范式照 KawaiiPanelRenderer 的 LRU 写法）：
     * 系统字体种类有限，64 恒不触发；文件缓存键含长度＋mtime，
     * 同名文件被替换即产生新键、旧键必须淘汰，32 够用。
     * 日志集合只记前 N 个——缺失文件／未知族名是长尾，记满即停，
     * 不再随不同文件名无界增长。
     */
    internal const val SYSTEM_FONT_CACHE_CAP = 64
    internal const val FILE_FONT_CACHE_CAP = 32
    internal const val LOG_SET_CAP = 64

    /**
     * 访问序 LRU 容器（P0-4）：超上限时淘汰最久未用条目。
     * 与 KawaiiPanelRenderer.textWidthCache 同款写法
     * （LinkedHashMap(accessOrder = true)＋removeEldestEntry）。
     */
    internal fun <K, V> boundedLru(maxSize: Int): LinkedHashMap<K, V> =
        object : LinkedHashMap<K, V>(maxSize, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean =
                size > maxSize
        }

    /**
     * “只记一次”门（P0-4）：值已记过返回 false；集合已到上限时
     * 新值不再记入（不增长）、同样返回 false；否则记入返回 true。
     * 调用方用返回值决定是否写日志，与旧 set.add() 的门语义一致。
     */
    internal fun logOnce(set: MutableSet<String>, value: String): Boolean {
        if (value in set) return false
        if (set.size >= LOG_SET_CAP) return false
        return set.add(value)
    }

    internal val systemCache: MutableMap<Pair<String, Int>, Typeface> =
        boundedLru(SYSTEM_FONT_CACHE_CAP)

    /**
     * 导入字体文件缓存键（第 5 批 §2）：文件 id + 字形 + 文件长度
     * + mtime——同名文件被替换后自动得新键，不再以旧文件 id
     * 命中 stale Typeface（对方 R17：路径 + mtime + 长度同款）。
     */
    internal data class FileFontKey(
        val fileId: String,
        val style: Int,
        val lengthBytes: Long,
        val lastModifiedMs: Long,
    )

    internal val fileCache: MutableMap<FileFontKey, Typeface> =
        boundedLru(FILE_FONT_CACHE_CAP)
    private val loggedMissingFiles = mutableSetOf<String>()
    private var cachedVersion = -1

    @Synchronized
    fun clearCaches() {
        systemCache.clear()
        fileCache.clear()
        cachedVersion = -1
    }


    private fun sha12(bytes: ByteArray): String = DigestUtil.sha256Hex(bytes).take(12)

    private fun systemTypeface(family: String, style: Int): Typeface? {
        return try {
            systemCache.getOrPut(family to style) { Typeface.create(family, style) }
        } catch (e: Exception) {
            DiagLog.w(
                "font", "font_create_failed",
                mapOf("family" to family, "style" to style.toString()),
            )
            null
        }
    }

    private fun importedTypeface(context: Context, fileId: String, style: Int): Typeface? {
        if (!isDeletableFileName(fileId)) return null
        val dir = fontsDir(context)
        val file = File(dir, fileId)
        // 目录内符号链接指向外部同样拒绝：规范路径须仍在 fonts 内。
        if (file.canonicalFile.parentFile != dir.canonicalFile) return null
        if (!file.isFile) {
            // 备份恢复／用户清理后文件缺失：记一次、回落默认（绝不空白）。
            if (logOnce(loggedMissingFiles, fileId)) {
                DiagLog.w("font", "font_file_missing", mapOf("fileId" to fileId))
            }
            return null
        }
        return try {
            val key = FileFontKey(fileId, style, file.length(), file.lastModified())
            fileCache.getOrPut(key) { Typeface.createFromFile(file) }
        } catch (e: Exception) {
            DiagLog.w(
                "font", "font_create_failed",
                mapOf("fileId" to fileId, "style" to style.toString()),
            )
            null
        }
    }


    /**
     * 区间段字族 Typeface（审计 C 项，渲染层按段调用）：
     * family 为内嵌名 → 内嵌字体（字节缺失／损坏返回 null，
     * 调用方用基础字体）；系统名 → 系统字族；未知 → null。
     * 快照外（无皮肤）时只认系统字族名。
     */
    @Synchronized
    fun typefaceForFamily(context: Context, family: String, style: Int): Typeface? {
        return SkinFonts.resolveFamily(family)?.let { systemTypeface(it, style) }
    }

    /**
     * 角色字族 Typeface；null＝调用方用系统默认。
     * 分层（2026-10-29 item-1，审计 C 项扩展）：皮肤逐角色 ＞
     * 皮肤 fontFamily ＞ 全局逐角色 ＞ 系统默认；每层候选值先
     * 试内嵌字体、再试系统字族，内嵌缺失／未知族名都继续下
     * 一级。未知皮肤族名（既非内嵌名、亦非系统名）记一次 WARN
     * （只记族名字符串，不记输入内容）。
     */
    @Synchronized
    fun typefaceFor(context: Context, role: FontRole, style: Int): Typeface? {
        val v = version(context)
        if (v != cachedVersion) {
            systemCache.clear()
            fileCache.clear()
            cachedVersion = v
        }
        return when (val choice = getEffectiveChoice(context, role)) {
            FontChoice.Follow -> null
            is FontChoice.System -> systemTypeface(choice.family, style)
            is FontChoice.Imported -> importedTypeface(context, choice.fileId, style)
            is FontChoice.Bundled ->
                com.jobeen.hime.skin.font.BundledThemeFonts.typeface(context, choice.fontId)
        }
    }

    /**
     * 带文本的字形回落（F09b）：主键字体（角色选择）先定，再按文本走
     * 内置字体图标链——文本含图标字体覆盖的码位、且主键字体缺字时，
     * 换图标字体；其余一律回主键字体（绝不空白）。default 为调用方
     * 的保底字体（角色未选时用它，不用系统默认以外的猜测）。
     */
    @Synchronized
    fun typefaceForLabel(
        context: Context,
        role: FontRole,
        style: Int,
        text: String,
        default: Typeface,
    ): Typeface {
        val base = typefaceFor(context, role, style) ?: default
        if (text.isEmpty()) return base
        return com.jobeen.hime.skin.font.BundledIconFont.resolveForLabel(context, base, text)
    }

    sealed class EffectiveSource {
        data class Skin(val family: String) : EffectiveSource()
        /** 皮肤内逐角色（2026-10-29 item-1）：高于皮肤单值 fontFamily。 */
        data class SkinRole(val family: String) : EffectiveSource()
        /** 皮肤内嵌字体（审计 C 项）：声明名，高于同层系统字族名。 */
        data class SkinBundled(val name: String) : EffectiveSource()
        data class Global(val family: String) : EffectiveSource()
        data class GlobalFile(val fileId: String) : EffectiveSource()
        data object Default : EffectiveSource()
    }
}
