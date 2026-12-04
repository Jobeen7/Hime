// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import android.content.Context
import com.jobeen.hime.engine.rime.data.DataManager
import java.io.File

/**
 * 词库登记（C11）：F01 导入页与 C11 管理页共用同一套，不另建登记。
 *
 * 三类来源：
 * - BUILTIN：部署后的 `.dict.yaml`（`dicts/` 目录现扫，不缓存过期清单）；
 * - IMPORTED：`filesDir/hime-userdict/` 下的 `.txt` 词库（F01 写盘的 PLAIN「词 权重」格式）；
 * - USER：引擎用户词典名（由调用方经 Rime 会话取回后注入，本模块不直接碰引擎）。
 *
 * 启用/停用语义（诚实边界）：`enabled` 目前只是登记层开关与列表展示。
 * Rime 侧“停用”需经方案 `import_tables`/部署链才能真生效，本支未接该链——
 * 界面须写明“重新部署后生效”，不得谎称即时生效。
 *
 * 持久化：SharedPreferences 只存被停用的来源限定 key 集合（`disabled_ids`），不另建数据库。
 * key 格式为 `SOURCE/id`（见 [disabledKey]，如 `IMPORTED/wanxiang`）；同 id 跨来源是
 * 不同词典，各行独立启用/停用。旧版存的裸 id（无来源前缀）在读时按旧语义（同 id
 * 全来源停用）等价展开为三来源 key 并写回（见 [disabledIds]）。
 * 目录扫描与条数统计是纯文件操作（[listBuiltins]/[listImported] 等），调用方须在 IO
 * 线程调用，不得在主线程扫大词库。
 */
object DictRegistry {

    enum class Source { BUILTIN, IMPORTED, USER }

    data class DictEntry(
        val id: String,
        val name: String,
        val source: Source,
        val enabled: Boolean,
        val path: String?,
        val entryCount: Long?,
        val lastModifiedMs: Long?,
    )

    const val PREFS_NAME: String = "dict_registry"
    const val KEY_DISABLED_IDS: String = "disabled_ids"
    const val IMPORT_DIR_NAME: String = "hime-userdict"

    /** 词库过大时不再数条数（只读流式扫描仍会跑完，超大文件直接报未知，不虚构数字）。 */
    const val MAX_COUNTABLE_BYTES: Long = 128L * 1024L * 1024L

    /** 词库目录：当前方案目录自带 `dicts/` 即该目录，否则走共享目录（与方案更新同口径）。 */
    fun resolveDictsDir(context: Context): File {
        val current = File(DataManager.userDataDir, "dicts")
        return if (current.isDirectory) current else File(DataManager.sharedDataDir, "dicts")
    }

    fun importedDir(context: Context): File = File(context.filesDir, IMPORT_DIR_NAME)

    /** 全量登记：内置 + 导入 + 调用方注入的用户词典名。须在 IO 线程调用。
     * 同一 id 出现在多个来源时是不同词典（身份为 (source, id)），都保留、各自独立启用/停用；
     * 不做跨来源去重（去重会丢词典）。 */
    fun list(context: Context, userDictNames: List<String> = emptyList()): List<DictEntry> {
        val disabled = disabledIds(context)
        return listBuiltins(resolveDictsDir(context), disabled) +
            listImported(importedDir(context), disabled) +
            listUser(userDictNames, disabled)
    }

    /** 内置 `.dict.yaml`：现扫目录；条数为 `...` 之后正文行数（流式，不整文件进内存）。 */
    fun listBuiltins(dictsDir: File, disabled: Set<String> = emptySet()): List<DictEntry> {
        val files = dictsDir.listFiles { f -> f.isFile && f.name.endsWith(".dict.yaml") }
            ?: return emptyList()
        return files.sortedBy { it.name }.map { file ->
            val id = file.name.removeSuffix(".dict.yaml")
            DictEntry(
                id = id,
                name = file.name,
                source = Source.BUILTIN,
                enabled = !isDisabled(disabled, Source.BUILTIN, id),
                path = file.absolutePath,
                entryCount = countDictEntries(file),
                lastModifiedMs = file.lastModified().takeIf { it > 0L },
            )
        }
    }

    /** 导入的 PLAIN 词库：每行「词 权重」，非空行数即条数。 */
    fun listImported(importDir: File, disabled: Set<String> = emptySet()): List<DictEntry> {
        val files = importDir.listFiles { f -> f.isFile && f.name.endsWith(".txt") }
            ?: return emptyList()
        return files.sortedBy { it.name }.map { file ->
            val id = file.name.removeSuffix(".txt")
            DictEntry(
                id = id,
                name = file.name,
                source = Source.IMPORTED,
                enabled = !isDisabled(disabled, Source.IMPORTED, id),
                path = file.absolutePath,
                entryCount = countPlainEntries(file),
                lastModifiedMs = file.lastModified().takeIf { it > 0L },
            )
        }
    }

    /** 用户词典：只有名字（LevelDB `.userdb`，无单一文件可指），条数与时间未知，不虚构。 */
    fun listUser(userDictNames: List<String>, disabled: Set<String> = emptySet()): List<DictEntry> =
        userDictNames.sorted().map { name ->
            DictEntry(
                id = name,
                name = name,
                source = Source.USER,
                enabled = !isDisabled(disabled, Source.USER, name),
                path = null,
                entryCount = null,
                lastModifiedMs = null,
            )
        }

    /**
     * 停用集 key：来源限定，格式 `SOURCE/id`（如 `IMPORTED/wanxiang`）。
     * id 本身不含 `/`（见 [isSafeId]），来源名也不含 `/`，故 key 可无歧义解析。
     */
    fun disabledKey(source: Source, id: String): String = "${source.name}/$id"

    /**
     * 该 (source, id) 是否停用：只认来源限定 key（`SOURCE/id`）。
     * 裸 id 不再命中——旧版存的裸 id 由 [disabledIds] 在读时迁移为三来源
     * 限定 key 并写回，此后不再联动停用全部同 id 来源行；直接传集合的
     * 调用方须传限定 key（见 [disabledIds] 的返回值）。
     */
    fun isDisabled(disabled: Set<String>, source: Source, id: String): Boolean =
        disabledKey(source, id) in disabled

    /** 仅 (source, id) 这一行是否启用；同 id 其他来源行不受影响。 */
    fun isEnabled(context: Context, source: Source, id: String): Boolean =
        !isDisabled(disabledIds(context), source, id)

    /** 仅改 (source, id) 这一行的启用态；写回时把该 id 的旧版裸 key 一并清掉，避免裸 key 再联动同 id 全来源。 */
    fun setEnabled(context: Context, source: Source, id: String, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val updated = disabledIds(context).toMutableSet()
        val key = disabledKey(source, id)
        if (enabled) updated.remove(key) else updated.add(key)
        updated.remove(id)
        prefs.edit().putStringSet(KEY_DISABLED_IDS, updated).apply()
    }

    /**
     * 仅 IMPORTED 可删：删磁盘文件 + 清停用登记。BUILTIN/USER 拒绝（返回 false）。
     * id 含路径分隔符时拒绝，避免目录穿越。
     */
    fun remove(context: Context, id: String): Boolean {
        if (!isSafeId(id)) return false
        val file = File(importedDir(context), "$id.txt")
        if (!file.isFile) return false
        val deleted = file.delete()
        runCatching { File(importedDir(context), "$id.txt.tmp").delete() }
        if (deleted) setEnabled(context, Source.IMPORTED, id, true)
        return deleted
    }

    fun removeImported(importDir: File, id: String): Boolean {
        if (!isSafeId(id)) return false
        return File(importDir, "$id.txt").delete()
    }

    /**
     * 停用集（来源限定 key）。旧版存的裸 id 在此归一化：旧语义是“同 id 全来源停用”，
     * 等价展开为三来源限定 key 后写回（写回失败也不影响本次返回的集合）。
     */
    fun disabledIds(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stored = prefs.getStringSet(KEY_DISABLED_IDS, emptySet()).orEmpty().toSet()
        val bare = stored.filter { '/' !in it }
        if (bare.isEmpty()) return stored
        val migrated = stored.toMutableSet()
        for (id in bare) {
            migrated.remove(id)
            for (source in Source.values()) migrated.add(disabledKey(source, id))
        }
        runCatching { prefs.edit().putStringSet(KEY_DISABLED_IDS, migrated).apply() }
        return migrated
    }

    fun isSafeId(id: String): Boolean =
        id.isNotBlank() && '/' !in id && '\\' !in id && ".." !in id

    /** `.dict.yaml` 正文行数：`...` 行之后的行；坏行（无制表符）也计入——行数是规模，不是可用条数。 */
    fun countDictEntries(file: File): Long? {
        if (!file.isFile || file.length() > MAX_COUNTABLE_BYTES) return null
        var count = 0L
        var body = false
        runCatching {
            file.useLines { lines ->
                for (line in lines) {
                    if (!body) {
                        if (line.trim() == "...") body = true
                        continue
                    }
                    count++
                }
            }
        }.onFailure { return null }
        return count
    }

    /** PLAIN 词库非空行数。 */
    fun countPlainEntries(file: File): Long? {
        if (!file.isFile || file.length() > MAX_COUNTABLE_BYTES) return null
        var count = 0L
        runCatching {
            file.useLines { lines ->
                for (line in lines) {
                    if (line.isNotBlank()) count++
                }
            }
        }.onFailure { return null }
        return count
    }
}
