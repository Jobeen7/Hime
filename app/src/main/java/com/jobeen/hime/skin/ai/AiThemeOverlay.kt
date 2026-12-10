// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.ai

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.skin.editor.SkinOverrides
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * §3.2-2 AI 覆盖层存储：独立文件，与手动覆盖层分层叠加。
 *
 * 位置：`skins/<themeId>/overrides/<themeId>.ai.json`
 * （与手动 `<themeId>.json` 同目录、不同文件，id 命名空间不冲突——
 * 手动路只写 `<themeId>.json`，见 SkinOverrides 头注 N2 分工）。
 * 读侧叠加顺序：手动层 → AI 层，AI 赢（合并逻辑见
 * [SkinOverrides.merge]，调用点在 SkinSnapshotStore.rebuild 的内联合并）。
 * 清除 AI 修改不碰手动编辑；文件落在 `skin_library/` 下，随皮肤段
 * 备份自动进包，无需另登记。
 *
 * 文件访问样板（DUP-3）：dirOf/fileOf/stampOf/isActive/read/readRaw/
 * write/writeRaw/clear 一律走 [SkinOverrides] 的共享实现，只差文件
 * 名（`.ai.json`）与日志 tag/事件键；分工（N2）不变。
 */
object AiThemeOverlay {
    private val json = JsonUtil.lenient

    fun dirOf(libraryRoot: File, skinId: String): File =
        SkinOverrides.overlayDirOf(libraryRoot, skinId)

    fun fileOf(libraryRoot: File, skinId: String, themeId: String): File =
        SkinOverrides.overlayFile(libraryRoot, skinId, "$themeId.ai.json")

    /** AI 覆盖层时间戳；不存在时返回 0（快照缓存 key 混入它，改了立即重载）。 */
    fun stampOf(libraryRoot: File, skinId: String, themeId: String): Long =
        SkinOverrides.overlayStampOf(fileOf(libraryRoot, skinId, themeId))

    fun isActive(libraryRoot: File, skinId: String, themeId: String): Boolean =
        SkinOverrides.overlayIsActive(fileOf(libraryRoot, skinId, themeId))

    /** 读 AI 覆盖层；无文件/超大/非法 JSON 返回 null（调用方回落手动层/基线，不崩溃）。 */
    fun read(libraryRoot: File, skinId: String, themeId: String): JsonObject? =
        SkinOverrides.overlayRead(
            fileOf(libraryRoot, skinId, themeId),
            "skin-ai", "ai_overrides_oversize",
            "ai_overrides_read_failed", "ai_overrides_parse_failed",
        )

    /** 读原文（供一级撤销恢复用；无文件返回 null）。 */
    fun readRaw(libraryRoot: File, skinId: String, themeId: String): String? =
        SkinOverrides.overlayReadRaw(
            fileOf(libraryRoot, skinId, themeId),
            "skin-ai", "ai_overrides_oversize", "ai_overrides_read_failed",
        )

    /** 原子写 AI 覆盖层；失败返回 false（调用方提示，不静默当成功）。 */
    fun write(libraryRoot: File, skinId: String, themeId: String, obj: JsonObject): Boolean =
        writeRaw(
            libraryRoot, skinId, themeId,
            json.encodeToString(JsonElement.serializer(), obj),
        )

    /** 原子写原文（撤销恢复用）；失败返回 false。 */
    fun writeRaw(libraryRoot: File, skinId: String, themeId: String, text: String): Boolean =
        SkinOverrides.overlayWriteRaw(
            fileOf(libraryRoot, skinId, themeId),
            text,
            "skin-ai", "ai_overrides_write_failed",
        )

    /** 删 AI 覆盖层 = 回到手动层外观；本就无 AI 覆盖层时也返回 true。 */
    fun clear(libraryRoot: File, skinId: String, themeId: String): Boolean =
        SkinOverrides.overlayClear(fileOf(libraryRoot, skinId, themeId))
}
