// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * F12b 离线翻译包目录（纯解析，不联网、不碰 Foxlet 原生库）：
 * 读 `assets/translation/foxlet-models.json`——Mozilla 翻译模型注册表
 * 快照（2026-09-12，106 个方向，全经英文；中文方向代码与 Hime 一致，
 * 直接用 `zh-Hans`／`zh-Hant`，无映射）。下载时按本表给出的地址与
 * sha256 校验，不信任任何表外地址。
 *
 * 本表与 Foxlet AAR 内嵌的 `models.tsv` 是同一份上游快照（施工时逐项
 * 核对过：106 对方向、文件名／大小／sha256／地址全部一致），下载仍以
 * 本表为准，便于设置页不初始化 Foxlet 即展示目录与大小。
 */
object FoxletModelRegistry {

    /** 注册表内一个模型文件（下载单元）：名、大小、sha256、Mozilla CDN 地址。 */
    data class ModelFile(
        val name: String,
        val size: Long,
        val sha256: String,
        val url: String,
    )

    /** 注册表内一个翻译方向：源／目标语言、版本、文件表、总大小。 */
    data class Model(
        val from: String,
        val to: String,
        val version: String,
        val files: List<ModelFile>,
    ) {
        val sizeBytes: Long get() = files.sumOf { it.size }
    }

    /** Mozilla 翻译模型只走官方 CDN；表外 host 的地址一律拒收。 */
    const val ALLOWED_HOST = "firefox-settings-attachments.cdn.mozilla.net"

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 解析注册表全文：结构非法／地址 host 不在白名单／文件缺 sha256 或
     * url 时抛 [IllegalArgumentException]（调用方转诚实报错，不静默装包）。
     * 方向去重：同方向只留第一条。
     */
    fun parse(text: String): List<Model> {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }
            .getOrElse { throw IllegalArgumentException("翻译包目录解析失败") }
        val models = root["models"]?.jsonArray
            ?: throw IllegalArgumentException("翻译包目录缺少 models")
        val seen = HashSet<Pair<String, String>>()
        val out = ArrayList<Model>()
        for (element in models) {
            val obj = element as? JsonObject ?: continue
            val from = obj["from"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val to = obj["to"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val version = obj["version"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (from.isEmpty() || to.isEmpty() || version.isEmpty()) continue
            if (!seen.add(from to to)) continue
            val files = obj["files"]?.jsonArray?.mapNotNull { parseFile(it as? JsonObject) }
                .orEmpty()
            if (files.isEmpty()) continue
            out += Model(from, to, version, files)
        }
        return out
    }

    private fun parseFile(obj: JsonObject?): ModelFile? {
        if (obj == null) return null
        val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val size = obj["size"]?.jsonPrimitive?.longOrNull ?: return null
        val sha256 = obj["sha256"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val url = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (name.isEmpty() || size <= 0 || sha256.length != 64 || url.isEmpty()) return null
        if (!url.startsWith("https://$ALLOWED_HOST/")) return null
        return ModelFile(name, size, sha256, url)
    }

    /** 读 assets 内的注册表快照（IO 一次，调用方在 IO 线程调）。 */
    fun load(context: Context): List<Model> =
        context.assets.open("translation/foxlet-models.json").bufferedReader().use { parse(it.readText()) }

    /** 按方向查模型；无此方向返回 null（调用方据此报方向不支持，不编造）。 */
    fun find(models: List<Model>, from: String, to: String): Model? =
        models.firstOrNull { it.from == from && it.to == to }

    /** 路由上各方向的模型（直达 1 个／经英文中转 2 个）；任一缺失返回 null。 */
    fun modelsForRoute(
        models: List<Model>,
        route: List<OfflineTranslationCatalog.Pack>,
    ): List<Model>? {
        val found = route.map { find(models, it.source, it.target) ?: return null }
        return found
    }
}
