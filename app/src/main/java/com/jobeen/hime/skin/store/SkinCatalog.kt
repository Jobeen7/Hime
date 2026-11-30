// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.store

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 皮肤登记表（`skins.json`，皮肤库根下）：id/name/来源/hash/激活态/布局与样式源文件/代次。
 * 一个皮肤 id 一条记录；布局与外观按 id 配对（布局源与样式源可分两次导入）。
 * 损坏或缺失的登记表读作空表，绝不抛异常；写盘走原子写。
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

    fun list(root: File): List<Entry> = load(root).entries
}
