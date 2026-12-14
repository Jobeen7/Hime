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

    /**
     * 基线补丁集（打开编辑器/应用后已生效的单键补丁副本）。
     * isDirty 以「当前补丁 vs 基线补丁」判脏、resetToBase 恢复
     * 基线补丁——已应用补丁不是未保存改动，回基线也不得删它。
     */
    private var basePatches: Map<KeyLayoutGeometry.KeyPath, Map<String, String?>> = emptyMap()

    /** 把当前补丁集登记为基线（init/refresh 灌入已应用补丁后调用）。 */
    fun markPatchesAsBaseline() {
        basePatches = patches.mapValues { it.value.toMap() }
    }

    private fun normalizedPatches(
        source: Map<KeyLayoutGeometry.KeyPath, Map<String, String?>>,
    ): Map<KeyLayoutGeometry.KeyPath, Map<String, String?>> =
        source.filterValues { it.isNotEmpty() }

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
            style.backgroundBlurRadius != baseStyle.backgroundBlurRadius ||
            style.backgroundBrightness != baseStyle.backgroundBrightness ||
            style.candidateBarUsesNinePatch != baseStyle.candidateBarUsesNinePatch ||
            style.floatingCandidatesUseNinePatch != baseStyle.floatingCandidatesUseNinePatch ||
            normalizedPatches(patches) != normalizedPatches(basePatches)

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
            // M-U7：模糊／亮度只写非 null 值（null = 未指定、走回退链）。
            style.backgroundBlurRadius?.let { put("backgroundBlurRadius", JsonPrimitive(it.toFloat())) }
            style.backgroundBrightness?.let { put("backgroundBrightness", JsonPrimitive(it.toFloat())) }
            style.spacing.visualInsetX?.let { put("keyHMarginDp", JsonPrimitive(it.toFloat())) }
            style.spacing.visualInsetY?.let { put("keyVMarginDp", JsonPrimitive(it.toFloat())) }
            style.typography.keySize?.let { put("keySizeSp", JsonPrimitive(it.toFloat())) }
            style.typography.candidateSize?.let { put("candidateSizeSp", JsonPrimitive(it.toFloat())) }
            style.candidateBarUsesNinePatch?.let { put("candidateBarUsesNinePatch", JsonPrimitive(it)) }
            style.floatingCandidatesUseNinePatch?.let {
                put("floatingCandidatesUseNinePatch", JsonPrimitive(it))
            }
            put("keyPatches", keyPatches)
        }
    }

    /** 从覆盖层 JSON 恢复草稿（导入补丁/重进页面时用；非法字段跳过）。 */
    fun applyPatchJson(patch: JsonObject) {
        fun stringMap(element: JsonElement?): Map<String, String> {
            val obj = element as? JsonObject ?: return emptyMap()
            return obj.entries.take(64).mapNotNull { (k, v) ->
                (v as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?.takeIf { it.length <= 64 }?.let { k.take(64) to it }
            }.toMap()
        }
        fun num(field: String, range: ClosedFloatingPointRange<Float>): Float? =
            (patch[field] as? JsonPrimitive)?.content?.toFloatOrNull()
                ?.takeIf { it.isFinite() }?.coerceIn(range.start, range.endInclusive)
        val colors = stringMap(patch["colors"])
        val darkColors = stringMap(patch["darkColors"])
        if (colors.isNotEmpty()) {
            style = style.copy(colors = style.colors + colors)
        }
        if (darkColors.isNotEmpty()) {
            style = style.copy(darkColors = style.darkColors + darkColors)
        }
        (patch["backgroundColor"] as? JsonPrimitive)?.takeIf { it.isString }
            ?.content?.takeIf { SkinStyle.isValidHex(it) }?.let {
                style = style.copy(backgroundColor = it)
            }
        (patch["backgroundImage"] as? JsonPrimitive)?.takeIf { it.isString }
            ?.content?.takeIf { it.length in 1..128 && !it.contains("..") }?.let {
                style = style.copy(backgroundImage = it)
            }
        num("cornerRadiusDp", 0f..40f)?.let { v ->
            style = style.copy(keycap = style.keycap.copy(cornerRadius = v.toDouble()))
        }
        num("keyBorderWidthDp", 0f..4f)?.let { v ->
            style = style.copy(keycap = style.keycap.copy(borderWidth = v.toDouble()))
        }
        num("shadowDp", 0f..8f)?.let { v ->
            style = style.copy(keycap = style.keycap.copy(shadowDp = v.toDouble()))
        }
        num("shadowDyDp", 0f..4f)?.let { v ->
            style = style.copy(keycap = style.keycap.copy(shadowDyDp = v.toDouble()))
        }
        // 模糊/亮度读回（与 toPatchJson 写出口径对称）：读时不钳制，
        // 精确往返撤销快照；渲染投影侧钳制 0-25 / 0-2。
        num("backgroundBlurRadius", 0f..25f)?.let { v ->
            style = style.copy(backgroundBlurRadius = v.toDouble())
        }
        num("backgroundBrightness", 0f..2f)?.let { v ->
            style = style.copy(backgroundBrightness = v.toDouble())
        }
        num("keyHMarginDp", 0f..20f)?.let { v ->
            style = style.copy(spacing = style.spacing.copy(visualInsetX = v.toDouble()))
        }
        num("keyVMarginDp", 0f..20f)?.let { v ->
            style = style.copy(spacing = style.spacing.copy(visualInsetY = v.toDouble()))
        }
        num("keySizeSp", 8f..40f)?.let { v ->
            style = style.copy(typography = style.typography.copy(keySize = v.toDouble()))
        }
        num("candidateSizeSp", 8f..28f)?.let { v ->
            style = style.copy(typography = style.typography.copy(candidateSize = v.toDouble()))
        }
        (patch["candidateBarUsesNinePatch"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull()
            ?.let { style = style.copy(candidateBarUsesNinePatch = it) }
        (patch["floatingCandidatesUseNinePatch"] as? JsonPrimitive)?.content
            ?.toBooleanStrictOrNull()
            ?.let { style = style.copy(floatingCandidatesUseNinePatch = it) }
        val keyPatches = patch["keyPatches"] as? JsonObject ?: return
        var patchCount = 0
        for ((layoutId, byKey) in keyPatches.entries.take(16)) {
            if (layoutId.length > 64) continue
            val byKeyObj = byKey as? JsonObject ?: continue
            for ((rc, fields) in byKeyObj) {
                val parts = rc.split(":")
                if (parts.size != 2) continue
                val r = parts[0].toIntOrNull()?.takeIf { it in 0..63 } ?: continue
                val c = parts[1].toIntOrNull()?.takeIf { it in 0..63 } ?: continue
                if (++patchCount > 256) { revision++; return }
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

    /** 回到基线：样式恢复基线值、补丁恢复基线补丁集（只改草稿，不碰盘）。 */
    fun resetToBase() {
        style = baseStyle.copy(
            colors = baseStyle.colors.toMap(),
            darkColors = baseStyle.darkColors.toMap(),
            keyStyles = baseStyle.keyStyles.toMap(),
        )
        patches.clear()
        for ((path, fields) in basePatches) {
            patches[path] = LinkedHashMap(fields)
        }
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
