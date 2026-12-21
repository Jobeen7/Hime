// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.R
import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.base.util.AtomicFiles
import com.jobeen.hime.ui.theme.LauncherIcon
import java.io.File
import kotlinx.serialization.encodeToString

/**
 * 图标主题存储（C25，B1.6）：文件 + 活动主题偏好。
 *
 * - 主题文件：`filesDir/icon_themes/<安全名>.json`，写盘走
 *   AtomicFiles（tmp + fsync + rename，崩溃不留半截文件）；
 * - 安全名：主题名小写化后只留 `[a-z0-9_-]`，非法名用
 *   `theme-<hash>` 兜底，绝不把用户输入直接拼成路径；
 * - 活动主题名存在偏好文件 `icon_theme`（键 `active_icon_theme`），
 *   与桌面图标偏好（`appearance_settings`）分开存；
 * - 单文件上限与随包图标主题解析上限同口径（2 MiB）：随包主题带
 *   内联 SVG 全文，最大约 490 KB，旧 64KB 上限会把选中应用整套
 *   拒掉；超限即非法文件，读时拒绝。损坏文件读时抛错、不静默回落。
 */
object IconThemeStore {
    const val DIR_NAME = "icon_themes"
    const val PREFS_NAME = "icon_theme"
    const val KEY_ACTIVE = "active_icon_theme"
    const val KEY_MANUAL_SELECTION = "manual_icon_theme_selection"
    const val MAX_FILE_BYTES = 2 * 1024 * 1024

    /** 随包副本哈希记录键前缀（值＝落盘时随包主题的规范哈希）。 */
    private const val KEY_BUNDLED_HASH_PREFIX = "bundled_hash."

    private val json = JsonUtil.lenient

    fun dir(context: Context): File = File(context.filesDir, DIR_NAME)

    fun safeFileName(name: String): String {
        val slug = name.trim().lowercase()
            .map { c -> if (c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_') c else '-' }
            .joinToString("").trim('-')
            .take(39).trim('-')
        // 精确名哈希后缀：slug 碰撞（大小写/标点/截断）的不同主题不再同文件。
        val hash = "%08x".format(name.trim().hashCode().toLong() and 0xffffffffL)
        return if (slug.isNotBlank()) "$slug-$hash.json" else "theme-$hash.json"
    }

    /** 旧版无哈希文件名（只读兼容：核对存档名一致才认）。 */
    private fun legacyFileName(name: String): String {
        val slug = name.trim().lowercase()
            .map { c -> if (c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_') c else '-' }
            .joinToString("").trim('-')
            .take(48)
        return if (slug.isNotBlank()) "$slug.json"
        else "theme-${(name.hashCode().toLong() and 0xffffffffL)}.json"
    }

    fun fileFor(context: Context, name: String): File =
        File(dir(context), safeFileName(name))

    /** 保存：先校验（非法主题拒绝写盘），再原子写文件。 */
    fun save(context: Context, theme: HimeIconTheme) {
        val normalized = theme.normalized()
        val error = normalized.validate(
            launcherSlugs = LauncherIcon.SLUGS.toSet(),
            knownMaterialNames = MaterialSymbols.NAMES.keys,
        )
        if (error != null) throw IconThemeDiagException(error.template, error.args)
        val bytes = json.encodeToString(normalized).toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_FILE_BYTES) throw IconThemeDiagException(R.string.icon_theme_file_too_large)
        AtomicFiles.write(fileFor(context, normalized.name), bytes)
    }

    fun load(context: Context, name: String): HimeIconTheme? {
        val file = fileFor(context, name)
        if (file.isFile) return loadFile(context, file, name)
        val legacy = File(dir(context), legacyFileName(name))
        if (!legacy.isFile) return null
        val theme = loadFile(context, legacy, name) ?: return null
        // 旧文件名可能已被碰撞主题占用：存档名不一致即不认。
        return theme.takeIf { it.name == name }
    }

    private fun loadFile(context: Context, file: File, displayName: String): HimeIconTheme? {
        if (!file.isFile) return null
        if (file.length() > MAX_FILE_BYTES) {
            throw IconThemeDiagException(
                R.string.icon_theme_file_too_large_named, listOf(displayName),
            )
        }
        val raw = file.readText(Charsets.UTF_8)
        val theme = json.decodeFromString<HimeIconTheme>(raw)
        // 结构性损坏（名空/超长/版本非法）仍拒；槽位级问题逐槽
        // 丢弃（三修），一槽不合法不再整套回默认。
        if (theme.name.isBlank() ||
            theme.name.length > HimeIconTheme.MAX_NAME_CHARS ||
            theme.version < 1
        ) {
            throw IconThemeDiagException(
                R.string.icon_theme_corrupt,
                listOf(displayName, "invalid_name_or_version"),
            )
        }
        // 文件内容名与请求名不一致即不认（来源仓扫描强制
        // 文件名=主题名）：碰撞/改名残留不冒充请求主题。
        // listWithCorrupt 以文件名作 displayName 时不核（只列名）。
        if (displayName == theme.name || file.name == safeFileName(displayName)) {
            if (theme.name != displayName) return null
        }
        return theme.normalized().sanitized(
            launcherSlugs = LauncherIcon.SLUGS.toSet(),
            knownMaterialNames = MaterialSymbols.NAMES.keys,
        )
    }

    fun list(context: Context): List<HimeIconTheme> = listWithCorrupt(context).first

    /**
     * M-I4：与 [list] 同口径，但把损坏文件也带出来（文件名，不进可用列表）——
     * 损坏的图标主题不得在列表里静默消失；列表页对其显示“已损坏，可删除”行。
     */
    fun listWithCorrupt(context: Context): Pair<List<HimeIconTheme>, List<String>> {
        val d = dir(context)
        if (!d.isDirectory) return emptyList<HimeIconTheme>() to emptyList()
        val loadedByFile = ArrayList<Pair<File, HimeIconTheme>>()
        val corrupt = ArrayList<String>()
        for (file in d.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            .orEmpty().sortedBy { it.name }) {
            val loaded = runCatching {
                loadFile(context, file, file.nameWithoutExtension)
            }.getOrNull()
            if (loaded != null) loadedByFile.add(file to loaded)
            else corrupt.add(file.nameWithoutExtension)
        }
        // 旧副本去重清理：同名多份保留槽数最多（新哈希文件优先），
        // 槽=0 残留副本删除；活动/绑定名只保护其胜出副本不被删，
        // 残留副本照删。列表只出胜出份，不再同名重复行。
        val themes = ArrayList<HimeIconTheme>()
        for ((_, copies) in loadedByFile.groupBy { it.second.name }) {
            val winner = copies.maxWithOrNull(
                compareBy<Pair<File, HimeIconTheme>> { it.second.icons.size }
                    .thenBy { it.first.name == safeFileName(it.second.name) },
            ) ?: continue
            for (copy in copies) {
                if (copy !== winner && copy.second.icons.isEmpty()) {
                    runCatching { copy.first.delete() }
                }
            }
            themes.add(winner.second)
        }
        return themes to corrupt
    }

    /**
     * 删除主题文件；删的正是活动/绑定生效套时清活动名、丢缓存
     * 并 bump 代次推送已建键盘刷新（四修照来源仓 deleteTheme：
     * 删生效套即切默认并推送，不留旧图到下次判定）。
     */
    fun delete(context: Context, name: String): Boolean {
        val wasActive = getActiveName(context) == name
        val wasBound =
            com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
                .iconThemeName(context) == name
        var deleted = fileFor(context, name).delete()
        if (!deleted) {
            val legacy = File(dir(context), legacyFileName(name))
            val owned = runCatching { loadFile(context, legacy, name)?.name == name }
                .getOrDefault(false)
            if (owned) deleted = legacy.delete()
        }
        if (wasActive) setActiveName(context, null)
        if (deleted && (wasActive || wasBound)) {
            IconThemeManager.invalidate()
            com.jobeen.hime.skin.library.SkinLibraryPrefs
                .bumpIconThemeRevision(context)
        }
        return deleted
    }

    fun getActiveName(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE, null)

    fun setActiveName(context: Context, name: String?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            if (name == null) remove(KEY_ACTIVE) else putString(KEY_ACTIVE, name)
        }
    }

    /** 显式自选优先；未设置过时保留皮肤绑定的默认行为。 */
    fun hasManualSelection(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_MANUAL_SELECTION, false)

    fun setManualSelection(context: Context, manual: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_MANUAL_SELECTION, manual)
        }
    }

    /**
     * 主题规范哈希：规范形（去空槽）按槽名排序序列化后 sha256。
     * 落盘副本与随包 asset 同口径比对，不受 JSON 键序/空白影响。
     */
    fun canonicalHash(theme: HimeIconTheme): String {
        val normalized = theme.normalized()
        val canonical = normalized.copy(
            icons = normalized.icons.toSortedMap(),
            disabledCategories = normalized.disabledCategories.toSortedSet(),
        )
        return com.jobeen.hime.base.util.DigestUtil.sha256Hex(
            json.encodeToString(canonical).toByteArray(Charsets.UTF_8),
        )
    }

    /** 记录该名副本来自随包 asset（应用/绑定/刷新时调）。 */
    fun recordBundledHash(context: Context, theme: HimeIconTheme) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_BUNDLED_HASH_PREFIX + theme.name, canonicalHash(theme))
        }
    }

    /** 该名副本的随包哈希记录；无记录（旧版本落盘/用户主题）为 null。 */
    fun recordedBundledHash(context: Context, name: String): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_BUNDLED_HASH_PREFIX + name, null)

    /** 用户编辑保存后清除随包记录：此后副本按用户主题保护，不被刷新覆盖。 */
    fun clearBundledHash(context: Context, name: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            remove(KEY_BUNDLED_HASH_PREFIX + name)
        }
    }
}
