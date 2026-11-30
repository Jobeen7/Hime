// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.appearance

import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.store.AtomicFiles
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject

/**
 * 覆盖层机制（E11 契约，见 f10-plan.md §2.3 第 3 条；C26 先行实现，
 * E11 主题编辑器复用同一套，不另建第二套覆盖层）。
 *
 * 编辑器持有草稿（[SkinStyle]），只改草稿，不直接改已激活样式；
 * “应用”时把草稿以深合并写进覆盖层文件
 * `skins/<id>/overrides/<themeId>.json`：
 * 对象递归合并、标量整体替换、`null` 表示删除回退基线。
 * 解析侧把覆盖层 JSON 深合并到基线样式上再解码；快照缓存 key 混入
 * 覆盖层 mtime（见 [overlayRevision]），改了立即重载。
 * 覆盖层文件损坏时读侧返回 null（回落基线），并记一条诊断日志，
 * 不抛错、不让键盘无样式可用。
 */
object SkinOverlayStore {

    private val json = Json { ignoreUnknownKeys = true }

    fun overlayFile(libraryDir: File, skinId: String, themeId: String): File =
        File(File(File(libraryDir, "skins"), skinId), "overrides/$themeId.json")

    /** 覆盖层 mtime（0 = 无覆盖层）：快照缓存 key 的一部分。 */
    fun overlayRevision(libraryDir: File, skinId: String, themeId: String): Long {
        val file = overlayFile(libraryDir, skinId, themeId)
        return if (file.isFile) file.lastModified() else 0L
    }

    /** 读覆盖层 JSON；不存在或损坏返回 null（调用方回落基线）。 */
    fun readOverlayJson(libraryDir: File, skinId: String, themeId: String): JsonObject? {
        val file = overlayFile(libraryDir, skinId, themeId)
        if (!file.isFile) return null
        return runCatching {
            val parsed = json.parseToJsonElement(file.readText())
            parsed as? JsonObject
        }.onFailure {
            DiagLog.w(
                "appearance", "overlay_read_failed",
                mapOf("skinId" to skinId, "themeId" to themeId),
                it,
            )
        }.getOrNull()
    }

    /**
     * 写覆盖层：把 [patch] 的 JSON 深合并进已有覆盖层文件（无文件时以空
     * 对象为基线），原子落盘。返回写后 mtime；失败返回 failure（调用方
     * 须诚实提示，不冒充已应用）。
     */
    fun writeOverlay(
        libraryDir: File,
        skinId: String,
        themeId: String,
        patch: SkinStyle,
    ): Result<Long> = runCatching {
        val file = overlayFile(libraryDir, skinId, themeId)
        val dir = file.parentFile ?: throw IllegalStateException("no parent dir")
        dir.mkdirs()
        val merged = AppearanceJsonMerge.deepMerge(
            readOverlayJson(libraryDir, skinId, themeId) ?: JsonObject(emptyMap()),
            AppearanceJsonMerge.encodeStyle(patch),
        )
        val text = json.encodeToString(JsonObject.serializer(), merged)
        AtomicFiles.writeAtomically(dir, file.name, text)
        file.lastModified()
    }

    /** 删覆盖层文件：回到出厂外观。返回 true = 文件已删或本来就不存在。 */
    fun deleteOverlay(libraryDir: File, skinId: String, themeId: String): Boolean {
        val file = overlayFile(libraryDir, skinId, themeId)
        if (!file.exists()) return true
        return runCatching { file.delete() }.getOrDefault(false)
    }
}

/**
 * 覆盖层 JSON 的纯函数部分（可 JVM 单测，不碰文件与 Context）。
 * 编码只含样式的非默认字段吗——不：编码完整样式，合并语义由
 * [deepMerge] 保证（patch 侧的每个键整体替换基线同键）；删除语义
 * 由调用方在 patch JSON 里对目标键写 [JsonNull] 表达。
 */
object AppearanceJsonMerge {

    private val json = Json { ignoreUnknownKeys = true }

    fun encodeStyle(style: SkinStyle): JsonObject =
        json.encodeToJsonElement(SkinStyle.serializer(), style) as JsonObject

    fun decodeStyle(element: JsonElement): SkinStyle =
        json.decodeFromJsonElement(SkinStyle.serializer(), element)

    /**
     * 深合并：对象递归合并、标量（含数组）整体替换、patch 侧 [JsonNull]
     * 表示删除该键。base 侧未被 patch 提及的键原样保留。
     */
    fun deepMerge(base: JsonObject, patch: JsonObject): JsonObject = buildJsonObject {
        for ((key, value) in base) {
            if (key !in patch) put(key, value)
        }
        for ((key, patchValue) in patch) {
            if (patchValue is JsonNull) continue
            val baseValue = base[key]
            if (patchValue is JsonObject && baseValue is JsonObject) {
                put(key, deepMerge(baseValue, patchValue))
            } else {
                put(key, patchValue)
            }
        }
    }

    /** 基线样式 + 覆盖层 JSON（null = 无覆盖层）-> 生效样式。 */
    fun resolveStyle(base: SkinStyle, overlay: JsonObject?): SkinStyle {
        if (overlay == null) return base
        return decodeStyle(deepMerge(encodeStyle(base), overlay))
    }
}
