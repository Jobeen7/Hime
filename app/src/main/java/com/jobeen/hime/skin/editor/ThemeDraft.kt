// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.KeyStyleRole
import com.jobeen.hime.skin.model.SkinStyle
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * 主题编辑器草稿（施工方案 §2.3 第 3 条）：
 * 编辑器持有草稿（样式 + 单键补丁），编辑只改草稿，不直接改
 * 已激活快照；「应用」时把草稿写进覆盖层文件。
 *
 * 单键定位 [KeyLayoutGeometry.KeyPath]：布局 id + 行 + 列
 * （列是行内原始下标，含跨行键，便于直接对布局打补丁）。
 * 单键补丁字段 = [KeyStyleRole.jsonName]（face/pressed/text/
 * border/…），值为颜色串（#RRGGBB 或配色角色引用），null =
 * 删除该字段（回到继承整套配色）。
 *
 * 副本纪律（M7 事故教训）：草稿自己持基线样式与配色表的副本；
 * 调用方把可变 Map 交进来之前先复制，草稿绝不引用调用方的
 * 可变集合——对方 clear() 时草稿不会跟着变空。
 */
class ThemeDraft(
    val themeId: String,
    val themeName: String,
    baseStyle: SkinStyle,
    var schemeId: String = LIGHT,
    var layoutId: String = "",
) {
    companion object {
        const val LIGHT = "light"
        const val DARK = "dark"
    }

    /** 基线样式（快照原值；复位时从这里抄回，不从别处借）。 */
    val baseStyle: SkinStyle = baseStyle.copy(
        colors = baseStyle.colors.toMap(),
        darkColors = baseStyle.darkColors.toMap(),
        keyStyles = baseStyle.keyStyles.toMap(),
    )

    /** 工作样式（编辑对象；每次改动都换新 Map，不原地改旧表）。 */
    var style: SkinStyle = this.baseStyle.copy(
        colors = baseStyle.colors.toMap(),
        darkColors = baseStyle.darkColors.toMap(),
        keyStyles = baseStyle.keyStyles.toMap(),
    )
        private set

    /** 草稿代次：每次改动 +1；渲染缓存 key 混入它，改了立即重载。 */
    var revision: Long = 0L
        private set

    /** 单键补丁：定位 → 字段 → 值（null = 删除该字段）。 */
    val patches = linkedMapOf<KeyLayoutGeometry.KeyPath, LinkedHashMap<String, String?>>()

    /** 当前配色槽的颜色表（light/dark 二选一）。 */
    fun currentColors(): Map<String, String> =
        if (schemeId == DARK) style.darkColors else style.colors

    /** 当前槽是否被改过（与基线比）。 */
    fun isDirty(): Boolean =
        style.colors != baseStyle.colors ||
            style.darkColors != baseStyle.darkColors ||
            style.typography != baseStyle.typography ||
            style.keycap != baseStyle.keycap ||
            style.spacing != baseStyle.spacing ||
            style.backgroundColor != baseStyle.backgroundColor ||
            style.backgroundImage != baseStyle.backgroundImage ||
            patches.values.any { it.isNotEmpty() }

    /** 改当前槽一个配色角色键（hex 串；非法 hex 由调用方先校验）。 */
    fun setColor(roleKey: String, hex: String) {
        if (schemeId == DARK) {
            style = style.copy(darkColors = style.darkColors + (roleKey to hex))
        } else {
            style = style.copy(colors = style.colors + (roleKey to hex))
        }
        revision++
    }

    /** 把当前槽一个配色角色键恢复成基线值（基线没有则删掉，走回退链）。 */
    fun resetColor(roleKey: String) {
        val base = if (schemeId == DARK) baseStyle.darkColors else baseStyle.colors
        val baseValue = base[roleKey]
        if (schemeId == DARK) {
            val next = style.darkColors.toMutableMap()
            if (baseValue == null) next.remove(roleKey) else next[roleKey] = baseValue
            style = style.copy(darkColors = next)
        } else {
            val next = style.colors.toMutableMap()
            if (baseValue == null) next.remove(roleKey) else next[roleKey] = baseValue
            style = style.copy(colors = next)
        }
        revision++
    }

    /** 改样式数值（圆角/描边宽/键距/字号等；只动指定字段）。 */
    fun updateStyle(transform: (SkinStyle) -> SkinStyle) {
        style = transform(style)
        revision++
    }

    /** 取单键补丁字段（null = 未覆盖；含「已删」标记时返回 null 并 [hasKeyField] 为 true）。 */
    fun keyField(path: KeyLayoutGeometry.KeyPath, field: String): String? =
        patches[path]?.get(field)

    /** 该键该字段是否被覆盖（值可以是被删除的 null，也算覆盖）。 */
    fun hasKeyField(path: KeyLayoutGeometry.KeyPath, field: String): Boolean =
        patches[path]?.containsKey(field) == true

    fun setKeyField(path: KeyLayoutGeometry.KeyPath, field: String, value: String?) {
        val m = patches.getOrPut(path) { LinkedHashMap() }
        m[field] = value
        revision++
    }

    /** 该字段打「删除」标记（回到继承，不留旧值）。 */
    fun clearKeyField(path: KeyLayoutGeometry.KeyPath, field: String) {
        setKeyField(path, field, null)
    }

    /** 去掉这个字段的补丁记录（回到布局原本的值，可能是一个色键名）。 */
    fun removeKeyField(path: KeyLayoutGeometry.KeyPath, field: String) {
        val m = patches[path] ?: return
        m.remove(field)
        if (m.isEmpty()) patches.remove(path)
        revision++
    }

    fun clearKey(path: KeyLayoutGeometry.KeyPath) {
        if (patches.remove(path) != null) revision++
    }

    fun clearAllPatches() {
        if (patches.isNotEmpty()) {
            patches.clear()
            revision++
        }
    }

    fun hasPatches(): Boolean = patches.values.any { it.isNotEmpty() }

    /**
     * 单键补丁打到布局模型上：重建一份 [LayoutModel]（不改入参对象——
     * 键颜色字段只在构建期读一次，改内存对象不会重排）。
     * 补丁字段按 [KeyStyleRole] 写入键的 styleOverrides；null 字段
     * 从 overrides 里删掉（回退继承）；未知字段跳过，不拒整批。
     */
    fun patchedLayout(base: LayoutModel): LayoutModel {
        val mine = patches.filterKeys { it.layoutId == base.layoutId }
        if (mine.isEmpty()) return base
        val rows = base.rows.mapIndexed { r, row ->
            row.mapIndexed { c, key ->
                val patch = mine[KeyLayoutGeometry.KeyPath(base.layoutId, r, c)]
                    ?: return@mapIndexed key
                var overrides = key.styleOverrides?.toMutableMap() ?: mutableMapOf()
                var changed = false
                for ((field, value) in patch) {
                    val role = KeyStyleRole.byJsonName(field) ?: continue
                    if (value == null) {
                        if (overrides.remove(role) != null) changed = true
                    } else {
                        overrides[role] = value
                        changed = true
                    }
                }
                if (!changed) key else key.copy(styleOverrides = overrides.ifEmpty { null })
            }
        }
        return base.copy(rows = rows)
    }

    /** 草稿写进覆盖层文件的 JSON（样式全量 + 单键补丁）。 */
    fun toPatchJson(): JsonObject {
        val colors = JsonObject(style.colors.mapValues { JsonPrimitive(it.value) })
        val darkColors = JsonObject(style.darkColors.mapValues { JsonPrimitive(it.value) })
        val keyPatches = JsonObject(
            patches.entries.groupBy({ it.key.layoutId }, { it })
                .mapValues { (_, entries) ->
                    JsonObject(
                        entries.associate { (path, fields) ->
                            "${path.row}:${path.column}" to JsonObject(
                                fields.mapValues { (_, v) ->
                                    if (v == null) JsonNull else JsonPrimitive(v)
                                },
                            )
                        },
                    )
                },
        )
        return buildJsonObject {
            put("colors", colors)
            put("darkColors", darkColors)
            put(
                "backgroundColor",
                style.backgroundColor?.let { JsonPrimitive(it) } ?: JsonNull,
            )
            put(
                "backgroundImage",
                style.backgroundImage?.let { JsonPrimitive(it) } ?: JsonNull,
            )
            // 数值字段只写非 null 值：null 表示“未指定、走回退链”，缺键即不覆盖；
            // 若无条件写回退值，撤销快照往返会把 null 写成 0.0，isDirty 永远粘住。
            style.keycap.cornerRadius?.let { put("cornerRadiusDp", JsonPrimitive(it.toFloat())) }
            style.keycap.borderWidth?.let { put("keyBorderWidthDp", JsonPrimitive(it.toFloat())) }
            style.keycap.shadowDp?.let { put("shadowDp", JsonPrimitive(it.toFloat())) }
            style.keycap.shadowDyDp?.let { put("shadowDyDp", JsonPrimitive(it.toFloat())) }
            style.spacing.visualInsetX?.let { put("keyHMarginDp", JsonPrimitive(it.toFloat())) }
            style.spacing.visualInsetY?.let { put("keyVMarginDp", JsonPrimitive(it.toFloat())) }
            style.typography.keySize?.let { put("keySizeSp", JsonPrimitive(it.toFloat())) }
            put("keyPatches", keyPatches)
        }
    }

    /** 从覆盖层 JSON 恢复草稿（导入补丁/重进页面时用；非法字段跳过）。 */
    fun applyPatchJson(patch: JsonObject) {
        fun stringMap(element: JsonElement?): Map<String, String> {
            val obj = element as? JsonObject ?: return emptyMap()
            return obj.entries.mapNotNull { (k, v) ->
                (v as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { k to it }
            }.toMap()
        }
        val colors = stringMap(patch["colors"])
        val darkColors = stringMap(patch["darkColors"])
        if (colors.isNotEmpty()) {
            style = style.copy(colors = style.colors + colors)
        }
        if (darkColors.isNotEmpty()) {
            style = style.copy(darkColors = style.darkColors + darkColors)
        }
        (patch["backgroundColor"] as? JsonPrimitive)?.takeIf { it.isString }?.let {
            style = style.copy(backgroundColor = it.content)
        }
        (patch["backgroundImage"] as? JsonPrimitive)?.takeIf { it.isString }?.let {
            style = style.copy(backgroundImage = it.content)
        }
        (patch["cornerRadiusDp"] as? JsonPrimitive)?.content?.toFloatOrNull()?.let { v ->
            style = style.copy(keycap = style.keycap.copy(cornerRadius = v.toDouble()))
        }
        (patch["keyBorderWidthDp"] as? JsonPrimitive)?.content?.toFloatOrNull()?.let { v ->
            style = style.copy(keycap = style.keycap.copy(borderWidth = v.toDouble()))
        }
        (patch["shadowDp"] as? JsonPrimitive)?.content?.toFloatOrNull()?.let { v ->
            style = style.copy(keycap = style.keycap.copy(shadowDp = v.coerceIn(0f, 8f).toDouble()))
        }
        (patch["shadowDyDp"] as? JsonPrimitive)?.content?.toFloatOrNull()?.let { v ->
            style = style.copy(keycap = style.keycap.copy(shadowDyDp = v.coerceIn(0f, 4f).toDouble()))
        }
        (patch["keyHMarginDp"] as? JsonPrimitive)?.content?.toFloatOrNull()?.let { v ->
            style = style.copy(spacing = style.spacing.copy(visualInsetX = v.toDouble()))
        }
        (patch["keyVMarginDp"] as? JsonPrimitive)?.content?.toFloatOrNull()?.let { v ->
            style = style.copy(spacing = style.spacing.copy(visualInsetY = v.toDouble()))
        }
        (patch["keySizeSp"] as? JsonPrimitive)?.content?.toFloatOrNull()?.let { v ->
            style = style.copy(typography = style.typography.copy(keySize = v.toDouble()))
        }
        val keyPatches = patch["keyPatches"] as? JsonObject ?: return
        for ((layoutId, byKey) in keyPatches) {
            val byKeyObj = byKey as? JsonObject ?: continue
            for ((rc, fields) in byKeyObj) {
                val parts = rc.split(":")
                if (parts.size != 2) continue
                val r = parts[0].toIntOrNull() ?: continue
                val c = parts[1].toIntOrNull() ?: continue
                val fieldsObj = fields as? JsonObject ?: continue
                val path = KeyLayoutGeometry.KeyPath(layoutId, r, c)
                val m = patches.getOrPut(path) { LinkedHashMap() }
                for ((field, value) in fieldsObj) {
                    if (KeyStyleRole.byJsonName(field) == null) continue
                    m[field] = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                }
                if (m.isEmpty()) patches.remove(path)
            }
        }
        revision++
    }

    /** 回到基线：样式恢复基线值、补丁清空（只改草稿，不碰盘）。 */
    fun resetToBase() {
        style = baseStyle.copy(
            colors = baseStyle.colors.toMap(),
            darkColors = baseStyle.darkColors.toMap(),
            keyStyles = baseStyle.keyStyles.toMap(),
        )
        patches.clear()
        revision++
    }

    /** 撤销快照：草稿当前状态的 JSON（样式 + 补丁）。 */
    fun snapshotState(): JsonObject = toPatchJson()

    /** 从撤销快照恢复（先回到基线再应用快照，旧补丁不残留）。 */
    fun restoreState(state: JsonObject) {
        style = baseStyle.copy(
            colors = baseStyle.colors.toMap(),
            darkColors = baseStyle.darkColors.toMap(),
            keyStyles = baseStyle.keyStyles.toMap(),
        )
        patches.clear()
        applyPatchJson(state)
    }
}
