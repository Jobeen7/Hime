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
    const val MAX_MERGE_DEPTH = 32

    private val json = JsonUtil.lenient

    fun dirOf(libraryRoot: File, skinId: String): File =
        overlayDirOf(libraryRoot, skinId)

    fun fileOf(libraryRoot: File, skinId: String, themeId: String): File =
        overlayFile(libraryRoot, skinId, "$themeId.json")

    /** 覆盖层时间戳；不存在时返回 0。快照缓存 key 混入它，改了立即重载。 */
    fun stampOf(libraryRoot: File, skinId: String, themeId: String): Long =
        overlayStampOf(fileOf(libraryRoot, skinId, themeId))

    fun isActive(libraryRoot: File, skinId: String, themeId: String): Boolean =
        overlayIsActive(fileOf(libraryRoot, skinId, themeId))

    fun read(libraryRoot: File, skinId: String, themeId: String): JsonObject? =
        overlayRead(
            fileOf(libraryRoot, skinId, themeId),
            "skin-editor", "overrides_oversize",
            "overrides_read_failed", "overrides_parse_failed",
        )

    /** 原子写覆盖层；失败返回 false（调用方提示，不静默当成功）。 */
    fun write(libraryRoot: File, skinId: String, themeId: String, obj: JsonObject): Boolean =
        overlayWriteRaw(
            fileOf(libraryRoot, skinId, themeId),
            json.encodeToString(JsonElement.serializer(), obj),
            "skin-editor", "overrides_write_failed",
        )

    /** 删覆盖层 = 回到出厂外观；本就无覆盖层时也返回 true（已是出厂态）。 */
    fun clear(libraryRoot: File, skinId: String, themeId: String): Boolean =
        overlayClear(fileOf(libraryRoot, skinId, themeId))

    // ---- 共享文件层（DUP-3） ----
    //
    // AiThemeOverlay 与本对象共用同一套文件访问样板，只差文件名
    // （本路 `<themeId>.json`，AI 路 `<themeId>.ai.json`）与日志
    // tag/事件键。分工（N2）不变：两路仍写各自文件、各自 id 命名
    // 空间，读/写/清除语义各自保留。MAX_PATCH_BYTES 两路同为 2MB，
    // 共用本处一处上限。
    internal fun overlayDirOf(libraryRoot: File, skinId: String): File =
        File(File(File(libraryRoot, "skins"), skinId), "overrides")

    internal fun overlayFile(libraryRoot: File, skinId: String, fileName: String): File =
        File(overlayDirOf(libraryRoot, skinId), fileName)

    internal fun overlayStampOf(file: File): Long =
        file.takeIf { it.exists() }?.lastModified() ?: 0L

    internal fun overlayIsActive(file: File): Boolean = file.exists()

    internal fun overlayClear(file: File): Boolean {
        if (!file.exists()) return true
        return runCatching { file.delete() }.getOrDefault(false)
    }

    /** 读原文：无文件/超大/读失败返回 null（失败记 warn，带错误类名）。 */
    internal fun overlayReadRaw(
        file: File,
        tag: String,
        oversizeKey: String,
        readFailedKey: String,
    ): String? {
        if (!file.exists()) return null
        if (file.length() > MAX_PATCH_BYTES) {
            DiagLog.w(tag, oversizeKey, mapOf("file" to file.name))
            return null
        }
        return runCatching { file.readText() }
            .onFailure {
                DiagLog.w(
                    tag, readFailedKey,
                    mapOf("file" to file.name, "error" to it.javaClass.simpleName),
                )
            }
            .getOrNull()
    }

    /** 读并解析 JSON 对象：无文件/超大/非法 JSON 返回 null。 */
    internal fun overlayRead(
        file: File,
        tag: String,
        oversizeKey: String,
        readFailedKey: String,
        parseFailedKey: String,
    ): JsonObject? {
        val raw = overlayReadRaw(file, tag, oversizeKey, readFailedKey) ?: return null
        return runCatching { json.parseToJsonElement(raw) as? JsonObject }
            .onFailure {
                DiagLog.w(
                    tag, parseFailedKey,
                    mapOf("file" to file.name, "error" to it.javaClass.simpleName),
                )
            }
            .getOrNull()
    }

    /** 原子写原文；失败返回 false（调用方提示，不静默当成功）。 */
    internal fun overlayWriteRaw(
        file: File,
        text: String,
        tag: String,
        writeFailedKey: String,
    ): Boolean {
        if (text.toByteArray(Charsets.UTF_8).size > MAX_PATCH_BYTES) {
            DiagLog.w(tag, writeFailedKey, mapOf("file" to file.name, "error" to "oversize"))
            return false
        }
        return runCatching {
            file.parentFile?.mkdirs()
            AtomicFiles.write(file, text)
            true
        }.onFailure {
            DiagLog.w(
                tag, writeFailedKey,
                mapOf("file" to file.name, "error" to it.javaClass.simpleName),
            )
        }.getOrDefault(false)
    }

    /**
     * 深合并：对象逐键递归；数组与标量整体替换（覆盖层永远赢）；
     * 覆盖层值为 null 时删掉该键（回退基线）。
     * 纯函数，可 JVM 单测。
     */
    fun merge(base: JsonObject, override: JsonObject): JsonObject =
        merge(base, override, depth = 0)

    private fun merge(base: JsonObject, override: JsonObject, depth: Int): JsonObject {
        if (override.isEmpty() || depth >= MAX_MERGE_DEPTH) return base
        val out = LinkedHashMap<String, JsonElement>(base)
        for ((k, v) in override) {
            if (v is JsonNull) {
                out.remove(k)
                continue
            }
            val old = out[k]
            out[k] = if (old is JsonObject && v is JsonObject) {
                merge(old, v, depth + 1)
            } else {
                v
            }
        }
        return JsonObject(out)
    }

    /** JSON 嵌套深度（迭代计算，不递归）；超限返回 true。 */
    internal fun exceedsDepth(root: JsonElement, maxDepth: Int = MAX_MERGE_DEPTH): Boolean {
        val stack = ArrayDeque<Pair<JsonElement, Int>>()
        stack.addLast(root to 0)
        while (stack.isNotEmpty()) {
            val (node, depth) = stack.removeLast()
            if (depth > maxDepth) return true
            when (node) {
                is JsonObject -> node.values.forEach { stack.addLast(it to depth + 1) }
                is JsonArray -> node.forEach { stack.addLast(it to depth + 1) }
                else -> Unit
            }
        }
        return false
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
        if (exceedsDepth(patch)) return PatchImport.Rejected("too_deep")
        return PatchImport.Ok(patch)
    }

    /** 导出/导入共用的数组构造（预留；补丁里暂无数组字段）。 */
    fun arrayOf(vararg values: String): JsonArray =
        JsonArray(values.map { JsonPrimitive(it) })
}
