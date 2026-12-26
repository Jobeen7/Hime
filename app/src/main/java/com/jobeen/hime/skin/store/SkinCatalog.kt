// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.store

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.skin.pack.ThemePack
import kotlinx.serialization.Serializable
import java.io.File
import com.jobeen.hime.base.util.AtomicFiles

/**
 * 皮肤登记表（`skins.json`，皮肤库根下）：id/name/来源/hash/激活态/布局与样式源文件/代次。
 * 一个皮肤 id 一条记录；布局与外观按 id 配对（布局源与样式源可分两次导入）。
 * 缺失的登记表读作空表，绝不抛异常；损坏的登记表记 DiagLog 并保留上次
 * 内存缓存（M-I5，与 ThemeStore.refresh“解析失败保留上一个可用状态”
 * 同口径），无缓存时才返回空表；写盘走原子写。
 *
 * S12：登记表 = 列表本身，无 OFFLINE/READY 这类状态字段——表里有
 * 即已导入，[Entry.hasLayout] 为真即有布局可激活；激活 = 单一 id
 * （[activeId]，其余条目激活态全清），无第二份激活位。内置主题包
 * 条目（来源 `bundled-theme-pack`）只记身份与来源，不走本表激活：
 * 包激活唯一来源是 SkinLibraryPrefs 的生效包家族（与导入皮肤二选一，
 * 见激活互斥处理），不要把包条目当可激活皮肤列给用户。
 * 功能验收门控的状态字段只留在 FeatureRegistry（67 项总表），
 * 不在本表另立状态机。
 *
 * S14：登记表常驻内存——[load] 只在文件 stat（mtime + 长度）变化
 * 时重读解析，热路径只读内存；一切写盘都走 [save]，写完即刷新
 * 缓存；[setActivated] 已是激活态时不重写盘。
 *
 * 内置主题包登记（[seedBundled]）把 F09b 的包以来源 `bundled-theme-pack`
 * 记入同一表；包条目只记身份与来源，不记包激活态——包激活唯一来源是
 * SkinLibraryPrefs 的生效包家族，登记表不存第二份；快照激活（[Entry.activated]）
 * 只属于 F10 导入皮肤，seed 时原值保留。
 */
object SkinCatalog {

    const val FILE_NAME = "skins.json"
    const val SKINS_DIR = "skins"
    const val STAGING_DIR = "staging"
    const val ASSETS_DIR = "assets"
    const val MAX_CATALOG_BYTES = 4L * 1024 * 1024
    const val MAX_ENTRIES = 512

    private val ID_PATTERN = Regex("[A-Za-z0-9:_-]{1,64}")
    private val SOURCE_NAME_PATTERN = Regex("[A-Za-z0-9._-]{1,128}")

    /** 皮肤 id 安全口径：无斜杠/点段，不能拼出 skins/ 之外路径。 */
    fun isSafeSkinId(id: String): Boolean = ID_PATTERN.matches(id)

    /** 源文件名安全口径：单段文件名，无目录穿越。 */
    fun isSafeSourceName(name: String?): Boolean =
        name == null || (SOURCE_NAME_PATTERN.matches(name) && name != "." && name != "..")

    @Serializable
    data class Entry(
        val id: String,
        val name: String,
        /** 最近一次导入的来源种（SkinSource 名）。 */
        val source: String,
        /** 最近一次导入的源文件 sha256。 */
        val hash: String,
        val activated: Boolean = false,
        val hasLayout: Boolean = false,
        /** 布局源文件名（`skins/<id>/` 下相对名），null = 未导入布局。 */
        val layoutSource: String? = null,
        /** 布局源种（SkinSource 名）。 */
        val layoutKind: String? = null,
        /** 样式源文件名（外观文档），null = 未导入外观。 */
        val styleSource: String? = null,
        val styleKind: String? = null,
        /** Source wire dialect for ambiguous JSON colors (e.g. 外观 RGBA). */
        val styleFormat: String? = null,
        /** CSKIN 原始布局 YAML 在包内的路径（如 `名/light/PinyinPortrait.yaml`）。 */
        val sourceYamlPath: String? = null,
        val generation: Int = 1,
    )

    @Serializable
    data class Catalog(val entries: List<Entry> = emptyList())

    private val json = JsonUtil.lenientPretty

    // S14 内存缓存：stat（mtime + 长度）未变时 load() 不重读不解析。
    private val cacheLock = Any()
    @Volatile
    private var cachedRootPath: String? = null
    @Volatile
    private var cachedStat: Pair<Long, Long>? = null
    @Volatile
    private var cachedCatalog: Catalog? = null

    fun file(root: File): File = File(root, FILE_NAME)

    fun skinDir(root: File, skinId: String): File {
        require(isSafeSkinId(skinId)) { "unsafe skin id" }
        val skins = File(root, SKINS_DIR)
        val legacy = File(skins, skinId)
        // Pack ids use `user:` / `pack:` namespaces. A colon is legal in an
        // Android/Linux filename but invalid in Windows host paths used by
        // JVM tooling. Keep existing on-device directories readable, while
        // choosing an unambiguous portable segment for newly-created folders.
        if (':' !in skinId || File.separatorChar != '\\' || legacy.exists()) return legacy
        return File(skins, skinId.replace(":", "%3A"))
    }

    fun assetDir(root: File, skinId: String): File =
        File(skinDir(root, skinId), ASSETS_DIR)

    fun stagingDir(root: File): File = File(root, STAGING_DIR)

    /** 读登记表：stat 未变时返回内存缓存，不重读不解析；缺失读作空表。 */
    fun load(root: File): Catalog {
        val f = file(root)
        val stat = runCatching { if (f.isFile) f.lastModified() to f.length() else null }.getOrNull()
        if (stat != null) {
            synchronized(cacheLock) {
                if (cachedRootPath == root.path && cachedStat == stat) {
                    cachedCatalog?.let { return it }
                }
            }
        }
        if (stat == null) {
            // 文件缺失：读作空表，并清本 root 的缓存（原口径）。
            synchronized(cacheLock) {
                if (cachedRootPath == root.path) {
                    cachedCatalog = null
                    cachedStat = null
                }
            }
            return Catalog()
        }
        val parsed = if (stat.second > MAX_CATALOG_BYTES) {
            null
        } else {
            runCatching {
                json.decodeFromString<Catalog>(f.readText(Charsets.UTF_8))
            }.getOrNull()?.let { catalog ->
                Catalog(
                    catalog.entries
                        .filter { isSafeSkinId(it.id) }
                        .map { entry ->
                            entry.copy(
                                name = entry.name.take(128),
                                layoutSource = entry.layoutSource
                                    .takeIf { isSafeSourceName(it) },
                                styleSource = if (entry.source == BUNDLED_SOURCE) {
                                    entry.styleSource
                                } else {
                                    entry.styleSource.takeIf { isSafeSourceName(it) }
                                },
                            )
                        }
                        .take(MAX_ENTRIES),
                )
            }
        }
        if (parsed == null) {
            // M-I5：登记表损坏不读作空表——记 DiagLog，保留上次内存缓存
            //（与 ThemeStore.refresh“解析失败保留上一个可用状态”同口径）；
            // 无缓存时才返回空表。损坏 stat 记入缓存，重复 load 不重解析、
            // 不重复记日志；文件修好后 stat 变了，自然重读。
            DiagLog.e("skin-library", "catalog_parse_failed", mapOf("bytes" to stat.second))
            synchronized(cacheLock) {
                val retained = if (cachedRootPath == root.path) cachedCatalog else null
                cachedRootPath = root.path
                cachedStat = stat
                cachedCatalog = retained ?: Catalog()
                return retained ?: Catalog()
            }
        }
        synchronized(cacheLock) {
            cachedRootPath = root.path
            cachedStat = stat
            cachedCatalog = parsed
        }
        return parsed
    }

    /**
     * F-24：外部写盘方（备份还原直接写 skins.json，绕过 [save]）调用——
     * 使下次 [load] 重读，不再信任 mtime+长度的 stat。站内写盘一律走
     * [save]/[upsert]，已在写盘时刷新缓存；外部写盘是同秒同长 stale
     * 的唯一来源（还原后进程重启本会清缓存，此处另守 600ms 窗口内
     * 的并发读/写）。
     */
    fun invalidate(root: File) {
        synchronized(cacheLock) {
            if (cachedRootPath == root.path) {
                cachedCatalog = null
                cachedStat = null
            }
        }
    }

    fun save(root: File, catalog: Catalog): Boolean {
        return runCatching {
            AtomicFiles.write(file(root), json.encodeToString(Catalog.serializer(), catalog))
            val f = file(root)
            synchronized(cacheLock) {
                cachedRootPath = root.path
                cachedStat = f.lastModified() to f.length()
                cachedCatalog = catalog
            }
            true
        }.getOrDefault(false)
    }

    fun get(root: File, skinId: String): Entry? =
        load(root).entries.firstOrNull { it.id == skinId }

    fun active(root: File): Entry? =
        load(root).entries.firstOrNull { it.activated }

    /** 当前唯一激活皮肤 id（无激活返回 null；激活 = 单一 id）。 */
    fun activeId(root: File): String? = active(root)?.id

    /** 新增或替换一条记录（按 id 去重，保留原激活态除非调用方显式改）。 */
    fun upsert(root: File, entry: Entry): Boolean {
        if (!isSafeSkinId(entry.id)) return false
        val catalog = load(root)
        val next = catalog.entries.filter { it.id != entry.id } + entry
        return save(root, Catalog(next))
    }

    /**
     * 删登记条目（M-A7/M-I14：用户主题删除漏斗用；只删登记表，不删文件——
     * 文件由调用方（UserThemePack.delete）负责）。
     * 不存在返回 false。
     */
    fun remove(root: File, skinId: String): Boolean {
        val catalog = load(root)
        if (catalog.entries.none { it.id == skinId }) return false
        return save(root, Catalog(catalog.entries.filter { it.id != skinId }))
    }

    /** 激活指定皮肤（唯一激活；其余全部清激活）。不存在返回 false；已是激活态时不重写盘。 */
    fun setActivated(root: File, skinId: String): Boolean {
        val catalog = load(root)
        if (catalog.entries.none { it.id == skinId }) return false
        if (catalog.entries.count { it.activated } == 1 &&
            catalog.entries.firstOrNull { it.activated }?.id == skinId
        ) {
            return true
        }
        val next = catalog.entries.map { it.copy(activated = it.id == skinId) }
        return save(root, Catalog(next))
    }

    /**
     * 清全部激活态（B3 停用导入皮肤 / 切内置主题包·风景·内置卡时的互斥口）。
     * 无激活条目时不写盘、直接返回 true；写盘失败返回 false。
     * 只动 activated 位，其余字段与条目顺序原样保留。
     */
    fun clearActivated(root: File): Boolean {
        val catalog = load(root)
        if (catalog.entries.none { it.activated }) return true
        val next = catalog.entries.map { it.copy(activated = false) }
        return save(root, Catalog(next))
    }

    fun list(root: File): List<Entry> = load(root).entries

    // ---- 内置主题包登记（F09b，F10 登记表口径） ----

    /** 内置主题包在登记表里的来源值。 */
    const val BUNDLED_SOURCE = "bundled-theme-pack"

    /** 内置包登记输入：解析出的包 + 其源文件 sha256（Store 侧解析时算出）。 */
    data class ThemePackSeed(val pack: ThemePack, val sourceHash: String)

    data class SeedResult(
        val entries: List<Entry>,
        val upserted: Int,
        val removed: Int,
        val saved: Boolean,
    )

    /**
     * 内置包登记（幂等）：已登记且哈希一致的跳过；新增或哈希变化的
     * upsert；登记表里来源为内置包、但本次清单中已无的条目视为 stale 删除。
     * 非内置来源条目一律不动。包条目只记身份与来源（`styleSource` 为包在
     * assets 内的相对路径）：不记包激活态——包激活唯一来源是
     * SkinLibraryPrefs 的生效包家族；快照激活（[Entry.activated]）只属于
     * F10 导入皮肤，seed 时原值保留。同名图标主题的链接按 slug 可推导，
     * 登记表不另设字段（见 ThemePackStore.BUNDLED_ICON_THEMES）。
     * 返回（登记后全表，新增/更新数，删除数）。
     */
    fun seedBundled(
        libraryDir: File,
        seeds: List<ThemePackSeed>,
    ): SeedResult {
        val current = load(libraryDir).entries.toMutableList()
        var upserted = 0
        for ((pack, hash) in seeds) {
            val old = current.firstOrNull { it.id == pack.skinId }
            val entry = Entry(
                id = pack.skinId,
                name = pack.name,
                source = BUNDLED_SOURCE,
                hash = hash,
                activated = old?.activated ?: false,
                hasLayout = false,
                layoutSource = null,
                layoutKind = null,
                styleSource = pack.assetPath,
                styleKind = null,
                generation = old?.generation ?: 1,
            )
            if (old != entry) {
                val idx = current.indexOfFirst { it.id == pack.skinId }
                if (idx >= 0) current[idx] = entry else current.add(entry)
                upserted++
            }
        }
        val packIds = seeds.map { it.pack.skinId }.toSet()
        val stale = current.filter { it.source == BUNDLED_SOURCE && it.id !in packIds }
        if (stale.isNotEmpty()) {
            current.removeAll(stale.toSet())
        }
        val saved = save(libraryDir, Catalog(current))
        return SeedResult(entries = current, upserted = upserted, removed = stale.size, saved = saved)
    }
}
