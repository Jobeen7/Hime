// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.base.util.FileStamp
import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.skin.store.AtomicFiles
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.util.Locale

/**
 * 主题覆盖层（施工方案 §2.3 第 3 条）：
 * 编辑器改过的值存成一份 JSON，加载主题时与基线深合并。
 *
 * 位置：`skin_library/skins/<skinId>/overrides/<themeId>.json`
 * （皮肤库目录下，与 F10 的 skins/<id>/ 布局同口径；不放
 * themes/ 之类会被遍历误触发重渲染的目录）。
 *
 * 合并语义：对象逐键递归；数组与标量整体替换（覆盖层永远赢）；
 * 覆盖层里值为 null 的键 = 删除该键，回退给基线。
 * 写盘走原子写（先写临时文件再换名），不留半截文件。
 *
 * 分工（N2，勿合一）：本文件是键盘皮肤主题编辑器（F09b）的覆盖层——
 * 按内置键盘主题编辑。写路径唯一调用方是
 * `SkinSnapshotStore.applyDraft`，themeId 只取内置键盘主题 id
 *（`amoled` / `light` / `monet` / `native_*` / `scenery_*`），落盘
 * `skins/<themeId>/overrides/<themeId>.json`；读侧
 * `SkinSnapshotStore.ensureLoaded` / `rebuild` 按同一 themeId 读。
 * 另一路 `SkinOverlayStore` 是设置页外观（C26）的覆盖层，只写
 * `("wallpaper", "wallpaper")`，即
 * `skins/wallpaper/overrides/wallpaper.json`。两路 id 集合无交集
 * （本路无 `wallpaper`、无 `preset-*`），落盘路径天然不重叠，不会
 * 互相覆盖。两路分属两个编辑器、两套 id 命名空间、两种写语义（本路
 * 整文件覆盖写，对方读-改-写深合并），不要合一。边界条件：若将来
 * 新增内置主题 id 叫 `wallpaper` 或 `preset-*`，两路会撞同一文件
 * ——改 id 前先核对另一路的 id 集合。M-A6：导入侧已由
 * [com.jobeen.hime.skin.store.SkinImporter.isReservedSkinId] 强制保留，导入皮肤 id 不可取
 * `wallpaper` / `preset-*` / 内置主题 id，删导入皮肤不再能误删
 * 外观数据。
 */
object SkinOverrides {
    const val PATCH_FORMAT = "hime-theme-patch"
    const val PATCH_VERSION = 1
    private const val MAX_PATCH_BYTES = 2 * 1024 * 1024

    private val json = JsonUtil.lenient

    fun dirOf(libraryRoot: File, skinId: String): File =
        File(File(File(libraryRoot, "skins"), skinId), "overrides")

    fun fileOf(libraryRoot: File, skinId: String, themeId: String): File =
        File(dirOf(libraryRoot, skinId), "$themeId.json")

    /** 覆盖层时间戳；不存在时返回 0。快照缓存 key 混入它，改了立即重载。 */
    fun stampOf(libraryRoot: File, skinId: String, themeId: String): Long =
        fileOf(libraryRoot, skinId, themeId).takeIf { it.exists() }?.lastModified() ?: 0L

    fun isActive(libraryRoot: File, skinId: String, themeId: String): Boolean =
        fileOf(libraryRoot, skinId, themeId).exists()

    fun read(libraryRoot: File, skinId: String, themeId: String): JsonObject? {
        val f = fileOf(libraryRoot, skinId, themeId)
        if (!f.exists()) return null
        if (f.length() > MAX_PATCH_BYTES) {
            DiagLog.w("skin-editor", "overrides_oversize", mapOf("file" to f.name))
            return null
        }
        return runCatching { json.parseToJsonElement(f.readText()) as? JsonObject }
            .onFailure {
                DiagLog.w(
                    "skin-editor", "overrides_parse_failed",
                    mapOf("file" to f.name, "error" to it.javaClass.simpleName),
                )
            }
            .getOrNull()
    }

    /** 原子写覆盖层；失败返回 false（调用方提示，不静默当成功）。 */
    fun write(libraryRoot: File, skinId: String, themeId: String, obj: JsonObject): Boolean {
        val f = fileOf(libraryRoot, skinId, themeId)
        return runCatching {
            f.parentFile?.mkdirs()
            AtomicFiles.write(f, json.encodeToString(JsonElement.serializer(), obj))
            true
        }.onFailure {
            DiagLog.w(
                "skin-editor", "overrides_write_failed",
                mapOf("file" to f.name, "error" to it.javaClass.simpleName),
            )
        }.getOrDefault(false)
    }

    /** 删覆盖层 = 回到出厂外观；本就无覆盖层时也返回 true（已是出厂态）。 */
    fun clear(libraryRoot: File, skinId: String, themeId: String): Boolean {
        val f = fileOf(libraryRoot, skinId, themeId)
        if (!f.exists()) return true
        return runCatching { f.delete() }.getOrDefault(false)
    }

    /**
     * 深合并：对象逐键递归；数组与标量整体替换（覆盖层永远赢）；
     * 覆盖层值为 null 时删掉该键（回退基线）。
     * 纯函数，可 JVM 单测。
     */
    fun merge(base: JsonObject, override: JsonObject): JsonObject {
        if (override.isEmpty()) return base
        val out = LinkedHashMap<String, JsonElement>(base)
        for ((k, v) in override) {
            if (v is JsonNull) {
                out.remove(k)
                continue
            }
            val old = out[k]
            out[k] = if (old is JsonObject && v is JsonObject) merge(old, v) else v
        }
        return JsonObject(out)
    }

    /** 读该主题的覆盖层并与基础 JSON 合并；无覆盖层时原样返回。 */
    fun merged(
        libraryRoot: File,
        skinId: String,
        themeId: String,
        base: JsonObject,
    ): JsonObject {
        val ov = read(libraryRoot, skinId, themeId) ?: return base
        return runCatching { merge(base, ov) }
            .onFailure {
                DiagLog.w("skin-editor", "overrides_merge_failed", mapOf("theme" to themeId))
            }
            .getOrDefault(base)
    }

    // ---- 补丁导出/导入（一期只导出补丁，完整主题包二期） ----

    /** 导出包装：只打包覆盖层里改过的字段，不导出完整主题。 */
    fun buildPatchExport(
        themeId: String,
        themeName: String,
        appVersion: String,
        patch: JsonObject,
    ): String {
        val stamp = FileStamp.formatDisplaySeconds(System.currentTimeMillis(), Locale.US)
        val wrapper = JsonObject(
            mapOf(
                "_format" to JsonPrimitive(PATCH_FORMAT),
                "version" to JsonPrimitive(PATCH_VERSION),
                "themeId" to JsonPrimitive(themeId),
                "themeName" to JsonPrimitive(themeName),
                "createdAt" to JsonPrimitive(stamp),
                "appVersion" to JsonPrimitive(appVersion),
                "patch" to patch,
            ),
        )
        return json.encodeToString(JsonElement.serializer(), wrapper)
    }

    sealed interface PatchImport {
        data class Ok(val patch: JsonObject) : PatchImport
        data class Rejected(val reason: String) : PatchImport
    }

    /**
     * 校验补丁文本：格式 → 主题 id 完全一致 → 有可用内容。
     * 任一不符都拒绝并给出原因，不静默吞掉、不跨主题乱用。
     * 纯函数，可 JVM 单测。
     */
    fun validatePatchImport(text: String, expectedThemeId: String): PatchImport {
        if (text.isBlank()) return PatchImport.Rejected("empty")
        if (text.toByteArray(Charsets.UTF_8).size > MAX_PATCH_BYTES) {
            return PatchImport.Rejected("oversize")
        }
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: return PatchImport.Rejected("not_json")
        fun jstr(e: JsonElement?): String =
            (e as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        if (jstr(root["_format"]) != PATCH_FORMAT) {
            return PatchImport.Rejected("not_patch")
        }
        val fileTheme = jstr(root["themeId"])
        if (fileTheme != expectedThemeId) {
            return PatchImport.Rejected("theme_mismatch:$fileTheme")
        }
        val patch = root["patch"] as? JsonObject
        if (patch == null || patch.isEmpty()) {
            return PatchImport.Rejected("empty_patch")
        }
        return PatchImport.Ok(patch)
    }

    /** 导出/导入共用的数组构造（预留；补丁里暂无数组字段）。 */
    fun arrayOf(vararg values: String): JsonArray =
        JsonArray(values.map { JsonPrimitive(it) })
}
