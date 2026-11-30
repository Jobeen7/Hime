// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.store

import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.skin.pack.ThemePack
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * 皮肤登记表（F10 契约的登记表形状，见 f10-plan.md §三：`skins.json`，
 * 对标松烟 `LayoutStore` 的 `layouts.json`；本文件由 F09b 按契约先行
 * 落下，F10 落地时以其实现为准合并）。
 *
 * 定位：登记表只记身份与来源（id / 名称 / 来源 / 源文件哈希 / 资产路径 /
 * 深浅 / 同名图标主题），不记激活态——激活态唯一来源是
 * [com.jobeen.hime.skin.library.SkinLibraryPrefs] 的生效包家族，
 * 不在登记表与偏好里各存一份（双源必漂移）。F10 契约草图里的
 * `activated` 字段因此不在此表内。
 *
 * 写盘：原子写（[AtomicFiles]），损坏的登记表读作空表并记错重建，
 * 绝不因登记表损坏拖垮输入进程；导入期才写，热路径只读内存。
 */
@Serializable
data class SkinCatalogEntry(
    val skinId: String,
    val name: String,
    /** 来源：内置包记 `bundled-theme-pack`（文案“内置主题包”）。 */
    val source: String,
    /** 源文件 sha256（hex；缓存失效与重装检测依据）。 */
    val sourceHash: String,
    /** 资产路径（内置包为 assets 内相对路径，如 `skin/bundled/themes/x.json`）。 */
    val assetPath: String,
    val isDark: Boolean,
    /** 同名图标主题 id（有则填，如 `icon:changri-jiangjin`；无则 null）。 */
    val iconThemeId: String? = null,
)

@Serializable
data class SkinCatalogFile(
    val version: Int = 1,
    val entries: List<SkinCatalogEntry> = emptyList(),
)

object SkinCatalog {

    const val FILE_NAME = "skins.json"
    const val BUNDLED_SOURCE = "bundled-theme-pack"

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    /** 登记表文件（皮肤库根下；纯函数，调用方传库目录）。 */
    fun fileFor(libraryDir: File): File = File(libraryDir, FILE_NAME)

    /** 读登记表：文件缺失/损坏/超限一律返回空表并记错（不抛）。 */
    fun load(libraryDir: File): List<SkinCatalogEntry> {
        val file = fileFor(libraryDir)
        if (!file.isFile) return emptyList()
        if (file.length() > MAX_CATALOG_BYTES) {
            DiagLog.w("skin-catalog", "catalog_too_large", mapOf("size" to file.length()))
            return emptyList()
        }
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrElse {
            DiagLog.w(
                "skin-catalog", "catalog_unreadable",
                mapOf("error" to it.javaClass.simpleName),
            )
            return emptyList()
        }
        return runCatching { json.decodeFromString<SkinCatalogFile>(text).entries }
            .getOrElse {
                DiagLog.w(
                    "skin-catalog", "catalog_corrupt",
                    mapOf("error" to it.javaClass.simpleName),
                )
                emptyList()
            }
    }

    /** 全量写登记表（原子写；失败返回 false 并记错，旧文件原样保留）。 */
    fun save(libraryDir: File, entries: List<SkinCatalogEntry>): Boolean {
        return runCatching {
            val text = json.encodeToString(SkinCatalogFile(entries = entries))
            AtomicFiles.write(fileFor(libraryDir), text)
            true
        }.getOrElse {
            DiagLog.w(
                "skin-catalog", "catalog_save_failed",
                mapOf("error" to it.javaClass.simpleName),
            )
            false
        }
    }

    /**
     * 内置包登记（幂等）：已登记且哈希一致的跳过；新增或哈希变化的
     * upsert；登记表里来源为内置包、但本次清单中已无的条目视为 stale 删除。
     * 返回（登记后全表，新增/更新数，删除数）。
     */
    fun seedBundled(
        libraryDir: File,
        seeds: List<ThemePackSeed>,
        iconThemeIdForPack: (ThemePack) -> String?,
    ): SeedResult {
        val current = load(libraryDir).toMutableList()
        var upserted = 0
        for ((pack, hash) in seeds) {
            val entry = SkinCatalogEntry(
                skinId = pack.skinId,
                name = pack.name,
                source = BUNDLED_SOURCE,
                sourceHash = hash,
                assetPath = pack.assetPath,
                isDark = pack.isDark,
                iconThemeId = iconThemeIdForPack(pack),
            )
            val old = current.firstOrNull { it.skinId == pack.skinId }
            if (old != entry) {
                val idx = current.indexOfFirst { it.skinId == pack.skinId }
                if (idx >= 0) current[idx] = entry else current.add(entry)
                upserted++
            }
        }
        val packIds = seeds.map { it.pack.skinId }.toSet()
        val stale = current.filter { it.source == BUNDLED_SOURCE && it.skinId !in packIds }
        if (stale.isNotEmpty()) {
            current.removeAll(stale.toSet())
        }
        val saved = save(libraryDir, current)
        return SeedResult(entries = current, upserted = upserted, removed = stale.size, saved = saved)
    }

    /** 内置包登记输入：解析出的包 + 其源文件 sha256（Store 侧解析时算出）。 */
    data class ThemePackSeed(val pack: ThemePack, val sourceHash: String)

    data class SeedResult(
        val entries: List<SkinCatalogEntry>,
        val upserted: Int,
        val removed: Int,
        val saved: Boolean,
    )

    const val MAX_CATALOG_BYTES = 1024L * 1024L

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
