// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.ai

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.skin.editor.SkinOverrides
import com.jobeen.hime.skin.store.AtomicFiles
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * §3.2-2 AI 覆盖层存储：独立文件，与手动覆盖层分层叠加。
 *
 * 位置：`skins/<themeId>/overrides/<themeId>.ai.json`
 * （与手动 `<themeId>.json` 同目录、不同文件，id 命名空间不冲突——
 * 手动路只写 `<themeId>.json`，见 SkinOverrides 头注 N2 分工）。
 * 读侧叠加顺序：手动层 → AI 层，AI 赢（见 [layered]）。
 * 清除 AI 修改不碰手动编辑；文件落在 `skin_library/` 下，随皮肤段
 * 备份自动进包，无需另登记。
 */
object AiThemeOverlay {
    private const val MAX_PATCH_BYTES = 2 * 1024 * 1024
    private val json = JsonUtil.lenient

    fun dirOf(libraryRoot: File, skinId: String): File =
        File(File(File(libraryRoot, "skins"), skinId), "overrides")

    fun fileOf(libraryRoot: File, skinId: String, themeId: String): File =
        File(dirOf(libraryRoot, skinId), "$themeId.ai.json")

    /** AI 覆盖层时间戳；不存在时返回 0（快照缓存 key 混入它，改了立即重载）。 */
    fun stampOf(libraryRoot: File, skinId: String, themeId: String): Long =
        fileOf(libraryRoot, skinId, themeId).takeIf { it.exists() }?.lastModified() ?: 0L

    fun isActive(libraryRoot: File, skinId: String, themeId: String): Boolean =
        fileOf(libraryRoot, skinId, themeId).exists()

    /** 读 AI 覆盖层；无文件/超大/非法 JSON 返回 null（调用方回落手动层/基线，不崩溃）。 */
    fun read(libraryRoot: File, skinId: String, themeId: String): JsonObject? {
        val raw = readRaw(libraryRoot, skinId, themeId) ?: return null
        return runCatching { json.parseToJsonElement(raw) as? JsonObject }
            .onFailure {
                DiagLog.w(
                    "skin-ai", "ai_overrides_parse_failed",
                    mapOf("file" to fileOf(libraryRoot, skinId, themeId).name),
                )
            }
            .getOrNull()
    }

    /** 读原文（供一级撤销恢复用；无文件返回 null）。 */
    fun readRaw(libraryRoot: File, skinId: String, themeId: String): String? {
        val f = fileOf(libraryRoot, skinId, themeId)
        if (!f.exists()) return null
        if (f.length() > MAX_PATCH_BYTES) {
            DiagLog.w("skin-ai", "ai_overrides_oversize", mapOf("file" to f.name))
            return null
        }
        return runCatching { f.readText() }
            .onFailure {
                DiagLog.w("skin-ai", "ai_overrides_read_failed", mapOf("file" to f.name))
            }
            .getOrNull()
    }

    /** 原子写 AI 覆盖层；失败返回 false（调用方提示，不静默当成功）。 */
    fun write(libraryRoot: File, skinId: String, themeId: String, obj: JsonObject): Boolean =
        writeRaw(
            libraryRoot, skinId, themeId,
            json.encodeToString(JsonElement.serializer(), obj),
        )

    /** 原子写原文（撤销恢复用）；失败返回 false。 */
    fun writeRaw(libraryRoot: File, skinId: String, themeId: String, text: String): Boolean {
        val f = fileOf(libraryRoot, skinId, themeId)
        return runCatching {
            f.parentFile?.mkdirs()
            AtomicFiles.write(f, text)
            true
        }.onFailure {
            DiagLog.w("skin-ai", "ai_overrides_write_failed", mapOf("file" to f.name))
        }.getOrDefault(false)
    }

    /** 删 AI 覆盖层 = 回到手动层外观；本就无 AI 覆盖层时也返回 true。 */
    fun clear(libraryRoot: File, skinId: String, themeId: String): Boolean {
        val f = fileOf(libraryRoot, skinId, themeId)
        if (!f.exists()) return true
        return runCatching { f.delete() }.getOrDefault(false)
    }

    /**
     * 分层叠加（纯函数）：手动层 → AI 层，AI 赢；null 键 = 删除该键。
     * 两层都空返回 null（调用方按无覆盖层处理）。
     */
    fun layered(manual: JsonObject?, ai: JsonObject?): JsonObject? {
        if (manual == null && ai == null) return null
        val base = manual ?: JsonObject(emptyMap())
        val top = ai ?: JsonObject(emptyMap())
        return SkinOverrides.merge(base, top)
    }
}
