// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.ai

import android.content.Context
import com.jobeen.hime.data.App
import com.jobeen.hime.skin.store.SkinSnapshotStore
import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * §3.2-2 AI 补丁应用器：补丁 → AI 覆盖层文件 → 快照失效。
 *
 * 应用前记下 AI 覆盖文件原文（一级撤销用，无文件记 null）；
 * 撤销时写回原文、无原文则删文件；与手动编辑器的 50 层撤销栈互不干扰。
 * 写盘后一律调 [SkinSnapshotStore.invalidate]，与 `applyDraft` 同路径。
 */
object AiThemeApplier {

    data class ApplyOutcome(val previousRaw: String?, val ok: Boolean)

    /**
     * 应用补丁：与已有 AI 覆盖层深合并（同键累积不丢失），原子写盘，失效快照。
     * 成功时返回应用前原文（撤销用）；失败返回 ok=false、原文仍为应用前值。
     */
    fun apply(
        libraryRoot: File,
        skinId: String,
        themeId: String,
        patch: JsonObject,
    ): ApplyOutcome {
        val previousRaw = AiThemeOverlay.readRaw(libraryRoot, skinId, themeId)
        val existing = AiThemeOverlay.read(libraryRoot, skinId, themeId)
        val merged = if (existing != null) {
            com.jobeen.hime.skin.editor.SkinOverrides.merge(existing, patch)
        } else {
            patch
        }
        val ok = AiThemeOverlay.write(libraryRoot, skinId, themeId, merged)
        if (ok) SkinSnapshotStore.invalidate(themeId)
        return ApplyOutcome(previousRaw, ok)
    }

    /** 一级撤销：写回应用前原文；无原文时删 AI 文件（外观回手动层）。 */
    fun undo(
        libraryRoot: File,
        skinId: String,
        themeId: String,
        previousRaw: String?,
    ): Boolean {
        val ok = if (previousRaw == null) {
            AiThemeOverlay.clear(libraryRoot, skinId, themeId)
        } else {
            AiThemeOverlay.writeRaw(libraryRoot, skinId, themeId, previousRaw)
        }
        if (ok) SkinSnapshotStore.invalidate(themeId)
        return ok
    }

    /** 清除 AI 覆盖：删文件 + 失效快照（手动层不动）。 */
    fun clear(libraryRoot: File, skinId: String, themeId: String): Boolean {
        val ok = AiThemeOverlay.clear(libraryRoot, skinId, themeId)
        if (ok) SkinSnapshotStore.invalidate(themeId)
        return ok
    }

    /** 以下为 UI 层入口（skinId 即 themeId，内置主题同口径）：失败返回 ok=false，不抛。 */
    fun applyForTheme(context: Context, themeId: String, patch: JsonObject): ApplyOutcome {
        val libraryRoot = runCatching { App.skinLibraryDir }.getOrNull()
            ?: return ApplyOutcome(null, false)
        return apply(libraryRoot, themeId, themeId, patch)
    }

    fun undoForTheme(context: Context, themeId: String, previousRaw: String?): Boolean {
        val libraryRoot = runCatching { App.skinLibraryDir }.getOrNull() ?: return false
        return undo(libraryRoot, themeId, themeId, previousRaw)
    }

    fun clearForTheme(context: Context, themeId: String): Boolean {
        val libraryRoot = runCatching { App.skinLibraryDir }.getOrNull() ?: return false
        return clear(libraryRoot, themeId, themeId)
    }

    fun isActiveForTheme(context: Context, themeId: String): Boolean {
        val libraryRoot = runCatching { App.skinLibraryDir }.getOrNull() ?: return false
        return AiThemeOverlay.isActive(libraryRoot, themeId, themeId)
    }
}
