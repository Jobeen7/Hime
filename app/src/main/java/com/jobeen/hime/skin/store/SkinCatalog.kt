// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.store

import com.jobeen.hime.skin.pack.ThemePack
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * 皮肤登记表（`skins.json`，皮肤库根下）：id/name/来源/hash/激活态/布局与样式源文件/代次。
 * 一个皮肤 id 一条记录；布局与外观按 id 配对（布局源与样式源可分两次导入）。
 * 损坏或缺失的登记表读作空表，绝不抛异常；写盘走原子写。
 *
 * 内置主题包登记（[seedBundled]）把 F09b 的 14 套包以来源 `bundled-theme-pack`
 * 记入同一表；包条目只记身份与来源，不记包激活态——包激活唯一来源是
 * SkinLibraryPrefs 的生效包家族，登记表不存第二份；快照激活（[Entry.activated]）
 * 只属于 F10 导入皮肤，seed 时原值保留。
 */
object SkinCatalog {

    const val FILE_NAME = "skins.json"
    const val SKINS_DIR = "skins"
    const val STAGING_DIR = "staging"
    const val ASSETS_DIR = "assets"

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
        val generation: Int = 1,
    )

    @Serializable
    data class Catalog(val entries: List<Entry> = emptyList())

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    fun file(root: File): File = File(root, FILE_NAME)

    fun skinDir(root: File, skinId: String): File = File(File(root, SKINS_DIR), skinId)

    fun assetDir(root: File, skinId: String): File =
        File(skinDir(root, skinId), ASSETS_DIR)

    fun stagingDir(root: File): File = File(root, STAGING_DIR)

    fun load(root: File): Catalog {
        return runCatching {
            val f = file(root)
            if (!f.isFile) return Catalog()
            json.decodeFromString<Catalog>(f.readText(Charsets.UTF_8))
        }.getOrDefault(Catalog())
    }

    fun save(root: File, catalog: Catalog): Boolean {
        return runCatching {
            AtomicFiles.write(file(root), json.encodeToString(Catalog.serializer(), catalog))
            true
        }.getOrDefault(false)
    }

    fun get(root: File, skinId: String): Entry? =
        load(root).entries.firstOrNull { it.id == skinId }

    fun active(root: File): Entry? =
        load(root).entries.firstOrNull { it.activated }

    /** 新增或替换一条记录（按 id 去重，保留原激活态除非调用方显式改）。 */
    fun upsert(root: File, entry: Entry): Boolean {
        val catalog = load(root)
        val next = catalog.entries.filter { it.id != entry.id } + entry
        return save(root, Catalog(next))
    }

    /** 激活指定皮肤（唯一激活；其余全部清激活）。不存在返回 false。 */
    fun setActivated(root: File, skinId: String): Boolean {
        val catalog = load(root)
        if (catalog.entries.none { it.id == skinId }) return false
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

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).joinToString("") { "%02x".format(it) }
    }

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
